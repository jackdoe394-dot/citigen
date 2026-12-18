package com.citigen.reader.reader

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a minimal, standards-compliant .docx containing the OCR text of a
 * scanned book. No external library is needed: a .docx is a ZIP of XML parts.
 * The generated file is readable by Word/LibreOffice and by this app's
 * [DocxDocumentParser].
 */
object DocxWriter {
    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
</Types>"""

    private const val RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
</Relationships>"""

    fun write(file: File, title: String, pages: List<Pair<Int, String>>) {
        val document = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            paragraph(this, title, "Title")
            pages.forEach { (index, text) ->
                paragraph(this, "Page ${index + 1}", "Heading1")
                text.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .forEach { line -> paragraph(this, line, null) }
            }
            append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>""")
            append("</w:body></w:document>")
        }
        val core = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>${escapeXml(title)}</dc:title></cp:coreProperties>"""

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            add(zip, "[Content_Types].xml", CONTENT_TYPES)
            add(zip, "_rels/.rels", RELS)
            add(zip, "word/document.xml", document)
            add(zip, "docProps/core.xml", core)
        }
    }

    private fun add(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun paragraph(out: StringBuilder, value: String, style: String?) {
        out.append("<w:p>")
        if (style != null) {
            out.append("<w:pPr><w:pStyle w:val=\"").append(style).append("\"/></w:pPr>")
        }
        out.append("""<w:r><w:t xml:space="preserve">""")
            .append(escapeXml(value))
            .append("</w:t></w:r></w:p>")
    }

    private fun escapeXml(value: String): String = buildString {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\n', '\r', '\t' -> append(' ')
                else -> if (ch.code >= 0x20 && ch.code != 0x7f) append(ch)
            }
        }
    }
}
