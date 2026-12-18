package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.data.model.ReadingSession
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingStatsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ReadingSession): Long

    @Query("SELECT * FROM reading_sessions WHERE endedAt IS NULL AND lastEventAt >= :since ORDER BY lastEventAt DESC LIMIT 1")
    suspend fun reusableSession(since: Long): ReadingSession?

    @Query("UPDATE reading_sessions SET endedAt = :endedAt, lastEventAt = :lastEventAt WHERE id = :id")
    suspend fun closeSession(id: Long, endedAt: Long, lastEventAt: Long)

    @Query("UPDATE reading_sessions SET pagesRead = pagesRead + :delta, lastEventAt = :at WHERE id = :id")
    suspend fun addPage(id: Long, delta: Int, at: Long)

    @Query("SELECT * FROM reading_sessions WHERE startedAt >= :from ORDER BY startedAt DESC")
    fun observeSessionsSince(from: Long): Flow<List<ReadingSession>>

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int): Flow<List<ReadingSession>>

    @Query("UPDATE reading_sessions SET endedAt = lastEventAt WHERE endedAt IS NULL AND lastEventAt < :cutoff")
    suspend fun closeStaleSessions(cutoff: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: PageHistoryEvent): Long

    @Query("SELECT * FROM page_history ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentEvents(limit: Int): Flow<List<PageHistoryEvent>>

    @Query("SELECT * FROM page_history WHERE bookId = :bookId ORDER BY createdAt DESC LIMIT :limit")
    fun observeBookEvents(bookId: String, limit: Int): Flow<List<PageHistoryEvent>>

    @Query("DELETE FROM page_history WHERE createdAt < :cutoff")
    suspend fun pruneEvents(cutoff: Long)

    // --- Backup/restore ---------------------------------------------------------

    @Query("SELECT * FROM reading_sessions")
    suspend fun allSessions(): List<ReadingSession>

    @Query("SELECT * FROM page_history")
    suspend fun allEvents(): List<PageHistoryEvent>

    @Query("DELETE FROM reading_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM page_history")
    suspend fun deleteAllEvents()

    @Upsert
    suspend fun upsertSessions(items: List<ReadingSession>)

    @Upsert
    suspend fun upsertEvents(items: List<PageHistoryEvent>)

    @Transaction
    suspend fun replaceAll(sessions: List<ReadingSession>, events: List<PageHistoryEvent>) {
        deleteAllSessions()
        deleteAllEvents()
        upsertSessions(sessions)
        upsertEvents(events)
    }
}
