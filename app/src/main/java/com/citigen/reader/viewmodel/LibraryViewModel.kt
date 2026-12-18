package com.citigen.reader.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.domain.LibraryFormatGroup
import com.citigen.reader.domain.LibraryQuery
import com.citigen.reader.domain.LibrarySortMode
import com.citigen.reader.domain.LibraryStatusFilter
import com.citigen.reader.domain.searchSortFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val isImporting: Boolean = false,
    val error: String? = null,
)

class LibraryViewModel(
    private val repository: LibraryRepository,
    initialFormat: LibraryFormatGroup = LibraryFormatGroup.ALL,
) : ViewModel() {
    val books: StateFlow<List<Book>> = repository.observeBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _query = MutableStateFlow(LibraryQuery(format = initialFormat))
    val query: StateFlow<LibraryQuery> = _query.asStateFlow()

    val visibleBooks: StateFlow<List<Book>> = combine(books, _query) { list, query ->
        list.searchSortFilter(query)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _openBookEvents = MutableSharedFlow<Book>(extraBufferCapacity = 1)
    val openBookEvents: SharedFlow<Book> = _openBookEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            delay(800)
            runCatching { repository.refreshMissingPageCounts() }
                .onFailure { error ->
                    CrashLogger.noteAiError(
                        CitigenApp.instance.applicationContext,
                        "Refresh page counts",
                        error,
                    )
                }
        }
    }

    fun setQueryText(text: String) {
        _query.value = _query.value.copy(text = text)
    }

    fun setFormat(format: LibraryFormatGroup) {
        _query.value = _query.value.copy(format = format)
    }

    fun setStatus(status: LibraryStatusFilter) {
        _query.value = _query.value.copy(status = status)
    }

    fun setSort(sort: LibrarySortMode) {
        _query.value = _query.value.copy(sort = sort)
    }

    fun clearFilters() {
        _query.value = LibraryQuery()
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = LibraryUiState(isImporting = true)
            val result = repository.import(uri)
            val importedBook = result.getOrNull()
            _uiState.value = LibraryUiState(
                isImporting = false,
                error = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() },
            )
            if (importedBook != null) {
                _openBookEvents.tryEmit(importedBook)
            }
        }
    }

    fun delete(book: Book) {
        viewModelScope.launch { repository.delete(book) }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun scanFolder(treeUri: Uri) {
        viewModelScope.launch {
            _uiState.value = LibraryUiState(isImporting = true)
            val result = repository.scanFolder(treeUri)
            val scan = result.getOrNull()
            _uiState.value = LibraryUiState(
                isImporting = false,
                error = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: when {
                        scan == null -> null
                        scan.found == 0 -> "No supported documents found in this folder"
                        scan.imported == 0 -> "All supported documents are already in your library"
                        else -> null
                    },
            )
        }
    }
}
