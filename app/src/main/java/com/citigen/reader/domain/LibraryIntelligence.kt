package com.citigen.reader.domain

import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import java.util.Locale
import kotlin.math.ceil
import kotlin.text.Regex

/**
 * Library behavior inspired by Citigen's library organization and Liseur's
 * pure domain builders (Liseur is MIT; see THIRD_PARTY_NOTICES.md).
 *
 * Implemented independently for Citigen's simpler Book model: no server,
 * no Readium Locator dependency, no series schema.
 */

enum class LibrarySortMode { RECENT, TITLE, AUTHOR, ADDED, PROGRESS }

enum class LibraryStatusFilter { ALL, UNREAD, READING, FINISHED }

enum class LibraryFormatGroup { ALL, EPUB, PDF, DJVU, TEXT, COMICS }

data class LibraryQuery(
    val text: String = "",
    val format: LibraryFormatGroup = LibraryFormatGroup.ALL,
    val status: LibraryStatusFilter = LibraryStatusFilter.ALL,
    val sort: LibrarySortMode = LibrarySortMode.RECENT,
)

private val combiningMarks = Regex("\\p{M}+")
private val leadingArticle = Regex("^(the|a|an)\\s+")

/** Case- and accent-insensitive key, matching Liseur's folding idea. */
private fun fold(value: String?): String = java.text.Normalizer
    .normalize(value.orEmpty(), java.text.Normalizer.Form.NFD)
    .replace(combiningMarks, "")
    .lowercase(Locale.ROOT)
    .trim()

private fun sortKey(value: String?): String =
    fold(value).replaceFirst(leadingArticle, "").ifBlank { fold(value) }

private val TEXT_FORMATS = setOf(
    BookFormat.TXT,
    BookFormat.DOC,
    BookFormat.DOCX,
    BookFormat.RTF,
    BookFormat.ODT,
    BookFormat.MD,
    BookFormat.HTML,
    BookFormat.FB2,
    BookFormat.MOBI,
    BookFormat.AZW3,
    BookFormat.CHM,
)

private val COMIC_FORMATS = setOf(BookFormat.CBZ, BookFormat.CBR, BookFormat.CB7)

fun matchesFormat(format: BookFormat, group: LibraryFormatGroup): Boolean = when (group) {
    LibraryFormatGroup.ALL -> true
    LibraryFormatGroup.EPUB -> format == BookFormat.EPUB
    LibraryFormatGroup.PDF -> format == BookFormat.PDF
    LibraryFormatGroup.DJVU -> format == BookFormat.DJVU
    LibraryFormatGroup.TEXT -> format in TEXT_FORMATS
    LibraryFormatGroup.COMICS -> format in COMIC_FORMATS
}

private fun statusMatches(book: Book, status: LibraryStatusFilter): Boolean = when (status) {
    LibraryStatusFilter.ALL -> true
    LibraryStatusFilter.UNREAD -> book.progress <= 0.001f
    LibraryStatusFilter.READING -> book.progress > 0.001f && book.progress < 0.995f
    LibraryStatusFilter.FINISHED -> book.progress >= 0.995f
}

/** Search is a lookup over title/author/file name; every word must match somewhere. */
fun List<Book>.searchSortFilter(query: LibraryQuery): List<Book> {
    val words = fold(query.text).split(Regex("\\s+")).filter { it.isNotBlank() }
    val filtered = filter { book ->
        val haystacks = listOf(fold(book.title), fold(book.author), fold(book.filePath.substringAfterLast('/')))
        words.all { word -> haystacks.any { it.contains(word) } } &&
            matchesFormat(book.format, query.format) &&
            statusMatches(book, query.status)
    }

    return when (query.sort) {
        LibrarySortMode.RECENT -> filtered.sortedWith(
            compareByDescending<Book> { it.lastOpenedAt ?: it.addedAt }
                .thenBy { sortKey(it.title) }
                .thenBy { it.id },
        )

        LibrarySortMode.TITLE -> filtered.sortedWith(
            compareBy<Book> { sortKey(it.title) }.thenBy { it.id },
        )

        LibrarySortMode.AUTHOR -> filtered.sortedWith(
            compareBy<Book> { sortKey(it.author).ifBlank { "\uffff" } }
                .thenBy { sortKey(it.title) }
                .thenBy { it.id },
        )

        LibrarySortMode.ADDED -> filtered.sortedWith(
            compareByDescending<Book> { it.addedAt }.thenBy { sortKey(it.title) }.thenBy { it.id },
        )

        LibrarySortMode.PROGRESS -> filtered.sortedWith(
            compareByDescending<Book> { it.progress }
                .thenByDescending { it.lastOpenedAt ?: it.addedAt }
                .thenBy { sortKey(it.title) }
                .thenBy { it.id },
        )
    }
}

data class HomeDashboard(
    val continueReading: Book?,
    val starter: Book?,
    val recent: List<Book>,
    val totalBooks: Int,
    val readingCount: Int,
    val finishedCount: Int,
    val notesCount: Int,
    val pagesRead: Int,
    val totalPages: Int,
    val formatCounts: Map<LibraryFormatGroup, Int>,
    val stats: ReadingStats = ReadingStats.EMPTY,
)

/**
 * Home is derived from the whole shelf, never from a filtered library view.
 * Pattern adapted from Liseur's homeDeskOf/ContinueReading selection.
 */
fun homeDashboardOf(books: List<Book>, notesCount: Int): HomeDashboard {
    val reading = books
        .asSequence()
        .filter { it.progress > 0.01f && it.progress < 0.995f && it.lastOpenedAt != null }
        .sortedWith(compareByDescending<Book> { it.lastOpenedAt ?: 0L }.thenBy { it.id })
        .toList()

    val starter = if (reading.isEmpty()) {
        books
            .asSequence()
            .filter { it.progress <= 0.001f }
            .sortedWith(compareByDescending<Book> { it.addedAt }.thenBy { sortKey(it.title) })
            .firstOrNull()
    } else {
        null
    }

    return HomeDashboard(
        continueReading = reading.firstOrNull(),
        starter = starter,
        recent = books.sortedWith(compareByDescending<Book> { it.lastOpenedAt ?: it.addedAt }.thenBy { it.id }).take(4),
        totalBooks = books.size,
        readingCount = reading.size,
        finishedCount = books.count { it.progress >= 0.995f },
        notesCount = notesCount,
        pagesRead = books.sumOf { ceil(it.progress * it.pageCount).toInt() },
        totalPages = books.sumOf { it.pageCount.coerceAtLeast(0) },
        formatCounts = LibraryFormatGroup.entries.associateWith { group ->
            books.count { matchesFormat(it.format, group) }
        },
    )
}
