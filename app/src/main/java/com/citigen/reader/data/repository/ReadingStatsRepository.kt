package com.citigen.reader.data.repository

import com.citigen.reader.data.db.ReadingStatsDao
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.domain.ReadingStats
import com.citigen.reader.domain.readingStatsOf
import com.citigen.reader.domain.startOfLocalDaysAgo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared session/history recorder for both the Compose reader and the Readium
 * EPUB activity. All dedupe decisions live here so callers only report raw
 * position changes; no reader gesture or rendering code is involved.
 */
class ReadingStatsRepository(private val dao: ReadingStatsDao) {

    private val mutex = Mutex()
    private var activeSessionId: Long? = null
    private var activeBookId: String? = null
    private var lastPositionKey: String? = null
    private var lastProgress = -1f
    private var lastChapterIndex = -1
    private var lastPageIndex = -1
    private val refreshTick = MutableStateFlow(0)

    suspend fun startSession(bookId: String, source: String) = mutex.withLock {
        startLocked(bookId, source)
    }

    private suspend fun startLocked(bookId: String, source: String) {
        val now = System.currentTimeMillis()
        dao.closeStaleSessions(now - STALE_SESSION_MS)
        if (activeSessionId != null && activeBookId == bookId) {
            dao.addPage(activeSessionId!!, 0, now)
            return
        }
        activeSessionId?.let { dao.closeSession(it, now, now) }
        activeSessionId = dao.insertSession(
            com.citigen.reader.data.model.ReadingSession(
                bookId = bookId,
                startedAt = now,
                lastEventAt = now,
                source = source,
            ),
        )
        activeBookId = bookId
        lastPositionKey = null
        lastProgress = -1f
        lastChapterIndex = -1
        lastPageIndex = -1
        refreshTick.value++
    }

    /**
     * Records a committed position change. Repeated events for the same place
     * (scroll frames, EPUB locator + pagination callbacks) are ignored, and only
     * forward movement increments the session page counter.
     */
    suspend fun recordPosition(
        bookId: String,
        chapterIndex: Int,
        pageIndex: Int,
        progress: Float,
        locatorJson: String? = null,
        source: String = "compose",
    ) = mutex.withLock {
        if (activeSessionId == null || activeBookId != bookId) {
            startLocked(bookId, source)
        }
        val key = locatorJson?.let { "L:$it" } ?: "P:$chapterIndex:$pageIndex"
        if (key == lastPositionKey) return@withLock
        val now = System.currentTimeMillis()
        val sessionId = activeSessionId ?: return@withLock
        val forward = if (lastPositionKey == null) {
            false
        } else if (locatorJson == null) {
            // Page-based readers have an exact chapter/page position, so use it
            // instead of progress: going back must never count as a page read.
            chapterIndex > lastChapterIndex ||
                (chapterIndex == lastChapterIndex && pageIndex > lastPageIndex)
        } else {
            progress > lastProgress + 0.0005f
        }
        dao.insertEvent(
            PageHistoryEvent(
                bookId = bookId,
                sessionId = sessionId,
                chapterIndex = chapterIndex,
                pageIndex = pageIndex,
                progress = progress.coerceIn(0f, 1f),
                locatorJson = locatorJson,
                createdAt = now,
            ),
        )
        dao.addPage(sessionId, if (forward && lastPositionKey != null) 1 else 0, now)
        lastPositionKey = key
        lastProgress = progress
        lastChapterIndex = chapterIndex
        lastPageIndex = pageIndex
        if (now - lastPruneAt > PRUNE_INTERVAL_MS) {
            dao.pruneEvents(now - HISTORY_RETENTION_MS)
            lastPruneAt = now
        }
        refreshTick.value++
    }

    suspend fun endSession() = mutex.withLock {
        val id = activeSessionId ?: return@withLock
        val now = System.currentTimeMillis()
        dao.closeSession(id, now, now)
        activeSessionId = null
        activeBookId = null
        lastPositionKey = null
        lastProgress = -1f
        lastChapterIndex = -1
        lastPageIndex = -1
        refreshTick.value++
    }

    /** Recomputes day buckets after a midnight rollover or a restore. */
    fun refresh() {
        refreshTick.value++
    }

    fun observeStats(): Flow<ReadingStats> = combine(
        dao.observeSessionsSince(startOfLocalDaysAgo(60)),
        dao.observeRecentEvents(MAX_HISTORY_EVENTS),
        refreshTick,
    ) { sessions, events, _ -> readingStatsOf(sessions, events) }

    fun observeBookHistory(bookId: String): Flow<List<PageHistoryEvent>> =
        dao.observeBookEvents(bookId, MAX_HISTORY_EVENTS)

    private var lastPruneAt = 0L

    private companion object {
        const val STALE_SESSION_MS = 2L * 60 * 1000
        const val PRUNE_INTERVAL_MS = 6L * 60 * 60 * 1000
        const val HISTORY_RETENTION_MS = 90L * 24 * 60 * 60 * 1000
        const val MAX_HISTORY_EVENTS = 500
    }
}
