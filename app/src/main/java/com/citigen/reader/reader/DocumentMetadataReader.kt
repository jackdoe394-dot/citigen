package com.citigen.reader.reader

import com.citigen.reader.data.model.BookFormat
import com.github.axet.djvulibre.DjvuLibre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/** Identity embedded in a book file, used to prefill the web-search confirmation dialog. */
data class DocumentMetadata(
    val title: String? = null,
    val author: String? = null,
)

/**
 * Reads title and author without parsing the whole document.
 *
 * PDF and DjVu are the only formats whose library entry cannot already come
 * from an EPUB/text metadata block, so they are the only ones that need an
 * on-demand read. Failures are deliberately soft: a broken metadata block must
 * never stop a summary request, the user can still type the identity.
 */
object DocumentMetadataReader {
    suspend fun read(file: File, format: BookFormat): DocumentMetadata = withContext(Dispatchers.IO) {
        runCatching {
            when (format) {
                BookFormat.PDF -> PdfKiteRuntime.metadata(file.absolutePath)
                BookFormat.DJVU -> readDjvu(file)
                else -> DocumentMetadata()
            }
        }.getOrDefault(DocumentMetadata())
    }

    private fun readDjvu(file: File): DocumentMetadata = DjvuNative.withLock {
        val input = FileInputStream(file)
        try {
            val document = DjvuLibre(input.fd)
            try {
                DocumentMetadata(
                    title = runCatching { document.getMeta(DjvuLibre.META_TITLE) }
                        .getOrNull()?.trim()?.takeIf { it.isNotBlank() },
                    author = runCatching { document.getMeta(DjvuLibre.META_AUTHOR) }
                        .getOrNull()?.trim()?.takeIf { it.isNotBlank() },
                )
            } finally {
                runCatching { document.close() }
            }
        } finally {
            runCatching { input.close() }
        }
    }
}
