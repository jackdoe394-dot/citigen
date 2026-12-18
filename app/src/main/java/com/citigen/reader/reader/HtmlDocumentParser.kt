package com.citigen.reader.reader

import org.jsoup.Jsoup
import java.io.File

object HtmlDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument {
        val document = file.inputStream().use { Jsoup.parse(it, "UTF-8", "") }
        val documentTitle = document.title().takeIf { it.isNotBlank() }
            ?: displayName.substringBeforeLast('.').ifBlank { "Document" }
        val safelist = HtmlSupport.safelist()

        val chapters = mutableListOf<DocumentChapter>()
        val buffer = StringBuilder()
        var currentTitle = documentTitle
        val headingTags = setOf("h1", "h2", "h3")
        var plainBuffer = StringBuilder()

        fun flush() {
            val html = buffer.toString().trim()
            if (html.isNotBlank()) {
                chapters += DocumentChapter(
                    index = chapters.size,
                    title = currentTitle,
                    content = html,
                    plainText = plainBuffer.toString().trim(),
                )
            }
            buffer.setLength(0)
            plainBuffer = StringBuilder()
        }

        for (element in document.body().children()) {
            val isHeading = element.tagName().lowercase() in headingTags
            if (isHeading && buffer.isNotBlank()) {
                flush()
                currentTitle = element.text().ifBlank { currentTitle }
            }
            buffer.append(element.outerHtml()).append('\n')
            plainBuffer.append(element.text()).append('\n')
        }
        flush()

        if (chapters.isEmpty()) {
            val html = Jsoup.clean(document.body().html(), safelist)
            val plain = document.body().text()
            chapters += DocumentChapter(0, documentTitle, html, plain)
        }

        return ReaderDocument.Textual(
            title = documentTitle,
            chapters = chapters,
            renderMode = TextRenderMode.HTML,
        )
    }
}
