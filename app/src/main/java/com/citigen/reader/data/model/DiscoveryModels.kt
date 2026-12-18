package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A topic attached to a library book, used to build recommendation seeds. */
@Entity(
    tableName = "book_subjects",
    indices = [
        Index(value = ["bookId", "normalized"], unique = true),
        Index("bookId"),
    ],
)
data class BookSubject(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val subject: String,
    val normalized: String,
    /** OPEN_LIBRARY, GOOGLE_BOOKS, GUTENBERG, EUROPEANA, EPUB or AI. */
    val source: String,
    val weight: Float = 1f,
    val fetchedAt: Long = System.currentTimeMillis(),
)

/** A verified catalog candidate shown by the AI screen's similar-books tool. */
data class Recommendation(
    val id: String,
    val seedBookId: String? = null,
    val seedTitle: String? = null,
    /** AUTHOR, SUBJECT or SERIES. */
    val kind: String = KIND_SUBJECT,
    val title: String,
    val author: String? = null,
    val authorKey: String? = null,
    val catalogSource: String,
    val catalogId: String,
    val catalogUrl: String? = null,
    val coverUrl: String? = null,
    val description: String? = null,
    /** JSON array of subject strings. */
    val subjectsJson: String? = null,
    val series: String? = null,
    val seriesIndex: String? = null,
    val language: String? = null,
    val year: Int? = null,
    val score: Float = 0f,
    /** Human-readable reason, e.g. "Same author: Jane Austen". */
    val reasons: String? = null,
    /** One-line explanation written by the summary model over verified candidates. */
    val aiWhy: String? = null,
    val downloadUrl: String? = null,
    /** EPUB, PDF or TXT when a free copy was verified. */
    val downloadFormat: String? = null,
    /** GUTENBERG, STANDARD_EBOOKS or OPEN_LIBRARY. */
    val downloadSource: String? = null,
    val dismissed: Boolean = false,
    val addedBookId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val refreshedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val KIND_AUTHOR = "AUTHOR"
        const val KIND_SUBJECT = "SUBJECT"
        const val KIND_SERIES = "SERIES"
    }
}
