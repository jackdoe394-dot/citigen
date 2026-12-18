package com.citigen.reader.reader

import com.github.axet.djvulibre.DjvuLibre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

object DjvuDocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            DjvuNative.withLock {
                val title = displayName.substringBeforeLast('.').ifBlank { "Document" }
                val input = FileInputStream(file)

                // The DjvuLibre constructor opens and creates the document.
                // Calling create() again re-reads from an exhausted channel and
                // results in an empty document whose pages cannot be decoded.
                val document = DjvuLibre(input.fd)
                try {
                    ReaderDocument.Djvu(
                        title = title,
                        filePath = file.absolutePath,
                        pageCount = document.getPagesCount().coerceAtLeast(1),
                    )
                } finally {
                    runCatching { document.close() }
                    runCatching { input.close() }
                }
            }
        }
}
