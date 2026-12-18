package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import java.io.File
import java.io.FileInputStream

/**
 * Reader for legacy Word .doc files.
 *
 * POI HWPF is used directly instead of Tika's DefaultParser. Some real-world
 * .doc files make Tika's auto-detection throw a generic RuntimeException, even
 * though the underlying Word document can be read.
 *
 * The fallbacks also cover files that are named .doc but are actually RTF,
 * DOCX, HTML, or plain text — a common source of broken share-intent imports.
 */
object DocDocumentParser : DocumentParser {
    private val oleHeader = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte(),
    )
    private val zipHeader = byteArrayOf(
        'P'.code.toByte(), 'K'.code.toByte(), 3.toByte(), 4.toByte(),
    )

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "Document" }
            try {
                when {
                    readHeader(file, oleHeader.size).contentEquals(oleHeader) ->
                        parseLegacyDoc(file, fallbackTitle)

                    readHeader(file, zipHeader.size).contentEquals(zipHeader) ->
                        DocxDocumentParser.parse(file, displayName)

                    readHeader(file, 5). toString(Charsets.US_ASCII).startsWith("{\\rtf", ignoreCase = true) ->
                        RtfDocumentParser.parse(file, displayName)

                    readHeader(file, 256).toString(Charsets.UTF_8).trimStart()
                        .startsWith("<", ignoreCase = true) ->
                        HtmlDocumentParser.parse(file, displayName)

                    else -> TextDocumentParser.parse(file, displayName)
                }
            } catch (error: Exception) {
                ReaderDocument.Unsupported(
                    title = fallbackTitle,
                    reason = "Could not read this Word document: " +
                        (error.message ?: error.javaClass.simpleName),
                )
            }
        }

    private fun parseLegacyDoc(file: File, fallbackTitle: String): ReaderDocument {
        var document: HWPFDocument? = null
        try {
            document = HWPFDocument(FileInputStream(file))
            val extractor = WordExtractor(document)
            val paragraphs = extractor.paragraphText
                .map { it.trim() }
                .filter { it.isNotBlank() }

            if (paragraphs.isEmpty()) {
                val text = extractor.textFromPieces.trim()
                if (text.isBlank()) {
                    return ReaderDocument.Unsupported(
                        title = fallbackTitle,
                        reason = "No readable text was found in this .doc file.",
                    )
                }
                return ReaderDocument.Textual(
                    title = fallbackTitle,
                    chapters = listOf(
                        DocumentChapter(0, fallbackTitle, text, text),
                    ),
                    renderMode = TextRenderMode.PLAIN_TEXT,
                )
            }

            val chapters = mutableListOf<DocumentChapter>()
            val buffer = StringBuilder()
            var currentTitle = fallbackTitle
            val headingPattern = Regex(
                """(?i)^(?:chapter\b.{0,80}|#{1,6}\s+.+|[A-Z][A-Za-z'’ -]{2,60})$""",
            )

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

            for (paragraph in paragraphs) {
                val isHeading = headingPattern.matches(paragraph)
                if (isHeading && buffer.isNotBlank()) {
                    flush()
                    currentTitle = paragraph.trimStart('#').trim().ifBlank { currentTitle }
                } else {
                    buffer.append(paragraph).append("\n\n")
                }
            }
            flush()

            if (chapters.isEmpty()) {
                val text = paragraphs.joinToString("\n\n")
                chapters += DocumentChapter(0, fallbackTitle, text, text)
            }

            return ReaderDocument.Textual(
                title = fallbackTitle,
                chapters = chapters,
                renderMode = TextRenderMode.PLAIN_TEXT,
            )
        } finally {
            runCatching { document?.close() }
        }
    }

    private fun readHeader(file: File, size: Int): ByteArray {
        val header = ByteArray(size)
        file.inputStream().use { input ->
            var total = 0
            while (total < size) {
                val count = input.read(header, total, size - total)
                if (count <= 0) break
                total += count
            }
        }
        return header
    }
}
