package com.citigen.reader.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.View
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.reader.DjvuNative
import com.citigen.reader.reader.DjvuTextWords
import com.citigen.reader.reader.OcrWord
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.reader.TextHighlight
import com.github.axet.djvulibre.DjvuLibre
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Layer modes shown by the DjVu reader's ModernDjvuLayerBar. */
const val DJVU_LAYER_COLOR = "Color Scan"
const val DJVU_LAYER_BITONAL = "Bitonal (Scanned)"

/**
 * DjVu page renderer backed by the DjVuLibre engine.
 *
 * Integration notes (matching axet/android-djvulibre's jni.cpp and
 * KOReader's DjvuDocument, which both use the same DjVuLibre core):
 *
 *  - DjvuLibre(FileDescriptor) already calls create() in its constructor.
 *    Calling create() a second time re-reads from the exhausted FileChannel
 *    and yields a zero-page document, so getPageInfo() throws "image null".
 *  - Page indices are 0-based.
 *  - renderPage(..., sx, sy, sw, sh, dx, dy, dw, dh) renders the page-space
 *    rectangle (sx, sy, sw, sh) into the bitmap rectangle (dx, dy, dw, dh).
 *    That lets us re-render just the visible area at high zoom, keeping text
 *    sharp instead of blowing up a small bitmap.
 *  - The document stays open for the lifetime of the view.
 *
 * Zoom 1f fits the complete page on screen. Pinch to zoom to any level up to
 * [MAX_ZOOM]; drag to pan. Fit always resets zoom and pan unconditionally.
 */
class DjvuPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private data class Frame(
        val bitmap: Bitmap,
        /** Page-space rectangle represented by [bitmap]. */
        val src: RectF,
        val pageWidth: Int,
        val pageHeight: Int,
        val page: Int,
        /** Normalized (0..1) word boxes, ordered for stable selection. */
        val words: List<OcrWord>,
    )

    private var executor = newExecutor()
    private val generation = AtomicInteger()

    // Native document state is only touched on the executor thread.
    private var document: DjvuLibre? = null
    private var documentPath: String? = null
    private var inputStream: FileInputStream? = null

    // Published atomically to the UI thread.
    @Volatile private var frame: Frame? = null
    @Volatile private var errorMessage: String? = null
    @Volatile private var rendering = false

    private var sourceFile: File? = null
    private var sourcePath: String? = null
    private var requestedPage = 0

    private var zoom = MIN_ZOOM
    private var panX = 0f
    private var panY = 0f
    private var onZoomChanged: ((Float) -> Unit)? = null
    private var onPrevious: (() -> Unit)? = null
    private var onNext: (() -> Unit)? = null
    private var onPageInfo: ((Int, Int, Int) -> Unit)? = null
    /** Document-wide selection shared by every page pane in the reader. */
    private var selectionController: DjvuSelectionController? = null

    /** In preview mode the parent LazyColumn owns scrolling and page sizing. */
    @Volatile private var previewMode = false
    @Volatile private var previewScale = MIN_ZOOM
    private var onPreviewScale: ((Float) -> Unit)? = null

    @Volatile private var searchQuery = ""
    private var searchHitIndices = setOf<Int>()
    private var selectionDragging = false
    private var longPressPosted = false
    private val longPressRunnable = Runnable {
        longPressPosted = false
        val f = frame ?: return@Runnable
        val idx = wordIndexAt(downX, downY, f)
        val (pageX, pageY) = normalizedPoint(downX, downY, f)
        // The popup is anchored to this page's Box, so it needs view-local
        // coordinates rather than window coordinates.
        if (selectionController?.handleLongPress(
                f.page,
                idx,
                downX,
                downY,
                pageX,
                pageY,
            ) == true
        ) {
            parent?.requestDisallowInterceptTouchEvent(true)
            invalidate()
        }
    }

    // Pointer tracking for pinch zoom / pan.
    private var id1 = -1
    private var id2 = -1
    private var x1 = 0f
    private var y1 = 0f
    private var x2 = 0f
    private var y2 = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var touchMoved = false
    private var pinching = false
    private var didPinch = false
    private var pinchStartDistance = 0f
    private var pinchStartZoom = 1f
    private var pinchAnchorPageX = 0f
    private var pinchAnchorPageY = 0f

    private val srcRect = Rect()
    private val dstRect = RectF()
    private val errorPaint = Paint().apply {
        color = Color.RED
        textSize = 32f
        isAntiAlias = true
    }
    private val statusPaint = Paint().apply {
        color = Color.GRAY
        textSize = 32f
        isAntiAlias = true
    }
    private val searchPaint = Paint().apply { color = Color.argb(150, 255, 214, 64) }
    /** Strong fill so the selected words are clearly visible, like PDF. */
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 33, 150, 243)
        style = Paint.Style.FILL
    }
    /** Outline around every selected word, matching the PDF selection. */
    private val selectionOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 15, 95, 190)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private var readerTheme: ReaderTheme = ReaderTheme.SYSTEM
    private var layerMode: String = DJVU_LAYER_COLOR
    private val pagePaint = Paint()

    fun setReaderTheme(theme: ReaderTheme) {
        if (readerTheme == theme) return
        readerTheme = theme
        updatePagePaint()
    }

    /**
     * "Color Scan" draws the page as stored; "Bitonal (Scanned)" applies a
     * high-contrast grey threshold on top of the current reader theme.
     */
    fun setLayerMode(mode: String) {
        if (layerMode == mode) return
        layerMode = mode
        updatePagePaint()
    }

    private fun resolvedTheme(): ReaderTheme = when (readerTheme) {
        ReaderTheme.SYSTEM -> {
            val night = (resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            if (night) ReaderTheme.DARK else ReaderTheme.LIGHT
        }
        else -> readerTheme
    }

    private fun updatePagePaint() {
        val themeMatrix = when (resolvedTheme()) {
            ReaderTheme.DARK, ReaderTheme.BLACK -> android.graphics.ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ))
            ReaderTheme.SEPIA -> android.graphics.ColorMatrix(floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ))
            else -> null
        }
        val matrix = if (layerMode == DJVU_LAYER_BITONAL) {
            // Luma with boosted contrast: light paper becomes white, ink black.
            val bitonal = android.graphics.ColorMatrix(floatArrayOf(
                0.54f, 1.06f, 0.21f, 0f, -100f,
                0.54f, 1.06f, 0.21f, 0f, -100f,
                0.54f, 1.06f, 0.21f, 0f, -100f,
                0f, 0f, 0f, 1f, 0f,
            ))
            if (themeMatrix != null) {
                themeMatrix.postConcat(bitonal)
                themeMatrix
            } else {
                bitonal
            }
        } else {
            themeMatrix
        }
        pagePaint.colorFilter = matrix?.let { android.graphics.ColorMatrixColorFilter(it) }
        invalidate()
    }

    init {
        // Required so this View receives MOVE/UP events for panning and pinching.
        isClickable = true
        initAccessibility()
    }

    fun setNavigationCallbacks(previous: () -> Unit, next: () -> Unit) {
        onPrevious = previous
        onNext = next
    }

    /**
     * Shares one document-wide selection controller with every page pane. The
     * controller owns the ordered word lists and the range, so a highlight, the
     * popup and Copy always agree even when the range crosses pages.
     */
    fun setSelectionController(controller: DjvuSelectionController?) {
        if (selectionController === controller) return
        selectionController?.detachView(this)
        selectionController = controller
        controller?.attachView(this)
        val current = frame
        if (controller != null && current != null && current.words.isNotEmpty()) {
            controller.registerWords(current.page, current.words)
        }
        invalidate()
    }

    /** Current 0-based page index for controller hit-testing. */
    fun currentPageIndex(): Int = frame?.page ?: requestedPage

    /** Word index under view-local coordinates, or null when no word is there. */
    fun wordIndexAt(viewX: Float, viewY: Float): Int? =
        frame?.let { wordIndexAt(viewX, viewY, it) }

    /**
     * Word index under screen coordinates. Returns null when the point is
     * outside this pane, so a cross-page drag can find the pane under the
     * finger instead of extending the wrong page.
     */
    fun wordIndexAtScreen(screenX: Float, screenY: Float): Int? {
        if (!isAttachedToWindow) return null
        val location = IntArray(2)
        getLocationOnScreen(location)
        val x = screenX - location[0]
        val y = screenY - location[1]
        if (x < 0f || y < 0f || x > width.toFloat() || y > height.toFloat()) return null
        return wordIndexAt(x, y)
    }

    /** Receives (pageIndex, pageWidth, pageHeight) once a page is measured. */
    fun setPageInfoListener(listener: ((Int, Int, Int) -> Unit)?) {
        onPageInfo = listener
    }

    /**
     * Preview panes never turn pages or pan internally. Pinch reports a scale
     * through the preview-scale listener; the parent list resizes page boxes.
     */
    fun setPreviewMode(enabled: Boolean) {
        if (previewMode == enabled) return
        previewMode = enabled
        // Keep the view clickable/touchable in preview mode: the continuous
        // reader relies on its own long-press and tap handling. The parent
        // grid/list can still intercept a drag after Android touch slop, which
        // is what keeps scrolling responsive.
        isClickable = true
        removeCallbacks(longPressRunnable)
        longPressPosted = false
        selectionDragging = false
        selectionController?.disarmDrag()
        if (enabled) zoom = MIN_ZOOM
        panX = 0f
        panY = 0f
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    fun setPreviewScaleListener(listener: ((Float) -> Unit)?) {
        onPreviewScale = listener
    }

    fun setPreviewScale(value: Float) {
        previewScale = value.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun setSearchQuery(query: String) {
        if (searchQuery == query) return
        searchQuery = query
        val current = frame
        if (query.isNotBlank() && current != null && effectiveWords(current).isEmpty()) {
            if (previewMode) {
                requestRender(cropToView = false)
            } else {
                reloadTextLayer()
            }
        }
        recomputeSearchHits()
        invalidate()
    }

    /**
     * The ordered words that hit-testing, search and the highlight all use.
     * The shared controller may have fresher boxes than this pane (on-demand
     * OCR registers words without re-rendering the page), so prefer those.
     */
    private fun effectiveWords(f: Frame): List<OcrWord> =
        selectionController?.wordsForPage(f.page)?.takeIf { it.isNotEmpty() } ?: f.words

    private fun recomputeSearchHits() {
        val q = searchQuery.trim()
        val current = frame
        if (q.isBlank() || current == null) {
            searchHitIndices = emptySet()
            return
        }
        searchHitIndices = TextHighlight.wordIndices(q, effectiveWords(current))
    }

    /** Load OCR word boxes from the reusable text layer for scanned pages. */
    fun reloadTextLayer() {
        val f = frame ?: return
        if (effectiveWords(f).isNotEmpty()) return
        val path = sourcePath ?: return
        submit {
            val words = runCatching { TextExtractor.cachedOcrWordsForPath(path, f.page) }
                .getOrDefault(emptyList())
            if (words.isEmpty()) return@submit
            post {
                val current = frame
                if (current?.page == f.page && current.words.isEmpty()) {
                    val ordered = DjvuTextWords.normalize(words)
                    frame = current.copy(words = ordered)
                    selectionController?.registerWords(current.page, ordered)
                    recomputeSearchHits()
                    updateAccessibilityInfo()
                    invalidate()
                }
            }
        }
    }

    /** The listener is called immediately with the current zoom. */
    fun setZoomListener(listener: (Float) -> Unit) {
        onZoomChanged = listener
        listener(zoom)
    }

    fun zoomIn() = setZoom(zoom * ZOOM_STEP)

    fun zoomOut() = setZoom(zoom / ZOOM_STEP)

    /** Always resets zoom and pan — even if already at fit — then re-renders. */
    fun fitPage() {
        if (previewMode) {
            previewScale = MIN_ZOOM
            onPreviewScale?.invoke(previewScale)
            return
        }
        zoom = MIN_ZOOM
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoom)
        invalidate()
        requestRender(cropToView = false)
    }

    /** Used to sync external zoom state (e.g. after activity recreation). */
    fun setZoom(value: Float) {
        val next = value.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (previewMode) {
            previewScale = next
            onPreviewScale?.invoke(next)
            return
        }
        if (next == zoom) return
        zoom = next
        clampPan()
        onZoomChanged?.invoke(zoom)
        invalidate()
        requestRender(cropToView = zoom > 1.01f)
    }

    fun setPage(file: File, pageIndex: Int) {
        val page = pageIndex.coerceAtLeast(0)
        val pathChanged = sourcePath != file.absolutePath
        val pageChanged = requestedPage != page
        if (!pathChanged && !pageChanged && frame != null && !rendering) return

        sourceFile = file
        sourcePath = file.absolutePath
        requestedPage = page
        if (pathChanged) {
            frame = null
            zoom = MIN_ZOOM
            panX = 0f
            panY = 0f
            onZoomChanged?.invoke(zoom)
        }
        requestRender(cropToView = !previewMode && zoom > 1.01f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (sourceFile != null && (w != oldw || h != oldh)) {
            requestRender(cropToView = !previewMode && zoom > 1.01f)
        }
    }

    private fun requestRender(cropToView: Boolean) {
        val file = sourceFile ?: return
        // Preview panes are resized by the parent list. Rendering the whole
        // page at the pane's own resolution keeps zoomed text sharp.
        val crop = if (previewMode) {
            frame?.let { RectF(0f, 0f, it.pageWidth.toFloat(), it.pageHeight.toFloat()) }
        } else if (cropToView) visiblePageRect() else null
        val token = generation.incrementAndGet()
        rendering = true
        errorMessage = null
        invalidate()
        submit {
            try {
                render(file, requestedPage, token, crop)
            } catch (t: Throwable) {
                if (token == generation.get()) {
                    errorMessage = t.toString()
                    Log.e(TAG, "DjVu render failed", t)
                }
            } finally {
                if (token == generation.get()) rendering = false
                post { invalidate() }
            }
        }
    }

    private fun render(file: File, page: Int, token: Int, crop: RectF?) = DjvuNative.withLock {
        // KOReader validates the IFF magic before handing a file to DjVuLibre.
        val header = ByteArray(8)
        FileInputStream(file).use { probe ->
            if (probe.read(header) != header.size ||
                !header.contentEquals("AT&TFORM".toByteArray(Charsets.US_ASCII))
            ) {
                throw IllegalArgumentException("Not a DjVu file (invalid header)")
            }
        }

        if (document == null || documentPath != file.absolutePath) {
            closeDocument()
            val stream = FileInputStream(file)
            inputStream = stream
            // Constructor calls create(); do NOT call it again here.
            document = DjvuLibre(stream.fd)
            documentPath = file.absolutePath
        }

        val doc = document ?: throw IllegalStateException("DjVu document is null")
        val pageCount = doc.getPagesCount().coerceAtLeast(1)
        val pageNumber = page.coerceIn(0, pageCount - 1) // 0-based

        val info = doc.getPageInfo(pageNumber)
        val pageWidth = info.width.coerceAtLeast(1)
        val pageHeight = info.height.coerceAtLeast(1)

        // Page-space region that the bitmap will represent.
        val region = crop ?: RectF(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat())
        val regionLeft = region.left.coerceAtLeast(0f)
        val regionTop = region.top.coerceAtLeast(0f)
        val regionWidth = region.width().coerceAtLeast(1f)
        val regionHeight = region.height().coerceAtLeast(1f)

        val rawWidth: Int
        val rawHeight: Int
        if (crop != null) {
            // Render the visible page region enlarged, so zoomed text stays crisp.
            rawWidth = (width * CROP_OVERSAMPLE).toInt().coerceAtLeast(1)
            rawHeight = (height * CROP_OVERSAMPLE).toInt().coerceAtLeast(1)
        } else {
            // Full page, capped so large scans do not exhaust phone memory.
            val fit = (MAX_DIMENSION.toFloat() / max(pageWidth, pageHeight)).coerceAtMost(1f)
            rawWidth = (pageWidth * fit).toInt().coerceAtLeast(1)
            rawHeight = (pageHeight * fit).toInt().coerceAtLeast(1)
        }

        // Final safety cap on bitmap memory.
        var bw = rawWidth
        var bh = rawHeight
        if (bw * bh > MAX_BITMAP_PIXELS) {
            val factor = sqrt(MAX_BITMAP_PIXELS.toFloat() / (bw * bh))
            bw = (bw * factor).toInt().coerceAtLeast(1)
            bh = (bh * factor).toInt().coerceAtLeast(1)
        }

        // axet's renderPage(sx,sy,sw,sh, dx,dy,dw,dh) maps to DjVuLibre's
        // get_pixmap(region, allocation):
        //   - the FIRST rect is the allocation rect. Its SIZE sets the scale
        //     relative to the native page size and must cover the region.
        //   - the SECOND rect is the region to fill; its size becomes the
        //     output pixmap size, and its offset selects the page area.
        // Passing the native page size as the allocation rect renders at
        // 1:1 and silently cuts off everything outside the small bitmap.
        val scaleX = bw.toFloat() / regionWidth
        val scaleY = bh.toFloat() / regionHeight
        val allocWidth = (pageWidth * scaleX).toInt() + 2
        val allocHeight = (pageHeight * scaleY).toInt() + 2
        val regionX = (regionLeft * scaleX).toInt()
        val regionY = (regionTop * scaleY).toInt()

        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565)
        bitmap.eraseColor(Color.WHITE)
        doc.renderPage(
            bitmap,
            pageNumber,
            0, 0, allocWidth, allocHeight,
            regionX, regionY, bw, bh,
        )

        if (token != generation.get()) {
            bitmap.recycle()
            return@withLock
        }

        // Always read the word layer: the continuous reader needs the same
        // boxes for search and for tap/long-press text selection, exactly like
        // the PDF reader. Scanned pages fall back to the cached OCR layer.
        val nativeWords = runCatching {
            DjvuTextWords.nativeWords(doc, pageNumber)
        }.getOrDefault(emptyList())
        val selectedWords = if (nativeWords.isNotEmpty()) {
            nativeWords
        } else {
            runCatching {
                TextExtractor.cachedOcrWordsForPath(file.absolutePath, pageNumber)
            }.getOrDefault(emptyList())
        }
        val words = DjvuTextWords.normalize(selectedWords)

        val previous = frame?.bitmap
        frame = Frame(
            bitmap = bitmap,
            src = RectF(
                regionLeft,
                regionTop,
                regionLeft + regionWidth,
                regionTop + regionHeight,
            ),
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            page = pageNumber,
            words = words,
        )
        if (words.isNotEmpty()) selectionController?.registerWords(pageNumber, words)
        previous?.recycle()
        post {
            onPageInfo?.invoke(pageNumber, pageWidth, pageHeight)
            recomputeSearchHits()
            updateAccessibilityInfo()
            invalidate()
        }
    }

    private fun updateAccessibilityInfo() {
        val f = frame ?: return
        val text = effectiveWords(f).joinToString(" ") { it.text }
        val snippet = if (text.length > 500) text.take(500) + "…" else text
        contentDescription = buildString {
            append("DjVu page ${f.page + 1}")
            if (snippet.isNotBlank()) append(". $snippet") else append(". No selectable text layer")
        }
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    private fun initAccessibility() {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "DjVu page"
    }

    /** Page-space rectangle currently visible, enlarged to cover small pans. */
    private fun visiblePageRect(): RectF? {
        val current = frame ?: return null
        val scale = currentScale()
        if (scale <= 0f) return null
        val centerX = current.pageWidth / 2f - panX / scale
        val centerY = current.pageHeight / 2f - panY / scale
        val halfW = width / 2f / scale * CROP_MARGIN
        val halfH = height / 2f / scale * CROP_MARGIN
        val rect = RectF(centerX - halfW, centerY - halfH, centerX + halfW, centerY + halfH)
        return if (rect.intersect(
                0f, 0f, current.pageWidth.toFloat(), current.pageHeight.toFloat()
            ) && rect.width() > 1f && rect.height() > 1f
        ) rect else null
    }

    private fun currentScale(): Float {
        val current = frame
        val pageW = (current?.pageWidth ?: width).coerceAtLeast(1).toFloat()
        val pageH = (current?.pageHeight ?: height).coerceAtLeast(1).toFloat()
        val viewW = width.coerceAtLeast(1).toFloat()
        val viewH = height.coerceAtLeast(1).toFloat()
        return min(viewW / pageW, viewH / pageH) * zoom
    }

    private fun clampPan() {
        val current = frame ?: return
        val scale = currentScale()
        val maxX = ((current.pageWidth * scale - width) / 2f).coerceAtLeast(0f)
        val maxY = ((current.pageHeight * scale - height) / 2f).coerceAtLeast(0f)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    private fun pageOrigin(): Pair<Float, Float> {
        val current = frame ?: return 0f to 0f
        val scale = currentScale()
        return (width / 2f - current.pageWidth / 2f * scale + panX) to
            (height / 2f - current.pageHeight / 2f * scale + panY)
    }

    private fun viewToPage(x: Float, y: Float): Pair<Float, Float> {
        val scale = currentScale().coerceAtLeast(0.0001f)
        val (ox, oy) = pageOrigin()
        return (x - ox) / scale to (y - oy) / scale
    }

    /** Finger position as normalized 0..1 page coordinates. */
    private fun normalizedPoint(x: Float, y: Float, f: Frame): Pair<Float, Float> {
        val (px, py) = viewToPage(x, y)
        val pageWidth = f.pageWidth.coerceAtLeast(1).toFloat()
        val pageHeight = f.pageHeight.coerceAtLeast(1).toFloat()
        return (px / pageWidth).coerceIn(0f, 1f) to (py / pageHeight).coerceIn(0f, 1f)
    }

    private fun wordIndexAt(x: Float, y: Float, f: Frame): Int? {
        val (px, py) = viewToPage(x, y)
        val pageWidth = f.pageWidth.coerceAtLeast(1).toFloat()
        val pageHeight = f.pageHeight.coerceAtLeast(1).toFloat()
        // Prefer an exact hit; otherwise pick the nearest word centre within a tolerance.
        var nearest: Pair<Int, Float>? = null
        effectiveWords(f).forEachIndexed { index, word ->
            val left = word.left * pageWidth
            val right = word.right * pageWidth
            val top = word.top * pageHeight
            val bottom = word.bottom * pageHeight
            if (px in left..right && py in top..bottom) {
                nearest = index to 0f
                return@forEachIndexed
            }
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val d = (px - cx) * (px - cx) + (py - cy) * (py - cy)
            if (nearest == null || d < nearest.second) nearest = index to d
        }
        val best = nearest ?: return null
        val tolerance = 40f / currentScale().coerceAtLeast(0.0001f)
        return if (best.second <= tolerance * tolerance) best.first else null
    }

    private fun drawWordOverlay(canvas: Canvas, current: Frame) {
        val selection = selectionController?.rangeOnPage(current.page)
        if (searchHitIndices.isEmpty() && selection == null) return
        val scale = currentScale()
        val (ox, oy) = pageOrigin()
        val pageWidth = current.pageWidth.coerceAtLeast(1).toFloat()
        val pageHeight = current.pageHeight.coerceAtLeast(1).toFloat()
        effectiveWords(current).forEachIndexed { index, word ->
            val isHit = index in searchHitIndices
            val inSelection = selection != null && index in selection.first..selection.second
            if (!isHit && !inSelection) return@forEachIndexed
            val rect = RectF(
                ox + word.left * pageWidth * scale,
                oy + word.top * pageHeight * scale,
                ox + word.right * pageWidth * scale,
                oy + word.bottom * pageHeight * scale,
            )
            if (isHit) canvas.drawRect(rect, searchPaint)
            if (inSelection) {
                canvas.drawRect(rect, selectionPaint)
                canvas.drawRect(rect, selectionOutlinePaint)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = frame
        if (current != null && !current.bitmap.isRecycled &&
            current.bitmap.width > 0 && current.bitmap.height > 0
        ) {
            val scale = currentScale()
            val originX = width / 2f - current.pageWidth / 2f * scale + panX
            val originY = height / 2f - current.pageHeight / 2f * scale + panY
            srcRect.set(0, 0, current.bitmap.width, current.bitmap.height)
            dstRect.set(
                originX + current.src.left * scale,
                originY + current.src.top * scale,
                originX + current.src.right * scale,
                originY + current.src.bottom * scale,
            )
            canvas.drawBitmap(current.bitmap, srcRect, dstRect, pagePaint)
            drawWordOverlay(canvas, current)
        } else {
            val message = errorMessage ?: if (rendering) "Rendering DjVu page…" else "No page"
            canvas.drawText(
                message,
                24f,
                64f,
                if (errorMessage != null) errorPaint else statusPaint,
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                id1 = event.getPointerId(0)
                id2 = -1
                x1 = event.x
                y1 = event.y
                lastX = x1
                lastY = y1
                downX = x1
                downY = y1
                touchMoved = false
                pinching = false
                didPinch = false
                selectionDragging = false
                removeCallbacks(longPressRunnable)
                // Preview panes keep parent scrolling for quick swipes, but a
                // deliberate long press starts word selection like PDF/EPUB.
                longPressPosted = true
                postDelayed(longPressRunnable, 450L)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPressRunnable); longPressPosted = false
                // A second finger means pinch-zoom, not selection. Keep the
                // words selected so far, exactly like the PDF overlay.
                if (selectionDragging || selectionController?.hasArmedDrag() == true) {
                    selectionDragging = false
                    selectionController?.disarmDrag()
                }
                syncPointers(event)
                val newId = event.getPointerId(event.actionIndex)
                if (id2 == -1 && newId != id1) {
                    id2 = newId
                    x2 = event.getX(event.actionIndex)
                    y2 = event.getY(event.actionIndex)
                    beginPinch()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                syncPointers(event)
                // A long press has armed selection: the first real movement
                // starts the drag instead of scrolling the page.
                if (!selectionDragging &&
                    selectionController?.hasArmedDrag() == true &&
                    abs(x1 - downX) + abs(y1 - downY) > TOUCH_SLOP
                ) {
                    if (selectionController?.beginSelectionDrag() == true) {
                        selectionDragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (selectionDragging) {
                    val location = IntArray(2)
                    getLocationOnScreen(location)
                    selectionController?.extendSelectionDrag(
                        location[0] + x1,
                        location[1] + y1,
                    )
                    touchMoved = true
                    lastX = x1
                    lastY = y1
                    return true
                }
                if (!touchMoved && longPressPosted && abs(x1 - downX) + abs(y1 - downY) > TOUCH_SLOP) {
                    removeCallbacks(longPressRunnable)
                    longPressPosted = false
                }
                if (pinching && id2 != -1) {
                    val distance = hypot(x2 - x1, y2 - y1)
                    if (pinchStartDistance > 1f) {
                        val newZoom = (
                            pinchStartZoom * distance / pinchStartDistance
                            ).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        if (previewMode) {
                            // The view stays at fit; the parent resizes every
                            // page box from the shared preview scale.
                            if (abs(newZoom - previewScale) > 0.001f) {
                                previewScale = newZoom
                                onPreviewScale?.invoke(newZoom)
                            }
                        } else {
                            zoom = newZoom
                            val scale = currentScale()
                            val midX = (x1 + x2) / 2f
                            val midY = (y1 + y2) / 2f
                            // Keep the page point under the fingers anchored.
                            panX = midX - width / 2f - (pinchAnchorPageX - pageCenterX()) * scale
                            panY = midY - height / 2f - (pinchAnchorPageY - pageCenterY()) * scale
                            clampPan()
                            onZoomChanged?.invoke(zoom)
                            invalidate()
                        }
                    }
                } else if (!previewMode && zoom > 1.01f) {
                    panX += x1 - lastX
                    panY += y1 - lastY
                    clampPan()
                    invalidate()
                }
                lastX = x1
                lastY = y1
                if (abs(x1 - downX) + abs(y1 - downY) > TOUCH_SLOP) touchMoved = true
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                syncPointers(event)
                val liftedId = event.getPointerId(event.actionIndex)
                if (liftedId == id1) {
                    id1 = id2
                    x1 = x2
                    y1 = y2
                    id2 = -1
                } else if (liftedId == id2) {
                    id2 = -1
                }
                pinching = false
                lastX = x1
                lastY = y1
                return true
            }

            MotionEvent.ACTION_UP -> {
                syncPointers(event)
                removeCallbacks(longPressRunnable); longPressPosted = false
                val wasDragging = selectionDragging
                val hadArmedSelection = selectionController?.hasArmedDrag() == true
                if (wasDragging || hadArmedSelection) {
                    selectionDragging = false
                    selectionController?.endSelectionDrag()
                    return true
                }
                // Tap on a word selects it and opens the selection sheet,
                // matching the PDF reader. A tap elsewhere keeps paging.
                val f = frame
                if (f != null && !touchMoved && !pinching && !didPinch) {
                    val idx = wordIndexAt(x1, y1, f)
                    // Only the middle of a page may start OCR on a tap; edge
                    // taps must keep turning pages on scanned books.
                    val centerTap = x1 > width * 0.25f && x1 < width * 0.75f
                    if (idx != null || centerTap) {
                        val (pageX, pageY) = normalizedPoint(x1, y1, f)
                        if (selectionController?.handleTap(
                                f.page,
                                idx,
                                x1,
                                y1,
                                pageX,
                                pageY,
                            ) == true
                        ) {
                            return true
                        }
                    }
                }
                if (!previewMode) {
                    if (!pinching && !didPinch) {
                        if (!touchMoved) {
                            when {
                                x1 < width * 0.3f -> onPrevious?.invoke()
                                x1 > width * 0.7f -> onNext?.invoke()
                            }
                        } else if (zoom <= 1.01f && abs(x1 - downX) > SWIPE_THRESHOLD) {
                            if (x1 < downX) onNext?.invoke() else onPrevious?.invoke()
                        }
                    }
                    if (didPinch || (touchMoved && zoom > 1.01f)) {
                        requestRender(cropToView = zoom > 1.01f)
                    }
                }
                id1 = -1
                id2 = -1
                pinching = false
                didPinch = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable); longPressPosted = false
                selectionDragging = false
                selectionController?.disarmDrag()
                parent?.requestDisallowInterceptTouchEvent(false)
                id1 = -1
                id2 = -1
                pinching = false
                didPinch = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun syncPointers(event: MotionEvent) {
        for (i in 0 until event.pointerCount) {
            when (val id = event.getPointerId(i)) {
                id1 -> {
                    x1 = event.getX(i)
                    y1 = event.getY(i)
                }
                id2 -> {
                    x2 = event.getX(i)
                    y2 = event.getY(i)
                }
            }
        }
    }

    private fun beginPinch() {
        pinching = true
        didPinch = true
        touchMoved = true
        pinchStartDistance = hypot(x2 - x1, y2 - y1).coerceAtLeast(1f)
        pinchStartZoom = if (previewMode) previewScale else zoom
        val scale = currentScale()
        val midX = (x1 + x2) / 2f
        val midY = (y1 + y2) / 2f
        pinchAnchorPageX = pageCenterX() + (midX - width / 2f - panX) / scale
        pinchAnchorPageY = pageCenterY() + (midY - height / 2f - panY) / scale
    }

    private fun pageCenterX(): Float = (frame?.pageWidth ?: width).toFloat() / 2f

    private fun pageCenterY(): Float = (frame?.pageHeight ?: height).toFloat() / 2f

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (executor.isShutdown) executor = newExecutor()
        selectionController?.attachView(this)
    }

    override fun onDetachedFromWindow() {
        selectionController?.detachView(this)
        generation.incrementAndGet()
        submit { closeDocument() }
        executor.shutdown()
        super.onDetachedFromWindow()
    }

    private fun closeDocument() {
        runCatching { document?.close() }
        runCatching { inputStream?.close() }
        document = null
        inputStream = null
        documentPath = null
    }

    private fun newExecutor() = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "citigen-djvu").apply { isDaemon = true }
    }

    /**
     * Queues native work only while this view's executor is alive. The view can
     * be detached (executor shut down) while a text-layer reload or a render is
     * still being requested, and submitting then throws
     * RejectedExecutionException on the main thread.
     */
    private fun submit(task: () -> Unit) {
        val current = executor
        if (current.isShutdown) return
        try {
            current.execute(task)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Detached between the check and the submit; the work is stale.
        }
    }

    private companion object {
        const val TAG = "DjvuPageView"
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 32f
        const val ZOOM_STEP = 1.5f
        const val TOUCH_SLOP = 12f
        const val SWIPE_THRESHOLD = 120f
        const val MAX_DIMENSION = 2560
        const val MAX_BITMAP_PIXELS = 6_000_000
        const val CROP_OVERSAMPLE = 1.4f
        const val CROP_MARGIN = 1.25f
    }
}
