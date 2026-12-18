package com.citigen.reader.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.reader.OcrEngine
import com.citigen.reader.reader.OcrPageResult
import com.citigen.reader.reader.OcrWord
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.reader.TextHighlight
import io.github.yuroyami.kitepdf.core.KiteLink
import io.github.yuroyami.kitepdf.core.KiteSearchHit
import io.github.yuroyami.kitepdf.core.KiteStructuredText
import io.github.yuroyami.kitepdf.core.KiteTextLine
import io.github.yuroyami.kitepdf.core.render.KiteMatrix
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * PDF page view with pinch-to-zoom, pan and rotation.
 *
 * Rendered pages (and their OCR word boxes for scanned pages) are cached, so
 * turning a page keeps the previous picture on screen until the new one is
 * ready and never shows a blocking "rendering" message. Search hits and text
 * selection work for both editable PDFs (KitePDF text layer) and scanned PDFs
 * (Tesseract word boxes).
 */
class PdfPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private data class Frame(
        val bitmap: Bitmap,
        val page: Int,
        val rotation: Int,
        val flipHorizontal: Boolean,
        val renderZoom: Float,
        val deviceCtm: KiteMatrix,
        val structuredText: KiteStructuredText?,
        val links: List<KiteLink>,
        val ocrWords: List<OcrWord>,
    ) {
        val hasTextLayer: Boolean get() = structuredText?.plainText?.isNotBlank() == true
    }

    private val ocrInFlight = ConcurrentHashMap<Int, Boolean>()
    private val generation = AtomicInteger()

    @Volatile private var frame: Frame? = null
    @Volatile private var errorMessage: String? = null

    /** Rendered pages, keyed by 0-based page index. Accessed on UI + render thread. */
    private val pageCache = ConcurrentHashMap<Int, Frame>()
    /** OCR word boxes per page, so a page is only OCR-ed once. */
    private val ocrCache = ConcurrentHashMap<Int, List<OcrWord>>()

    private var sourceFile: File? = null
    private var sourcePath: String? = null
    private var requestedPage = 0
    private var pageCount = 0

    private var zoom = MIN_ZOOM
    private var panX = 0f
    private var panY = 0f
    private var rotationDeg = 0 // 0, 90, 180, 270
    private var flipHorizontal = false

    private var onZoomChanged: ((Float) -> Unit)? = null
    /** In continuous mode the parent lays out larger pages instead of zooming the view. */
    private var onPreviewScale: ((Float) -> Unit)? = null
    /** Lets the parent scroll container pause while two fingers are pinching. */
    private var onPinchState: ((Boolean) -> Unit)? = null
    private var previewScale = MIN_ZOOM
    private var onTransformChanged: (() -> Unit)? = null
    private var onPrevious: (() -> Unit)? = null
    private var onNext: (() -> Unit)? = null
    private var onTextSelected: ((String) -> Unit)? = null

    private var readerTheme: ReaderTheme = ReaderTheme.SYSTEM
    private val pagePaint = Paint()

    private var searchQuery = ""
    private var searchHits: List<KiteSearchHit> = emptyList()

    /** Preview panes show the page but never turn pages or start a selection. */
    private var previewMode = false
    /** OCR boxes are normally needed for search highlights; callers may opt out. */
    private var ocrEnabled = true
    /**
     * Continuous preview pages normally skip text extraction when no search is
     * active. The fallback PDF reader needs the text layer even without a
     * query so long-press/tap selection works.
     */
    private var textSelectionEnabled = false

    // Text selection. Char indices for editable pages, word indices for scanned pages.
    private var selectionStart = -1
    private var selectionEnd = -1
    private var selectionUsesWords = false
    private var selectingText = false
    private var longPressPosted = false
    private val longPressRunnable = Runnable {
        longPressPosted = false
        val f = frame ?: return@Runnable
        if (f.hasTextLayer) {
            val p = viewToPage(downX, downY) ?: return@Runnable
            val text = f.structuredText ?: return@Runnable
            val idx = textIndexAt(text, p.first, p.second) ?: return@Runnable
            val word = expandToWord(text, idx)
            selectionUsesWords = false
            selectionStart = word.first
            selectionEnd = word.last // exclusive, matches quadsFor/textRange
        } else if (f.ocrWords.isNotEmpty()) {
            val idx = ocrWordIndexAt(downX, downY, f) ?: return@Runnable
            selectionUsesWords = true
            selectionStart = idx
            selectionEnd = idx
        } else {
            return@Runnable
        }
        selectingText = true
        parent?.requestDisallowInterceptTouchEvent(true)
        invalidate()
    }

    private val searchHighlightPaint = Paint().apply {
        color = Color.argb(160, 255, 214, 64)
        style = Paint.Style.FILL
    }
    private val searchOutlinePaint = Paint().apply {
        color = Color.argb(230, 230, 140, 0)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val selectionPaint = Paint().apply {
        color = Color.argb(110, 33, 150, 243)
        style = Paint.Style.FILL
    }

    // Touch tracking
    private var id1 = -1
    private var id2 = -1
    private var x1 = 0f; private var y1 = 0f
    private var x2 = 0f; private var y2 = 0f
    private var lastX = 0f; private var lastY = 0f
    private var downX = 0f; private var downY = 0f
    private var touchMoved = false
    private var pinching = false
    private var didPinch = false
    private var pinchStartDistance = 0f
    private var pinchStartZoom = 1f

    private val drawMatrix = Matrix()
    private val errorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED; textSize = 32f
    }

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "PDF page"
    }

    fun setZoomListener(listener: (Float) -> Unit) {
        onZoomChanged = listener
        listener(zoom)
    }

    fun setPreviewScaleListener(listener: ((Float) -> Unit)?) {
        onPreviewScale = listener
    }

    fun setPinchStateListener(listener: ((Boolean) -> Unit)?) {
        onPinchState = listener
    }

    fun setPreviewScale(value: Float) {
        previewScale = value.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun setTransformListener(listener: () -> Unit) {
        onTransformChanged = listener
    }

    fun setNavigationCallbacks(previous: () -> Unit, next: () -> Unit) {
        onPrevious = previous
        onNext = next
    }

    fun setTextSelectionListener(listener: ((String) -> Unit)?) {
        onTextSelected = listener
    }

    fun setPreviewMode(enabled: Boolean) {
        if (previewMode == enabled) return
        previewMode = enabled
        isClickable = !enabled
        removeCallbacks(longPressRunnable)
        longPressPosted = false
        clearSelection()
        invalidate()
    }

    fun setOcrEnabled(enabled: Boolean) {
        if (ocrEnabled == enabled) return
        ocrEnabled = enabled
        // No rerender needed: the next frame (or search query change) applies it.
        invalidate()
    }

    /**
     * Keeps the embedded text layer available for selection in preview pages.
     * Without this, the continuous fallback reader only extracts text when a
     * search query is active, so long-pressing a text PDF did nothing.
     */
    fun setTextSelectionEnabled(enabled: Boolean) {
        if (textSelectionEnabled == enabled) return
        textSelectionEnabled = enabled
        if (enabled && previewMode) rerenderCurrentPage() else invalidate()
    }

    fun setReaderTheme(theme: ReaderTheme) {
        if (readerTheme == theme) return
        readerTheme = theme
        pagePaint.colorFilter = themeColorFilter(theme)
        invalidate()
    }

    fun setSearchQuery(query: String) {
        if (searchQuery == query) return
        searchQuery = query
        val f = frame
        // Preview renders skip text extraction when nothing is searched. Re-render
        // once when a query appears so editable PDFs can show text-layer highlights.
        if (query.isNotBlank() && f != null && f.structuredText == null && f.ocrWords.isEmpty()) {
            rerenderCurrentPage()
            return
        }
        recomputeSearchHits()
        if (query.isNotBlank()) refreshOcrWords()
        invalidate()
    }

    private fun recomputeSearchHits() {
        val f = frame
        val q = searchQuery.trim()
        if (f == null || q.isBlank() || !f.hasTextLayer) {
            searchHits = emptyList()
            return
        }
        searchHits = runCatching {
            f.structuredText?.search(q, true, 500)
        }.getOrNull().orEmpty()
    }

    private fun themeColorFilter(theme: ReaderTheme): android.graphics.ColorFilter? {
        val resolved = when (theme) {
            ReaderTheme.SYSTEM -> {
                val night = (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                if (night) ReaderTheme.DARK else ReaderTheme.LIGHT
            }
            else -> theme
        }
        return when (resolved) {
            ReaderTheme.DARK, ReaderTheme.BLACK -> android.graphics.ColorMatrixColorFilter(
                android.graphics.ColorMatrix(floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f,
                ))
            )
            ReaderTheme.SEPIA -> android.graphics.ColorMatrixColorFilter(
                android.graphics.ColorMatrix(floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ))
            )
            else -> null
        }
    }

    fun zoomIn() = setZoom(zoom * ZOOM_STEP)
    fun zoomOut() = setZoom(zoom / ZOOM_STEP)

    fun fitPage() {
        zoom = MIN_ZOOM
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoom)
        invalidate()
        rerenderCurrentPage()
    }

    fun setZoom(value: Float) {
        val next = value.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (abs(next - zoom) < 0.001f) return
        zoom = next
        clampPan()
        onZoomChanged?.invoke(zoom)
        invalidate()
        rerenderCurrentPage()
    }

    fun rotateClockwise() = setRotation(rotationDeg + 90)

    fun setRotation(degrees: Int) {
        val next = ((degrees % 360) + 360) % 360
        if (rotationDeg == next) return
        rotationDeg = next
        clampPan()
        onTransformChanged?.invoke()
        invalidate()
        rerenderCurrentPage()
    }

    fun resetTransform() {
        rotationDeg = 0
        flipHorizontal = false
        zoom = MIN_ZOOM
        panX = 0f
        panY = 0f
        onZoomChanged?.invoke(zoom)
        onTransformChanged?.invoke()
        invalidate()
        rerenderCurrentPage()
    }

    /**
     * Change the displayed page. The current picture stays on screen while the
     * new page is rendered, and a cached page is swapped in instantly.
     */
    fun setPage(file: File, pageIndex: Int) {
        val page = pageIndex.coerceAtLeast(0)
        val pathChanged = sourcePath != file.absolutePath
        if (pathChanged) {
            sourcePath = file.absolutePath
            sourceFile = file
            requestedPage = page
            clearCache()
            frame = null
            zoom = MIN_ZOOM
            panX = 0f
            panY = 0f
            rotationDeg = 0
            flipHorizontal = false
            onZoomChanged?.invoke(zoom)
            onTransformChanged?.invoke()
            errorMessage = null
            displayPage(page)
            return
        }
        if (requestedPage == page && frame != null) return
        requestedPage = page
        clearSelection()
        displayPage(page)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (sourceFile != null && (w != oldw || h != oldh)) rerenderCurrentPage()
    }

    /** Force a fresh render of the current page (zoom/rotation/size change). */
    private fun rerenderCurrentPage() {
        dropCachedPage(requestedPage)
        displayPage(requestedPage)
    }

    /** Render [page] into the cache and display it when it becomes available. */
    private fun displayPage(page: Int) {
        val file = sourceFile ?: return
        if (width <= 0 || height <= 0) return
        val token = generation.incrementAndGet()

        if (previewMode) {
            // Continuous mode shares bitmaps across recycled views and preloads
            // ahead of scrolling. The view itself stays at fit and never keeps
            // its own frame cache, so detaching cannot throw away rendered pages.
            val cached = obtainSharedFrame(
                path = file.absolutePath,
                page = page,
                w = width,
                h = height,
                rot = rotationDeg,
                withText = searchQuery.isNotBlank() || textSelectionEnabled,
            ) { built ->
                if (token == generation.get() && built != null) showFrame(built, page)
            }
            if (cached != null && token == generation.get()) {
                showFrame(cached, page)
            } else if (cached == null) {
                invalidate()
            }
            return
        }

        val cached = pageCache[page]
        if (cached != null) {
            if (token == generation.get()) {
                showFrame(cached, page)
                prefetchNeighbours(page)
            }
            return
        }

        val w = width
        val h = height
        val rot = rotationDeg
        val z = zoom
        val flip = flipHorizontal
        errorMessage = null
        invalidate() // keep showing the previous frame; just refresh overlays

        singlePageExecutor.execute {
            val built = renderFrame(file, page, w, h, rot, z, flip)
            if (built == null) {
                if (token == generation.get() && frame == null) errorMessage = com.citigen.reader.ui.AppStrings.tr(context, "Could not render page")
                return@execute
            }
            cacheFrame(built)
            if (token == generation.get()) {
                showFrame(built, page)
                prefetchNeighbours(page)
            }
        }
    }

    /** Apply a rendered/cached frame on the UI state. */
    private fun installFrame(f: Frame) {
        frame = f
        errorMessage = null
        clearSelection()
        recomputeSearchHits()
        updateAccessibilityInfo()
        post { invalidate() }
    }

    /** Show the page immediately, then recognize scanned text in the background. */
    private fun showFrame(f: Frame, page: Int) {
        // A frame reused from the shared cache has no word boxes; re-attach any
        // already-recognised ones so search highlights survive a revisit.
        val shown = if (f.ocrWords.isEmpty() && !f.hasTextLayer) {
            ocrCache[page]?.takeIf { it.isNotEmpty() }?.let { f.copy(ocrWords = it) } ?: f
        } else f
        installFrame(shown)
        ensureOcr(page, shown)
    }

    /** Render one page without waiting for OCR. */
    private fun renderFrame(
        file: File,
        page: Int,
        viewW: Int,
        viewH: Int,
        rot: Int,
        z: Float,
        flip: Boolean,
    ): Frame? {
        val path = file.absolutePath
        val count = runCatching { PdfKiteRuntime.pageCount(path) }.getOrDefault(0)
        if (count <= 0 || page !in 0 until count) return null
        pageCount = count

        val renderZoom = z.coerceAtLeast(1f)
        val (tw, th) = targetSize(viewW, viewH, rot, renderZoom)
        // Preview pages with no search normally do not need structured text or
        // links, but selection-enabled pages always do.
        val includeText = !previewMode || searchQuery.isNotBlank() || textSelectionEnabled
        val result = PdfKiteRuntime.renderResult(
            path = path,
            pageIndex = page,
            targetWidth = tw,
            targetHeight = th,
            includeText = includeText,
            includeLinks = !previewMode,
        ) ?: return null
        return Frame(
            bitmap = result.bitmap,
            page = page,
            rotation = rot,
            flipHorizontal = flip,
            renderZoom = renderZoom,
            deviceCtm = result.deviceCtm,
            structuredText = result.structuredText,
            links = result.links,
            ocrWords = ocrCache[page].orEmpty(),
        )
    }

    /**
     * Recognize a scanned page off the render thread. The page picture is already
     * visible while this runs; only search highlights/selection wait for it.
     */
    private fun ensureOcr(page: Int, f: Frame) {
        if (!ocrEnabled || f.hasTextLayer || ocrCache.containsKey(page)) return
        if (ocrInFlight.putIfAbsent(page, true) != null) return
        val path = sourcePath ?: return
        val token = generation.get()
        sharedOcrExecutor.execute {
            val result = runCatching {
                val cached = TextExtractor.cachedOcrWordsForPath(path, page)
                if (cached.isNotEmpty()) {
                    OcrPageResult("", cached)
                } else {
                    val bitmap = PdfKiteRuntime.renderBitmap(path, page, OCR_DPI)
                        ?: return@runCatching OcrPageResult("", emptyList())
                    try {
                        OcrEngine.recognizeWordsBlocking(bitmap)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }.getOrDefault(OcrPageResult("", emptyList()))
            val words = result.words
            if (words.isNotEmpty() && result.text.isNotBlank()) {
                TextExtractor.storeOcrWordsForPath(path, page, result.text, words)
            }
            ocrCache[page] = words
            ocrInFlight.remove(page)
            if (token == generation.get()) {
                post {
                    val current = frame
                    if (current?.page == page && current.ocrWords.isEmpty() && words.isNotEmpty()) {
                        val updated = current.copy(ocrWords = words)
                        cacheFrame(updated)
                        installFrame(updated)
                    } else {
                        invalidate()
                    }
                }
            }
        }
    }

    /** Pick up OCR word boxes written by the background search text layer. */
    fun refreshOcrWords() {
        val f = frame ?: return
        if (f.hasTextLayer || f.ocrWords.isNotEmpty()) return
        val path = sourcePath ?: return
        sharedOcrExecutor.execute {
            val words = runCatching { TextExtractor.cachedOcrWordsForPath(path, f.page) }
                .getOrDefault(emptyList())
            if (words.isEmpty()) return@execute
            ocrCache[f.page] = words
            post {
                val current = frame
                if (current?.page == f.page && current.ocrWords.isEmpty()) {
                    val updated = current.copy(ocrWords = words)
                    cacheFrame(updated)
                    installFrame(updated)
                }
            }
        }
    }

    private fun prefetchNeighbours(page: Int) {
        // In a continuous list the neighbouring views render themselves. Prefetching
        // here would duplicate every render and was a major source of scroll lag.
        if (previewMode) return
        val file = sourceFile ?: return
        val path = file.absolutePath
        for (p in listOf(page + 1, page - 1)) {
            if (p < 0 || p >= pageCount || pageCache.containsKey(p)) continue
            val w = width
            val h = height
            val rot = rotationDeg
            val z = zoom
            val flip = flipHorizontal
            singlePageExecutor.execute {
                if (sourcePath != path || requestedPage != page) return@execute
                val built = renderFrame(file, p, w, h, rot, z, flip) ?: return@execute
                cacheFrame(built)
                post { invalidate() }
            }
        }
    }

    private fun cacheFrame(f: Frame) {
        synchronized(pageCache) {
            pageCache.put(f.page, f)
        }
        trimCache()
    }

    /** Limit memory: drop cached pages furthest from the one being read. */
    private fun trimCache() {
        val keys: List<Int>
        synchronized(pageCache) { keys = pageCache.keys.toList() }
        if (keys.size <= CACHE_SIZE) return
        for (key in keys.sortedByDescending { abs(it - requestedPage) }) {
            synchronized(pageCache) {
                if (pageCache.size <= CACHE_SIZE) return
                if (key == requestedPage) return@synchronized
                pageCache.remove(key)
            }
        }
    }

    private fun dropCachedPage(page: Int) {
        synchronized(pageCache) { pageCache.remove(page) }
    }

    private fun clearCache() {
        synchronized(pageCache) { pageCache.clear() }
        ocrCache.clear()
        ocrInFlight.clear()
    }

    private fun clearSelection() {
        selectionStart = -1
        selectionEnd = -1
        selectingText = false
    }

    private fun targetSize(viewW: Int, viewH: Int, rot: Int, z: Float): Pair<Int, Int> {
        val rotated = rot == 90 || rot == 270
        val bw = if (rotated) viewH else viewW
        val bh = if (rotated) viewW else viewH
        val w = (bw * z).toInt().coerceIn(64, MAX_RENDER_DIM)
        val h = (bh * z).toInt().coerceIn(64, MAX_RENDER_DIM)
        return w to h
    }

    private fun frameDrawRect(f: Frame): RectF {
        val bmpW = f.bitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = f.bitmap.height.toFloat().coerceAtLeast(1f)
        val rotated = f.rotation == 90 || f.rotation == 270
        val contentW = if (rotated) bmpH else bmpW
        val contentH = if (rotated) bmpW else bmpH
        val viewW = width.toFloat().coerceAtLeast(1f)
        val viewH = height.toFloat().coerceAtLeast(1f)
        val baseFitAt1x = min(
            viewW / (contentW / f.renderZoom),
            viewH / (contentH / f.renderZoom),
        )
        val drawW = contentW / f.renderZoom * baseFitAt1x * zoom
        val drawH = contentH / f.renderZoom * baseFitAt1x * zoom
        val left = (viewW - drawW) / 2f + panX
        val top = (viewH - drawH) / 2f + panY
        return RectF(left, top, left + drawW, top + drawH)
    }

    private fun clampPan() {
        val f = frame ?: return
        val bmpW = f.bitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = f.bitmap.height.toFloat().coerceAtLeast(1f)
        val rotated = f.rotation == 90 || f.rotation == 270
        val contentW = if (rotated) bmpH else bmpW
        val contentH = if (rotated) bmpW else bmpH
        val viewW = width.toFloat().coerceAtLeast(1f)
        val viewH = height.toFloat().coerceAtLeast(1f)
        val baseFitAt1x = min(
            viewW / (contentW / f.renderZoom),
            viewH / (contentH / f.renderZoom),
        )
        val drawW = contentW / f.renderZoom * baseFitAt1x * zoom
        val drawH = contentH / f.renderZoom * baseFitAt1x * zoom
        val maxX = max(0f, (drawW - viewW) / 2f)
        val maxY = max(0f, (drawH - viewH) / 2f)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    private fun computeDrawMatrix(f: Frame): Matrix {
        val bmp = f.bitmap
        val dst = frameDrawRect(f)
        val m = Matrix()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        m.postTranslate(-bw / 2f, -bh / 2f)
        if (f.flipHorizontal) m.postScale(-1f, 1f)
        m.postRotate(f.rotation.toFloat())
        val rotated = f.rotation == 90 || f.rotation == 270
        val contentW = if (rotated) bh else bw
        val contentH = if (rotated) bw else bh
        m.postScale(dst.width() / contentW, dst.height() / contentH)
        m.postTranslate(dst.centerX(), dst.centerY())
        return m
    }

    /** View pixel -> PDF page point. */
    private fun viewToPage(viewX: Float, viewY: Float): Pair<Double, Double>? {
        val f = frame ?: return null
        val inv = Matrix()
        if (!computeDrawMatrix(f).invert(inv)) return null
        val pts = floatArrayOf(viewX, viewY)
        inv.mapPoints(pts)
        val pageCtmInv = runCatching { f.deviceCtm.invert() }.getOrNull() ?: return null
        val (px, py) = pageCtmInv.transformPoint(pts[0].toDouble(), pts[1].toDouble())
        return px to py
    }

    /** View pixel -> point in the current bitmap's raster coordinates. */
    private fun viewToRaster(viewX: Float, viewY: Float, f: Frame): FloatArray? {
        val inv = Matrix()
        if (!computeDrawMatrix(f).invert(inv)) return null
        val pts = floatArrayOf(viewX, viewY)
        inv.mapPoints(pts)
        return pts
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f = frame
        val bmp = f?.bitmap
        if (bmp != null && !bmp.isRecycled) {
            val m = computeDrawMatrix(f)
            drawMatrix.set(m)
            canvas.drawBitmap(bmp, drawMatrix, pagePaint)
            drawSearchHighlights(canvas, f, m)
            drawSelection(canvas, f, m)
        } else {
            val message = errorMessage
            if (message != null) canvas.drawText(message, 24f, 64f, errorPaint)
            // No loading label: the previous page stays visible while the next
            // one loads, and the first load is simply blank.
        }
    }

    private fun drawSearchHighlights(canvas: Canvas, f: Frame, bitmapToView: Matrix) {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        if (f.hasTextLayer) {
            for (hit in searchHits) {
                for (quad in hit.quads) {
                    drawPageRect(
                        canvas, f, bitmapToView,
                        quad.left, quad.top, quad.right, quad.bottom,
                        searchHighlightPaint, searchOutlinePaint,
                    )
                }
            }
        } else {
            val hits = TextHighlight.wordIndices(q, f.ocrWords)
            f.ocrWords.forEachIndexed { index, word ->
                if (index !in hits) return@forEachIndexed
                drawWordRect(canvas, f, bitmapToView, word, searchHighlightPaint, searchOutlinePaint)
            }
        }
    }

    /** Draw a KitePDF rectangle (page coordinates) mapped through the device CTM. */
    private fun drawPageRect(
        canvas: Canvas,
        f: Frame,
        bitmapToView: Matrix,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        fill: Paint,
        outline: Paint? = null,
    ) {
        val corners = doubleArrayOf(
            left, top, right, top, right, bottom, left, bottom,
        )
        val path = Path()
        val pt = FloatArray(2)
        for (i in 0 until 4) {
            val raster = f.deviceCtm.transformPoint(corners[i * 2], corners[i * 2 + 1])
            pt[0] = raster.first.toFloat()
            pt[1] = raster.second.toFloat()
            bitmapToView.mapPoints(pt)
            if (i == 0) path.moveTo(pt[0], pt[1]) else path.lineTo(pt[0], pt[1])
        }
        path.close()
        canvas.drawPath(path, fill)
        if (outline != null) canvas.drawPath(path, outline)
    }

    /** Draw a normalized OCR word box on the current bitmap. */
    private fun drawWordRect(
        canvas: Canvas,
        f: Frame,
        bitmapToView: Matrix,
        word: OcrWord,
        fill: Paint,
        outline: Paint? = null,
    ) {
        val l = word.left * f.bitmap.width
        val r = word.right * f.bitmap.width
        val t = word.top * f.bitmap.height
        val b = word.bottom * f.bitmap.height
        val pts = floatArrayOf(l, t, r, t, r, b, l, b)
        bitmapToView.mapPoints(pts)
        val path = Path().apply {
            moveTo(pts[0], pts[1])
            lineTo(pts[2], pts[3])
            lineTo(pts[4], pts[5])
            lineTo(pts[6], pts[7])
            close()
        }
        canvas.drawPath(path, fill)
        if (outline != null) canvas.drawPath(path, outline)
    }

    private fun drawSelection(canvas: Canvas, f: Frame, bitmapToView: Matrix) {
        val from = min(selectionStart, selectionEnd)
        val to = max(selectionStart, selectionEnd)
        if (from < 0 || to < 0) return
        if (selectionUsesWords) {
            if (from == to && f.ocrWords.getOrNull(from) == null) return
            for (i in from..to) {
                val word = f.ocrWords.getOrNull(i) ?: continue
                drawWordRect(canvas, f, bitmapToView, word, selectionPaint)
            }
        } else {
            if (from == to) return
            val text = f.structuredText ?: return
            val quads = runCatching { text.quadsFor(from, to) }.getOrNull() ?: return
            for (quad in quads) {
                drawPageRect(
                    canvas, f, bitmapToView,
                    quad.left, quad.top, quad.right, quad.bottom,
                    selectionPaint,
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Text hit testing
    // ------------------------------------------------------------------

    /** Strict hit test used to decide whether a press starts a selection. */
    private fun textIndexAt(text: KiteStructuredText, px: Double, py: Double): Int? {
        var offset = 0
        for (block in text.blocks) {
            for (line in block.lines) {
                val b = line.bounds
                if (line.text.isNotEmpty()) {
                    val padX = max(b.width * 0.15, 6.0)
                    val padY = max(b.height * 0.6, 6.0)
                    if (px in b.left - padX..b.right + padX &&
                        py in b.bottom - padY..b.top + padY
                    ) {
                        // Prefer KitePDF's precise index, but only when it
                        // belongs to this line; otherwise derive it locally.
                        val precise = runCatching { text.charIndexAt(px, py) }.getOrNull()
                        if (precise != null && precise in offset until offset + line.text.length) {
                            return precise
                        }
                        return offset + charInLine(line, px)
                    }
                }
                offset += line.text.length
            }
        }
        return null
    }

    /** Loose hit test used while dragging, so selection follows the finger. */
    private fun nearestCharIndex(text: KiteStructuredText, px: Double, py: Double): Int? {
        runCatching { text.charIndexAt(px, py) }.getOrNull()?.let { return it }
        var offset = 0
        var best: Pair<Int, Double>? = null
        for (block in text.blocks) {
            for (line in block.lines) {
                val b = line.bounds
                if (line.text.isNotEmpty()) {
                    val dx = if (px < b.left) b.left - px else if (px > b.right) px - b.right else 0.0
                    val dy = if (py < b.bottom) b.bottom - py else if (py > b.top) py - b.top else 0.0
                    val dist = dx * dx + dy * dy
                    if (best == null || dist < best.second) {
                        best = (offset + charInLine(line, px)) to dist
                    }
                }
                offset += line.text.length
            }
        }
        return best?.first
    }

    private fun charInLine(line: KiteTextLine, px: Double): Int {
        val len = line.text.length
        if (len == 0) return 0
        val edges = line.charEdges
        if (edges.size >= len + 1) {
            var best = 0
            var bestDistance = Double.MAX_VALUE
            for (i in 0 until len) {
                val mid = (edges[i] + edges[i + 1]) / 2.0
                val distance = abs(mid - px)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = i
                }
            }
            return best
        }
        val width = line.bounds.width
        if (width <= 0) return 0
        return ((px - line.bounds.left) / width * len).toInt().coerceIn(0, len - 1)
    }

    /** Word-like long press: select the whole word under the finger. */
    private fun expandToWord(text: KiteStructuredText, index: Int): IntRange {
        val s = text.plainText
        var start = index.coerceIn(0, s.length)
        var end = start
        while (start > 0 && !s[start - 1].isWhitespace()) start--
        while (end < s.length && !s[end].isWhitespace()) end++
        if (start == end && start < s.length) end = start + 1
        return start..end
    }

    private fun ocrWordIndexAt(viewX: Float, viewY: Float, f: Frame): Int? {
        val raster = viewToRaster(viewX, viewY, f) ?: return null
        val px = raster[0] / f.bitmap.width.coerceAtLeast(1)
        val py = raster[1] / f.bitmap.height.coerceAtLeast(1)
        var nearest: Pair<Int, Float>? = null
        f.ocrWords.forEachIndexed { index, word ->
            if (px in word.left..word.right && py in word.top..word.bottom) {
                nearest = index to 0f
                return@forEachIndexed
            }
            val cx = (word.left + word.right) / 2f
            val cy = (word.top + word.bottom) / 2f
            val d = (px - cx) * (px - cx) + (py - cy) * (py - cy)
            if (nearest == null || d < nearest.second) nearest = index to d
        }
        val best = nearest ?: return null
        return if (best.second <= WORD_TOLERANCE * WORD_TOLERANCE) best.first else null
    }

    private fun beginSelection(viewX: Float, viewY: Float): Boolean {
        val f = frame ?: return false
        if (f.hasTextLayer) {
            val p = viewToPage(viewX, viewY) ?: return false
            val text = f.structuredText ?: return false
            val idx = textIndexAt(text, p.first, p.second) ?: return false
            selectionUsesWords = false
            selectionStart = idx
            selectionEnd = idx
        } else if (f.ocrWords.isNotEmpty()) {
            val idx = ocrWordIndexAt(viewX, viewY, f) ?: return false
            selectionUsesWords = true
            selectionStart = idx
            selectionEnd = idx
        } else {
            return false
        }
        selectingText = true
        parent?.requestDisallowInterceptTouchEvent(true)
        invalidate()
        return true
    }

    private fun extendSelection(viewX: Float, viewY: Float) {
        val f = frame ?: return
        if (selectionUsesWords) {
            val idx = ocrWordIndexAt(viewX, viewY, f) ?: return
            selectionEnd = idx
        } else {
            val p = viewToPage(viewX, viewY) ?: return
            val text = f.structuredText ?: return
            val idx = nearestCharIndex(text, p.first, p.second) ?: return
            selectionEnd = idx
        }
        invalidate()
    }

    /** Page turn with a light tactile tick so taps feel responsive. */
    private fun turnPage(forward: Boolean) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (forward) onNext?.invoke() else onPrevious?.invoke()
    }

    private fun finishSelection() {
        val f = frame
        val from = min(selectionStart, selectionEnd)
        val to = max(selectionStart, selectionEnd)
        val selected: String
        if (f != null && selectionUsesWords) {
            val last = (to + 1).coerceAtMost(f.ocrWords.size)
            selected = if (from in 0 until last) {
                f.ocrWords.subList(from, last).joinToString(" ") { it.text }
            } else ""
        } else {
            selected = f?.structuredText?.let { text ->
                runCatching { text.textRange(from, to) }.getOrNull()
            }.orEmpty()
        }
        if (selected.isNotBlank()) onTextSelected?.invoke(selected.trim())
        clearSelection()
        invalidate()
    }

    private fun updateAccessibilityInfo() {
        val f = frame ?: return
        val text = f.structuredText?.plainText?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: f.ocrWords.joinToString(" ") { it.text }
        val snippet = if (text.length > 500) text.take(500) + "…" else text
        contentDescription = buildString {
            append("PDF page ${f.page + 1}")
            if (snippet.isNotBlank()) append(". $snippet")
            else append(". No selectable text layer")
        }
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    // ------------------------------------------------------------------
    // Touch handling
    // ------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Preview panes stay at 1x internally; the parent list resizes pages
        // for zoom. They handle taps but never block the parent scroller.
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                id1 = event.getPointerId(0)
                id2 = -1
                x1 = event.x; y1 = event.y
                lastX = x1; lastY = y1
                downX = x1; downY = y1
                touchMoved = false; pinching = false; didPinch = false
                selectingText = false
                removeCallbacks(longPressRunnable)
                longPressPosted = false
                // Preview panes also accept a deliberate long press. A quick
                // drag still belongs to the parent scroller; only a held touch
                // claims the gesture for text selection.
                longPressPosted = true
                postDelayed(longPressRunnable, LONG_PRESS_MS)
                parent?.requestDisallowInterceptTouchEvent(!previewMode && zoom > 1.01f)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPressRunnable)
                longPressPosted = false
                if (selectingText) clearSelection()
                if (event.pointerCount >= 2) {
                    id2 = event.getPointerId(1)
                    val i1 = event.findPointerIndex(id1).takeIf { it >= 0 } ?: 0
                    val i2 = event.findPointerIndex(id2).takeIf { it >= 0 } ?: 1
                    x1 = event.getX(i1); y1 = event.getY(i1)
                    x2 = event.getX(i2); y2 = event.getY(i2)
                    pinching = true; didPinch = true
                    pinchStartDistance = hypot(x2 - x1, y2 - y1)
                    pinchStartZoom = if (previewMode) previewScale else zoom
                    // The parent LazyColumn owns single-finger scrolling, but a
                    // two-finger pinch belongs to the page. Pause its scrolling
                    // for the duration of the pinch so zoom never fights scroll.
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onPinchState?.invoke(true)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (pinching && id1 != -1 && id2 != -1) {
                    val i1 = event.findPointerIndex(id1)
                    val i2 = event.findPointerIndex(id2)
                    if (i1 >= 0 && i2 >= 0) {
                        x1 = event.getX(i1); y1 = event.getY(i1)
                        x2 = event.getX(i2); y2 = event.getY(i2)
                        val distance = hypot(x2 - x1, y2 - y1)
                        if (pinchStartDistance > 10f) {
                            val newZoom = (pinchStartZoom * (distance / pinchStartDistance))
                                .coerceIn(MIN_ZOOM, MAX_ZOOM)
                            if (previewMode) {
                                // Resizing the page in the parent list keeps the
                                // whole page visible and scrolling intact.
                                previewScale = newZoom
                                onPreviewScale?.invoke(newZoom)
                            } else if (abs(newZoom - zoom) > 0.001f) {
                                zoom = newZoom
                                onZoomChanged?.invoke(zoom)
                                invalidate()
                            }
                        }
                    }
                    return true
                }

                val i1 = event.findPointerIndex(id1).takeIf { it >= 0 } ?: 0
                val cx = event.getX(i1)
                val cy = event.getY(i1)
                val dx = cx - lastX
                val dy = cy - lastY

                if (!touchMoved && hypot(cx - downX, cy - downY) > TOUCH_SLOP) {
                    touchMoved = true
                    if (longPressPosted) {
                        removeCallbacks(longPressRunnable)
                        longPressPosted = false
                    }
                    // Word-like: dragging across text at fit zoom selects it.
                    // Starting outside text leaves the gesture free for swiping.
                    if (!previewMode && !selectingText && zoom <= 1.01f) beginSelection(downX, downY)
                }

                if (selectingText) {
                    extendSelection(cx, cy)
                    lastX = cx; lastY = cy
                    return true
                }

                if (zoom > 1.01f && touchMoved) {
                    panX += dx; panY += dy
                    clampPan()
                    invalidate()
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                lastX = cx; lastY = cy
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val upId = event.getPointerId(event.actionIndex)
                if (upId == id1 || upId == id2) {
                    pinching = false
                    onPinchState?.invoke(false)
                    val remaining = if (upId == id1) id2 else id1
                    id1 = remaining; id2 = -1
                    val idx = event.findPointerIndex(id1)
                    if (idx >= 0) {
                        lastX = event.getX(idx); lastY = event.getY(idx)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                longPressPosted = false
                val isUp = event.actionMasked == MotionEvent.ACTION_UP
                val wasPinch = didPinch
                val wasSelecting = selectingText
                if ((pinching || wasPinch) && !previewMode) rerenderCurrentPage()
                if (wasPinch) onPinchState?.invoke(false)
                pinching = false
                selectingText = false
                id1 = -1; id2 = -1
                // Release interception after a pinch in either mode so the
                // parent can scroll normally again.
                if (previewMode || zoom <= 1.01f) parent?.requestDisallowInterceptTouchEvent(false)

                if (isUp && wasSelecting) {
                    finishSelection()
                    return true
                }

                if (isUp && !wasPinch && !wasSelecting) {
                    val upX = event.x
                    val w = width.toFloat().coerceAtLeast(1f)
                    if (!touchMoved) {
                        // Tap the left/right edge to turn the page.
                        when {
                            upX < w * 0.3f -> turnPage(false)
                            upX > w * 0.7f -> turnPage(true)
                        }
                    } else if (previewMode || zoom <= 1.01f) {
                        // Horizontal swipe outside any text turns the page.
                        val delta = upX - downX
                        if (abs(delta) > SWIPE_THRESHOLD) turnPage(delta < 0f)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        longPressPosted = false
        generation.incrementAndGet()
        ocrInFlight.clear()
        if (!previewMode) {
            clearCache()
        }
        frame = null
        super.onDetachedFromWindow()
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 5f
        const val ZOOM_STEP = 1.25f
        const val MAX_RENDER_DIM = 3072
        const val CACHE_SIZE = 2
        const val OCR_DPI = 200
        const val LONG_PRESS_MS = 400L
        const val TOUCH_SLOP = 10f
        const val SWIPE_THRESHOLD = 100f
        const val WORD_TOLERANCE = 0.035f

        // ---- Shared cache for the continuous-scroll reader -----------------
        // Every AndroidView page is destroyed when scrolled out of the list, so
        // a per-view cache can never reuse its bitmaps. Continuous mode instead
        // uses this process-wide LRU keyed by page + render size. It keeps
        // already-rendered pages alive and lets the reader preload ahead of the
        // finger, so scrolling never waits for a fresh rasterization.
        private const val SHARED_CACHE_MAX_BYTES = 24 * 1024 * 1024

        private val sharedLock = Any()
        private val sharedCache = object : LruCache<String, Frame>(SHARED_CACHE_MAX_BYTES) {
            override fun sizeOf(key: String, value: Frame): Int =
                value.bitmap.allocationByteCount.coerceAtLeast(1)
        }
        private val sharedInFlight = mutableSetOf<String>()
        /** Keys still wanted by the current scroll position; stale ones are skipped. */
        private val sharedDesired = mutableSetOf<String>()
        private val sharedWaiters = mutableMapOf<String, MutableList<(Frame?) -> Unit>>()

        private val singlePageExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "pdf-page-render").apply { isDaemon = true }
        }
        private val sharedOcrExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "pdf-page-ocr").apply { isDaemon = true }
        }
        /** Renders a page the user is looking at — must not queue behind preload. */
        private val sharedRenderExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "pdf-shared-render").apply { isDaemon = true }
        }
        /** Speculative work ahead of the scroll position. */
        private val sharedPreloadExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "pdf-shared-preload").apply { isDaemon = true }
        }

        private fun sharedKey(
            path: String, page: Int, w: Int, h: Int, rot: Int, withText: Boolean,
        ) = "$path|$page|$w|$h|$rot|$withText"

        private fun sharedTargetSize(viewW: Int, viewH: Int, rot: Int): Pair<Int, Int> {
            val rotated = rot == 90 || rot == 270
            val bw = if (rotated) viewH else viewW
            val bh = if (rotated) viewW else viewH
            return bw.coerceIn(64, MAX_RENDER_DIM) to bh.coerceIn(64, MAX_RENDER_DIM)
        }

        private fun buildSharedFrame(
            path: String, page: Int, w: Int, h: Int, rot: Int, withText: Boolean,
        ): Frame? {
            val count = runCatching { PdfKiteRuntime.pageCount(path) }.getOrDefault(0)
            if (count <= 0 || page !in 0 until count) return null
            val (tw, th) = sharedTargetSize(w, h, rot)
            val result = PdfKiteRuntime.renderResult(
                path = path,
                pageIndex = page,
                targetWidth = tw,
                targetHeight = th,
                includeText = withText,
                includeLinks = false,
            ) ?: return null
            return Frame(
                bitmap = result.bitmap,
                page = page,
                rotation = rot,
                flipHorizontal = false,
                renderZoom = MIN_ZOOM,
                deviceCtm = result.deviceCtm,
                structuredText = result.structuredText,
                links = result.links,
                ocrWords = emptyList(),
            )
        }

        /**
         * Returns a cached frame immediately, otherwise queues one render on the
         * shared preload thread. All callers waiting for the same page are
         * notified when it finishes, so duplicate renders are coalesced.
         */
        private fun obtainSharedFrame(
            path: String, page: Int, w: Int, h: Int, rot: Int, withText: Boolean,
            onReady: (Frame?) -> Unit,
        ): Frame? {
            val key = sharedKey(path, page, w, h, rot, withText)
            synchronized(sharedLock) {
                sharedCache.get(key)?.let { return it }
                sharedWaiters.getOrPut(key) { mutableListOf() } += onReady
                if (!sharedInFlight.add(key)) return null
            }
            sharedRenderExecutor.execute {
                val built = runCatching { buildSharedFrame(path, page, w, h, rot, withText) }.getOrNull()
                val waiters: List<(Frame?) -> Unit>
                synchronized(sharedLock) {
                    sharedInFlight.remove(key)
                    if (built != null) sharedCache.put(key, built)
                    waiters = sharedWaiters.remove(key).orEmpty()
                }
                waiters.forEach { it(built) }
            }
            return null
        }

        /** Start a new preload window; queued work outside it will be skipped. */
        fun beginPreloadBatch() {
            synchronized(sharedLock) { sharedDesired.clear() }
        }

        /** Preload a single page for the continuous reader (fire-and-forget). */
        fun preloadPage(
            path: String, page: Int, w: Int, h: Int, rot: Int, withText: Boolean,
        ) {
            val key = sharedKey(path, page, w, h, rot, withText)
            synchronized(sharedLock) {
                sharedDesired += key
                if (sharedCache.get(key) != null || sharedInFlight.contains(key)) return
                sharedInFlight.add(key)
            }
            sharedPreloadExecutor.execute {
                var wanted = false
                synchronized(sharedLock) {
                    // A visible page may be waiting on this key; never abandon it.
                    wanted = key in sharedDesired || !sharedWaiters[key].isNullOrEmpty()
                    if (!wanted) sharedInFlight.remove(key)
                }
                if (!wanted) return@execute
                val built = runCatching { buildSharedFrame(path, page, w, h, rot, withText) }.getOrNull()
                val waiters: List<(Frame?) -> Unit>
                synchronized(sharedLock) {
                    sharedInFlight.remove(key)
                    if (built != null) sharedCache.put(key, built)
                    waiters = sharedWaiters.remove(key).orEmpty()
                }
                waiters.forEach { it(built) }
            }
        }

        /** Drop bitmaps for a document that is no longer open, freeing memory. */
        fun clearSharedCache(path: String) {
            synchronized(sharedLock) {
                val prefix = "$path|"
                sharedCache.snapshot().keys.forEach { key ->
                    if (key.startsWith(prefix)) sharedCache.remove(key)
                }
                sharedWaiters.keys.removeAll { it.startsWith(prefix) }
                sharedDesired.removeAll { it.startsWith(prefix) }
            }
        }
        /** Drop every shared PDF page bitmap, e.g. under memory pressure. */
        fun clearAllSharedCache() {
            synchronized(sharedLock) {
                sharedCache.evictAll()
                sharedWaiters.clear()
                sharedDesired.clear()
                sharedInFlight.clear()
            }
        }
    }
}
