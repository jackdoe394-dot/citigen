package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.citigen.reader.data.model.ResearchResourceNote
import kotlinx.coroutines.flow.Flow

@Dao
interface ResearchResourceNoteDao {
    @Query("SELECT * FROM research_resource_notes")
    fun observeAll(): Flow<List<ResearchResourceNote>>

    @Query("SELECT * FROM research_resource_notes")
    suspend fun allSnapshot(): List<ResearchResourceNote>

    @Query("SELECT * FROM research_resource_notes WHERE resourceId = :resourceId LIMIT 1")
    suspend fun getById(resourceId: String): ResearchResourceNote?

    @Upsert
    suspend fun upsert(note: ResearchResourceNote)

    @Query("DELETE FROM research_resource_notes")
    suspend fun clear()

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun restoreAll(notes: List<ResearchResourceNote>)
}
