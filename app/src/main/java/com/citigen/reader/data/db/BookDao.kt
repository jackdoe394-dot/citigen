package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.model.Highlight
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query(
        """
        SELECT * FROM books
        ORDER BY CASE WHEN lastOpenedAt IS NULL THEN 1 ELSE 0 END,
                 lastOpenedAt DESC, addedAt DESC
        """,
    )
    fun observeBooks(): Flow<List<Book>>

    @Query("SELECT * FROM books WHERE id = :id LIMIT 1")
    suspend fun getBook(id: String): Book?

    @Query("SELECT * FROM books")
    suspend fun allBooks(): List<Book>

    @Upsert
    suspend fun upsert(book: Book)

    @Query("UPDATE books SET progress = :progress, lastOpenedAt = :lastOpenedAt WHERE id = :id")
    suspend fun updateProgress(id: String, progress: Float, lastOpenedAt: Long)

    @Query("UPDATE books SET coverPath = :coverPath WHERE id = :id")
    suspend fun updateCoverPath(id: String, coverPath: String)

    @Query("UPDATE books SET title = :title, author = :author WHERE id = :id")
    suspend fun updateIdentity(id: String, title: String, author: String?)

    @Delete
    suspend fun delete(book: Book)

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex, pageIndex")
    fun observeBookmarks(bookId: String): Flow<List<Bookmark>>

    @Upsert
    suspend fun upsertBookmark(bookmark: Bookmark)

    @Delete
    suspend fun deleteBookmark(bookmark: Bookmark)

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAllBookmarks(): Flow<List<Bookmark>>

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY chapterIndex")
    fun observeHighlights(bookId: String): Flow<List<Highlight>>

    @Upsert
    suspend fun upsertHighlight(highlight: Highlight)

    @Query("SELECT * FROM highlights ORDER BY createdAt DESC")
    fun observeAllHighlights(): Flow<List<Highlight>>

    @Query("SELECT * FROM highlights")
    suspend fun allHighlights(): List<Highlight>

    @Delete
    suspend fun deleteHighlight(highlight: Highlight)

    @Query("SELECT * FROM dictionary_entries ORDER BY word COLLATE NOCASE")
    fun observeDictionary(): Flow<List<DictionaryEntry>>

    @Query("SELECT * FROM dictionary_entries WHERE lower(word) = lower(:word) LIMIT 1")
    suspend fun dictionaryEntry(word: String): DictionaryEntry?

    @Upsert
    suspend fun upsertDictionaryEntry(entry: DictionaryEntry)

    @Delete
    suspend fun deleteDictionaryEntry(entry: DictionaryEntry)

    @Query("SELECT * FROM ai_interactions WHERE bookId = :bookId ORDER BY createdAt ASC")
    fun observeAiInteractions(bookId: String): Flow<List<AiInteraction>>

    @Query("SELECT * FROM ai_interactions ORDER BY createdAt DESC")
    fun observeAllAiInteractions(): Flow<List<AiInteraction>>

    @Query(
        """
        SELECT * FROM ai_interactions
        WHERE bookId = :bookId AND kind = :kind AND chapterIndex = :chapterIndex
        ORDER BY createdAt DESC LIMIT 1
        """,
    )
    suspend fun latestAiInteraction(bookId: String, kind: String, chapterIndex: Int): AiInteraction?

    @Query(
        """
        SELECT * FROM ai_interactions
        WHERE bookId = :bookId AND kind = :kind
        ORDER BY createdAt DESC LIMIT :limit
        """,
    )
    suspend fun recentAiInteractions(bookId: String, kind: String, limit: Int): List<AiInteraction>

    @Upsert
    suspend fun upsertAiInteraction(interaction: AiInteraction)

    @Delete
    suspend fun deleteAiInteraction(interaction: AiInteraction)

    @Query("DELETE FROM ai_interactions WHERE bookId = :bookId")
    suspend fun clearAiInteractions(bookId: String)

    // --- Backup/restore snapshots -------------------------------------------------

    @Query("SELECT * FROM books")
    suspend fun allBooksSnapshot(): List<Book>

    @Query("SELECT * FROM bookmarks")
    suspend fun allBookmarksSnapshot(): List<Bookmark>

    @Query("SELECT * FROM highlights")
    suspend fun allHighlightsSnapshot(): List<Highlight>

    @Query("SELECT * FROM dictionary_entries")
    suspend fun allDictionarySnapshot(): List<DictionaryEntry>

    @Query("SELECT * FROM ai_interactions")
    suspend fun allAiSnapshot(): List<AiInteraction>

    @Query("DELETE FROM books")
    suspend fun deleteAllBooks()

    @Query("DELETE FROM bookmarks")
    suspend fun deleteAllBookmarks()

    @Query("DELETE FROM highlights")
    suspend fun deleteAllHighlights()

    @Query("DELETE FROM dictionary_entries")
    suspend fun deleteAllDictionary()

    @Query("DELETE FROM ai_interactions")
    suspend fun deleteAllAi()

    @Upsert
    suspend fun upsertBooks(books: List<Book>)

    @Upsert
    suspend fun upsertBookmarks(items: List<Bookmark>)

    @Upsert
    suspend fun upsertHighlights(items: List<Highlight>)

    @Upsert
    suspend fun upsertDictionary(items: List<DictionaryEntry>)

    @Upsert
    suspend fun upsertAi(items: List<AiInteraction>)

    /** Atomic replace used by backup restore. File staging happens before this. */
    @Transaction
    suspend fun replaceAll(
        books: List<Book>,
        bookmarks: List<Bookmark>,
        highlights: List<Highlight>,
        dictionary: List<DictionaryEntry>,
        ai: List<AiInteraction>,
    ) {
        deleteAllBooks()
        deleteAllBookmarks()
        deleteAllHighlights()
        deleteAllDictionary()
        deleteAllAi()
        upsertBooks(books)
        upsertBookmarks(bookmarks)
        upsertHighlights(highlights)
        upsertDictionary(dictionary)
        upsertAi(ai)
    }
}
