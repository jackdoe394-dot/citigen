package com.citigen.reader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.Toast
import com.ahmer.pdfium.PdfTextPage
import com.ahmer.pdfviewer.PDFView
import com.ahmer.pdfviewer.PdfFile
import com.citigen.reader.CrashLogger
import com.citigen.reader.reader.OcrWord
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.TextExtractor
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

private const val WORD_TAP_TOLERANCE = 0.025f

/** Screen-space request to show the PDF selection menu. */
data class PdfSelectionMenu(
    val x: Int,
    val y: Int,
    val page: Int,
    val hasText: Boolean,
    val selectedText: String,
)

/**
 * Keeps the reader's search highlights, OCR word boxes and text selection
 * working on top of [PDFView].
 *
 * PDFView calls [onLayerDrawn] with a canvas already translated to the page's
 * vertical offset. Word boxes are stored in normalised page coordinates, so
 * they stay correct at any zoom level and on both scanned and text PDFs.
 */
class PdfViewerOverlay(
    private val pdfView: PDFView,
    private val path: String,
    private val onTextSelected: (String) -> Unit,
    private val onSelectionMenu: (PdfSelectionMenu) -> Unit,
) {
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 205, 40)
        style = Paint.Style.FILL
    }
    /** Strong, opaque fill so the user can clearly see which words are selected. */
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 33, 150, 243)
        style = Paint.Style.FILL
    }
    /** Outline around each selected word so the emphasis is unmistakable. */
    private val selectionOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(255, 15, 95, 190)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val wordsByPage = ConcurrentHashMap<Int, List<OcrWord>>()
    private val hitsByPage = ConcurrentHashMap<Int, List<RectF>>()
    private val wordLock = Any()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pdf-viewer-overlay").apply { isDaemon = true }
    }

    @Volatile
    private var query: String = ""
    /** Single-word selection (tap). */
    @Volatile
    private var selected: Pair<Int, OcrWord>? = null
    /**
     * Drag/to-page selection range in document order. Both end points are
     * inclusive and may live on different pages, so a selection can continue
     * onto the next page and its full text is copied together.
     */
    @Volatile
    private var rangeFromPage = -1
    @Volatile
    private var rangeFromIndex = -1
    @Volatile
    private var rangeToPage = -1
    @Volatile
    private var rangeToIndex = -1
    @Volatile
    private var selectedText: String = ""
    /** True only between a long press and finger-up, so a drag extends text. */
    @Volatile
    private var dragArmed = false
    @Volatile
    private var dragAnchorPage: Int? = null
    @Volatile
    private var dragAnchorIndex = -1
    /** True only while a drag is actually extending a range. */
    private var dragActive = false
    /** Last popup position so it can be refreshed after a drag. */
    private var lastMenuX = 0
    private var lastMenuY = 0
    private var lastMenuPage = -1
    private var disposed = false

    fun setQuery(value: String) {
        if (disposed || pdfView.isRecycled || query == value) return
        query = value
        hitsByPage.clear()
        // Pages whose words were loaded earlier need their hits recomputed.
        wordsByPage.keys.forEach(::recomputeHits)
        pdfView.invalidate()
        if (value.isNotBlank()) {
            val page = pdfView.currentPage
            for (p in (page - 1).coerceAtLeast(0)..(page + 2).coerceAtMost(pdfView.pagesCount - 1)) {
                ensureWords(p)
            }
        }
    }

    /** Lazily reads the search/selection word boxes for a page. */
    fun ensureWords(page: Int) {
        if (disposed || wordsByPage.containsKey(page)) return
        executor.execute {
            if (disposed || pdfView.isRecycled) return@execute
            loadWords(page)
            recomputeHits(page)
            pdfView.post { if (!disposed) pdfView.invalidate() }
        }
    }

    /**
     * Loads word boxes synchronously. The long-press/tap callback runs after
     * the user has already chosen a word, so waiting for a background load
     * here is what makes the very first selection work.
     */
    private fun loadWords(page: Int): List<OcrWord> = synchronized(wordLock) {
        wordsByPage[page]?.let { return it }
        if (disposed || pdfView.isRecycled) return emptyList()

        // A finished OCR sidecar is the best source for scanned pages.
        val cached = runCatching { TextExtractor.cachedOcrWordsForPath(path, page) }
            .getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            return cacheWords(page, cached)
        }

        // Most PDFs expose a real text layer through KitePDF. This is the same
        // extractor search uses, and it gives exact glyph/word boxes.
        val fromKite = runCatching { PdfKiteRuntime.textWords(path, page) }
            .getOrDefault(emptyList())
        if (fromKite.isNotEmpty()) {
            CrashLogger.note(pdfView.context, "Loaded ${fromKite.size} PDF text words for page $page")
            return cacheWords(page, fromKite)
        }

        // Keep the native PDFium text page as a narrow fallback for files whose
        // text layer KitePDF cannot decode. It is guarded by the existing
        // text-layer safety setting because of native crashes in older builds.
        if (!CrashLogger.textLayerDisabled(pdfView.context)) {
            val fromText = runCatching { textLayerWords(page) }.getOrDefault(emptyList())
            if (fromText.isNotEmpty()) {
                return cacheWords(page, fromText)
            }
        } else {
            CrashLogger.note(pdfView.context, "PDFium text layer skipped by crash safety for page $page")
        }
        emptyList()
    }

    /**
     * Stores word boxes in a stable top-to-bottom, left-to-right order. The
     * selection range, its highlight and the copied text all use this same
     * list, so they cannot drift apart or pick a paragraph in a random order.
     */
    private fun cacheWords(page: Int, words: List<OcrWord>): List<OcrWord> {
        val ordered = words.sortedWith(
            compareBy<OcrWord> { (it.top * 100f).roundToInt() }.thenBy { it.left },
        )
        wordsByPage[page] = ordered
        recomputeHits(page)
        return ordered
    }

    private fun textLayerWords(page: Int): List<OcrWord> {
        if (pdfView.isRecycled) return emptyList()
        CrashLogger.note(pdfView.context, "Reading PDF text layer for page $page")
        // AhmerPdfium's openTextPage() needs the native page already opened;
        // otherwise it passes a null page pointer into PDFium and aborts.
        if (runCatching { pdfView.openPage(page) }.isFailure) return emptyList()
        CrashLogger.note(pdfView.context, "Native page $page opened for text")
        val textPage: PdfTextPage = pdfView.openTextPage(page) ?: return emptyList()
        CrashLogger.note(pdfView.context, "Text page $page opened")
        return try {
            // FPDF character boxes are in PDF points, while PDFView's page size
            // is already fitted to the screen. Use the native point size here.
            val file = pdfView.pdfFile
            val docPage = file?.documentPage(page) ?: -1
            val core = pdfView.pdfiumCore
            val displayed = pdfView.getPageSize(page)
            val w = (if (docPage >= 0) core?.getPageWidthPoint(docPage)?.toFloat() else null)
                ?.takeIf { it > 0f }
                ?: displayed.width.coerceAtLeast(1f)
            val h = (if (docPage >= 0) core?.getPageHeightPoint(docPage)?.toFloat() else null)
                ?.takeIf { it > 0f }
                ?: displayed.height.coerceAtLeast(1f)
            val count = textPage.charCount.coerceAtMost(8000)
            CrashLogger.note(pdfView.context, "Text page $page has ${textPage.charCount} characters")
            val result = mutableListOf<OcrWord>()
            var index = 0
            while (index < count) {
                val ch = textPage.getUnicodeChar(index)
                if (ch.isWhitespace()) { index++; continue }
                val box = runCatching { textPage.getCharBox(index) }.getOrNull() ?: run { index++; continue }
                // Merge consecutive characters that touch; PDFium boxes may be
                // very small for individual glyphs.
                val text = StringBuilder(ch.toString())
                var last = box
                var next = index + 1
                while (next < count) {
                    val nextBox = runCatching { textPage.getCharBox(next) }.getOrNull() ?: break
                    val nextCh = textPage.getUnicodeChar(next)
                    val horizontalClose = nextBox.left <= last.right + (last.width().coerceAtLeast(1f) * 0.6f)
                    val verticalClose = minOf(nextBox.top, last.top) - maxOf(nextBox.bottom, last.bottom) >
                        -(last.height().coerceAtLeast(1f) * 0.5f)
                    if (nextCh.isWhitespace() || !horizontalClose || !verticalClose) break
                    text.append(nextCh)
                    last = RectF(
                        minOf(last.left, nextBox.left), minOf(last.top, nextBox.top),
                        maxOf(last.right, nextBox.right), maxOf(last.bottom, nextBox.bottom),
                    )
                    next++
                }
                result += OcrWord(
                    text = text.toString(),
                    left = (last.left / w).coerceIn(0f, 1f),
                    top = (1f - last.bottom / h).coerceIn(0f, 1f),
                    right = (last.right / w).coerceIn(0f, 1f),
                    bottom = (1f - last.top / h).coerceIn(0f, 1f),
                )
                index = if (next > index + 1) next else index + 1
            }
            CrashLogger.note(pdfView.context, "Extracted ${result.size} words from page $page")
            result
        } finally {
            // AhmerPdfium 1.9.2 has a use-after-free in PdfTextPage.close(): it
            // closes the text page first, then lazily loads web links from the
            // freed pointer. Initialising webLinksCount here forces that lazy
            // value while the page is still alive. If it cannot be initialised,
            // skip close() instead of risking a native crash.
            val safeToClose = runCatching { textPage.webLinksCount }.isSuccess
            if (safeToClose) {
                runCatching { textPage.close() }
                CrashLogger.note(pdfView.context, "Closed PDF text page $page")
            } else {
                CrashLogger.note(pdfView.context, "Skipped close for PDF text page $page (native link handle unavailable)")
            }
        }
    }

    private fun recomputeHits(page: Int) {
        val q = normalize(query)
        if (q.isEmpty()) {
            hitsByPage.remove(page)
            return
        }
        val words = wordsByPage[page].orEmpty()
        if (words.isEmpty()) {
            hitsByPage.remove(page)
            return
        }
        // Search the page as normalised words joined by single spaces. This
        // supports phrases ("the old house"), substrings inside a word and
        // punctuation-insensitive matching without requiring the text layer to
        // expose one OcrWord per search hit.
        val starts = IntArray(words.size)
        val ends = IntArray(words.size)
        val joined = StringBuilder()
        for (index in words.indices) {
            if (joined.isNotEmpty()) joined.append(' ')
            starts[index] = joined.length
            joined.append(normalize(words[index].text))
            ends[index] = joined.length
        }
        val haystack = joined.toString()
        val rects = ArrayList<RectF>()
        var from = 0
        while (from <= haystack.length - q.length) {
            val at = haystack.indexOf(q, from)
            if (at < 0) break
            val until = at + q.length
            for (index in words.indices) {
                if (ends[index] <= at || starts[index] >= until) continue
                val word = words[index]
                rects += RectF(word.left, word.top, word.right, word.bottom)
            }
            from = at + 1
        }
        if (rects.isEmpty()) hitsByPage.remove(page) else hitsByPage[page] = rects
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    /**
     * Translation that places the canvas at the top-left of the rendered page,
     * matching what PDFView's [drawPart] does for the page bitmap. For vertical
     * scroll this is (horizontal centring, page Y offset); for horizontal
     * scroll it's (page X offset, vertical centring). [drawLayer] applies this
     * same translation so highlights line up with the rendered page.
     */
    private fun pageOffsets(file: PdfFile, page: Int): Pair<Float, Float> {
        val size = file.getPageSize(page)
        return if (pdfView.isSwipeVertical) {
            pdfView.toCurrentScale(file.maxPageWidth - size.width) / 2f to
                file.getPageOffset(page, pdfView.zoom)
        } else {
            file.getPageOffset(page, pdfView.zoom) to
                pdfView.toCurrentScale(file.maxPageHeight - size.height) / 2f
        }
    }

    /**
     * Extra translation needed inside the [OnDrawListener.onLayerDrawn]
     * callback only.
     *
     * ahmer-pdfviewer 2.0.1 restores the scroll translation
     * (`canvas.translate(-currentXOffset, -currentYOffset)`) *before* calling
     * `drawWithListener`, then applies only the page's own scroll offset:
     *  - vertical scroll:   translate(0, pageOffset)
     *  - horizontal scroll: translate(pageOffset, 0)
     *
     * The page bitmap was drawn at screen
     * `(currentXOffset + centredX, currentYOffset + pageOffset)` (or the
     * transposed equivalent). To line the overlay up with it we therefore have
     * to add the current scroll offsets as well as the cross-axis centring.
     * Missing the scroll offsets is what previously pushed every highlight a
     * whole page or more away from the visible text.
     */
    private fun layerOffset(file: PdfFile, page: Int): Pair<Float, Float> {
        val size = file.getPageSize(page)
        return if (pdfView.isSwipeVertical) {
            (pdfView.currentXOffset +
                pdfView.toCurrentScale(file.maxPageWidth - size.width) / 2f) to
                pdfView.currentYOffset
        } else {
            pdfView.currentXOffset to
                (pdfView.currentYOffset +
                    pdfView.toCurrentScale(file.maxPageHeight - size.height) / 2f)
        }
    }

    /** Draws overlays in the page-local coordinates supplied by PDFView. */
    fun drawLayer(canvas: Canvas, pageWidth: Float, pageHeight: Float, page: Int) {
        if (disposed || pdfView.isRecycled) return
        val file = pdfView.pdfFile ?: return
        val (offsetX, offsetY) = layerOffset(file, page)
        canvas.save()
        canvas.translate(offsetX, offsetY)

        hitsByPage[page]?.forEach { rect ->
            canvas.drawRect(
                rect.left * pageWidth, rect.top * pageHeight,
                rect.right * pageWidth, rect.bottom * pageHeight,
                highlightPaint,
            )
        }
        if (rangeFromPage >= 0) {
            rangeOnPage(page)?.let { (from, to) ->
                val words = wordsByPage[page].orEmpty()
                for (i in from..to) {
                    words.getOrNull(i)?.let { drawSelectedWord(canvas, pageWidth, pageHeight, it) }
                }
            }
        } else {
            selected?.takeIf { it.first == page }?.let { (_, word) ->
                drawSelectedWord(canvas, pageWidth, pageHeight, word)
            }
        }
        canvas.restore()
    }

    /** Inclusive word indices selected on [page], or null if it is outside. */
    private fun rangeOnPage(page: Int): Pair<Int, Int>? {
        if (rangeFromPage < 0 || rangeToPage < 0) return null
        if (page < rangeFromPage || page > rangeToPage) return null
        val words = wordsByPage[page].orEmpty()
        if (words.isEmpty()) return null
        val from = when {
            page == rangeFromPage -> rangeFromIndex
            else -> 0
        }.coerceIn(0, words.lastIndex)
        val to = when {
            page == rangeToPage -> rangeToIndex
            else -> words.lastIndex
        }.coerceIn(0, words.lastIndex)
        return if (from <= to) Pair(from, to) else Pair(to, from)
    }

    /** Draws one emphasized word: strong fill plus a clear outline. */
    private fun drawSelectedWord(canvas: Canvas, pageWidth: Float, pageHeight: Float, word: OcrWord) {
        val l = word.left * pageWidth
        val t = word.top * pageHeight
        val r = word.right * pageWidth
        val b = word.bottom * pageHeight
        canvas.drawRect(l, t, r, b, selectionPaint)
        canvas.drawRect(l, t, r, b, selectionOutlinePaint)
    }

    /** Tap a word to select it; returns true when a word was hit. */
    fun handleTap(event: MotionEvent): Boolean {
        val hit = wordAt(event) ?: return false
        val (page, word) = hit
        clearRangeSelection()
        dragArmed = false
        dragActive = false
        selected = page to word
        selectedText = word.text
        pdfView.invalidate()
        onTextSelected(word.text)
        return true
    }

    /** Long press selects the word under the finger and asks for a menu. */
    fun handleLongPress(event: MotionEvent): Boolean {
        if (disposed || pdfView.isRecycled) return false
        val located = locate(event) ?: return false
        val (page, x, y) = located
        // Do not race a background extraction here: a long press must select
        // immediately, even if the page was just opened and no words are cached.
        val words = loadWords(page)
        val word = matchWord(words, x, y)
        clearRangeSelection()
        dragActive = false
        if (word != null) {
            selected = page to word
            selectedText = word.text
            // Arm drag-to-extend only for this gesture; a long press followed
            // by a move grows the selection instead of scrolling the page.
            dragArmed = true
            dragAnchorPage = null
            dragAnchorIndex = -1
        } else {
            selected = null
            selectedText = ""
            dragArmed = false
        }
        lastMenuX = event.x.toInt()
        lastMenuY = event.y.toInt()
        lastMenuPage = page
        pdfView.invalidate()
        onSelectionMenu(
            PdfSelectionMenu(
                x = lastMenuX,
                y = lastMenuY,
                page = page,
                hasText = words.isNotEmpty(),
                selectedText = selectedText,
            ),
        )
        return true
    }

    /** True while a long press is still down and a drag should extend text. */
    fun hasArmedDrag(): Boolean = dragArmed

    /** Cancels a pending drag (e.g. a second finger arrived for pinch-zoom). */
    fun disarmDrag() {
        dragArmed = false
        dragActive = false
        dragAnchorPage = null
        dragAnchorIndex = -1
    }

    /**
     * Starts extending the currently selected word into a range. Called from
     * PDFView's touch stream once the finger has moved past the touch slop.
     */
    fun beginSelectionDrag(): Boolean {
        if (disposed || pdfView.isRecycled || !dragArmed) return false
        val current = selected ?: return false
        val page = current.first
        val words = wordsByPage[page].orEmpty()
        if (words.isEmpty()) return false
        val target = current.second
        val anchor = words.indexOfFirst {
            it.text == target.text &&
                abs(it.left - target.left) < 0.0005f &&
                abs(it.top - target.top) < 0.0005f
        }
        if (anchor < 0) return false
        selected = null
        setRange(page, anchor, page, anchor)
        dragAnchorPage = page
        dragAnchorIndex = anchor
        dragActive = true
        selectedText = target.text
        pdfView.invalidate()
        return true
    }

    /**
     * Moves the drag end to the word under (x, y). The target may be on a
     * different page, which lets a selection continue onto the next page.
     */
    fun extendSelectionDrag(x: Float, y: Float): Boolean {
        if (disposed || pdfView.isRecycled) return false
        val page = dragAnchorPage ?: return false
        val located = locate(x, y) ?: return true
        val targetPage = located.first
        val words = loadWords(targetPage)
        val idx = wordIndexAt(words, located.second, located.third) ?: return true
        setRange(page, dragAnchorIndex.coerceAtLeast(0), targetPage, idx)
        selectedText = selectedTextForRange()
        pdfView.invalidate()
        return true
    }

    /** Ends the drag gesture, keeping the extended range highlighted. */
    fun endSelectionDrag() {
        if (dragActive && rangeFromPage >= 0) {
            selectedText = selectedTextForRange()
            pdfView.invalidate()
            // The popup was created on long press with only the first word.
            // Refresh it so Dictionary/Copy act on the whole drag selection.
            if (lastMenuPage >= 0 && selectedText.isNotBlank()) {
                onSelectionMenu(
                    PdfSelectionMenu(
                        x = lastMenuX,
                        y = lastMenuY,
                        page = lastMenuPage,
                        hasText = true,
                        selectedText = selectedText,
                    ),
                )
            }
        }
        dragArmed = false
        dragActive = false
        dragAnchorPage = null
        dragAnchorIndex = -1
    }

    private fun wordAt(event: MotionEvent): Pair<Int, OcrWord>? {
        if (disposed || pdfView.isRecycled) return null
        val located = locate(event) ?: return null
        val (page, x, y) = located
        val match = matchWord(loadWords(page), x, y) ?: return null
        return page to match
    }

    private fun wordIndexAt(words: List<OcrWord>, x: Float, y: Float): Int? {
        return words.withIndex().firstOrNull { (_, w) ->
            x in w.left..w.right && y in w.top..w.bottom
        }?.let { it.index } ?: words.withIndex().mapNotNull { (i, w) ->
            val dx = when {
                x < w.left -> w.left - x
                x > w.right -> x - w.right
                else -> 0f
            }
            val dy = when {
                y < w.top -> w.top - y
                y > w.bottom -> y - w.bottom
                else -> 0f
            }
            val dist = dx * dx + dy * dy
            Pair(i, dist)
        }.minByOrNull { it.second }?.takeIf { it.second <= WORD_TAP_TOLERANCE * WORD_TAP_TOLERANCE }?.first
    }

    private fun selectedTextForRange(): String {
        if (rangeFromPage < 0 || rangeToPage < 0) return ""
        val builder = StringBuilder()
        for (page in rangeFromPage..rangeToPage) {
            val words = wordsByPage[page] ?: loadWords(page)
            if (words.isEmpty()) continue
            val from = when {
                page == rangeFromPage -> rangeFromIndex
                else -> 0
            }.coerceIn(0, words.lastIndex)
            val to = when {
                page == rangeToPage -> rangeToIndex
                else -> words.lastIndex
            }.coerceIn(0, words.lastIndex)
            if (from > to) continue
            if (builder.isNotEmpty()) builder.append("\n\n")
            var previousTop = Float.NaN
            for (i in from..to) {
                val word = words[i]
                if (i > from) {
                    // Preserve line breaks so a whole page reads naturally.
                    val newLine = !previousTop.isNaN() &&
                        abs(word.top - previousTop) > 0.012f
                    builder.append(if (newLine) '\n' else ' ')
                }
                builder.append(word.text)
                previousTop = word.top
            }
        }
        return builder.toString()
    }

    /** Stores both range end points in document order. */
    private fun setRange(
        pageA: Int,
        indexA: Int,
        pageB: Int,
        indexB: Int,
    ) {
        if (pageA < pageB || (pageA == pageB && indexA <= indexB)) {
            rangeFromPage = pageA
            rangeFromIndex = indexA
            rangeToPage = pageB
            rangeToIndex = indexB
        } else {
            rangeFromPage = pageB
            rangeFromIndex = indexB
            rangeToPage = pageA
            rangeToIndex = indexA
        }
    }

    private fun clearRangeSelection() {
        rangeFromPage = -1
        rangeFromIndex = -1
        rangeToPage = -1
        rangeToIndex = -1
    }

    /**
     * Finds the word under a normalised page coordinate. Glyph boxes can be a
     * hair smaller than the drawn glyph, so a very small nearest-word fallback
     * stops a normal finger press from missing between two letters while a
     * press on a blank page area still does nothing.
     */
    private fun matchWord(words: List<OcrWord>, x: Float, y: Float): OcrWord? {
        val exact = words.firstOrNull { x in it.left..it.right && y in it.top..it.bottom }
        if (exact != null) return exact
        var nearest: Pair<OcrWord, Float>? = null
        for (word in words) {
            val dx = when {
                x < word.left -> word.left - x
                x > word.right -> x - word.right
                else -> 0f
            }
            val dy = when {
                y < word.top -> word.top - y
                y > word.bottom -> y - word.bottom
                else -> 0f
            }
            val distance = dx * dx + dy * dy
            if (nearest == null || distance < nearest.second) nearest = word to distance
        }
        return nearest?.takeIf { it.second <= WORD_TAP_TOLERANCE * WORD_TAP_TOLERANCE }?.first
    }

    /** Keeps the single-word selection made on long press. */
    fun selectCurrentWord() {
        val current = selected ?: return
        disarmDrag()
        clearRangeSelection()
        selectedText = current.second.text
        pdfView.invalidate()
        onTextSelected(selectedText)
    }

    /** Selects and highlights every word on [page] and returns its full text. */
    fun selectAllOnPage(page: Int): Boolean {
        // Load synchronously: the menu can be tapped before the background
        // prefetch finished, and a partial cache used to produce a paragraph
        // instead of the whole page.
        val words = loadWords(page)
        if (words.isEmpty()) return false
        disarmDrag()
        selected = null
        setRange(page, 0, page, words.lastIndex)
        selectedText = selectedTextForRange()
        pdfView.invalidate()
        onTextSelected(selectedText)
        return true
    }

    /**
     * Selects every readable word in the document. Text collection runs off
     * the UI thread because a long book may have hundreds of pages; the
     * selection sheet opens as soon as the text is ready.
     */
    fun selectAllPages() {
        if (disposed || pdfView.isRecycled) return
        val count = pdfView.pagesCount
        if (count <= 0) return
        if (count > 1) {
            Toast.makeText(
                pdfView.context,
                com.citigen.reader.ui.AppStrings.tr(pdfView.context, "Collecting text from all $count pages…"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        executor.execute {
            var lastPage = -1
            for (page in 0 until count) {
                if (disposed || pdfView.isRecycled) return@execute
                if (loadWords(page).isNotEmpty()) lastPage = page
            }
            if (lastPage < 0) return@execute
            val lastWords = wordsByPage[lastPage].orEmpty()
            if (lastWords.isEmpty()) return@execute
            val endIndex = lastWords.lastIndex
            pdfView.post {
                if (disposed || pdfView.isRecycled) return@post
                disarmDrag()
                selected = null
                setRange(0, 0, lastPage, endIndex)
                selectedText = selectedTextForRange()
                pdfView.invalidate()
                onTextSelected(selectedText)
            }
        }
    }

    fun copySelection(): Boolean {
        val text = selectedText.trim()
        if (text.isEmpty()) return false
        val clipboard = pdfView.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("CITIGEN selection", text))
        CrashLogger.note(pdfView.context, "Copied PDF selection: ${text.take(120)}")
        return true
    }

    private fun locate(event: MotionEvent): Triple<Int, Float, Float>? {
        if (pdfView.isRecycled) return null
        val file = pdfView.pdfFile ?: return null
        val count = pdfView.pagesCount
        if (count <= 0) return null
        // Convert from screen to document coordinates, then find the page under
        // the touch so taps work on a partially visible neighbour as well.
        val documentX = event.x - pdfView.currentXOffset
        val documentY = event.y - pdfView.currentYOffset
        val page = if (pdfView.isSwipeVertical) {
            file.getPageAtOffset(documentY, pdfView.zoom)
        } else {
            file.getPageAtOffset(documentX, pdfView.zoom)
        }.coerceIn(0, count - 1)
        val size = file.getPageSize(page)
        val (offsetX, offsetY) = pageOffsets(file, page)
        val x = (documentX - offsetX) / pdfView.toCurrentScale(size.width).coerceAtLeast(1f)
        val y = (documentY - offsetY) / pdfView.toCurrentScale(size.height).coerceAtLeast(1f)
        if (x !in 0f..1f || y !in 0f..1f) return null
        return Triple(page, x, y)
    }

    private fun locate(x: Float, y: Float): Triple<Int, Float, Float>? {
        if (pdfView.isRecycled) return null
        val file = pdfView.pdfFile ?: return null
        val count = pdfView.pagesCount
        if (count <= 0) return null
        // Convert from screen to document coordinates, then find the page under
        // the touch so taps work on a partially visible neighbour as well.
        val documentX = x - pdfView.currentXOffset
        val documentY = y - pdfView.currentYOffset
        val page = if (pdfView.isSwipeVertical) {
            file.getPageAtOffset(documentY, pdfView.zoom)
        } else {
            file.getPageAtOffset(documentX, pdfView.zoom)
        }.coerceIn(0, count - 1)
        val size = file.getPageSize(page)
        val (offsetX, offsetY) = pageOffsets(file, page)
        val nx = (documentX - offsetX) / pdfView.toCurrentScale(size.width).coerceAtLeast(1f)
        val ny = (documentY - offsetY) / pdfView.toCurrentScale(size.height).coerceAtLeast(1f)
        if (nx !in 0f..1f || ny !in 0f..1f) return null
        return Triple(page, nx, ny)
    }

    fun cachedWordCount(): Int = wordsByPage.size

    fun clearSelection() {
        selected = null
        clearRangeSelection()
        selectedText = ""
        lastMenuPage = -1
        disarmDrag()
        pdfView.invalidate()
    }

    fun dispose() {
        disposed = true
        executor.shutdownNow()
        wordsByPage.clear()
        hitsByPage.clear()
    }
}
