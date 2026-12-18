package com.citigen.reader.reader

import com.github.axet.djvulibre.DjvuLibre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Extracts selectable text from whatever the reader is currently showing.
 *
 * Textual formats already carry plain text. EPUB spine files are XHTML. PDF
 * uses KitePDF's pure-Kotlin text extraction. DjVu uses the native DjVuLibre
 * text layer. If a text layer is empty (scanned), Tesseract OCR is used as an
 * on-device fallback and cached as a reusable sidecar text layer.
 *
 * Search only reads existing text layers and sidecars. Creating OCR sidecars
 * is done by [ensureOcrText], which the reader starts as a bounded background
 * job. Running OCR on every keystroke was too expensive and could kill the
 * app on long scanned DjVu books.
 */
object TextExtractor {
    private val ocrCache = ConcurrentHashMap<String, String>()
    fun clearOcrCache() {
        ocrCache.clear()
    }
    private val directCache = ConcurrentHashMap<String, String>()

    suspend fun extract(
        document: ReaderDocument,
        chapterIndex: Int,
        pageIndex: Int,
    ): String = withContext(Dispatchers.IO) {
        val direct = extractDirect(document, chapterIndex, pageIndex)
        if (direct.isNotBlank()) direct else ocrText(document, pageIndex)
    }

    /** Text-layer text for one page/chapter without OCR fallback. */
    suspend fun extractDirect(
        document: ReaderDocument,
        chapterIndex: Int,
        pageIndex: Int,
    ): String = withContext(Dispatchers.IO) {
        val key = textCacheKey(document, pageIndex)
        if (key != null) directCache[key]?.let { return@withContext it }

        val value = runCatching {
            when (document) {
                is ReaderDocument.Textual ->
                    document.chapters.getOrNull(chapterIndex)?.plainText.orEmpty()
                is ReaderDocument.Epub -> extractEpub(document, chapterIndex)
                is ReaderDocument.Pdf -> extractPdf(document.filePath, pageIndex).orEmpty()
                is ReaderDocument.Djvu -> extractDjvu(document.filePath, pageIndex).orEmpty()
                is ReaderDocument.Comic -> ""
                is ReaderDocument.Unsupported -> ""
            }
        }.getOrDefault("")

        if (key != null) {
            if (directCache.size >= DIRECT_CACHE_LIMIT) directCache.clear()
            directCache[key] = value
        }
        value
    }

    /** OCR text for the first [maxPages] pages of a page-based document. */
    suspend fun extractOcrPages(document: ReaderDocument, maxPages: Int): List<String> =
        withContext(Dispatchers.IO) {
            val count = when (document) {
                is ReaderDocument.Pdf -> document.pageCount
                is ReaderDocument.Djvu -> document.pageCount
                is ReaderDocument.Comic -> document.imagePaths.size
                else -> 0
            }
            (0 until count.coerceAtMost(maxPages.coerceAtLeast(0))).mapNotNull { page ->
                ocrText(document, page).takeIf { it.isNotBlank() }
            }
        }

    /**
     * Samples evenly spaced pages to decide whether a page-based document has
     * a usable native text layer. This only reads text layers; no OCR is run.
     * Used once when a book is opened so the UI can offer to build the OCR
     * text layer that AI, search and selection share.
     */
    suspend fun isScanned(document: ReaderDocument): Boolean = withContext(Dispatchers.IO) {
        val pages = when (document) {
            is ReaderDocument.Pdf, is ReaderDocument.Djvu -> document.pageCount
            else -> return@withContext false
        }
        if (pages <= 0) return@withContext false
        val sampleSize = minOf(5, pages)
        val sample = (0 until sampleSize).map { index ->
            ((index + 0.5) * pages / sampleSize).toInt().coerceIn(0, pages - 1)
        }.distinct()
        if (sample.isEmpty()) return@withContext false
        val blank = sample.count { extractDirect(document, 0, it).isBlank() }
        blank * 2 >= sample.size
    }

    /**
     * Text used by interactive search: the real text layer first, then an
     * already-built OCR sidecar. This never renders or recognizes a page.
     */
    suspend fun extractSearchText(document: ReaderDocument, pageIndex: Int): String =
        withContext(Dispatchers.IO) {
            val direct = extractDirect(document, 0, pageIndex)
            if (direct.isNotBlank()) direct else cachedOcrText(document, pageIndex)
        }

    /** Reads a previously built OCR sidecar without starting OCR. */
    suspend fun cachedOcrText(document: ReaderDocument, pageIndex: Int): String =
        withContext(Dispatchers.IO) {
            val key = ocrCacheKey(document, pageIndex) ?: return@withContext ""
            ocrCache[key]?.let { return@withContext it }
            val cached = OcrTextCache.readPage(key)?.text.orEmpty()
            if (cached.isNotBlank()) { if (ocrCache.size >= 24) ocrCache.clear(); ocrCache[key] = cached }
            cached
        }

    /** Blocking sidecar word-box read for the custom reader views. */
    fun cachedOcrWordsForPath(path: String, pageIndex: Int): List<OcrWord> =
        OcrTextCache.readPage(fileKey("ocr", path, pageIndex))?.words.orEmpty()

    /** Stores word boxes produced directly by a reader view's own OCR pass. */
    fun storeOcrWordsForPath(
        path: String,
        pageIndex: Int,
        text: String,
        words: List<OcrWord>,
    ) {
        OcrTextCache.writePage(fileKey("ocr", path, pageIndex), OcrPageResult(text, words))
    }

    /**
     * Builds one page of the reusable OCR text layer. Scanned pages are
     * rendered at a lower index resolution and recognized once, then stored in
     * [OcrTextCache] for all later searches.
     */
    suspend fun ensureOcrText(document: ReaderDocument, pageIndex: Int): String =
        withContext(Dispatchers.IO) {
            val key = ocrCacheKey(document, pageIndex) ?: return@withContext ""
            ocrCache[key]?.let { return@withContext it }
            OcrTextCache.readPage(key)?.let { cached ->
                if (ocrCache.size >= 24) ocrCache.clear(); ocrCache[key] = cached.text
                return@withContext cached.text
            }
            // Pages with a native text layer do not need an OCR sidecar.
            if (extractDirect(document, 0, pageIndex).isNotBlank()) return@withContext ""

            val result = runCatching {
                val bitmap = OcrPageRenderer.render(document, pageIndex, forIndex = true)
                    ?: return@runCatching OcrPageResult("", emptyList())
                try {
                    OcrEngine.recognizeWords(bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }.getOrDefault(OcrPageResult("", emptyList()))
            val text = result.text.trim()
            if (text.isNotBlank()) {
                if (ocrCache.size >= 24) ocrCache.clear(); ocrCache[key] = text
                OcrTextCache.writePage(key, result.copy(text = text))
            }
            text
        }

    /**
     * Word boxes for [pageIndex] from OCR, even when the page also exposes a
     * native text layer. Selection uses this when the native layer has text
     * but no usable word rectangles, so a broken/partial DjVu text chunk can
     * still become selectable.
     */
    suspend fun ensureOcrWords(document: ReaderDocument, pageIndex: Int): List<OcrWord> =
        withContext(Dispatchers.IO) {
            val key = ocrCacheKey(document, pageIndex) ?: return@withContext emptyList()
            OcrTextCache.readPage(key)?.words?.takeIf { it.isNotEmpty() }?.let {
                return@withContext it
            }
            val result = runCatching {
                val bitmap = OcrPageRenderer.render(document, pageIndex, forIndex = true)
                    ?: return@runCatching OcrPageResult("", emptyList())
                try {
                    OcrEngine.recognizeWords(bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }.getOrDefault(OcrPageResult("", emptyList()))
            if (result.words.isNotEmpty()) {
                OcrTextCache.writePage(key, result.copy(text = result.text.trim()))
            }
            result.words
        }

    private suspend fun ocrText(document: ReaderDocument, pageIndex: Int): String =
        ensureOcrText(document, pageIndex)

    private fun textCacheKey(document: ReaderDocument, pageIndex: Int): String? =
        pageKey("text", document, pageIndex)

    private fun ocrCacheKey(document: ReaderDocument, pageIndex: Int): String? =
        pageKey("ocr", document, pageIndex)

    private fun pageKey(prefix: String, document: ReaderDocument, pageIndex: Int): String? =
        when (document) {
            is ReaderDocument.Pdf -> fileKey(prefix, document.filePath, pageIndex)
            is ReaderDocument.Djvu -> fileKey(prefix, document.filePath, pageIndex)
            is ReaderDocument.Comic ->
                document.imagePaths.getOrNull(pageIndex)?.let { fileKey(prefix, it, pageIndex) }
            else -> null
        }

    private fun fileKey(prefix: String, path: String, pageIndex: Int): String {
        val file = File(path)
        return "$prefix|$path|${file.lastModified()}|$pageIndex"
    }

    private fun extractEpub(document: ReaderDocument.Epub, chapterIndex: Int): String {
        val dir = File(document.extractedDir)
        val ordered = listOfNotNull(
            document.spine.getOrNull(chapterIndex),
            document.spine.firstOrNull(),
        ).distinct()
        return ordered.mapNotNull { path ->
            runCatching {
                resolveEpubFile(dir, path)?.let(::htmlBlockText)
            }.getOrNull()
        }.filter { it.isNotBlank() }.joinToString("\n\n")
    }

    /** All EPUB spine documents as plain text, in reading order. */
    suspend fun extractEpubChapters(document: ReaderDocument.Epub): List<String> =
        withContext(Dispatchers.IO) {
            document.spine.mapIndexed { index, _ -> extractEpubChapter(document, index) }
        }

    /** One EPUB spine document as plain text, with path/encoding fallbacks. */
    fun extractEpubChapter(document: ReaderDocument.Epub, chapterIndex: Int): String {
        val path = document.spine.getOrNull(chapterIndex) ?: return ""
        val file = resolveEpubFile(File(document.extractedDir), path) ?: return ""
        return htmlBlockText(file)
    }

    /** Block-aware extraction so translation and OCR keep paragraph boundaries. */
    private fun htmlBlockText(file: File): String {
        val doc = Jsoup.parse(file, "UTF-8")
        doc.select("script, style, head, nav, footer").remove()
        val body = doc.body() ?: return ""
        // Keep the deepest block that carries text. The old parent-based filter
        // dropped every <p> nested inside a <div>, which is exactly how most
        // converted DjVu/EPUB XHTML is structured, so translation saw no text.
        val blockTags = setOf(
            "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "blockquote", "pre", "section", "article", "td", "th", "figcaption",
        )
        val leafBlocks = body.select(blockTags.joinToString(","))
            .filter { element ->
                element.children().none { child ->
                    child.tagName() in blockTags && child.text().isNotBlank()
                }
            }
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
        val text = if (leafBlocks.isNotEmpty()) {
            leafBlocks.joinToString("\n\n")
        } else {
            // Image-only or plain-text spine entries still get their raw text
            // (an image-only chapter legitimately returns an empty string).
            body.text().trim()
        }
        return text
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun resolveEpubFile(dir: File, spinePath: String): File? {
        val clean = runCatching { URLDecoder.decode(spinePath, "UTF-8") }
            .getOrDefault(spinePath)
            .substringBefore('#')
            .substringBefore('?')
            .trimStart('/')
        if (clean.isBlank()) return null

        val direct = File(dir, clean)
        if (direct.isFile()) return direct

        val name = clean.substringAfterLast('/')
        if (name.isBlank()) return null
        return runCatching {
            dir.walkTopDown().firstOrNull { it.isFile && it.name == name }
        }.getOrNull()
    }

    private fun extractPdf(path: String, pageIndex: Int): String? =
        runCatching { PdfKiteRuntime.text(path, pageIndex) }.getOrNull()

    private fun extractDjvu(path: String, pageIndex: Int): String? = DjvuNative.withLock {
        val stream = FileInputStream(path)
        var document: DjvuLibre? = null
        try {
            document = DjvuLibre(stream.fd)
            val count = document.getPagesCount().coerceAtLeast(1)
            val page = pageIndex.coerceIn(0, count - 1)
            val text = document.getText(page, DjvuLibre.ZONE_PAGE)
            text?.text?.filter { it.isNotBlank() }?.joinToString("\n")
        } catch (e: Exception) {
            null
        } finally {
            runCatching { document?.close() }
            runCatching { stream.close() }
        }
    }

    private const val DIRECT_CACHE_LIMIT = 2000
}
