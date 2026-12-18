package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

object EpubDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "Book" }
            val zip = ZipFile(file)
            try {
                val extractDir = File(file.parentFile, file.nameWithoutExtension + "_epub")
                extractZip(zip, extractDir)

                val opfPath = findOpfPath(zip)
                    ?: return@withContext ReaderDocument.Unsupported(fallbackTitle, "No OPF package file found in this EPUB")
                val opfXml = readZipText(zip, zip.getEntry(opfPath) ?: return@withContext ReaderDocument.Unsupported(fallbackTitle, "OPF file not found"))
                val meta = parseOpf(opfXml)
                val opfDir = opfPath.substringBeforeLast('/', "")

                val spine = if (meta.spine.isNotEmpty()) {
                    meta.spine.mapNotNull { id ->
                        val href = meta.manifest[id] ?: return@mapNotNull null
                        val decoded = try { URLDecoder.decode(href, "UTF-8") } catch (_: Exception) { href }
                        resolveZipPath(opfDir, decoded)
                    }
                } else {
                    zip.entries().asSequence()
                        .map { it.name }
                        .filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
                        .toList()
                }

                val resolvedSpine = spine.map { path ->
                    // Ensure the file exists after extraction; fall back to basename search.
                    val direct = File(extractDir, path)
                    if (direct.exists()) path else {
                        extractDir?.walkTopDown()?.firstOrNull { it.name == path.substringAfterLast('/') }?.relativeTo(extractDir)?.path ?: path
                    }
                }

                if (resolvedSpine.isEmpty()) {
                    ReaderDocument.Unsupported(fallbackTitle, "No readable spine documents were found")
                } else {
                    ReaderDocument.Epub(
                        title = meta.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                        author = meta.author,
                        extractedDir = extractDir.absolutePath,
                        spine = resolvedSpine,
                        estimatedPageCount = estimatePageCount(extractDir, resolvedSpine),
                    )
                }
            } finally {
                zip.close()
            }
        }

    /**
     * EPUB is reflowable, so there is no canonical page count. Estimate one
     * from the text length of every spine document using a typical paperback
     * page capacity. This is also what Readium's positions service approximates.
     */
    private fun estimatePageCount(extractDir: File, spine: List<String>): Int {
        var words = 0L
        spine.forEach { path ->
            runCatching {
                val file = File(extractDir, path)
                if (file.exists()) {
                    words += Jsoup.parse(file, "UTF-8").body().text()
                        .split(Regex("\\s+"))
                        .count { it.isNotBlank() }
                        .toLong()
                }
            }
        }
        return ((words + WORDS_PER_PAGE - 1) / WORDS_PER_PAGE)
            .toInt()
            .coerceAtLeast(1)
    }

    private const val WORDS_PER_PAGE = 350

    private fun extractZip(zip: ZipFile, targetDir: File) {
        targetDir.mkdirs()
        val targetRoot = targetDir.canonicalPath
        zip.entries().asSequence().forEach { entry ->
            if (entry.isDirectory) return@forEach
            val outFile = File(targetDir, entry.name)
            if (!outFile.canonicalPath.startsWith(targetRoot)) return@forEach
            outFile.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
        }
    }

    private fun readZipText(zip: ZipFile, entry: ZipEntry): String =
        zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun findOpfPath(zip: ZipFile): String? {
        val container = zip.getEntry("META-INF/container.xml")
        if (container != null) {
            val xml = readZipText(zip, container)
            val doc = parseXml(xml)
            val nodes = doc.getElementsByTagName("rootfile")
            if (nodes.length == 0) {
                val nsNodes = doc.getElementsByTagNameNS("*", "rootfile")
                if (nsNodes.length > 0) {
                    val attr = nsNodes.item(0).attributes.getNamedItem("full-path")
                    if (attr != null) return attr.nodeValue
                }
            } else {
                val attr = nodes.item(0).attributes.getNamedItem("full-path")
                if (attr != null) return attr.nodeValue
            }
        }
        return zip.entries().asSequence().map { it.name }.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
    }

    private data class OpfMeta(
        val title: String?,
        val author: String?,
        val manifest: Map<String, String>,
        val spine: List<String>,
    )

    private fun parseOpf(opfXml: String): OpfMeta {
        val doc = parseXml(opfXml)
        val manifest = linkedMapOf<String, String>()
        val items = doc.getElementsByTagName("item")
        for (i in 0 until items.length) {
            val el = items.item(i) as org.w3c.dom.Element
            val id = el.getAttribute("id")
            val href = el.getAttribute("href")
            if (id.isNotBlank() && href.isNotBlank()) manifest[id] = href
        }
        if (manifest.isEmpty()) {
            val nsItems = doc.getElementsByTagNameNS("*", "item")
            for (i in 0 until nsItems.length) {
                val el = nsItems.item(i) as org.w3c.dom.Element
                val id = el.getAttribute("id")
                val href = el.getAttribute("href")
                if (id.isNotBlank() && href.isNotBlank()) manifest[id] = href
            }
        }

        val spine = mutableListOf<String>()
        val itemRefs = doc.getElementsByTagName("itemref")
        for (i in 0 until itemRefs.length) {
            val idref = (itemRefs.item(i) as org.w3c.dom.Element).getAttribute("idref")
            if (idref.isNotBlank()) spine.add(idref)
        }
        if (spine.isEmpty()) {
            val nsRefs = doc.getElementsByTagNameNS("*", "itemref")
            for (i in 0 until nsRefs.length) {
                val idref = (nsRefs.item(i) as org.w3c.dom.Element).getAttribute("idref")
                if (idref.isNotBlank()) spine.add(idref)
            }
        }

        var title: String? = null
        var author: String? = null
        val titles = doc.getElementsByTagName("title")
        if (titles.length > 0) title = titles.item(0).textContent.trim()
        val creators = doc.getElementsByTagName("creator")
        if (creators.length > 0) author = creators.item(0).textContent.trim()
        if (title.isNullOrBlank()) {
            val dcTitles = doc.getElementsByTagNameNS("http://purl.org/dc/elements/1.1/", "title")
            if (dcTitles.length > 0) title = dcTitles.item(0).textContent.trim()
        }
        if (author.isNullOrBlank()) {
            val dcCreators = doc.getElementsByTagNameNS("http://purl.org/dc/elements/1.1/", "creator")
            if (dcCreators.length > 0) author = dcCreators.item(0).textContent.trim()
        }

        return OpfMeta(title, author, manifest, spine)
    }

    private fun parseXml(xml: String): org.w3c.dom.Document {
        val factory = AndroidXmlFactory.newDocumentBuilderFactory()
        factory.isNamespaceAware = true
        val builder = factory.newDocumentBuilder()
        return builder.parse(java.io.ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    private fun resolveZipPath(base: String, href: String): String {
        val clean = href.substringBefore('#').substringBefore('?')
        if (clean.startsWith("/")) return clean.trimStart('/')
        val combined = if (base.isEmpty()) clean else "$base/$clean"
        val parts = mutableListOf<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }
}
