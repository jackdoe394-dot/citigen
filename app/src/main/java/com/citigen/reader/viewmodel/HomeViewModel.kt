package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.domain.HomeDashboard
import com.citigen.reader.domain.homeDashboardOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(val dashboard: HomeDashboard = homeDashboardOf(emptyList(), 0))

/** Home aggregates the full shelf, independent of library filters. */
class HomeViewModel(
    repository: LibraryRepository,
    statsRepository: ReadingStatsRepository,
) : ViewModel() {
    val uiState: StateFlow<HomeUiState> = combine(
        repository.observeBooks(),
        repository.observeAllHighlights(),
        repository.observeAllBookmarks(),
        statsRepository.observeStats(),
    ) { books, highlights, bookmarks, stats ->
        HomeUiState(
            homeDashboardOf(books, highlights.size + bookmarks.size).copy(stats = stats),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
