package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.VocabularyWord
import com.citigen.reader.data.repository.Recall
import com.citigen.reader.data.repository.VocabularyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class VocabularyTab { REVIEW, WORDS, STATS }

data class VocabularyUiState(
    val tab: VocabularyTab = VocabularyTab.REVIEW,
    val search: String = "",
    val reveal: Boolean = false,
    val status: String? = null,
    val reviewedWord: String? = null,
)

class VocabularyViewModel(
    private val repository: VocabularyRepository,
) : ViewModel() {
    val words: StateFlow<List<VocabularyWord>> = repository.words
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val stats = repository.stats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _uiState = MutableStateFlow(VocabularyUiState())
    val uiState: StateFlow<VocabularyUiState> = _uiState.asStateFlow()

    fun setTab(tab: VocabularyTab) {
        _uiState.value = _uiState.value.copy(tab = tab, reveal = false)
    }

    fun setSearch(value: String) {
        _uiState.value = _uiState.value.copy(search = value)
    }

    fun reveal() {
        _uiState.value = _uiState.value.copy(reveal = true)
    }

    fun review(word: VocabularyWord, rating: Recall) {
        viewModelScope.launch {
            val ok = repository.review(word.id, rating)
            _uiState.value = _uiState.value.copy(
                reveal = false,
                status = if (ok) {
                    "Reviewed ${word.word}; next review in ${nextInterval(rating, word.streak)}"
                } else {
                    "This card is not due yet."
                },
                reviewedWord = if (ok) word.word else null,
            )
        }
    }

    fun saveNotes(word: VocabularyWord, notes: String) {
        viewModelScope.launch {
            repository.setNotes(word.id, notes)
            _uiState.value = _uiState.value.copy(status = "Notes saved for ${word.word}.")
        }
    }

    fun saveDefinition(word: VocabularyWord, definition: String) {
        viewModelScope.launch {
            repository.setDefinition(word.id, definition)
            _uiState.value = _uiState.value.copy(status = "Definition updated for ${word.word}.")
        }
    }

    fun remove(word: VocabularyWord) {
        viewModelScope.launch {
            repository.remove(word.id)
            _uiState.value = _uiState.value.copy(status = "Removed ${word.word}.", reveal = false)
        }
    }

    suspend fun exportCsv(): String = repository.exportCsv()

    suspend fun exportJson(): String = repository.exportJson()

    suspend fun importJson(text: String): Int {
        val count = repository.importJson(text)
        _uiState.value = _uiState.value.copy(status = "Imported $count words.")
        return count
    }

    fun clearStatus() {
        _uiState.value = _uiState.value.copy(status = null, reviewedWord = null)
    }

    private fun nextInterval(rating: Recall, streak: Int): String {
        val nextStreak = when (rating) {
            Recall.AGAIN -> 0
            Recall.HARD -> streak.coerceAtMost(14)
            Recall.GOOD -> streak.coerceAtMost(13) + 1
            Recall.EASY -> streak.coerceAtMost(12) + 2
        }
        val minutes = when (rating) {
            Recall.AGAIN -> 5
            Recall.HARD -> maxOf(10, VocabularyRepository.intervalFor(nextStreak) / 2)
            else -> VocabularyRepository.intervalFor(nextStreak)
        }
        return when {
            minutes < 60 -> "$minutes min"
            minutes < 1440 -> "${minutes / 60} h"
            else -> "${minutes / 1440} days"
        }
    }
}
