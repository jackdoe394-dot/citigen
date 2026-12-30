package com.citigen.reader.data.export
import com.citigen.reader.ocr.quality.*
import com.citigen.reader.reader.OcrWord

import com.citigen.reader.data.model.Book
import com.citigen.reader.reader.DjvuTextWords
import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.reader.OcrLayerService
import com.citigen.reader.reader.PageThumbnails
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.TextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Phase 1 export: readable text → reflowable EPUB 3.
 *
 * Text is always reflowed; optionally each source page picture is embedded
 * before its text so figures and illustrations are kept. Scanned pages reuse
 * the OCR sidecar cache; if a page has not been recognized yet it is
 * recognized once and cached, so a later run is fast and a failure loses at
 * most the current page.
 */
class BookEpubExporter(private val parsers: DocumentParserRegistry) {
    suspend fun export(
        book: Book,
        outputDir: File,
        language: String = "en",
        prebuildOcr: Boolean = false,
        includePageImages: Boolean = false,
        onOcrProgress: suspend (Int, Int) -> Unit = { _, _ -> },
        onProgress: suspend (Int, Int) -> Unit = { _, _ -> },
    ): Result<File> = runCatching {
        val source = File(book.filePath)
        require(source.isFile) { "The book file is missing." }
        val document = parsers.get(book.format).parse(source, source.name)
        require(document !is ReaderDocument.Epub) { "This book is already an EPUB." }

        // Recognizing the whole text layer first keeps OCR and conversion in a
        // single job: the export below then reads cached words for every page.
        if (prebuildOcr && (document is ReaderDocument.Pdf || document is ReaderDocument.Djvu)) {
            OcrLayerService.buildAndAwait(book.id, document, onOcrProgress)
        }

        val wantsImages = includePageImages &&
            (document is ReaderDocument.Pdf || document is ReaderDocument.Djvu)
        val images = mutableListOf<EpubImageAsset>()
        val pm = HashMap<String, Pair<Int, NormBox>>()
        val chapters = when (document) {
            is ReaderDocument.Textual -> textualChapters(document)
            else -> pagedChapters(document, wantsImages, images, pm, onProgress)
        }
        require(chapters.any { chapter ->
            chapter.blocks.any { it !is EpubBlock.PageBreak && it !is EpubBlock.PageImage }
        }) {
            "No readable text was found. Build the OCR text layer first."
        }

        outputDir.mkdirs()
        val target = File(outputDir, "export-${System.currentTimeMillis()}.epub")
        EpubWriter.write(
            target = target,
            metadata = EpubMetadata(
                title = book.title,
                author = book.author ?: document.author,
                language = language,
            ),
            chapters = chapters,
            images = images,
            imageProvider = { asset ->
                // index is zero-based; asset.pageNumber is one-based.
                pm[asset.href]?.let { (pg, bx) -> OcrQualityPipeline.cropPatchBlocking(document, pg, bx) } ?: PageThumbnails.exportPageJpeg(book, asset.pageNumber - 1)
            },
        )
        target
    }

    /** Text-based books already have chapters; keep them. */
    private fun textualChapters(document: ReaderDocument.Textual): List<EpubChapter> =
        document.chapters.mapNotNull { chapter ->
            val blocks = buildList {
                if (document.chapters.size > 1 && chapter.title.isNotBlank()) {
                    add(EpubBlock.Heading(chapter.title, 2))
                }
                addAll(paragraphsFromPlainText(chapter.plainText))
            }
            if (blocks.isEmpty()) null else EpubChapter(chapter.title, blocks)
        }

    /** Page-based books are grouped so the EPUB does not contain one file per page. */
    private suspend fun pagedChapters(d: ReaderDocument, img: Boolean, imgs: MutableList<EpubImageAsset>, pm: MutableMap<String, Pair<Int, NormBox>>, onP: suspend (Int, Int) -> Unit): List<EpubChapter> {
        val n = d.pageCount; val fb = HashMap<Int, List<EpubBlock>>(); val ocr = LinkedHashMap<Int, List<OcrWord>>()
        for (p in 0 until n) { onP(p + 1, n); pageWords(d, p, fb)?.let { ocr[p] = it } }
        if (ocr.isNotEmpty()) { val a = OcrQualityPipeline.auditForExport(d, ocr); val ph = if (d is ReaderDocument.Pdf || d is ReaderDocument.Djvu || d is ReaderDocument.Comic) { a.patches.forEach { (h, pb) -> pm[h] = pb; imgs += EpubImageAsset(h, pb.first + 1) }; a.patches.keys } else emptySet(); ocr.keys.forEach { fb[it] = paragraphsFromDecisions(a.byPage[it].orEmpty(), ph) } }
        val chs = mutableListOf<EpubChapter>(); var bs = mutableListOf<EpubBlock>(); var cs = 1
        for (p in 0 until n) { bs += EpubBlock.PageBreak(p + 1); if (img) { val h = "page-${p + 1}.jpg"; imgs += EpubImageAsset(h, p + 1); bs += EpubBlock.PageImage(h, p + 1) }; bs += fb[p].orEmpty(); val e = p + 1; if (e % PAGES_PER_CHAPTER == 0 || e == n) { if (bs.any { it !is EpubBlock.PageBreak }) chs += EpubChapter(if (n > PAGES_PER_CHAPTER) "Pages $cs-$e" else null, bs); bs = mutableListOf(); cs = e + 1 } }; return chs }
    private suspend fun pageWords(d: ReaderDocument, p: Int, fb: MutableMap<Int, List<EpubBlock>>): List<OcrWord>? {
        if (d is ReaderDocument.Pdf) { val nw = withContext(Dispatchers.IO) { runCatching { PdfKiteRuntime.textWords(d.filePath, p) }.getOrDefault(emptyList()) }; if (nw.isNotEmpty()) { fb[p] = paragraphsFromWords(nw); return null } }
        val dir = TextExtractor.extractDirect(d, 0, p); if (dir.isNotBlank()) { fb[p] = paragraphsFromPlainText(dir); return null }
        val ws = if (d is ReaderDocument.Djvu) DjvuTextWords.words(d.filePath, p).ifEmpty { TextExtractor.ensureOcrWords(d, p) } else TextExtractor.ensureOcrWords(d, p)
        return if (ws.isNotEmpty()) ws else { fb[p] = paragraphsFromPlainText(TextExtractor.cachedOcrText(d, p)); null } }

    private companion object {
        const val PAGES_PER_CHAPTER = 10
    }
}
