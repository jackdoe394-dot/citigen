package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

object CbzDocumentParser : DocumentParser {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Comic" }
            val extractDir = File(file.parentFile, file.nameWithoutExtension + "_cbz")
            extractZip(file, extractDir)
            val images = extractDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in imageExtensions }
                .sortedBy { it.name }
                .map { it.absolutePath }
                .toList()
            ReaderDocument.Comic(title = title, imagePaths = images)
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
