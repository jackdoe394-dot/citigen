package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.rr.mobi4java.MobiReader
import java.io.File

/**
 * MOBI / AZW / AZW3 text extraction via the pure-Java mobi-api4java library.
 *
 * Handles uncompressed and PalmDOC-compressed books. DRM-protected books and
 * HUFFDIC-compressed books cannot be decoded and are reported as unsupported.
 */
object MobiDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Book" }
            val result = runCatching {
                val document = MobiReader().read(file)
                val raw = document.textContent.orEmpty()
                htmlBlockText(raw) to document.fullName
            }

            val (text, embeddedTitle) = result.getOrNull() ?: return@withContext ReaderDocument.Unsupported(
                title = title,
                reason = "Could not decode this MOBI/Kindle file. DRM-protected and HUFFDIC-compressed books are not supported.",
            )
            if (text.isBlank()) {
                return@withContext ReaderDocument.Unsupported(
                    title = title,
                    reason = "This MOBI/Kindle file has no readable text (it may use HUFFDIC compression or DRM).",
                )
            }

            ReaderDocument.Textual(
                title = embeddedTitle?.takeIf { it.isNotBlank() } ?: title,
                chapters = listOf(DocumentChapter(0, title, text, text)),
                renderMode = TextRenderMode.PLAIN_TEXT,
            )
        }

    /** Keep MOBI paragraph breaks so side-by-side translation can align rows. */
    private fun htmlBlockText(raw: String): String {
        val doc = Jsoup.parse(raw)
        doc.select("script, style, head, nav, footer").remove()
        val blockTags = setOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "pre")
        val blocks = doc.body().select(blockTags.joinToString(","))
            .filter { element -> element.parent()?.tagName() !in blockTags }
        val text = if (blocks.isEmpty()) {
            doc.body().text().trim()
        } else {
            blocks.joinToString("\n\n") { it.text().trim() }
        }
        return text.replace(Regex("\\n{3,}"), "\n\n").trim()
    }
}
