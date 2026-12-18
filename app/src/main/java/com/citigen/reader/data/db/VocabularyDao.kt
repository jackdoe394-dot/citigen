package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.citigen.reader.data.model.VocabularyOccurrence
import com.citigen.reader.data.model.VocabularyReview
import com.citigen.reader.data.model.VocabularyWord
import kotlinx.coroutines.flow.Flow

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_words ORDER BY normalized COLLATE NOCASE")
    fun observeWords(): Flow<List<VocabularyWord>>

    @Query("SELECT * FROM vocabulary_occurrences ORDER BY lastSeenAt DESC")
    fun observeOccurrences(): Flow<List<VocabularyOccurrence>>

    @Query("SELECT * FROM vocabulary_reviews ORDER BY reviewedAt DESC")
    fun observeReviews(): Flow<List<VocabularyReview>>

    @Query("SELECT * FROM vocabulary_words WHERE normalized = :normalized AND language = :language LIMIT 1")
    suspend fun findWord(normalized: String, language: String): VocabularyWord?

    @Query("SELECT * FROM vocabulary_words WHERE id = :id LIMIT 1")
    suspend fun word(id: Long): VocabularyWord?

    @Upsert
    suspend fun upsertWord(word: VocabularyWord): Long

    @Delete
    suspend fun deleteWord(word: VocabularyWord)

    @Query("SELECT * FROM vocabulary_occurrences WHERE wordId = :wordId ORDER BY lastSeenAt DESC")
    suspend fun occurrences(wordId: Long): List<VocabularyOccurrence>

    @Query(
        """
        SELECT * FROM vocabulary_occurrences
        WHERE wordId = :wordId AND occurrenceKey = :occurrenceKey LIMIT 1
        """,
    )
    suspend fun occurrence(wordId: Long, occurrenceKey: String): VocabularyOccurrence?

    @Upsert
    suspend fun upsertOccurrence(occurrence: VocabularyOccurrence): Long

    @Query(
        """
        UPDATE vocabulary_occurrences
        SET encounters = encounters + 1, lastSeenAt = :now,
            sentence = CASE WHEN sentence IS NULL OR sentence = '' THEN :sentence ELSE sentence END
        WHERE id = :id
        """,
    )
    suspend fun recordEncounter(id: Long, now: Long, sentence: String?)

    @Query("UPDATE vocabulary_occurrences SET sentence = :sentence WHERE id = :id")
    suspend fun editSentence(id: Long, sentence: String)

    @Upsert
    suspend fun upsertReview(review: VocabularyReview)

    @Query("SELECT * FROM vocabulary_reviews WHERE wordId = :wordId ORDER BY reviewedAt DESC")
    suspend fun reviews(wordId: Long): List<VocabularyReview>

    @Query(
        """
        SELECT COUNT(*) FROM vocabulary_words
        WHERE dueAt <= :now AND repetitions > 0
        """,
    )
    fun observeDueCount(now: Long): Flow<Int>

    // --- Backup / restore snapshots ------------------------------------------------

    @Query("SELECT * FROM vocabulary_words")
    suspend fun allWordsSnapshot(): List<VocabularyWord>

    @Query("SELECT * FROM vocabulary_occurrences")
    suspend fun allOccurrencesSnapshot(): List<VocabularyOccurrence>

    @Query("SELECT * FROM vocabulary_reviews")
    suspend fun allReviewsSnapshot(): List<VocabularyReview>

    @Query("DELETE FROM vocabulary_words")
    suspend fun deleteAllWords()

    @Query("DELETE FROM vocabulary_occurrences")
    suspend fun deleteAllOccurrences()

    @Query("DELETE FROM vocabulary_reviews")
    suspend fun deleteAllReviews()

    @Upsert
    suspend fun upsertWords(items: List<VocabularyWord>)

    @Upsert
    suspend fun upsertOccurrences(items: List<VocabularyOccurrence>)

    @Upsert
    suspend fun upsertReviews(items: List<VocabularyReview>)

    @Transaction
    suspend fun deleteWordCascade(word: VocabularyWord) {
        deleteWord(word)
    }

    @Transaction
    suspend fun replaceAll(
        words: List<VocabularyWord>,
        occurrences: List<VocabularyOccurrence>,
        reviews: List<VocabularyReview>,
    ) {
        deleteAllWords()
        upsertWords(words)
        upsertOccurrences(occurrences)
        upsertReviews(reviews)
    }
}
