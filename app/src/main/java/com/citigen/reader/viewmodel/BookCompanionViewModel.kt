package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.BookCompanionSessionManager
import com.citigen.reader.ui.CompanionChatMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BookCompanionUiState(
    val bookId: String = "",
    val bookTitle: String = "",
    val bookAuthor: String? = null,
    val currentPageZeroBased: Int = 0,
    val activeEngine: ActiveAiEngine = ActiveAiEngine.NONE,
    val isAutoEngine: Boolean = true,
    val availableEngines: List<ActiveAiEngine> = emptyList(),
    val messages: List<CompanionChatMessage> = emptyList(),
    val attachedPassage: String? = null,
    val isThinking: Boolean = false,
    val useWebSearch: Boolean = false,
    val currentPageOnly: Boolean = false,
    val batchProgress: String? = null,
    val exportedText: String? = null,
    val errorMessage: String? = null,
    val ocrMissingMessage: String? = null,
)

class BookCompanionViewModel(
    private val sessionManager: BookCompanionSessionManager,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BookCompanionUiState())
    val uiState: StateFlow<BookCompanionUiState> = _uiState.asStateFlow()
    private var activeBookId: String = ""
    private var observeJob: Job? = null

    fun openForBook(bookId: String, bookTitle: String, bookAuthor: String? = null, currentPageZeroBased: Int = 0, initialPassage: String? = null) {
        activeBookId = bookId
        sessionManager.openForBook(bookId, bookTitle, bookAuthor, currentPageZeroBased, initialPassage)
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            sessionManager.stateFlowFor(bookId).collect { _uiState.value = it }
        }
    }

    fun selectEngine(engine: ActiveAiEngine?) = sessionManager.selectEngine(engine)
    fun toggleWebSearch(enabled: Boolean) { if (activeBookId.isNotBlank()) sessionManager.toggleWebSearch(activeBookId, enabled) }
    fun togglePageScope(pageOnly: Boolean) { if (activeBookId.isNotBlank()) sessionManager.togglePageScope(activeBookId, pageOnly) }
    fun clearPassage() { if (activeBookId.isNotBlank()) sessionManager.clearPassage(activeBookId) }
    fun clearConversation() { if (activeBookId.isNotBlank()) sessionManager.clearConversation(activeBookId) }
    fun clearExportedText() { if (activeBookId.isNotBlank()) sessionManager.clearExportedText(activeBookId) }
    fun dismissError() { if (activeBookId.isNotBlank()) sessionManager.dismissError(activeBookId) }
    fun sendMessage(rawQuestion: String) { if (activeBookId.isNotBlank()) sessionManager.sendMessage(activeBookId, rawQuestion) }
    fun runWholeBookMapReduceSummary(displayPrompt: String = "Summarize the entire book.") { if (activeBookId.isNotBlank()) sessionManager.runWholeBookMapReduceSummary(activeBookId, displayPrompt) }
    fun translateSelectionNow(code: String, name: String) { if (activeBookId.isNotBlank()) sessionManager.translateSelectionNow(activeBookId, code, name) }
    fun translateWholeBook(options: WholeBookTranslationOptions) { if (activeBookId.isNotBlank()) sessionManager.translateWholeBook(activeBookId, options) }
    fun exportWholeBookText() { if (activeBookId.isNotBlank()) sessionManager.exportWholeBookText(activeBookId) }
}
