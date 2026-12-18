package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.db.ResearchResourceNoteDao
import com.citigen.reader.data.model.ResearchResourceNote
import com.citigen.reader.data.research.Civilization
import com.citigen.reader.data.research.ResearchDirectoryData
import com.citigen.reader.data.research.ResearchFilterSelection
import com.citigen.reader.data.research.ResearchFilterStore
import com.citigen.reader.data.research.ResearchRegion
import com.citigen.reader.data.research.ResearchResource
import com.citigen.reader.data.research.ResearchSubject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResearchDirectoryUiState(
    val query: String = "",
    val subjects: Set<ResearchSubject> = emptySet(),
    val themes: Set<String> = emptySet(),
    val resourceIds: Set<String> = emptySet(),
    val region: ResearchRegion? = null,
    val civilizationId: String? = null,
    val favoritesOnly: Boolean = false,
    val notes: Map<String, ResearchResourceNote> = emptyMap(),
    val resources: List<ResearchResource> = emptyList(),
    val civilizations: List<Civilization> = emptyList(),
    val allThemes: List<String> = emptyList(),
) {
    val activeFilters: Int
        get() = subjects.size + themes.size + resourceIds.size +
            (if (region != null) 1 else 0) +
            (if (civilizationId != null) 1 else 0) +
            (if (favoritesOnly) 1 else 0)

    fun selection(): ResearchFilterSelection = ResearchFilterSelection(
        subjects = subjects,
        themes = themes,
        resourceIds = resourceIds,
        region = region,
        civilizationId = civilizationId,
        favoritesOnly = favoritesOnly,
    )
}

/**
 * Filters the research directory by the three requested axes - Themes,
 * Subjects and Search engines - plus separate Region and Civilization
 * filters. Every filter is a multi-select except Region and Civilization.
 *
 * The selection itself lives in [ResearchFilterStore] so the Science screen
 * searches exactly the databases shown here.
 */
class ResearchDirectoryViewModel(
    private val noteDao: ResearchResourceNoteDao,
    private val filterStore: ResearchFilterStore,
) : ViewModel() {
    private val allThemes = ResearchDirectoryData.resources
        .flatMap { it.themes }
        .map { it.lowercase() }
        .distinct()
        .sorted()

    private val _uiState = MutableStateFlow(
        applyFilters(
            ResearchDirectoryUiState(allThemes = allThemes),
        ),
    )
    val uiState: StateFlow<ResearchDirectoryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            filterStore.selection.collect { selection ->
                _uiState.update { state ->
                    applyFilters(
                        state.copy(
                            subjects = selection.subjects,
                            themes = selection.themes,
                            resourceIds = selection.resourceIds,
                            region = selection.region,
                            civilizationId = selection.civilizationId,
                            favoritesOnly = selection.favoritesOnly,
                        ),
                    )
                }
            }
        }
        viewModelScope.launch {
            noteDao.observeAll().collect { notes ->
                _uiState.update { state ->
                    applyFilters(state.copy(notes = notes.associateBy { it.resourceId }))
                }
            }
        }
    }

    fun setQuery(value: String) = _uiState.update { applyFilters(it.copy(query = value)) }

    fun toggleSubject(subject: ResearchSubject) = filterStore.toggleSubject(subject)

    fun toggleTheme(theme: String) = filterStore.toggleTheme(theme)

    fun toggleResource(resourceId: String) = filterStore.toggleResource(resourceId)

    fun setRegion(region: ResearchRegion?) = filterStore.setRegion(region)

    fun setCivilization(civilizationId: String?) =
        filterStore.setCivilization(civilizationId)

    fun toggleFavoritesOnly() = filterStore.toggleFavoritesOnly()

    fun clearFilters() = filterStore.clear()

    fun setFavorite(resourceId: String, favorite: Boolean) {
        viewModelScope.launch {
            val existing = noteDao.getById(resourceId)
            noteDao.upsert(
                existing?.copy(favorite = favorite, updatedAt = System.currentTimeMillis())
                    ?: ResearchResourceNote(
                        resourceId = resourceId,
                        favorite = favorite,
                        updatedAt = System.currentTimeMillis(),
                    ),
            )
        }
    }

    fun saveNote(resourceId: String, note: String) {
        viewModelScope.launch {
            val existing = noteDao.getById(resourceId)
            noteDao.upsert(
                existing?.copy(note = note.trim(), updatedAt = System.currentTimeMillis())
                    ?: ResearchResourceNote(
                        resourceId = resourceId,
                        note = note.trim(),
                        updatedAt = System.currentTimeMillis(),
                    ),
            )
        }
    }

    private fun applyFilters(state: ResearchDirectoryUiState): ResearchDirectoryUiState {
        val selection = state.selection()
        return state.copy(
            resources = filterStore.filterResources(selection, state.notes, state.query),
            civilizations = filterStore.filterCivilizations(selection, state.query),
        )
    }
}
