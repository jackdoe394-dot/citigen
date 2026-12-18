package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.citigen.reader.data.model.LibraryIndexEntry

@Dao
interface LibraryIndexDao {
    @Query("DELETE FROM library_index")
    suspend fun clear()

    @Insert
    suspend fun insertAll(entries: List<LibraryIndexEntry>)

    @Query(
        "SELECT rowid, kind, refId, bookId, title, body, locator FROM library_index " +
            "WHERE library_index MATCH :query LIMIT 120",
    )
    suspend fun search(query: String): List<LibraryIndexEntry>
}
