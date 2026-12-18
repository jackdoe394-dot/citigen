package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.citigen.reader.data.model.TranslationJob
import kotlinx.coroutines.flow.Flow

@Dao
interface TranslationJobDao {
    @Query("SELECT * FROM translation_jobs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TranslationJob>>

    @Query("SELECT * FROM translation_jobs WHERE id = :id")
    suspend fun get(id: String): TranslationJob?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: TranslationJob)

    @Query("DELETE FROM translation_jobs WHERE id = :id")
    suspend fun delete(id: String)

    @Query(
        "UPDATE translation_jobs SET status = :status, message = :message, " +
            "updatedAt = :now WHERE id = :id",
    )
    suspend fun setStatus(id: String, status: String, message: String?, now: Long)

    @Query(
        "UPDATE translation_jobs SET engineOverride = :engineOverride, status = :status, " +
            "message = :message, updatedAt = :now WHERE id = :id",
    )
    suspend fun updateEngineAndStatus(
        id: String,
        engineOverride: String,
        status: String,
        message: String?,
        now: Long,
    )

    @Query(
        "UPDATE translation_jobs SET totalSegments = :total, doneSegments = :done, " +
            "message = :message, updatedAt = :now WHERE id = :id",
    )
    suspend fun setProgress(id: String, total: Int, done: Int, message: String?, now: Long)

    @Query(
        "UPDATE translation_jobs SET status = 'COMPLETED', epubPath = :epubPath, " +
            "savedBookId = :savedBookId, message = :message, updatedAt = :now WHERE id = :id",
    )
    suspend fun setCompleted(
        id: String,
        epubPath: String?,
        savedBookId: String?,
        message: String?,
        now: Long,
    )

    /** A process killed mid-run must not leave a job stuck as "Translating". */
    @Query(
        "UPDATE translation_jobs SET status = 'PAUSED', " +
            "message = 'Stopped. Tap Continue to resume.', updatedAt = :now " +
            "WHERE status = 'RUNNING'",
    )
    suspend fun resetRunning(now: Long)
}
