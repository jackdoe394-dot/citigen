package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vocabulary_words",
    indices = [
        Index(value = ["normalized", "language"], unique = true),
        Index(value = ["dueAt"]),
    ],
)
data class VocabularyWord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val normalized: String,
    val language: String,
    val definition: String? = null,
    val translationLanguage: String? = null,
    val notes: String = "",
    val contextSentence: String? = null,
    val bookId: String? = null,
    val locator: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val dueAt: Long = addedAt,
    val reviewedAt: Long? = null,
    val streak: Int = 0,
    val intervalMinutes: Int = 0,
    val repetitions: Int = 0,
    val definitionEdited: Boolean = false,
    val searchText: String = "",
)

@Entity(
    tableName = "vocabulary_occurrences",
    indices = [
        Index(value = ["wordId"]),
        Index(value = ["bookId"]),
        Index(value = ["wordId", "occurrenceKey"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = VocabularyWord::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class VocabularyOccurrence(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordId: Long,
    val bookId: String = "",
    val bookTitle: String = "",
    val locationKey: String = "",
    val locator: String? = null,
    val sentence: String? = null,
    val lastSeenAt: Long = System.currentTimeMillis(),
    val encounters: Int = 1,
    val occurrenceKey: String = "$bookId|$locationKey",
)

@Entity(
    tableName = "vocabulary_reviews",
    indices = [
        Index(value = ["wordId"]),
        Index(value = ["reviewedAt"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = VocabularyWord::class,
            parentColumns = ["id"],
            childColumns = ["wordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class VocabularyReview(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wordId: Long,
    val rating: String,
    val reviewedAt: Long,
    val intervalMinutes: Int,
    val dueAt: Long,
    val firstReview: Boolean = false,
)

data class VocabularyStats(
    val total: Int = 0,
    val newWords: Int = 0,
    val learning: Int = 0,
    val learned: Int = 0,
    val due: Int = 0,
    val reviewsToday: Int = 0,

)
