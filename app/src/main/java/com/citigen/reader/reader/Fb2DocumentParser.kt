package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File

object Fb2DocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val document = Jsoup.parse(file, "UTF-8", "", Parser.xmlParser())
            val title = document.select("book-title").firstOrNull()?.text()?.ifBlank { null }
                ?: displayName.substringBeforeLast('.').ifBlank { "Document" }
            val paragraphs = document.select("p").map { it.text().trim() }.filter { it.isNotBlank() }
            val text = paragraphs.joinToString("\n\n").ifBlank { document.text() }
            ReaderDocument.Textual(
                title = title,
                chapters = listOf(DocumentChapter(0, title, text, text)),
                renderMode = TextRenderMode.PLAIN_TEXT,
            )
        }
}
