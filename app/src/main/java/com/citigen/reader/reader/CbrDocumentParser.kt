package com.citigen.reader.reader

import com.github.junrar.Archive
import com.github.junrar.rarfile.FileHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object CbrDocumentParser : DocumentParser {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val title = displayName.substringBeforeLast('.').ifBlank { "Comic" }
            val extractDir = File(file.parentFile, file.nameWithoutExtension + "_cbr")
            extractRar(file, extractDir)
            val images = extractDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in imageExtensions }
                .sortedBy { it.name }
                .map { it.absolutePath }
                .toList()
            ReaderDocument.Comic(title = title, imagePaths = images)
        }

    private fun extractRar(file: File, targetDir: File) {
        targetDir.mkdirs()
        val root = targetDir.canonicalPath
        Archive(file).use { archive ->
            archive.fileHeaders.forEach { header: FileHeader ->
                if (header.isDirectory) return@forEach
                val outFile = File(targetDir, header.fileName)
                if (!outFile.canonicalPath.startsWith(root)) return@forEach
                outFile.parentFile?.mkdirs()
                archive.extractFile(header, FileOutputStream(outFile))
            }
        }
    }
}
