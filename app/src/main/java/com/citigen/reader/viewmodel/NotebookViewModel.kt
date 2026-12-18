package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.db.BookDao
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.Highlight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class NotebookFilter(val label: String) {
    ALL("All"),
    HIGHLIGHTS("Highlights"),
    BOOKMARKS("Bookmarks"),
    AI_NOTES("AI Notes"),
}

data class NotebookEntry(
    val id: String,
    val type: NotebookFilter,
    val bookId: String,
    val bookTitle: String,
    val formatLabel: String,
    val locationLabel: String,
    val content: String,
    val note: String? = null,
    val createdAt: Long,
)

data class NotebookUiState(
    val filter: NotebookFilter = NotebookFilter.ALL,
    val query: String = "",
    val entries: List<NotebookEntry> = emptyList(),
)

class NotebookViewModel(bookDao: BookDao) : ViewModel() {
    private val filter = MutableStateFlow(NotebookFilter.ALL)
    private val query = MutableStateFlow("")

    val uiState: StateFlow<NotebookUiState> = combine(
        bookDao.observeBooks(),
        bookDao.observeAllHighlights(),
        bookDao.observeAllBookmarks(),
        bookDao.observeAllAiInteractions(),
        combine(filter, query) { f, q -> f to q },
    ) { books, highlights, bookmarks, aiList, (activeFilter, q) ->
        val bookMap: Map<String, Book> = books.associateBy { it.id }
        val all = buildList {
            highlights.forEach { h: Highlight ->
                val book = bookMap[h.bookId]
                add(
                    NotebookEntry(
                        id = "h-${h.id}",
                        type = NotebookFilter.HIGHLIGHTS,
                        bookId = h.bookId,
                        bookTitle = book?.title ?: "Book",
                        formatLabel = book?.format?.displayName ?: "DOC",
                        locationLabel = if (h.pageIndex > 0) "Page ${h.pageIndex + 1}" else "Ch. ${h.chapterIndex + 1}",
                        content = h.text,
                        note = h.note,
                        createdAt = h.createdAt,
                    ),
                )
            }
            bookmarks.forEach { b: Bookmark ->
                val book = bookMap[b.bookId]
                add(
                    NotebookEntry(
                        id = "b-${b.id}",
                        type = NotebookFilter.BOOKMARKS,
                        bookId = b.bookId,
                        bookTitle = book?.title ?: "Book",
                        formatLabel = book?.format?.displayName ?: "DOC",
                        locationLabel = if (b.pageIndex > 0) "Page ${b.pageIndex + 1}" else "Ch. ${b.chapterIndex + 1}",
                        content = b.label?.takeIf { it.isNotBlank() } ?: "Bookmark at page ${b.pageIndex + 1}",
                        createdAt = b.createdAt,
                    ),
                )
            }
            aiList.forEach { a: AiInteraction ->
                val book = bookMap[a.bookId]
                add(
                    NotebookEntry(
                        id = "a-${a.id}",
                        type = NotebookFilter.AI_NOTES,
                        bookId = a.bookId,
                        bookTitle = book?.title ?: "Book",
                        formatLabel = book?.format?.displayName ?: "AI",
                        locationLabel = if (a.chapterIndex >= 0) "Ch. ${a.chapterIndex + 1}" else a.kind,
                        content = a.response,
                        note = a.prompt,
                        createdAt = a.createdAt,
                    ),
                )
            }
        }.sortedByDescending { it.createdAt }

        val needle = q.trim().lowercase()
        val filtered = all.filter { entry ->
            val matchType = activeFilter == NotebookFilter.ALL || entry.type == activeFilter
            val matchQuery = needle.isEmpty() ||
                entry.bookTitle.lowercase().contains(needle) ||
                entry.content.lowercase().contains(needle) ||
                (entry.note?.lowercase()?.contains(needle) == true)
            matchType && matchQuery
        }

        NotebookUiState(filter = activeFilter, query = q, entries = filtered)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NotebookUiState(),
    )

    fun setFilter(next: NotebookFilter) {
        filter.value = next
    }

    fun setQuery(next: String) {
        query.value = next
    }

    fun exportMarkdown(entries: List<NotebookEntry>): String = buildString {
        appendLine("# Reading Notebook")
        appendLine()
        entries.groupBy { it.bookTitle }.forEach { (title, items) ->
            appendLine("## $title")
            appendLine()
            items.forEach { item ->
                appendLine("- **[${item.type.label} · ${item.locationLabel}]** ${item.content.replace("\n", " ")}")
                if (!item.note.isNullOrBlank()) {
                    appendLine("  > Note: ${item.note.replace("\n", " ")}")
                }
            }
            appendLine()
        }
    }
}
