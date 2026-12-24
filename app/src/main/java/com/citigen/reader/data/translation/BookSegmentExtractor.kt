package com.citigen.reader.data.translation

import com.citigen.reader.data.export.EpubBlock
import com.citigen.reader.data.export.paragraphsFromPlainText
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.TextExtractor
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.io.File
import java.net.URLDecoder

enum class SegmentKind { HEADING, PARAGRAPH, TEXT_NODE }

/** One translatable unit with a stable id so a checkpoint can map it back. */
data class BookSegment(
    val id: String,
    val pageIndex: Int,
    val pageLabel: String,
    val chapterTitle: String,
    val kind: SegmentKind,
    val text: String,
)

/**
 * Splits a book into stable, page-labelled translation segments.
 *
 * Ids depend only on the document order, so they can be recomputed on every
 * run and matched against the checkpoint written by an earlier run.
 */
object BookSegmentExtractor {

    suspend fun extract(document: ReaderDocument): List<BookSegment> = when (document) {
        is ReaderDocument.Epub -> epubSegments(document)
        is ReaderDocument.Textual -> textualSegments(document)
        is ReaderDocument.Pdf, is ReaderDocument.Djvu -> pagedSegments(document)
        is ReaderDocument.Comic -> comicSegments(document)
        is ReaderDocument.Unsupported -> emptyList()
    }

    private fun epubSegments(document: ReaderDocument.Epub): List<BookSegment> {
        val dir = File(document.extractedDir)
        val segments = mutableListOf<BookSegment>()
        document.spine.forEachIndexed { spineIndex, spinePath ->
            val file = resolveEpubFile(dir, spinePath) ?: return@forEachIndexed
            val doc = runCatching { Jsoup.parse(file, "UTF-8") }.getOrNull()
                ?: return@forEachIndexed
            val title = "Chapter ${spineIndex + 1}"
            EpubSegmentWalker.walk(doc, spineIndex + 1, title).forEach { block ->
                segments += BookSegment(
                    id = block.id,
                    pageIndex = spineIndex + 1,
                    pageLabel = title,
                    chapterTitle = title,
                    kind = block.kind,
                    text = block.text,
                )
            }
        }
        return segments
    }

    private suspend fun textualSegments(document: ReaderDocument.Textual): List<BookSegment> {
        val segments = mutableListOf<BookSegment>()
        document.chapters.forEachIndexed { chapterIndex, chapter ->
            val title = chapter.title.ifBlank { "Section ${chapterIndex + 1}" }
            var blockIndex = 0
            paragraphsFromPlainText(chapter.plainText).forEach { block ->
                val (kind, text) = when (block) {
                    is EpubBlock.Heading -> SegmentKind.HEADING to block.text
                    is EpubBlock.Paragraph -> SegmentKind.PARAGRAPH to block.text
                    is EpubBlock.PageBreak -> return@forEach
                    else -> SegmentKind.PARAGRAPH to ""
                }
                if (text.isBlank()) return@forEach
                segments += BookSegment(
                    id = "c${chapterIndex + 1}-${blockIndex++}",
                    pageIndex = chapterIndex + 1,
                    pageLabel = title,
                    chapterTitle = title,
                    kind = kind,
                    text = text,
                )
            }
        }
        return segments
    }

    private suspend fun pagedSegments(document: ReaderDocument): List<BookSegment> {
        val segments = mutableListOf<BookSegment>()
        for (page in 0 until document.pageCount) {
            var text = runCatching { TextExtractor.extractSearchText(document, page) }
                .getOrDefault("")
            if (text.isBlank()) {
                text = runCatching { TextExtractor.ensureOcrText(document, page) }.getOrDefault("")
            }
            if (text.isBlank()) continue
            val title = "Page ${page + 1}"
            var blockIndex = 0
            paragraphsFromPlainText(text).forEach { block ->
                val (kind, content) = when (block) {
                    is EpubBlock.Heading -> SegmentKind.HEADING to block.text
                    is EpubBlock.Paragraph -> SegmentKind.PARAGRAPH to block.text
                    is EpubBlock.PageBreak -> return@forEach
                    else -> SegmentKind.PARAGRAPH to ""
                }
                if (content.isBlank()) return@forEach
                segments += BookSegment(
                    id = "p${page + 1}-${blockIndex++}",
                    pageIndex = page + 1,
                    pageLabel = title,
                    chapterTitle = title,
                    kind = kind,
                    text = content,
                )
            }
        }
        return segments
    }

    private suspend fun comicSegments(document: ReaderDocument.Comic): List<BookSegment> {
        val texts = TextExtractor.extractOcrPages(
            document,
            document.pageCount.coerceAtMost(60),
        )
        return texts.mapIndexedNotNull { index, text ->
            text.trim().takeIf { it.isNotBlank() }?.let { clean ->
                BookSegment(
                    id = "p${index + 1}-0",
                    pageIndex = index + 1,
                    pageLabel = "Page ${index + 1}",
                    chapterTitle = "Page ${index + 1}",
                    kind = SegmentKind.PARAGRAPH,
                    text = clean,
                )
            }
        }
    }

    fun resolveEpubFile(dir: File, spinePath: String): File? {
        val clean = runCatching { URLDecoder.decode(spinePath, "UTF-8") }
            .getOrDefault(spinePath)
            .substringBefore('#')
            .substringBefore('?')
            .trimStart('/')
        if (clean.isBlank()) return null
        val direct = File(dir, clean)
        if (direct.isFile) return direct
        val name = clean.substringAfterLast('/')
        if (name.isBlank()) return null
        return runCatching {
            dir.walkTopDown().firstOrNull { it.isFile && it.name == name }
        }.getOrNull()
    }
}

/**
 * One deterministic walk over an EPUB XHTML document, shared by segment
 * extraction and EPUB reassembly so ids always refer to the same node.
 */
object EpubSegmentWalker {

    data class Block(
        val id: String,
        val element: Element,
        val textNode: TextNode?,
        val text: String,
        val kind: SegmentKind,
    )

    private val BLOCK_TAGS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
        "li", "blockquote", "dd", "dt", "figcaption", "td", "pre",
    )

    private val INLINE_TAGS = setOf(
        "a", "em", "strong", "i", "b", "span", "sup", "sub", "code",
        "small", "u", "br", "cite", "q", "abbr", "mark", "s", "del",
        "ins", "wbr", "ruby", "rt", "img",
    )

    fun walk(doc: Document, pageIndex: Int, chapterTitle: String): List<Block> {
        val body = doc.body() ?: return emptyList()
        body.select("script, style, noscript").remove()
        val elements = body.select(BLOCK_TAGS.joinToString(","))
        val blocks = mutableListOf<Block>()
        var blockIndex = 0
        elements.forEach { element ->
            if (element.parent()?.normalName() in BLOCK_TAGS) return@forEach
            val fullText = element.text().trim()
            if (fullText.isBlank()) return@forEach

            val hasInlineMarkup = element.children().any { it.normalName() in INLINE_TAGS }
            if (!hasInlineMarkup) {
                blocks += Block(
                    id = "s${pageIndex}b$blockIndex",
                    element = element,
                    textNode = null,
                    text = fullText,
                    kind = if (element.normalName().startsWith("h")) SegmentKind.HEADING
                    else SegmentKind.PARAGRAPH,
                )
            } else {
                var nodeIndex = 0
                element.textNodes().forEach { node ->
                    val nodeText = node.text().trim()
                    if (nodeText.length >= 2) {
                        blocks += Block(
                            id = "s${pageIndex}b${blockIndex}t$nodeIndex",
                            element = element,
                            textNode = node,
                            text = nodeText,
                            kind = SegmentKind.TEXT_NODE,
                        )
                    }
                    nodeIndex++
                }
            }
            blockIndex++
        }
        return blocks
    }
}
