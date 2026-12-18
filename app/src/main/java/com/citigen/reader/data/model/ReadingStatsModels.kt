package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One reading window. A window is opened when a reader starts and closed when
 * it is left; stale windows are closed on the next start so process death
 * cannot leave them open forever.
 */
@Entity(
    tableName = "reading_sessions",
    indices = [Index("bookId"), Index("startedAt")],
)
data class ReadingSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val lastEventAt: Long = System.currentTimeMillis(),
    /** Forward position changes recorded while this window was active. */
    val pagesRead: Int = 0,
    /** compose | epub */
    val source: String = "compose",
)

/** A committed position change. Never written for raw scroll frames. */
@Entity(
    tableName = "page_history",
    indices = [Index("bookId"), Index("createdAt")],
)
data class PageHistoryEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val sessionId: Long? = null,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val progress: Float = 0f,
    /** Exact Readium locator when the event came from the EPUB reader. */
    val locatorJson: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)
