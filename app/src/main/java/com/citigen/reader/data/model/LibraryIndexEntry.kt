package com.citigen.reader.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

/**
 * One searchable piece of the user's own library: a book, a highlight, a
 * bookmark, a vocabulary word, a dictionary lookup or a saved AI answer.
 *
 * This is a derived FTS table, never the source of truth: it can be rebuilt
 * from the real tables at any time, and every row keeps a reference back to
 * its origin so a result can be opened in context.
 */
@Fts4
@Entity(tableName = "library_index")
data class LibraryIndexEntry(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Long,
    val kind: String,
    /** Original row id, or the book id for BOOK entries. */
    val refId: String,
    /** Empty when the entry is not tied to one book. */
    val bookId: String,
    val title: String,
    val body: String,
    val locator: String,
) {
    companion object {
        const val KIND_BOOK = "BOOK"
        const val KIND_HIGHLIGHT = "HIGHLIGHT"
        const val KIND_BOOKMARK = "BOOKMARK"
        const val KIND_VOCABULARY = "VOCAB"
        const val KIND_DICTIONARY = "DICTIONARY"
        const val KIND_AI = "AI"
    }
}
