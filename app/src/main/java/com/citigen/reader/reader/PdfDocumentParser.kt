package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object PdfDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val path = file.absolutePath
            val pageCount = PdfiumRuntime.pageCount(path).takeIf { it > 0 }
                ?: PdfKiteRuntime.pageCount(path)
            if (pageCount <= 0) {
                error("Could not open PDF: the file appears corrupted, encrypted, or unsupported.")
            }
            ReaderDocument.Pdf(
                title = displayName.substringBeforeLast('.').ifBlank { "Document" },
                filePath = path,
                pageCount = pageCount,
            )
        }
}
