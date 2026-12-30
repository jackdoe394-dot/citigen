package com.citigen.reader.data.export

import com.citigen.reader.reader.OcrWord
import com.citigen.reader.ocr.quality.*
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A block written into one EPUB chapter. */
sealed interface EpubBlock {
    data class Heading(val text: String, val level: Int = 2) : EpubBlock
    data class Paragraph(val text: String) : EpubBlock
    data class PageBreak(val pageNumber: Int) : EpubBlock

    /** A rendered source page picture placed before its reflowed text. */
    data class PageImage(val href: String, val pageNumber: Int) : EpubBlock

    /** The source-language text shown under a translation in bilingual mode. */
    data class Original(val text: String) : EpubBlock
    data class RichParagraph(val html: String) : EpubBlock
}

data class EpubChapter(val title: String?, val blocks: List<EpubBlock>)

/** An image entry written into the EPUB package. */
data class EpubImageAsset(
    val href: String,
    val pageNumber: Int,
    val mediaType: String = "image/jpeg",
)

data class EpubMetadata(
    val title: String,
    val author: String? = null,
    val language: String = "en",
)

// ---------------------------------------------------------------------------
// Text → paragraphs
// ---------------------------------------------------------------------------

private val SENTENCE_END = Regex("""[.!?:;…"”’)\]]\s*$""")
private val LIST_START = Regex("""^\s*(\d{1,2}[.)]|[a-zA-Z][.)]|[-•*–—])\s+""")

/** Plain text (PDF text layer, already-chaptered text) → paragraphs. */
fun paragraphsFromPlainText(raw: String): List<EpubBlock> {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n')
    val blocks = mutableListOf<EpubBlock>()
    val buffer = StringBuilder()

    fun flush() {
        val value = buffer.toString().trim()
        buffer.setLength(0)
        if (value.isNotBlank()) blocks += EpubBlock.Paragraph(value)
    }

    for (line in text.lines()) {
        if (line.isBlank()) {
            flush()
            continue
        }
        if (buffer.isNotEmpty()) {
            if (buffer.last() == '-') {
                // Hyphenated word split across lines.
                buffer.setLength(buffer.length - 1)
                buffer.append(line.trim())
            } else {
                buffer.append(' ').append(line.trim())
            }
        } else {
            buffer.append(line.trim())
        }
    }
    flush()
    return blocks
}

/**
 * OCR or text-layer words (normalized boxes) → paragraphs.
 *
 * Words are grouped into lines by vertical overlap, then lines are merged
 * into paragraphs unless the gap, indentation, a list marker or a finished
 * sentence with an uppercase next line says a new paragraph starts. A lone
 * line much taller than the page's median line becomes a heading.
 */
fun paragraphsFromWords(words: List<OcrWord>): List<EpubBlock> {
    val clean = words.filter {
        it.text.isNotBlank() && it.right > it.left && it.bottom > it.top
    }
    if (clean.isEmpty()) return emptyList()

    val heights = clean.map { it.bottom - it.top }.filter { it > 0f }.sorted()
    val lineHeight = heights.getOrNull(heights.size / 2) ?: 0.02f
    if (lineHeight <= 0f) return emptyList()

    // Group into lines: consecutive (top-sorted) words that overlap vertically.
    val lines = mutableListOf<MutableList<OcrWord>>()
    for (word in clean.sortedWith(compareBy({ it.top }, { it.left }))) {
        val line = lines.lastOrNull()
        if (line != null && verticalOverlap(word, line) >= 0.5f * (word.bottom - word.top)) {
            line.add(word)
        } else {
            lines.add(mutableListOf(word))
        }
    }
    val ordered = lines
        .map { line -> line.sortedBy { it.left } }
        .sortedBy { line -> line.minOf { it.top } }
        .filter { line -> line.any { it.text.isNotBlank() } }
    if (ordered.isEmpty()) return emptyList()

    val pageLeft = ordered.minOf { line -> line.minOf { it.left } }
    val result = mutableListOf<EpubBlock>()
    var paragraph = StringBuilder()
    var linesInParagraph = 0
    var tallestWord = 0f
    var previousText = ""
    var previousBottom = 0f

    fun flush() {
        val value = paragraph.toString().trim()
        if (value.isNotBlank()) {
            val isHeading = linesInParagraph == 1 &&
                tallestWord > lineHeight * 1.45f &&
                value.length <= 90
            result += if (isHeading) EpubBlock.Heading(value) else EpubBlock.Paragraph(value)
        }
        paragraph = StringBuilder()
        linesInParagraph = 0
        tallestWord = 0f
    }

    for (line in ordered) {
        val text = line.joinToString(" ") { it.text.trim() }.trim()
        if (text.isEmpty()) continue
        val top = line.minOf { it.top }
        val bottom = line.maxOf { it.bottom }
        val indent = line.minOf { it.left } - pageLeft
        val gap = top - previousBottom
        val newParagraph = paragraph.isEmpty() ||
            gap > lineHeight * 1.8f ||
            (linesInParagraph > 0 && indent > lineHeight * 1.5f) ||
            LIST_START.containsMatchIn(text) ||
            (SENTENCE_END.containsMatchIn(previousText) && text.first().isUpperCase())

        if (newParagraph) {
            flush()
            paragraph.append(text)
        } else if (paragraph.last() == '-') {
            paragraph.setLength(paragraph.length - 1)
            paragraph.append(text)
        } else {
            paragraph.append(' ').append(text)
        }
        linesInParagraph++
        tallestWord = maxOf(tallestWord, line.maxOf { it.bottom - it.top })
        previousText = text
        previousBottom = bottom
    }
    flush()
    return result
}

fun paragraphsFromDecisions(ds: List<TokenDecision>, ph: Set<String> = emptySet()): List<EpubBlock> {
  val cl = ds.filter { it.outputText.isNotBlank() && it.token.box.width > 0f && it.token.box.height > 0f }; if (cl.isEmpty()) return emptyList()
  val hs = cl.map { it.token.box.height }.sorted(); val lh = hs[hs.size / 2]; if (lh <= 0f) return emptyList()
  val ls = mutableListOf<MutableList<TokenDecision>>()
  for (d in cl.sortedWith(compareBy({ it.token.box.top }, { it.token.box.left }))) { val l = ls.lastOrNull(); val ov = if (l != null) minOf(d.token.box.bottom, l.minOf { it.token.box.bottom }) - maxOf(d.token.box.top, l.minOf { it.token.box.top }) else -1f; if (l != null && ov >= 0.5f * d.token.box.height) l.add(d) else ls.add(mutableListOf(d)) }
  val ord = ls.map { it.sortedBy { d -> d.token.box.left } }.sortedBy { it.minOf { d -> d.token.box.top } }; val pL = ord.minOf { it.minOf { d -> d.token.box.left } }
  val out = mutableListOf<EpubBlock>(); var cur = mutableListOf<List<TokenDecision>>(); var pTx = ""; var pB = 0f; var tl = 0f
  fun rL(l: List<TokenDecision>, sh: Boolean): String { return l.mapIndexed { i, d -> val dd = if (sh && i == l.lastIndex) d.copy(outputText = d.outputText.trimEnd().dropLast(1)) else d; val hf = "patch-p${d.token.pageIndex + 1}-${d.token.id}.jpg"; HonestPatchRenderer.renderTokenHtml(dd, if (d.kind == DecisionKind.FLAG_HONEST_PATCH && hf in ph) "images/$hf" else null) }.joinToString(" ") }
  fun flush() { if (cur.isEmpty()) return; val r = cur.any { l -> l.any { it.kind != DecisionKind.KEEP } }; val pl = StringBuilder(); val ht = StringBuilder(); var pH = false; for (i in cur.indices) { val l = cur[i]; val tx = l.joinToString(" ") { it.outputText.trim() }.trim(); val hy = i < cur.lastIndex && l.last().kind == DecisionKind.KEEP && tx.length > 1 && tx.endsWith("-"); if (i > 0 && !pH) { pl.append(' '); ht.append(' ') }; pl.append(if (hy) tx.dropLast(1) else tx); if (r) ht.append(rL(l, hy)); pH = hy }; val v = pl.toString().trim(); if (v.isNotEmpty()) out += if (!r && cur.size == 1 && tl > lh * 1.45f && v.length <= 90) EpubBlock.Heading(v) else if (r) EpubBlock.RichParagraph(ht.toString().trim()) else EpubBlock.Paragraph(v); cur = mutableListOf(); tl = 0f }
  for (l in ord) { val tx = l.joinToString(" ") { it.outputText.trim() }.trim(); if (tx.isEmpty()) continue; val tp = l.minOf { it.token.box.top }; val bt = l.maxOf { it.token.box.bottom }; if (cur.isEmpty() || tp - pB > lh * 1.8f || (cur.isNotEmpty() && l.minOf { it.token.box.left } - pL > lh * 1.5f) || LIST_START.containsMatchIn(tx) || (SENTENCE_END.containsMatchIn(pTx) && tx.first().isUpperCase())) flush(); cur.add(l); tl = maxOf(tl, l.maxOf { it.token.box.height }); pTx = tx; pB = bt }
  flush(); return out
}

private fun verticalOverlap(word: OcrWord, line: List<OcrWord>): Float {
    val top = maxOf(word.top, line.minOf { it.top })
    val bottom = minOf(word.bottom, line.maxOf { it.bottom })
    return bottom - top
}

// ---------------------------------------------------------------------------
// EPUB 3 writer
// ---------------------------------------------------------------------------

object EpubWriter {
    /**
     * [imageProvider] is called lazily while the zip is written, so a converter
     * can render one page picture at a time instead of buffering the book.
     * Assets that cannot be produced are simply left out of the package.
     */
    fun write(
        target: File,
        metadata: EpubMetadata,
        chapters: List<EpubChapter>,
        images: List<EpubImageAsset> = emptyList(),
        imageProvider: ((EpubImageAsset) -> ByteArray?)? = null,
    ) {
        val bookId = "urn:uuid:${UUID.randomUUID()}"
        val modified = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date())

        // Render page pictures to a temporary folder first so the manifest only
        // lists images that really made it into the package. Only one bitmap is
        // alive at a time, which keeps memory flat for long scanned books.
        val tempDir = File(target.parentFile, ".epub-images-${UUID.randomUUID()}")
        val prepared = LinkedHashMap<EpubImageAsset, File>()
        try {
            if (imageProvider != null && images.isNotEmpty()) {
                tempDir.mkdirs()
                images.forEach { asset ->
                    val bytes = runCatching { imageProvider(asset) }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val file = File(tempDir, asset.href)
                        file.writeBytes(bytes)
                        prepared[asset] = file
                    }
                }
            }
            val availableHrefs = prepared.keys.map { it.href }.toSet()

            ZipOutputStream(BufferedOutputStream(FileOutputStream(target))).use { zip ->
                // The mimetype entry must be first and uncompressed.
                val mimetype = "application/epub+zip".toByteArray(Charsets.US_ASCII)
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

                zip.entry("META-INF/container.xml", CONTAINER_XML)
                zip.entry("OEBPS/style.css", CSS)
                zip.entry("OEBPS/content.opf", opf(metadata, bookId, modified, chapters, prepared.keys))
                zip.entry("OEBPS/nav.xhtml", nav(metadata, chapters))
                chapters.forEachIndexed { index, chapter ->
                    zip.entry(
                        "OEBPS/chapter${index + 1}.xhtml",
                        chapterXhtml(metadata, chapter, index + 1, availableHrefs),
                    )
                }
                prepared.forEach { (asset, file) ->
                    zip.putNextEntry(ZipEntry("OEBPS/images/${asset.href}"))
                    file.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun ZipOutputStream.entry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun opf(
        metadata: EpubMetadata,
        bookId: String,
        modified: String,
        chapters: List<EpubChapter>,
        images: Collection<EpubImageAsset> = emptyList(),
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" ")
        append("unique-identifier=\"bookid\" xml:lang=\"").append(xml(metadata.language)).append("\">\n")
        append("<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
        append("<dc:identifier id=\"bookid\">").append(xml(bookId)).append("</dc:identifier>\n")
        append("<dc:title>").append(xml(metadata.title)).append("</dc:title>\n")
        metadata.author?.takeIf { it.isNotBlank() }?.let {
            append("<dc:creator>").append(xml(it)).append("</dc:creator>\n")
        }
        append("<dc:language>").append(xml(metadata.language)).append("</dc:language>\n")
        append("<meta property=\"dcterms:modified\">").append(modified).append("</meta>\n")
        append("</metadata>\n<manifest>\n")
        append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        append("<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>\n")
        chapters.indices.forEach { index ->
            append("<item id=\"chapter").append(index + 1)
                .append("\" href=\"chapter").append(index + 1)
                .append(".xhtml\" media-type=\"application/xhtml+xml\"/>\n")
        }
        images.forEachIndexed { index, image ->
            append("<item id=\"img").append(index + 1)
                .append("\" href=\"images/").append(xml(image.href))
                .append("\" media-type=\"").append(xml(image.mediaType)).append("\"/>\n")
        }
        append("</manifest>\n<spine>\n")
        chapters.indices.forEach { index ->
            append("<itemref idref=\"chapter").append(index + 1).append("\"/>\n")
        }
        append("</spine>\n</package>")
    }

    private fun nav(metadata: EpubMetadata, chapters: List<EpubChapter>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n")
        append("<html xmlns=\"http://www.w3.org/1999/xhtml\" ")
        append("xmlns:epub=\"http://www.idpf.org/2007/ops\" ")
        append("xml:lang=\"").append(xml(metadata.language)).append("\" lang=\"")
        append(xml(metadata.language)).append("\">\n")
        append("<head><title>Contents</title></head>\n<body>\n")
        append("<nav epub:type=\"toc\" id=\"toc\"><h1>Contents</h1><ol>\n")
        chapters.forEachIndexed { index, chapter ->
            append("<li><a href=\"chapter").append(index + 1).append(".xhtml\">")
                .append(xml(chapter.title ?: "${metadata.title} ${index + 1}"))
                .append("</a></li>\n")
        }
        append("</ol></nav>\n</body>\n</html>")
    }

    private fun chapterXhtml(
        metadata: EpubMetadata,
        chapter: EpubChapter,
        number: Int,
        availableImageHrefs: Set<String> = emptySet(),
    ): String =
        buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n")
            append("<html xmlns=\"http://www.w3.org/1999/xhtml\" ")
            append("xmlns:epub=\"http://www.idpf.org/2007/ops\" ")
            append("xml:lang=\"").append(xml(metadata.language)).append("\" lang=\"")
            append(xml(metadata.language)).append("\">\n")
            append("<head><title>")
                .append(xml(chapter.title ?: "${metadata.title} $number"))
                .append("</title>")
            append("<link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/></head>\n<body>\n")
            // The title is used by the nav; real headings are blocks (added by
            // the exporter for text-based chapters), so nothing is duplicated.
            chapter.blocks.forEach { block ->
                when (block) {
                    is EpubBlock.Heading -> {
                        val level = block.level.coerceIn(1, 6)
                        append("<h").append(level).append('>')
                            .append(xml(block.text))
                            .append("</h").append(level).append(">\n")
                    }
                    is EpubBlock.Paragraph ->
                        append("<p>").append(xml(block.text)).append("</p>\n")
                    is EpubBlock.PageBreak ->
                        append("<hr class=\"pagebreak\" epub:type=\"pagebreak\" id=\"page")
                            .append(block.pageNumber)
                            .append("\" title=\"").append(block.pageNumber).append("\"/>\n")
                    is EpubBlock.PageImage -> if (block.href in availableImageHrefs) {
                        append("<figure class=\"pageimage\"><img src=\"images/")
                            .append(xml(block.href))
                            .append("\" alt=\"Page ")
                            .append(block.pageNumber)
                            .append("\"/></figure>\n")
                    }
                    is EpubBlock.Original ->
                        append("<p class=\"original\">").append(xml(block.text)).append("</p>\n")
                    is EpubBlock.RichParagraph ->
                        append("<p>").append(block.html).append("</p>\n")
                }
            }
            append("</body>\n</html>")
        }

    /** Escapes XML and drops characters XML 1.0 cannot represent. */
    private fun xml(value: String): String = buildString {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\t', '\n', '\r' -> append(ch)
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }

    private const val CONTAINER_XML =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n" +
            "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" " +
            "media-type=\"application/oebps-package+xml\"/></rootfiles>\n</container>"

    private const val CSS =
        "body { font-family: serif; line-height: 1.5; margin: 0 1em; }\n" +
            "h1, h2, h3 { margin: 1.2em 0 0.6em; }\n" +
            "p { margin: 0 0 0.8em; text-indent: 1.2em; }\n" +
            "p.original { color: #777; font-style: italic; font-size: 0.9em; border-left: 3px solid #bbb; padding-left: 0.7em; text-indent: 0; }\n" +
            "hr.pagebreak { border: 0; height: 0; margin: 0; visibility: hidden; }\n" +
            "figure.pageimage { margin: 0 0 0.9em; text-align: center; page-break-inside: avoid; }\n" +
            "figure.pageimage img { max-width: 100%; height: auto; }\n" +
            HonestPatchRenderer.HONEST_PATCH_CSS + "\n"
}
