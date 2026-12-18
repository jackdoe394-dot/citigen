package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.LibraryIndexEntry
import com.citigen.reader.data.repository.LibraryIndexRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LibrarySearchUiState(
    val query: String = "",
    val indexing: Boolean = false,
    val indexedCount: Int? = null,
    val results: List<LibraryIndexEntry> = emptyList(),
    val error: String? = null,
)

/**
 * Searches everything the user owns - books, highlights, bookmarks,
 * vocabulary, dictionary lookups and saved AI answers - through one index.
 */
class LibrarySearchViewModel(
    private val repository: LibraryIndexRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(LibrarySearchUiState())
    val uiState: StateFlow<LibrarySearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(indexing = true)
            val result = runCatching { repository.ensureIndexed() }
            _uiState.value = _uiState.value.copy(
                indexing = false,
                indexedCount = result.getOrNull() ?: _uiState.value.indexedCount,
                error = result.exceptionOrNull()?.message,
            )
            val query = _uiState.value.query
            if (query.trim().length >= 2) runSearch(query)
        }
    }

    fun setQuery(value: String) {
        _uiState.value = _uiState.value.copy(query = value)
        searchJob?.cancel()
        if (value.trim().length < 2) {
            _uiState.value = _uiState.value.copy(results = emptyList())
            return
        }
        searchJob = viewModelScope.launch {
            delay(250)
            runSearch(value)
        }
    }

    /** Rebuilds the index after new highlights, notes or imports. */
    fun refresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(indexing = true, error = null)
            val result = runCatching { repository.rebuild() }
            _uiState.value = _uiState.value.copy(
                indexing = false,
                indexedCount = result.getOrNull() ?: _uiState.value.indexedCount,
                error = result.exceptionOrNull()?.message,
            )
            val query = _uiState.value.query
            if (query.trim().length >= 2) runSearch(query)
        }
    }

    private suspend fun runSearch(query: String) {
        val results = repository.search(query)
        _uiState.value = _uiState.value.copy(results = results)
    }
}
