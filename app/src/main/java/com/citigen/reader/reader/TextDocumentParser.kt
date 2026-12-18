package com.citigen.reader.reader

import java.io.File

object TextDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument {
        val raw = file.readText(Charsets.UTF_8)
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val lines = raw.lines()
        val chapters = mutableListOf<DocumentChapter>()
        val buffer = StringBuilder()
        var currentTitle = displayName.substringBeforeLast('.').ifBlank { "Text" }
        val headingPattern = Regex("""(?i)^(?:\s*#{1,6}\s+|\s*chapter\b.{0,80}$)""")

        fun flush() {
            val text = buffer.toString().trim('\n', '\r', ' ')
            if (text.isNotBlank()) {
                chapters += DocumentChapter(
                    index = chapters.size,
                    title = currentTitle,
                    content = text,
                    plainText = text,
                )
            }
            buffer.setLength(0)
        }

        for (line in lines) {
            val trimmed = line.trim()
            val isHeading = headingPattern.matches(trimmed)
            if (isHeading && buffer.isNotBlank()) {
                flush()
                currentTitle = trimmed.trimStart('#').trim().ifBlank { currentTitle }
            } else {
                buffer.append(line).append('\n')
            }
        }
        flush()

        if (chapters.isEmpty()) {
            chapters += DocumentChapter(0, currentTitle, raw, raw)
        }

        return ReaderDocument.Textual(
            title = currentTitle,
            chapters = chapters,
            renderMode = TextRenderMode.PLAIN_TEXT,
        )
    }
}
