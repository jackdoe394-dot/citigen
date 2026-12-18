package com.citigen.reader.reader

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipFile

/** Pure-Kotlin Rich Text Format (.rtf) parser — zero external dependencies. */
object RtfDocumentParser : DocumentParser {
    private const val MAX_OUTPUT_CHARS = 8_000_000

    private val SKIP_DESTINATIONS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object",
        "header", "headerl", "headerr", "headerf",
        "footer", "footerl", "footerr", "footerf",
        "fldinst", "listtable", "listoverridetable", "revtbl", "rsidtbl",
        "generator", "mmathPr", "themedata", "colorschememapping",
        "latentstyles", "datastore", "xmlnstbl", "bkmkstart", "bkmkend",
        "xe", "tc", "rxe", "pntext", "shppict", "nonshppict",
        "datafield", "objdata", "objclass",
    )

    private data class GroupState(var uc: Int, var skip: Boolean)

    private class ByteScanner(private val input: BufferedInputStream) {
        private var pushed = -2

        fun read(): Int {
            if (pushed != -2) {
                val b = pushed
                pushed = -2
                return b
            }
            return input.read()
        }

        fun unread(b: Int) {
            if (b != -1) pushed = b
        }
    }

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Document" }
            try {
                val text = BufferedInputStream(FileInputStream(file), 8 * 1024).use { stream ->
                    extractRtfText(stream)
                }
                if (text.isBlank()) {
                    ReaderDocument.Unsupported(
                        title = title,
                        reason = "No readable text was found in this RTF file.",
                    )
                } else {
                    ReaderDocument.Textual(
                        title = title,
                        chapters = listOf(DocumentChapter(0, title, text, text)),
                        renderMode = TextRenderMode.PLAIN_TEXT,
                    )
                }
            } catch (error: Exception) {
                ReaderDocument.Unsupported(
                    title = title,
                    reason = "Could not read this RTF file: " +
                        (error.message ?: error.javaClass.simpleName),
                )
            }
        }

    private fun extractRtfText(stream: BufferedInputStream): String {
        val scanner = ByteScanner(stream)
        var first = scanner.read()
        while (first != -1 && first.toChar().isWhitespace()) {
            first = scanner.read()
        }
        if (first != '{'.code) error("Not a valid RTF document.")
        scanner.unread(first)

        val stack = ArrayDeque<GroupState>().apply { addLast(GroupState(uc = 1, skip = false)) }
        val out = StringBuilder(4096)
        val hexBuffer = ByteArrayOutputStream()
        var codePage = 1252
        var unicodeSkip = 0

        fun current(): GroupState = stack.last()

        fun flushHex() {
            if (hexBuffer.size() == 0) return
            if (!current().skip && out.length < MAX_OUTPUT_CHARS) {
                val charset = resolveCodePage(codePage)
                out.append(String(hexBuffer.toByteArray(), charset))
            }
            hexBuffer.reset()
        }

        fun appendText(value: String) {
            if (!current().skip && out.length < MAX_OUTPUT_CHARS) {
                out.append(value)
            }
        }

        fun appendChar(ch: Char) {
            if (!current().skip && out.length < MAX_OUTPUT_CHARS) {
                out.append(ch)
            }
        }

        while (true) {
            val b = scanner.read()
            if (b == -1) break

            when (b) {
                '{'.code -> {
                    flushHex()
                    unicodeSkip = 0
                    val top = current()
                    stack.addLast(GroupState(uc = top.uc, skip = top.skip))
                }
                '}'.code -> {
                    flushHex()
                    unicodeSkip = 0
                    if (stack.size > 1) stack.removeLast()
                }
                '\r'.code, '\n'.code -> {
                    // Raw line breaks in RTF source are formatting noise.
                }
                '\\'.code -> {
                    val next = scanner.read()
                    if (next == -1) break
                    when {
                        next == '\\'.code || next == '{'.code || next == '}'.code -> {
                            flushHex()
                            if (unicodeSkip > 0) unicodeSkip-- else appendChar(next.toChar())
                        }
                        next == '*'.code -> {
                            flushHex()
                            current().skip = true
                        }
                        next == '\''.code -> {
                            val h1 = hexDigit(scanner.read())
                            val h2 = hexDigit(scanner.read())
                            if (h1 >= 0 && h2 >= 0) {
                                if (unicodeSkip > 0) {
                                    unicodeSkip--
                                } else if (!current().skip) {
                                    hexBuffer.write((h1 shl 4) or h2)
                                }
                            }
                        }
                        next == '~'.code -> {
                            flushHex()
                            appendChar('\u00A0')
                        }
                        next == '_'.code -> {
                            flushHex()
                            appendChar('-')
                        }
                        next == '-'.code -> {
                            flushHex()
                        }
                        next == '\r'.code || next == '\n'.code -> {
                            flushHex()
                            appendText("\n\n")
                        }
                        next.toChar().isLetter() -> {
                            val wordBuf = StringBuilder(16)
                            var ch = next
                            while (ch != -1 && ch.toChar().isLetter() && wordBuf.length < 32) {
                                wordBuf.append(ch.toChar())
                                ch = scanner.read()
                            }
                            var param: Int? = null
                            if (ch == '-'.code || (ch != -1 && ch.toChar().isDigit())) {
                                val neg = ch == '-'.code
                                if (neg) ch = scanner.read()
                                var value = 0L
                                var hasDigits = false
                                while (ch != -1 && ch.toChar().isDigit()) {
                                    hasDigits = true
                                    value = (value * 10L + (ch - '0'.code)).coerceAtMost(1_000_000L)
                                    ch = scanner.read()
                                }
                                if (hasDigits) {
                                    param = if (neg) -value.toInt() else value.toInt()
                                }
                            }
                            if (ch != ' '.code) scanner.unread(ch)

                            val word = wordBuf.toString()
                            if (word in SKIP_DESTINATIONS) {
                                flushHex()
                                current().skip = true
                            } else {
                                when (word) {
                                    "ansicpg" -> if (param != null) codePage = param
                                    "mac" -> codePage = 10000
                                    "pc" -> codePage = 437
                                    "pca" -> codePage = 850
                                    "uc" -> if (param != null) current().uc = param.coerceIn(0, 8)
                                    "u" -> if (param != null) {
                                        flushHex()
                                        val codeUnit = if (param < 0) param + 65536 else param
                                        if (codeUnit in 0..0xFFFF) appendChar(codeUnit.toChar())
                                        unicodeSkip = current().uc
                                    }
                                    "par", "page" -> {
                                        flushHex()
                                        appendText("\n\n")
                                    }
                                    "line", "row" -> {
                                        flushHex()
                                        appendChar('\n')
                                    }
                                    "tab", "cell" -> {
                                        flushHex()
                                        appendChar('\t')
                                    }
                                    "emdash" -> { flushHex(); appendChar('\u2014') }
                                    "endash" -> { flushHex(); appendChar('\u2013') }
                                    "lquote" -> { flushHex(); appendChar('\u2018') }
                                    "rquote" -> { flushHex(); appendChar('\u2019') }
                                    "ldblquote" -> { flushHex(); appendChar('\u201C') }
                                    "rdblquote" -> { flushHex(); appendChar('\u201D') }
                                    "bullet" -> { flushHex(); appendChar('\u2022') }
                                    else -> flushHex()
                                }
                            }
                        }
                        else -> flushHex()
                    }
                }
                else -> {
                    flushHex()
                    if (unicodeSkip > 0) {
                        unicodeSkip--
                    } else if (b >= 0x20 || b == '\t'.code) {
                        appendChar(b.toChar())
                    }
                }
            }
        }

        flushHex()
        return out.toString()
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun hexDigit(b: Int): Int = when (b) {
        in '0'.code..'9'.code -> b - '0'.code
        in 'a'.code..'f'.code -> b - 'a'.code + 10
        in 'A'.code..'F'.code -> b - 'A'.code + 10
        else -> -1
    }

    private fun resolveCodePage(codePage: Int): Charset = when (codePage) {
        65001 -> Charsets.UTF_8
        1250 -> Charset.forName("windows-1250")
        1251 -> Charset.forName("windows-1251")
        1252 -> Charset.forName("windows-1252")
        1253 -> Charset.forName("windows-1253")
        1254 -> Charset.forName("windows-1254")
        1255 -> Charset.forName("windows-1255")
        1256 -> Charset.forName("windows-1256")
        1257 -> Charset.forName("windows-1257")
        1258 -> Charset.forName("windows-1258")
        else -> runCatching { Charset.forName("windows-$codePage") }
            .getOrElse { Charset.forName("windows-1252") }
    }
}

/** Pure-Kotlin OpenDocument Text (.odt) parser using Android's ZipFile + XmlPullParser. */
object OdtDocumentParser : DocumentParser {
    private const val MAX_CONTENT_XML_BYTES = 32L * 1024L * 1024L
    private const val MAX_OUTPUT_CHARS = 8_000_000

    private val SKIP_TAGS = setOf(
        "binary-data",
        "tracked-changes",
        "automatic-styles",
        "font-face-decls",
        "scripts",
    )

    private class BoundedInputStream(
        input: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(input) {
        private var readBytes = 0L

        override fun read(): Int {
            val v = super.read()
            if (v != -1 && ++readBytes > maxBytes) error("ODT content.xml exceeds safety limit")
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) {
                readBytes += count
                if (readBytes > maxBytes) error("ODT content.xml exceeds safety limit")
            }
            return count
        }
    }

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Document" }
            try {
                val text = ZipFile(file).use { zip ->
                    val entry = zip.getEntry("content.xml")
                        ?: error("Missing content.xml in OpenDocument archive.")
                    zip.getInputStream(entry).use { raw ->
                        extractOdtText(BoundedInputStream(raw, MAX_CONTENT_XML_BYTES))
                    }
                }
                if (text.isBlank()) {
                    ReaderDocument.Unsupported(
                        title = title,
                        reason = "No readable text was found in this OpenDocument file.",
                    )
                } else {
                    ReaderDocument.Textual(
                        title = title,
                        chapters = listOf(DocumentChapter(0, title, text, text)),
                        renderMode = TextRenderMode.PLAIN_TEXT,
                    )
                }
            } catch (error: Exception) {
                ReaderDocument.Unsupported(
                    title = title,
                    reason = "Could not read this OpenDocument file: " +
                        (error.message ?: error.javaClass.simpleName),
                )
            }
        }

    private fun extractOdtText(input: InputStream): String {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(input, "UTF-8")
        }
        val out = StringBuilder(4096)
        var inBody = false
        var skipDepth = 0

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && out.length < MAX_OUTPUT_CHARS) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    when {
                        name == "body" -> inBody = true
                        skipDepth > 0 -> skipDepth++
                        name in SKIP_TAGS -> skipDepth = 1
                        inBody -> when (name) {
                            "line-break" -> out.append('\n')
                            "tab" -> out.append('\t')
                            "s" -> {
                                var count = 1
                                for (i in 0 until parser.attributeCount) {
                                    if (parser.getAttributeName(i) == "c") {
                                        count = parser.getAttributeValue(i)?.toIntOrNull()
                                            ?.coerceIn(1, 64) ?: 1
                                        break
                                    }
                                }
                                repeat(count) { out.append(' ') }
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inBody && skipDepth == 0) {
                        out.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    when {
                        name == "body" -> inBody = false
                        skipDepth > 0 -> skipDepth--
                        inBody && (name == "p" || name == "h") -> out.append("\n\n")
                        inBody && name == "table-cell" -> out.append('\t')
                        inBody && name == "table-row" -> out.append('\n')
                    }
                }
            }
            event = parser.next()
        }

        return out.toString()
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
