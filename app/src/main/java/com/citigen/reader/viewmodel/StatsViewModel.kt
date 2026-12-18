package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.domain.ReadingStats
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class StatsUiState(
    val stats: ReadingStats = ReadingStats.EMPTY,
    val books: List<Book> = emptyList(),
)

class StatsViewModel(
    libraryRepository: LibraryRepository,
    private val statsRepository: ReadingStatsRepository,
) : ViewModel() {
    val uiState: StateFlow<StatsUiState> = combine(
        libraryRepository.observeBooks(),
        statsRepository.observeStats(),
    ) { books, stats -> StatsUiState(stats = stats, books = books) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    fun refresh() = statsRepository.refresh()
}
