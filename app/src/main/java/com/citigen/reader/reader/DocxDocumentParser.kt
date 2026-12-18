package com.citigen.reader.reader

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

object DocxDocumentParser : DocumentParser {
    private data class Paragraph(val text: String, val style: String)
    private data class CoreMeta(val title: String?, val author: String?)

    override suspend fun parse(file: File, displayName: String): ReaderDocument {
        val zip = ZipFile(file)
        try {
            val documentEntry = zip.getEntry("word/document.xml")
                ?: return ReaderDocument.Unsupported(
                    title = displayName.substringBeforeLast('.'),
                    reason = "This .docx file has no word/document.xml.",
                )

            val core = readCoreProperties(zip)
            val paragraphs = mutableListOf<Paragraph>()
            val parser = Xml.newPullParser()
            parser.setInput(zip.getInputStream(documentEntry), null)

            var event = parser.eventType
            var inText = false
            var paragraphBuffer = StringBuilder()
            var style = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (localName(parser.name)) {
                        "p" -> {
                            paragraphBuffer = StringBuilder()
                            style = ""
                        }

                        "pStyle" -> style = attributeValue(parser, "val") ?: ""
                        "t" -> inText = true
                    }

                    XmlPullParser.TEXT -> if (inText) {
                        paragraphBuffer.append(parser.text)
                    }

                    XmlPullParser.END_TAG -> when (localName(parser.name)) {
                        "t" -> inText = false
                        "p" -> paragraphs += Paragraph(paragraphBuffer.toString().trim(), style)
                    }
                }
                event = parser.next()
            }

            val chapters = mutableListOf<DocumentChapter>()
            val buffer = StringBuilder()
            var currentTitle = core.title?.takeIf { it.isNotBlank() }
                ?: displayName.substringBeforeLast('.').ifBlank { "Document" }
            val headingRegex = Regex("""(?i)^(?:chapter\b.{0,80}|#{1,6}\s+.+)$""")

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
                val line = paragraph.text
                if (line.isBlank()) continue
                val isHeading = paragraph.style.startsWith("Heading", ignoreCase = true) ||
                    paragraph.style.equals("Title", ignoreCase = true) ||
                    headingRegex.matches(line)
                if (isHeading && buffer.isNotBlank()) {
                    flush()
                    currentTitle = line.trimStart('#').trim().ifBlank { currentTitle }
                } else {
                    buffer.append(line).append("\n\n")
                }
            }
            flush()

            if (chapters.isEmpty()) {
                val text = paragraphs.joinToString("\n\n") { it.text }.trim()
                chapters += DocumentChapter(0, currentTitle, text, text)
            }

            return ReaderDocument.Textual(
                title = currentTitle,
                author = core.author,
                chapters = chapters,
                renderMode = TextRenderMode.PLAIN_TEXT,
            )
        } finally {
            zip.close()
        }
    }

    private fun readCoreProperties(zip: ZipFile): CoreMeta {
        val entry = zip.getEntry("docProps/core.xml") ?: return CoreMeta(null, null)
        val parser = Xml.newPullParser()
        parser.setInput(zip.getInputStream(entry), null)

        var event = parser.eventType
        var currentTag = ""
        var title: String? = null
        var author: String? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> currentTag = localName(parser.name)
                XmlPullParser.TEXT -> {
                    val value = parser.text.trim()
                    if (value.isNotBlank()) {
                        when (currentTag) {
                            "title" -> if (title.isNullOrBlank()) title = value
                            "creator" -> if (author.isNullOrBlank()) author = value
                        }
                    }
                }

                XmlPullParser.END_TAG -> currentTag = ""
            }
            event = parser.next()
        }
        return CoreMeta(title, author)
    }

    private fun localName(name: String): String = name.substringAfterLast(':')

    private fun attributeValue(parser: XmlPullParser, target: String): String? {
        for (index in 0 until parser.attributeCount) {
            if (localName(parser.getAttributeName(index)) == target) {
                return parser.getAttributeValue(index)
            }
        }
        return null
    }
}
