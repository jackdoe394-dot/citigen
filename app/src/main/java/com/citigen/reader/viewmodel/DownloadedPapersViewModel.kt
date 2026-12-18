package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.scientific.DownloadedPaperItem
import com.citigen.reader.data.scientific.DownloadedPapersRepository
import com.citigen.reader.data.scientific.PaperLibraryImporter
import com.citigen.reader.data.scientific.ScientificArticle
import com.citigen.reader.data.scientific.ScientificSource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DownloadedPapersViewModel(
    private val repository: DownloadedPapersRepository,
    private val importer: PaperLibraryImporter,
) : ViewModel() {

    val papers: StateFlow<List<DownloadedPaperItem>> = repository.observeDownloadedPapers()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            initialValue = emptyList(),
        )

    val totalStorageBytes: StateFlow<Long> = repository.observePapersStorageBytes()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
            initialValue = 0L,
        )

    private val _deletingIds = MutableStateFlow<Set<String>>(emptySet())
    val deletingIds: StateFlow<Set<String>> = _deletingIds.asStateFlow()

    private val _isClearingAll = MutableStateFlow(false)
    val isClearingAll: StateFlow<Boolean> = _isClearingAll.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _openBookEvents = MutableSharedFlow<String>()
    val openBookEvents: SharedFlow<String> = _openBookEvents.asSharedFlow()

    fun openPaper(item: DownloadedPaperItem) {
        viewModelScope.launch {
            if (!item.pdfFile.isFile) {
                _messages.emit("The PDF file is no longer on this device.")
                return@launch
            }
            if (item.bookId != null) {
                _openBookEvents.emit(item.bookId)
                return@launch
            }
            val source = ScientificSource.entries.firstOrNull {
                it.displayName.equals(item.sourceLabel, ignoreCase = true)
            } ?: ScientificSource.ARXIV
            val article = ScientificArticle(
                id = item.id,
                title = item.title,
                authors = item.authors?.split(",")
                    ?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                source = source,
            )
            importer.importDownloadedPaper(
                pdfFile = item.pdfFile,
                id = item.id,
                title = item.title,
                author = item.authors,
            ).onSuccess { book ->
                _openBookEvents.emit(book.id)
            }.onFailure { error ->
                _messages.emit(error.message ?: "Could not open the PDF")
            }
        }
    }

    fun deletePaper(item: DownloadedPaperItem) {
        if (item.id in _deletingIds.value) return
        viewModelScope.launch {
            _deletingIds.update { it + item.id }
            try {
                repository.deletePaper(item)
                    .onSuccess { _messages.emit("Deleted \"${item.title}\"") }
                    .onFailure { error ->
                        _messages.emit(error.message ?: "Could not delete the paper")
                    }
            } finally {
                _deletingIds.update { it - item.id }
            }
        }
    }

    fun clearAllPapers() {
        if (_isClearingAll.value) return
        viewModelScope.launch {
            _isClearingAll.value = true
            try {
                repository.deleteAllDownloadedPapers()
                    .onSuccess { count ->
                        _messages.emit(
                            if (count == 1) "Cleared 1 paper" else "Cleared $count papers",
                        )
                    }
                    .onFailure { error ->
                        _messages.emit(error.message ?: "Could not clear downloaded papers")
                    }
            } finally {
                _isClearingAll.value = false
            }
        }
    }
}
