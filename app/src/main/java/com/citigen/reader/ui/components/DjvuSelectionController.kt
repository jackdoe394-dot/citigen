package com.citigen.reader.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.citigen.reader.reader.DjvuTextWords
import com.citigen.reader.reader.OcrWord
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.math.abs

/** Screen-space request to show the DjVu selection menu. */
data class DjvuSelectionMenu(
    val x: Int,
    val y: Int,
    val page: Int,
    val text: String,
    /** True when the page has a word layer, so "Select page" can act. */
    val hasText: Boolean,
)

/**
 * Document-wide text selection for the continuous DjVu reader.
 *
 * This is the DjVu counterpart of [PdfViewerOverlay]: one range, one ordered
 * word list per page and one selected text shared by the highlights, the menu,
 * Dictionary and Copy. A range can start on one page and end on another, so a
 * drag that continues onto the next page keeps all of its text.
 */
class DjvuSelectionController(
    context: Context,
    private val path: String,
    private val pageCount: Int,
) {
    private val appContext = context.applicationContext
    private val wordsByPage = ConcurrentHashMap<Int, List<OcrWord>>()
    private val views = CopyOnWriteArrayList<DjvuPageView>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "djvu-selection").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    var onSelectionMenu: ((DjvuSelectionMenu) -> Unit)? = null
    var onTextSelected: ((String) -> Unit)? = null
    /**
     * Asked when a gesture lands on a page that has no text layer yet. The
     * owner runs OCR for that page off the UI thread and then calls
     * [onWordsReady]. This is what makes scanned DjVu books selectable, the
     * same way the PDF reader uses its cached OCR layer.
     */
    var onRequestWords: ((page: Int) -> Unit)? = null

    /** A gesture waiting for OCR to finish before it can select a word. */
    private enum class PendingAction { NONE, TAP, LONG_PRESS, SELECT_PAGE }

    @Volatile private var rangeFromPage = -1
    @Volatile private var rangeFromIndex = -1
    @Volatile private var rangeToPage = -1
    @Volatile private var rangeToIndex = -1
    @Volatile private var selectedText: String = ""

    /** True between a long press and finger-up/when a drag can extend text. */
    @Volatile private var dragArmed = false
    /** True only while a drag is actually extending the range. */
    @Volatile private var dragActive = false
    @Volatile private var dragAnchorPage = -1
    @Volatile private var dragAnchorIndex = -1

    private var lastMenuX = 0
    private var lastMenuY = 0
    private var lastMenuPage = -1
    @Volatile private var disposed = false

    // OCR is slow, so remember pages already requested and keep the gesture
    // that should run once the word boxes arrive.
    private val requestedPages = ConcurrentHashMap.newKeySet<Int>()
    private var pendingPage = -1
    private var pendingX = 0f
    private var pendingY = 0f
    private var pendingAction = PendingAction.NONE
    private var pendingMenuX = 0
    private var pendingMenuY = 0

    fun attachView(view: DjvuPageView) {
        if (!views.contains(view)) views += view
    }

    fun detachView(view: DjvuPageView) {
        views.remove(view)
    }

    /** A rendered page publishes the same ordered words used for drawing. */
    fun registerWords(page: Int, words: List<OcrWord>) {
        if (pageCount > 0 && page !in 0 until pageCount) return
        wordsByPage[page] = DjvuTextWords.normalize(words)
    }

    fun wordsForPage(page: Int): List<OcrWord> = wordsByPage[page].orEmpty()

    /** Inclusive word indices selected on [page], or null when outside the range. */
    fun rangeOnPage(page: Int): Pair<Int, Int>? {
        val fromPage = rangeFromPage
        val toPage = rangeToPage
        if (fromPage < 0 || toPage < 0) return null
        if (page < fromPage || page > toPage) return null
        val words = wordsByPage[page].orEmpty()
        if (words.isEmpty()) return null
        val from = when {
            page == fromPage -> rangeFromIndex
            else -> 0
        }.coerceIn(0, words.lastIndex)
        val to = when {
            page == toPage -> rangeToIndex
            else -> words.lastIndex
        }.coerceIn(0, words.lastIndex)
        return if (from <= to) Pair(from, to) else Pair(to, from)
    }

    fun hasSelection(): Boolean = rangeFromPage >= 0 && selectedText.isNotBlank()

    fun selectedTextValue(): String = selectedText

    /** Tap on a word selects it and opens the selection sheet, like PDF. */
    fun handleTap(
        page: Int,
        index: Int?,
        screenX: Float,
        screenY: Float,
        pageX: Float,
        pageY: Float,
    ): Boolean {
        val words = wordsForPage(page).ifEmpty { loadWordsBlocking(page) }
        val hit = index?.takeIf { it in words.indices }
        if (hit != null) {
            disarmDrag()
            setRange(page, hit, page, hit)
            selectedText = words[hit].text
            lastMenuPage = -1
            invalidateViews()
            onTextSelected?.invoke(selectedText)
            return true
        }
        // A scanned page has no boxes yet: remember the tap and let OCR finish
        // the selection instead of silently doing nothing.
        if (words.isEmpty()) {
            requestWords(page, PendingAction.TAP, pageX, pageY, screenX.toInt(), screenY.toInt())
            return true
        }
        return false
    }

    /**
     * Long press selects the word under the finger immediately and shows the
     * menu. A following drag extends the same range, possibly onto another page.
     * When the page has no word under the finger the menu still opens, so
     * "Select page" and "Select all pages" stay reachable like PDF.
     */
    fun handleLongPress(
        page: Int,
        index: Int?,
        screenX: Float,
        screenY: Float,
        pageX: Float,
        pageY: Float,
    ): Boolean {
        val words = wordsForPage(page).ifEmpty { loadWordsBlocking(page) }
        if (index != null && index in words.indices) {
            setRange(page, index, page, index)
            selectedText = words[index].text
            dragArmed = true
            dragActive = false
            dragAnchorPage = page
            dragAnchorIndex = index
        } else {
            clearSelection()
            disarmDrag()
        }
        lastMenuX = screenX.toInt()
        lastMenuY = screenY.toInt()
        lastMenuPage = page
        invalidateViews()
        if (words.isEmpty()) {
            // Scanned page: let OCR find the word under the finger. The menu
            // stays open so Select page / Select all pages remain reachable.
            requestWords(
                page,
                PendingAction.LONG_PRESS,
                pageX,
                pageY,
                lastMenuX,
                lastMenuY,
            )
        }
        onSelectionMenu?.invoke(
            DjvuSelectionMenu(
                x = lastMenuX,
                y = lastMenuY,
                page = page,
                text = selectedText,
                hasText = words.isNotEmpty(),
            ),
        )
        return true
    }

    /**
     * Requests an OCR pass for [page] and remembers the gesture to finish when
     * the word boxes are registered. Public so the "Select page" action can use
     * the same path when a page has no native text layer.
     */
    fun requestPageText(page: Int) {
        requestWords(page, PendingAction.SELECT_PAGE, 0f, 0f, 0, 0)
    }

    private fun requestWords(
        page: Int,
        action: PendingAction,
        pageX: Float,
        pageY: Float,
        menuX: Int,
        menuY: Int,
    ) {
        pendingPage = page
        pendingX = pageX
        pendingY = pageY
        pendingAction = action
        pendingMenuX = menuX
        pendingMenuY = menuY
        rangeFromPage = -1
        rangeFromIndex = -1
        rangeToPage = -1
        rangeToIndex = -1
        selectedText = ""
        invalidateViews()
        if (!requestedPages.add(page)) return
        val callback = onRequestWords
        if (callback == null) {
            requestedPages.remove(page)
            pendingAction = PendingAction.NONE
            return
        }
        callback(page)
    }

    /**
     * Called by the owner after [onRequestWords] ran OCR and registered the
     * page's words. Finishes the gesture that was waiting for text.
     */
    fun onWordsReady(page: Int) {
        requestedPages.remove(page)
        if (disposed || pendingPage != page) return
        val words = wordsForPage(page)
        val action = pendingAction
        val index = nearestIndex(words, pendingX, pendingY)
        pendingAction = PendingAction.NONE
        pendingPage = -1
        if (words.isEmpty()) {
            Toast.makeText(
                appContext,
                com.citigen.reader.ui.AppStrings.tr(appContext, "No text was found on this page."),
                Toast.LENGTH_SHORT,
            ).show()
            invalidateViews()
            return
        }
        when (action) {
            PendingAction.TAP -> {
                if (index == null) return
                disarmDrag()
                setRange(page, index, page, index)
                selectedText = words[index].text
                lastMenuPage = -1
                invalidateViews()
                onTextSelected?.invoke(selectedText)
            }
            PendingAction.LONG_PRESS -> {
                if (index == null) return
                setRange(page, index, page, index)
                selectedText = words[index].text
                dragArmed = false
                dragActive = false
                lastMenuX = pendingMenuX
                lastMenuY = pendingMenuY
                lastMenuPage = page
                invalidateViews()
                onSelectionMenu?.invoke(
                    DjvuSelectionMenu(
                        x = lastMenuX,
                        y = lastMenuY,
                        page = page,
                        text = selectedText,
                        hasText = true,
                    ),
                )
            }
            PendingAction.SELECT_PAGE -> {
                disarmDrag()
                setRange(page, 0, page, words.lastIndex)
                selectedText = selectedTextForRange()
                lastMenuPage = -1
                invalidateViews()
                onTextSelected?.invoke(selectedText)
            }
            PendingAction.NONE -> Unit
        }
    }

    private fun nearestIndex(words: List<OcrWord>, x: Float, y: Float): Int? {
        if (words.isEmpty()) return null
        var bestIndex = -1
        var bestDistance = Float.MAX_VALUE
        words.forEachIndexed { index, word ->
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
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        // OCR boxes are tight, so allow a finger-sized miss. 4% of a page is
        // about one line; anything farther is a deliberate blank-area press.
        return bestIndex.takeIf { bestDistance <= 0.04f * 0.04f }
    }

    fun hasArmedDrag(): Boolean = dragArmed

    fun disarmDrag() {
        dragArmed = false
        dragActive = false
        dragAnchorPage = -1
        dragAnchorIndex = -1
    }

    /** Starts extending the long-pressed word once the finger passes touch slop. */
    fun beginSelectionDrag(): Boolean {
        if (disposed || !dragArmed) return false
        if (rangeFromPage < 0) return false
        dragActive = true
        dragAnchorPage = rangeFromPage
        dragAnchorIndex = rangeFromIndex
        return true
    }

    /**
     * Moves the drag end to the word under a screen point. The point may be on
     * a different page view, which is what lets a sweep continue onto it.
     */
    fun extendSelectionDrag(screenX: Float, screenY: Float): Boolean {
        if (disposed) return false
        val anchorPage = dragAnchorPage
        if (anchorPage < 0) return false
        val hit = wordAtScreen(screenX, screenY) ?: return true
        setRange(anchorPage, dragAnchorIndex.coerceAtLeast(0), hit.first, hit.second)
        selectedText = selectedTextForRange()
        invalidateViews()
        return true
    }

    /** Ends the drag, refreshes the popup so its actions use the full range. */
    fun endSelectionDrag() {
        if (dragActive && rangeFromPage >= 0) {
            selectedText = selectedTextForRange()
            invalidateViews()
            if (lastMenuPage >= 0 && selectedText.isNotBlank()) {
                onSelectionMenu?.invoke(
                    DjvuSelectionMenu(
                        x = lastMenuX,
                        y = lastMenuY,
                        page = lastMenuPage,
                        text = selectedText,
                        hasText = wordsForPage(lastMenuPage).isNotEmpty(),
                    ),
                )
            }
        }
        disarmDrag()
    }

    /** Selects every word on [page] and opens the selection sheet. */
    fun selectAllOnPage(page: Int): Boolean {
        val words = wordsForPage(page).ifEmpty { loadWordsBlocking(page) }
        if (words.isEmpty()) return false
        disarmDrag()
        setRange(page, 0, page, words.lastIndex)
        selectedText = selectedTextForRange()
        lastMenuPage = -1
        invalidateViews()
        onTextSelected?.invoke(selectedText)
        return true
    }

    /**
     * Selects every readable word in the document. Collection runs off the UI
     * thread because a long book may have hundreds of pages.
     */
    fun selectAllPages() {
        if (disposed || pageCount <= 0) return
        if (pageCount > 1) {
            Toast.makeText(
                appContext,
                com.citigen.reader.ui.AppStrings.tr(appContext, "Collecting text from all $pageCount pages…"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        executor.execute {
            var lastPage = -1
            for (page in 0 until pageCount) {
                if (disposed) return@execute
                val words = wordsByPage[page] ?: loadWordsBlocking(page)
                if (words.isNotEmpty()) lastPage = page
            }
            if (lastPage < 0) return@execute
            val lastWords = wordsByPage[lastPage].orEmpty()
            if (lastWords.isEmpty()) return@execute
            val endIndex = lastWords.lastIndex
            mainHandler.post {
                if (disposed) return@post
                disarmDrag()
                setRange(0, 0, lastPage, endIndex)
                selectedText = selectedTextForRange()
                lastMenuPage = -1
                invalidateViews()
                onTextSelected?.invoke(selectedText)
            }
        }
    }

    fun copySelection(): Boolean {
        val text = selectedText.trim()
        if (text.isEmpty()) return false
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("CITIGEN selection", text))
        return true
    }

    fun clearSelection() {
        rangeFromPage = -1
        rangeFromIndex = -1
        rangeToPage = -1
        rangeToIndex = -1
        selectedText = ""
        lastMenuPage = -1
        disarmDrag()
        invalidateViews()
    }

    fun dispose() {
        disposed = true
        onSelectionMenu = null
        onTextSelected = null
        onRequestWords = null
        pendingAction = PendingAction.NONE
        pendingPage = -1
        views.clear()
        wordsByPage.clear()
        requestedPages.clear()
        executor.shutdownNow()
    }

    private fun setRange(pageA: Int, indexA: Int, pageB: Int, indexB: Int) {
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

    private fun selectedTextForRange(): String {
        if (rangeFromPage < 0 || rangeToPage < 0) return ""
        val builder = StringBuilder()
        for (page in rangeFromPage..rangeToPage) {
            val words = wordsByPage[page] ?: loadWordsBlocking(page)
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
            for (index in from..to) {
                val word = words[index]
                if (index > from) {
                    val newLine = !previousTop.isNaN() && abs(word.top - previousTop) > 0.012f
                    builder.append(if (newLine) '\n' else ' ')
                }
                builder.append(word.text)
                previousTop = word.top
            }
        }
        return builder.toString()
    }

    private fun loadWordsBlocking(page: Int): List<OcrWord> {
        wordsByPage[page]?.let { return it }
        val words = runCatching { DjvuTextWords.words(path, page) }.getOrDefault(emptyList())
        if (words.isNotEmpty()) wordsByPage[page] = words
        return words
    }

    /** Finds the word under a screen point across all attached page views. */
    private fun wordAtScreen(screenX: Float, screenY: Float): Pair<Int, Int>? {
        for (view in views) {
            if (!view.isAttachedToWindow) continue
            val index = view.wordIndexAtScreen(screenX, screenY) ?: continue
            return view.currentPageIndex() to index
        }
        return null
    }

    private fun invalidateViews() {
        views.forEach { it.invalidate() }
    }
}
