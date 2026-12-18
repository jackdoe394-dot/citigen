package com.citigen.reader.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.citigen.reader.data.model.BookSubject

@Dao
interface DiscoveryDao {
    @Query("SELECT * FROM book_subjects")
    suspend fun allSubjects(): List<BookSubject>

    @Upsert
    suspend fun upsertSubjects(subjects: List<BookSubject>)

    @Query("DELETE FROM book_subjects WHERE bookId = :bookId")
    suspend fun clearSubjects(bookId: String)

    @Transaction
    suspend fun replaceSubjects(bookId: String, subjects: List<BookSubject>) {
        clearSubjects(bookId)
        upsertSubjects(subjects)
    }
}
