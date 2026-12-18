package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.citigen.reader.data.model.DownloadQueueItem
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadQueueDao {
    @Query("SELECT * FROM download_queue ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<DownloadQueueItem>>

    @Query(
        "SELECT * FROM download_queue WHERE status = 'WAITING' " +
            "ORDER BY createdAt ASC LIMIT 1",
    )
    suspend fun nextWaiting(): DownloadQueueItem?

    @Query(
        "SELECT * FROM download_queue WHERE downloadUrl = :url " +
            "AND status IN ('WAITING', 'RUNNING') LIMIT 1",
    )
    suspend fun activeForUrl(url: String): DownloadQueueItem?

    @Insert
    suspend fun insert(item: DownloadQueueItem): Long

    @Query(
        "UPDATE download_queue SET status = :status, progress = :progress, " +
            "error = :error, updatedAt = :now WHERE id = :id",
    )
    suspend fun setState(
        id: Long,
        status: String,
        progress: Float,
        error: String?,
        now: Long,
    )

    /** A killed worker must not leave an item stuck as running forever. */
    @Query(
        "UPDATE download_queue SET status = 'WAITING', progress = 0 " +
            "WHERE status = 'RUNNING'",
    )
    suspend fun resetRunning()

    @Query("DELETE FROM download_queue WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM download_queue WHERE status = 'DONE'")
    suspend fun clearDone()

    @Query(
        "UPDATE download_queue SET status = 'WAITING', progress = 0, error = NULL " +
            "WHERE status = 'FAILED'",
    )
    suspend fun retryFailed()
}
