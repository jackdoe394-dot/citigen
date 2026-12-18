package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Generic ZIP archive support.
 *
 * Archives containing mainly images are opened as a comic. Archives containing
 * text / HTML / Markdown files are opened as a multi-chapter text document.
 */
object ZipDocumentParser : DocumentParser {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
    private val textExtensions = setOf("txt", "text", "md", "markdown", "html", "htm", "xhtml")

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Archive" }
            val extractDir = File(file.parentFile, file.nameWithoutExtension + "_zip")
            extractZip(file, extractDir)

            val files = extractDir.walkTopDown().filter { it.isFile }.toList()
            val images = files.filter { it.extension.lowercase() in imageExtensions }
                .sortedBy { it.name }
                .map { it.absolutePath }
            if (images.isNotEmpty() && images.size >= files.size / 2) {
                return@withContext ReaderDocument.Comic(title = title, imagePaths = images)
            }

            val textFiles = files.filter { it.extension.lowercase() in textExtensions }
                .sortedBy { it.name }
            if (textFiles.isEmpty()) {
                return@withContext ReaderDocument.Unsupported(
                    title = title,
                    reason = "This ZIP archive contains no readable text or images.",
                )
            }

            val chapters = textFiles.mapIndexed { index, textFile ->
                val raw = runCatching { textFile.readText(Charsets.UTF_8) }.getOrDefault("")
                val text = when (textFile.extension.lowercase()) {
                    "html", "htm", "xhtml" -> Jsoup.parse(raw).body().text()
                    else -> raw
                }
                DocumentChapter(
                    index = index,
                    title = textFile.nameWithoutExtension,
                    content = text,
                    plainText = text,
                )
            }
            ReaderDocument.Textual(
                title = title,
                chapters = chapters,
                renderMode = TextRenderMode.PLAIN_TEXT,
            )
        }

    private fun extractZip(file: File, targetDir: File) {
        targetDir.mkdirs()
        val root = targetDir.canonicalPath
        ZipFile(file).use { zip ->
            zip.entries().asSequence().forEach { entry: ZipEntry ->
                if (entry.isDirectory) return@forEach
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(root)) return@forEach
                outFile.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
            }
        }
    }
}
