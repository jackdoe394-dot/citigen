package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import java.io.File

object MarkdownDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val markdown = file.readText(Charsets.UTF_8)
            val parser = Parser.builder().build()
            val document = parser.parse(markdown)
            val renderer = HtmlRenderer.builder().build()
            val html = renderer.render(document)
            val title = displayName.substringBeforeLast('.').ifBlank { "Document" }
            ReaderDocument.Textual(
                title = title,
                chapters = listOf(DocumentChapter(0, title, html, markdown)),
                renderMode = TextRenderMode.HTML,
            )
        }
}
