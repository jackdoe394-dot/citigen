package com.citigen.reader.art

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ImportSheetUiState {
    data object Hidden : ImportSheetUiState
    data class Loading(val url: String) : ImportSheetUiState
    data class Ready(val draft: ImportedArtworkDraft) : ImportSheetUiState
    data class Error(val message: String) : ImportSheetUiState
}

/** Holds the shared-link import sheet state for the whole activity. */
class ArtImportViewModel(
    private val extractor: ArkivismImportExtractor = ArkivismImportExtractor(),
) : ViewModel() {

    private val _sheetState = MutableStateFlow<ImportSheetUiState>(ImportSheetUiState.Hidden)
    val sheetState: StateFlow<ImportSheetUiState> = _sheetState.asStateFlow()

    fun onSharedTextReceived(sharedText: String) {
        _sheetState.value = ImportSheetUiState.Loading(sharedText)
        viewModelScope.launch {
            extractor.extractFromSharedText(sharedText)
                .onSuccess { draft ->
                    _sheetState.value = ImportSheetUiState.Ready(draft)
                }
                .onFailure { err ->
                    _sheetState.value = ImportSheetUiState.Error(
                        err.message ?: "Could not extract artwork from link.",
                    )
                }
        }
    }

    fun dismissSheet() {
        _sheetState.value = ImportSheetUiState.Hidden
    }

    fun saveAndApplyArtwork(
        title: String,
        artistAndMuseum: String,
        imageUrl: String,
        sourceUrl: String,
        onSavedToCache: (ImportedArtworkDraft) -> Unit,
    ) {
        val finalDraft = ImportedArtworkDraft(
            imageUrl = imageUrl,
            title = title.ifBlank { "Untitled Artwork" },
            artistAndMuseum = artistAndMuseum.ifBlank { "CC0 Public Domain" },
            sourceUrl = sourceUrl,
        )
        onSavedToCache(finalDraft)
        _sheetState.value = ImportSheetUiState.Hidden
    }
}
