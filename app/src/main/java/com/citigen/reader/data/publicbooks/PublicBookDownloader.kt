package com.citigen.reader.data.publicbooks

import android.content.Context
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.repository.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads a selected public-domain result and imports it into the app.
 * Files stay in a cache directory until the library has parsed and copied them.
 */
class PublicBookDownloader(context: Context) {
    private val downloadDirectory = File(context.cacheDir, "public_book_downloads").apply { mkdirs() }

    suspend fun downloadAndImport(
        result: PublicBookResult,
        libraryRepository: LibraryRepository,
        onProgress: (Float) -> Unit,
    ): Result<Book> {
        val url = result.downloadUrl
            ?: return Result.failure(IllegalStateException("This entry only opens in a browser."))
        return downloadAndImport(
            downloadUrl = url,
            fileName = safeFileName(result),
            detailUrl = result.detailUrl ?: url,
            libraryRepository = libraryRepository,
            onProgress = onProgress,
        )
    }

    /** Generic entry point used by Discover recommendations as well as Find books. */
    suspend fun downloadAndImport(
        downloadUrl: String,
        fileName: String,
        detailUrl: String?,
        libraryRepository: LibraryRepository,
        onProgress: (Float) -> Unit,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]+"), "_").take(120)
            val target = File(downloadDirectory, safeName)
            try {
                val downloaded = PublicBookHttp.download(
                    url = downloadUrl,
                    target = target,
                    onProgress = onProgress,
                )
                libraryRepository.importDownloadedFile(
                    source = downloaded,
                    displayName = safeName,
                    sourceUrl = detailUrl ?: downloadUrl,
                ).getOrThrow()
            } finally {
                // A complete file is deleted after import. A partial one is
                // kept on purpose so the next attempt resumes with Range
                // instead of starting the book over.
                if (target.exists()) {
                    target.delete()
                    File(target.absolutePath + ".part").delete()
                }
            }
        }
    }

    private fun safeFileName(result: PublicBookResult): String {
        val base = listOf(result.title, result.author)
            .filter { it.isNotBlank() && !it.equals("Unknown author", ignoreCase = true) }
            .joinToString(" - ")
            .replace(Regex("[^A-Za-z0-9 ._-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifBlank { result.id.substringAfter(':') }
        val extension = result.format?.extension ?: "epub"
        return "$base.$extension"
    }
}
