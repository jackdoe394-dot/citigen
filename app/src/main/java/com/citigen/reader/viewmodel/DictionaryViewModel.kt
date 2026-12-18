package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.repository.DefinitionResult
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.VocabularyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DictionaryUiState(
    val query: String = "",
    val manualWord: String = "",
    val manualDefinition: String = "",
    val result: DefinitionResult? = null,
    val status: String? = null,
    val isLoading: Boolean = false,
    val inVocabulary: Boolean = false,
)

class DictionaryViewModel(
    private val dictionaryRepository: DictionaryRepository,
    private val vocabularyRepository: VocabularyRepository,
    private val settingsRepository: SettingsRepository,
    libraryRepository: LibraryRepository,
) : ViewModel() {
    val entries: StateFlow<List<DictionaryEntry>> = libraryRepository.observeDictionary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(DictionaryUiState())
    val uiState: StateFlow<DictionaryUiState> = _uiState.asStateFlow()

    fun setQuery(value: String) {
        _uiState.value = _uiState.value.copy(query = value)
    }

    fun setManualWord(value: String) {
        _uiState.value = _uiState.value.copy(manualWord = value)
    }

    fun setManualDefinition(value: String) {
        _uiState.value = _uiState.value.copy(manualDefinition = value)
    }

    fun lookup() {
        val word = _uiState.value.query.trim()
        if (word.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, status = null, inVocabulary = false)
            val settings = settingsRepository.settings.value
            val outcome = dictionaryRepository.define(
                rawWord = word,
                bookLanguage = null,
                targetLanguage = settings.dictionary.altLanguage.takeIf { it != "none" }
                    ?: settings.ai.targetLanguage,
            )
            when (outcome) {
                is com.citigen.reader.data.repository.DefinitionOutcome.Found -> {
                    val result = outcome.result
                    dictionaryRepository.lookup(result.word)
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        result = result,
                        query = result.word,
                        status = null,
                        inVocabulary = isSaved(result.word),
                    )
                }
                com.citigen.reader.data.repository.DefinitionOutcome.NotFound -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        status = "No definition was found for \"$word\".",
                    )
                }
                is com.citigen.reader.data.repository.DefinitionOutcome.Failed -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        status = "${outcome.message} (${outcome.host})",
                    )
                }
            }
        }
    }

    fun addManual() {
        val state = _uiState.value
        viewModelScope.launch {
            dictionaryRepository.addManual(state.manualWord, state.manualDefinition).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        manualWord = "",
                        manualDefinition = "",
                        status = "Saved to your dictionary.",
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(status = error.message ?: "Could not save this word.")
                },
            )
        }
    }

    fun saveToVocabulary() {
        val result = _uiState.value.result ?: return
        viewModelScope.launch {
            val settings = settingsRepository.settings.value
            val saved = vocabularyRepository.collect(
                rawWord = result.word,
                definition = dictionaryRepository.flatten(result),
                language = result.sourceLanguage.ifBlank { "en" },
                translationLanguage = settings.dictionary.altLanguage.takeIf { it != "none" }
                    ?: settings.ai.targetLanguage,
                bookId = null,
                bookTitle = null,
                locator = null,
                sentence = null,
            )
            _uiState.value = _uiState.value.copy(
                inVocabulary = saved != null,
                status = if (saved != null) "Saved ${result.word} to your vocabulary." else "Could not save this word.",
            )
        }
    }

    fun refreshVocabularyState() {
        val word = _uiState.value.result?.word ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(inVocabulary = isSaved(word))
        }
    }

    private suspend fun isSaved(word: String): Boolean = vocabularyRepository.isSaved(word)

    fun delete(entry: DictionaryEntry) {
        viewModelScope.launch { dictionaryRepository.deleteEntry(entry) }
    }

    fun clearStatus() {
        _uiState.value = _uiState.value.copy(status = null)
    }
}
