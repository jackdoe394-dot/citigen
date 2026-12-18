package com.citigen.reader.data.scientific

import com.citigen.reader.data.model.Book
import com.citigen.reader.data.repository.LibraryRepository
import java.io.File
import java.util.Locale

/**
 * Registers a downloaded paper PDF in CITIGEN's existing Room library.
 *
 * The PDF stays in the app-private papers folder; LibraryRepository parses it
 * and creates the normal book row so bookmarks, highlights, OCR, TTS and the
 * reader all work exactly as they do for any other imported PDF.
 */
class PaperLibraryImporter(
    private val libraryRepository: LibraryRepository,
) {
    suspend fun importArticlePdf(
        pdfFile: File,
        article: ScientificArticle,
    ): Result<Book> {
        // A DOI/title can be returned by several catalogs with different ids.
        // Reuse the existing library row and discard the second copy instead of
        // adding a duplicate paper to the shelf.
        val sourceUrl = article.landingUrl ?: article.pdfUrl
        val existing = libraryRepository.allBooks().firstOrNull { book ->
            val sameSource = sourceUrl?.let { it == book.sourceUri } == true
            val sameTitle = normalise(book.title) == normalise(article.title)
            val sameAuthor = article.authors.firstOrNull()?.let { author ->
                book.author?.contains(author, ignoreCase = true) == true
            } ?: false
            sameSource || (sameTitle && sameAuthor)
        }
        if (existing != null) {
            if (existing.filePath != pdfFile.absolutePath && pdfFile.isFile) pdfFile.delete()
            return Result.success(existing)
        }
        return libraryRepository.importPaperInPlace(
            source = pdfFile,
            id = article.id,
            title = article.title,
            author = article.authors.joinToString(", ").takeIf { it.isNotBlank() },
            sourceUrl = sourceUrl,
        )
    }

    suspend fun importDownloadedPaper(
        pdfFile: File,
        id: String,
        title: String,
        author: String?,
        sourceUrl: String? = null,
    ): Result<Book> = libraryRepository.importPaperInPlace(
        source = pdfFile,
        id = id,
        title = title,
        author = author,
        sourceUrl = sourceUrl,
    )

    private fun normalise(value: String): String = value.trim()
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}
