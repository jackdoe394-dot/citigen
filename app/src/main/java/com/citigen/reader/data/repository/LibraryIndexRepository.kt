package com.citigen.reader.data.repository

import com.citigen.reader.data.db.BookDao
import com.citigen.reader.data.db.LibraryIndexDao
import com.citigen.reader.data.db.VocabularyDao
import com.citigen.reader.data.model.LibraryIndexEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds and searches the unified index over the user's own content.
 *
 * The index is derived data: it is rebuilt from the real Room tables, never
 * written by the UI, and can be thrown away at any time. One rebuild per app
 * process is enough for normal use; the search screen also offers a manual
 * refresh after new highlights or notes are added.
 */
class LibraryIndexRepository(
    private val indexDao: LibraryIndexDao,
    private val bookDao: BookDao,
    private val vocabularyDao: VocabularyDao,
) {
    @Volatile
    private var indexedThisProcess = false

    /** Rebuilds once per process; returns null when the index is already fresh. */
    suspend fun ensureIndexed(): Int? {
        if (indexedThisProcess) return null
        return rebuild()
    }

    /** Full rebuild; returns how many entries were indexed. */
    suspend fun rebuild(): Int = withContext(Dispatchers.IO) {
        val entries = mutableListOf<LibraryIndexEntry>()
        var nextRow = 1L
        fun add(
            kind: String,
            refId: String,
            bookId: String,
            title: String,
            body: String,
            locator: String,
        ) {
            val cleanTitle = title.trim().take(300)
            val cleanBody = body.trim().take(4_000)
            if (cleanTitle.isBlank() && cleanBody.isBlank()) return
            entries += LibraryIndexEntry(
                rowId = nextRow++,
                kind = kind,
                refId = refId,
                bookId = bookId,
                title = cleanTitle,
                body = cleanBody,
                locator = locator.take(200),
            )
        }

        val books = bookDao.allBooksSnapshot()
        val titles = books.associate { it.id to it.title }
        books.forEach { book ->
            add(
                LibraryIndexEntry.KIND_BOOK,
                book.id,
                book.id,
                book.title,
                listOfNotNull(book.author, book.format.name).joinToString(" · "),
                "Library",
            )
        }
        bookDao.allHighlightsSnapshot().forEach { highlight ->
            add(
                LibraryIndexEntry.KIND_HIGHLIGHT,
                highlight.id.toString(),
                highlight.bookId,
                titles[highlight.bookId] ?: "Highlight",
                listOfNotNull(highlight.text, highlight.note).joinToString("\n"),
                "Chapter ${highlight.chapterIndex + 1} · page ${highlight.pageIndex + 1}",
            )
        }
        bookDao.allBookmarksSnapshot().forEach { bookmark ->
            add(
                LibraryIndexEntry.KIND_BOOKMARK,
                bookmark.id.toString(),
                bookmark.bookId,
                titles[bookmark.bookId] ?: "Bookmark",
                bookmark.label.orEmpty(),
                "Chapter ${bookmark.chapterIndex + 1} · page ${bookmark.pageIndex + 1}",
            )
        }
        vocabularyDao.allWordsSnapshot().forEach { word ->
            add(
                LibraryIndexEntry.KIND_VOCABULARY,
                word.id.toString(),
                word.bookId.orEmpty(),
                word.word,
                listOfNotNull(
                    word.definition,
                    word.notes.takeIf { it.isNotBlank() },
                    word.contextSentence,
                ).joinToString("\n"),
                "Vocabulary · ${word.language}",
            )
        }
        bookDao.allDictionarySnapshot().forEach { entry ->
            add(
                LibraryIndexEntry.KIND_DICTIONARY,
                entry.id.toString(),
                entry.bookId.orEmpty(),
                entry.word,
                entry.definition,
                "Dictionary",
            )
        }
        // AI history can be very large; the most recent answers are the ones
        // worth searching, and each body is capped by add().
        bookDao.allAiSnapshot()
            .takeLast(MAX_AI_ENTRIES)
            .forEach { interaction ->
                add(
                    LibraryIndexEntry.KIND_AI,
                    interaction.id.toString(),
                    interaction.bookId,
                    interaction.title ?: "AI ${interaction.kind}",
                    "${interaction.prompt}\n${interaction.response}",
                    "AI history · ${interaction.kind.replace('_', ' ').lowercase()}",
                )
            }

        indexDao.clear()
        entries.chunked(500).forEach { chunk -> indexDao.insertAll(chunk) }
        indexedThisProcess = true
        entries.size
    }

    /** Runs an FTS query; malformed input returns nothing instead of crashing. */
    suspend fun search(raw: String): List<LibraryIndexEntry> {
        val query = ftsQuery(raw) ?: return emptyList()
        return runCatching { indexDao.search(query) }.getOrDefault(emptyList())
    }

    /**
     * Quotes nothing and only keeps letters/numbers, so a user cannot inject
     * FTS operators. A trailing * makes the last word a prefix match.
     */
    private fun ftsQuery(raw: String): String? {
        val tokens = raw.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }
            .take(8)
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" AND ") { "$it*" }
    }

    private companion object {
        const val MAX_AI_ENTRIES = 300
    }
}
