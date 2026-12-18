package com.citigen.reader.data.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.translation.BookSegment
import com.citigen.reader.data.translation.BookSegmentExtractor
import com.citigen.reader.data.translation.EpubSegmentWalker
import com.citigen.reader.data.translation.SegmentKind
import com.citigen.reader.reader.DjvuBitmapRenderer
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.ReaderDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Turns translated segments into a real EPUB 3.
 *
 * Reflowable output keeps the original page (or EPUB spine) order, and the
 * bilingual mode pairs every translated block with its source text.
 * Fixed-layout output renders the original page image and lays the translated
 * text over it, one pre-paginated XHTML file per page.
 */
object TranslatedEpubBuilder {

    suspend fun build(
        book: Book,
        document: ReaderDocument,
        segments: List<BookSegment>,
        translations: Map<String, String>,
        mode: String,
        language: String,
        output: File,
        onProgress: suspend (Int, Int) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        when {
            mode == TranslationJob.MODE_FIXED_LAYOUT ->
                buildFixedLayout(book, document, segments, translations, language, output, onProgress)

            document is ReaderDocument.Epub ->
                buildFromEpubSource(book, document, translations, mode, language, output)

            else ->
                buildReflowable(book, document, segments, translations, mode, language, output)
        }
        output
    }

    /** The original EPUB keeps its markup, CSS and images; only text changes. */
    private fun buildFromEpubSource(
        book: Book,
        document: ReaderDocument.Epub,
        translations: Map<String, String>,
        mode: String,
        language: String,
        output: File,
    ) {
        val dir = File(document.extractedDir)
        if (!dir.isDirectory) error("The EPUB source files are missing.")
        val replacements = HashMap<String, ByteArray>()

        document.spine.forEachIndexed { spineIndex, spinePath ->
            val file = BookSegmentExtractor.resolveEpubFile(dir, spinePath) ?: return@forEachIndexed
            val relative = runCatching { file.relativeTo(dir).invariantSeparatorsPath }
                .getOrDefault(file.name)
            val doc = runCatching { Jsoup.parse(file, "UTF-8") }.getOrNull()
                ?: return@forEachIndexed
            val blocks = EpubSegmentWalker.walk(doc, spineIndex + 1, "Chapter ${spineIndex + 1}")
            val byElement = LinkedHashMap<Element, MutableList<Pair<String, String>>>()
            blocks.forEach { block ->
                val translated = translations[block.id] ?: return@forEach
                byElement.getOrPut(block.element) { mutableListOf() }
                    .add(block.text to translated)
                if (mode == TranslationJob.MODE_TRANSLATION_ONLY) {
                    if (block.textNode != null) {
                        block.textNode.text(translated)
                    } else {
                        block.element.text(translated)
                    }
                }
            }
            if (mode == TranslationJob.MODE_BILINGUAL) {
                byElement.forEach { (element, pairs) ->
                    val translatedText = pairs.joinToString(" ") { it.second }
                    if (translatedText.isBlank()) return@forEach
                    if (element.normalName() == "td" || element.normalName() == "th") {
                        // A cloned table cell would add a column, so put the
                        // translation inside the cell instead.
                        element.appendElement("div")
                            .addClass("translated-text")
                            .text(translatedText)
                    } else {
                        val clone = element.clone()
                        clone.text(translatedText)
                        clone.addClass("translated-text")
                        element.after(clone)
                    }
                }
            }
            injectCss(doc)
            doc.outputSettings().syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
            replacements[relative] = doc.outerHtml().toByteArray(Charsets.UTF_8)
        }

        dir.walkTopDown().firstOrNull { it.isFile && it.extension.equals("opf", true) }?.let { opf ->
            val relative = runCatching { opf.relativeTo(dir).invariantSeparatorsPath }.getOrDefault(opf.name)
            replacements[relative] = retitleOpf(
                opf.readText(),
                "${book.title} (Translated)",
                language,
            ).toByteArray(Charsets.UTF_8)
        }

        zipDirectory(dir, output, replacements)
    }

    private fun injectCss(doc: Document) {
        val head = doc.head() ?: return
        head.appendElement("style").apply {
            append(
                ".translated-text { border-left: 3px solid #999; padding-left: .6em; " +
                    "color: #444; font-style: italic; }\n",
            )
        }
    }

    private fun retitleOpf(opf: String, title: String, language: String): String {
        var result = opf
        result = result.replaceFirst(
            Regex("<dc:title(\\s[^>]*)?>.*?</dc:title>", RegexOption.DOT_MATCHES_ALL),
            "<dc:title>${xmlEscape(title)}</dc:title>",
        )
        result = result.replaceFirst(
            Regex("<dc:language(\\s[^>]*)?>.*?</dc:language>", RegexOption.DOT_MATCHES_ALL),
            "<dc:language>$language</dc:language>",
        )
        return result
    }

    /** One chapter per original page, so the EPUB TOC is the page TOC. */
    private fun buildReflowable(
        book: Book,
        document: ReaderDocument,
        segments: List<BookSegment>,
        translations: Map<String, String>,
        mode: String,
        language: String,
        output: File,
    ) {
        val groups = LinkedHashMap<Int, MutableList<BookSegment>>()
        segments.forEach { segment -> groups.getOrPut(segment.pageIndex) { mutableListOf() }.add(segment) }

        val chapters = groups.entries.map { (page, pageSegments) ->
            val title = pageSegments.firstOrNull()?.chapterTitle ?: "Page $page"
            EpubChapter(
                title = title,
                blocks = buildList {
                    add(EpubBlock.Heading(title, 2))
                    pageSegments.forEach { segment ->
                        val translated = translations[segment.id] ?: segment.text
                        if (segment.kind == SegmentKind.HEADING) {
                            add(EpubBlock.Heading(translated, 3))
                        } else {
                            add(EpubBlock.Paragraph(translated))
                        }
                        if (mode == TranslationJob.MODE_BILINGUAL) {
                            add(EpubBlock.Original(segment.text))
                        }
                    }
                },
            )
        }
        require(chapters.isNotEmpty()) { "No readable text was found." }
        EpubWriter.write(
            target = output,
            metadata = EpubMetadata(
                title = "${book.title} (Translated)",
                author = book.author,
                language = language,
            ),
            chapters = chapters,
        )
    }

    /**
     * Page image plus translated text overlay. The image keeps the exact
     * original page; the text box shrinks its font to fit the translation.
     */
    private suspend fun buildFixedLayout(
        book: Book,
        document: ReaderDocument,
        segments: List<BookSegment>,
        translations: Map<String, String>,
        language: String,
        output: File,
        onProgress: suspend (Int, Int) -> Unit,
    ) {
        val total = document.pageCount
        require(total > 0) { "This document has no pages." }
        require(
            document is ReaderDocument.Pdf ||
                document is ReaderDocument.Djvu ||
                document is ReaderDocument.Comic,
        ) { "Fixed layout needs page images, which are only available for PDF, DjVu and comics." }

        val translationsByPage = segments.groupBy { it.pageIndex }
        val workDir = File(output.parentFile, "fixed-${UUID.randomUUID()}")
        val oebps = File(workDir, "OEBPS")
        val images = File(oebps, "images").apply { mkdirs() }
        val pageNames = mutableListOf<String>()

        for (page in 0 until total) {
            val bitmap = renderPage(document, page) ?: continue
            val width = bitmap.width
            val height = bitmap.height
            val name = "page-${(page + 1).toString().padStart(4, '0')}"
            File(images, "$name.jpg").outputStream().use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream)
            }
            val overlayText = translationsByPage[page + 1]
                ?.joinToString("\n\n") { translations[it.id] ?: it.text }
                .orEmpty()
            writeFixedPage(
                target = File(oebps, "$name.xhtml"),
                imageName = name,
                width = width,
                height = height,
                pageNumber = page + 1,
                overlayText = overlayText,
                language = language,
            )
            bitmap.recycle()
            pageNames += name
            onProgress(page + 1, total)
        }
        require(pageNames.isNotEmpty()) { "No page images could be rendered." }

        writeFixedPackage(workDir, oebps, pageNames, book, language)
        zipDirectory(workDir, output, emptyMap())
        workDir.deleteRecursively()
    }

    private fun renderPage(document: ReaderDocument, page: Int): Bitmap? = runCatching {
        when (document) {
            is ReaderDocument.Pdf ->
                PdfKiteRuntime.renderBitmap(document.filePath, page, dpi = 150)

            is ReaderDocument.Djvu ->
                DjvuBitmapRenderer.render(File(document.filePath), page, maxDimension = 1600)

            is ReaderDocument.Comic ->
                document.imagePaths.getOrNull(page)?.let { path ->
                    BitmapFactory.decodeFile(path)
                }

            else -> null
        }
    }.getOrNull()

    private fun writeFixedPage(
        target: File,
        imageName: String,
        width: Int,
        height: Int,
        pageNumber: Int,
        overlayText: String,
        language: String,
    ) {
        val fontSize = when {
            overlayText.length > 2400 -> (width / 60f).coerceAtLeast(9f)
            overlayText.length > 1200 -> (width / 48f).coerceAtLeast(10f)
            overlayText.length > 500 -> (width / 38f).coerceAtLeast(11f)
            else -> (width / 30f).coerceAtLeast(12f)
        }
        target.writeText(
            buildString {
                append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n")
                append("<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"").append(language)
                    .append("\" lang=\"").append(language).append("\">\n<head>\n")
                append("<title>Page ").append(pageNumber).append("</title>\n")
                append("<meta name=\"viewport\" content=\"width=").append(width)
                    .append(", height=").append(height).append("\"/>\n")
                append("<style>\n")
                append("html, body { margin: 0; padding: 0; }\n")
                append(".page { position: relative; width: ").append(width).append("px; height: ")
                    .append(height).append("px; overflow: hidden; }\n")
                append(".page img { position: absolute; left: 0; top: 0; width: ").append(width)
                    .append("px; height: ").append(height).append("px; }\n")
                append(".tr { position: absolute; left: 3%; right: 3%; bottom: 3%; ")
                    .append("max-height: 46%; overflow: hidden; background: rgba(255,255,255,0.92); ")
                    .append("color: #111; border-radius: 6px; padding: 8px 10px; ")
                    .append("font-family: sans-serif; font-size: ").append(fontSize)
                    .append("px; line-height: 1.35; }\n")
                append("</style>\n</head>\n<body>\n")
                append("<div class=\"page\">\n")
                append("<img src=\"images/").append(imageName).append(".jpg\" alt=\"Page ")
                    .append(pageNumber).append("\"/>\n")
                if (overlayText.isNotBlank()) {
                    append("<div class=\"tr\">").append(xmlEscape(overlayText)).append("</div>\n")
                }
                append("</div>\n</body>\n</html>\n")
            },
        )
    }

    private fun writeFixedPackage(
        workDir: File,
        oebps: File,
        pages: List<String>,
        book: Book,
        language: String,
    ) {
        File(workDir, "META-INF").mkdirs()
        File(workDir, "META-INF/container.xml").writeText(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n" +
                "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" " +
                "media-type=\"application/oebps-package+xml\"/></rootfiles></container>",
        )
        File(workDir, "mimetype").writeText("application/epub+zip")

        val bookId = "urn:uuid:${UUID.randomUUID()}"
        val opf = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" ")
                .append("unique-identifier=\"bookid\" xml:lang=\"").append(language).append("\">\n")
            append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
            append("<dc:identifier id=\"bookid\">").append(bookId).append("</dc:identifier>\n")
            append("<dc:title>").append(xmlEscape("${book.title} (Translated)")).append("</dc:title>\n")
            book.author?.takeIf { it.isNotBlank() }?.let {
                append("<dc:creator>").append(xmlEscape(it)).append("</dc:creator>\n")
            }
            append("<dc:language>").append(language).append("</dc:language>\n")
            append("<meta property=\"dcterms:modified\">")
                .append(java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date()))
                .append("</meta>\n")
            append("<meta property=\"rendition:layout\">pre-paginated</meta>\n")
            append("<meta property=\"rendition:orientation\">auto</meta>\n")
            append("<meta property=\"rendition:spread\">auto</meta>\n")
            append("</metadata>\n<manifest>\n")
            append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
            pages.forEachIndexed { index, name ->
                append("<item id=\"page").append(index + 1).append("\" href=\"").append(name)
                    .append(".xhtml\" media-type=\"application/xhtml+xml\"/>\n")
                append("<item id=\"img").append(index + 1).append("\" href=\"images/").append(name)
                    .append(".jpg\" media-type=\"image/jpeg\"/>\n")
            }
            append("</manifest>\n<spine>\n")
            pages.indices.forEach { index ->
                append("<itemref idref=\"page").append(index + 1).append("\"/>\n")
            }
            append("</spine>\n</package>")
        }
        File(oebps, "content.opf").writeText(opf)

        val nav = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\" ")
                append("xmlns:epub=\"http://www.idpf.org/2007/ops\" xml:lang=\"").append(language)
                .append("\" lang=\"").append(language).append("\">\n")
            append("<head><title>Pages</title></head>\n<body>\n")
            append("<nav epub:type=\"toc\" id=\"toc\"><h1>Pages</h1><ol>\n")
            pages.forEachIndexed { index, name ->
                append("<li><a href=\"").append(name).append(".xhtml\">Page ")
                    .append(index + 1).append("</a></li>\n")
            }
            append("</ol></nav>\n</body>\n</html>")
        }
        File(oebps, "nav.xhtml").writeText(nav)
    }

    /** Zips a directory, honoring replaced file contents. mimetype is written first. */
    private fun zipDirectory(dir: File, output: File, replacements: Map<String, ByteArray>) {
        output.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { zip ->
            val mimetype = (replacements["mimetype"]
                ?: File(dir, "mimetype").takeIf { it.isFile }?.readBytes()
                ?: "application/epub+zip".toByteArray(Charsets.US_ASCII))
            zip.putNextEntry(
                ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mimetype.size.toLong()
                    compressedSize = mimetype.size.toLong()
                    crc = CRC32().apply { update(mimetype) }.value
                },
            )
            zip.write(mimetype)
            zip.closeEntry()

            val files = dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.toList()
            val existing = files.map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
            files.forEach { file ->
                val relative = file.relativeTo(dir).invariantSeparatorsPath
                if (relative == "mimetype") return@forEach
                val data = replacements[relative] ?: file.readBytes()
                zip.putNextEntry(ZipEntry(relative))
                zip.write(data)
                zip.closeEntry()
            }
            // Transformed spine files always exist on disk, but keep this for safety.
            replacements.filterKeys { it !in existing && it != "mimetype" }.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
    }

    private fun xmlEscape(value: String): String = buildString {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
