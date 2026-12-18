package com.citigen.reader.data.export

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
        val chapters = when (document) {
            is ReaderDocument.Textual -> textualChapters(document)
            else -> pagedChapters(document, wantsImages, images, onProgress)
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
                PageThumbnails.exportPageJpeg(book, asset.pageNumber - 1)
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
    private suspend fun pagedChapters(
        document: ReaderDocument,
        includePageImages: Boolean,
        images: MutableList<EpubImageAsset>,
        onProgress: suspend (Int, Int) -> Unit,
    ): List<EpubChapter> {
        val total = document.pageCount
        val chapters = mutableListOf<EpubChapter>()
        var blocks = mutableListOf<EpubBlock>()
        var chapterStart = 1

        for (page in 0 until total) {
            onProgress(page + 1, total)
            blocks += EpubBlock.PageBreak(page + 1)
            if (includePageImages) {
                val href = "page-${page + 1}.jpg"
                images += EpubImageAsset(href = href, pageNumber = page + 1)
                blocks += EpubBlock.PageImage(href = href, pageNumber = page + 1)
            }
            blocks += pageBlocks(document, page)
            val end = page + 1
            if (end % PAGES_PER_CHAPTER == 0 || end == total) {
                if (blocks.any { it !is EpubBlock.PageBreak }) {
                    chapters += EpubChapter(
                        title = if (total > PAGES_PER_CHAPTER) "Pages $chapterStart–$end" else null,
                        blocks = blocks,
                    )
                }
                blocks = mutableListOf()
                chapterStart = end + 1
            }
        }
        return chapters
    }

    private suspend fun pageBlocks(document: ReaderDocument, page: Int): List<EpubBlock> {
        // Native PDF text with word boxes makes far better paragraphs than
        // the plain text layer, which only has line breaks.
        if (document is ReaderDocument.Pdf) {
            val nativeWords = withContext(Dispatchers.IO) {
                runCatching { PdfKiteRuntime.textWords(document.filePath, page) }
                    .getOrDefault(emptyList())
            }
            if (nativeWords.isNotEmpty()) return paragraphsFromWords(nativeWords)
        }

        val direct = TextExtractor.extractDirect(document, 0, page)
        if (direct.isNotBlank()) return paragraphsFromPlainText(direct)

        val words = when (document) {
            is ReaderDocument.Djvu ->
                DjvuTextWords.words(document.filePath, page)
                    .ifEmpty { TextExtractor.ensureOcrWords(document, page) }
            else -> TextExtractor.ensureOcrWords(document, page)
        }
        if (words.isNotEmpty()) return paragraphsFromWords(words)
        return paragraphsFromPlainText(TextExtractor.cachedOcrText(document, page))
    }

    private companion object {
        const val PAGES_PER_CHAPTER = 10
    }
}
