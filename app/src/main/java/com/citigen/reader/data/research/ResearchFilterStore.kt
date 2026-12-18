package com.citigen.reader.data.research

import com.citigen.reader.data.model.ResearchResourceNote
import com.citigen.reader.data.scientific.ScientificSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The one filter selection shared by the research directory and the Science
 * search. The directory edits it; the Science screen reads it and turns it into
 * the set of databases to query. Keeping it here means the two screens can
 * never disagree about what "selected" means.
 */
data class ResearchFilterSelection(
    val subjects: Set<ResearchSubject> = emptySet(),
    val themes: Set<String> = emptySet(),
    val resourceIds: Set<String> = emptySet(),
    val region: ResearchRegion? = null,
    val civilizationId: String? = null,
    val favoritesOnly: Boolean = false,
) {
    val activeCount: Int
        get() = subjects.size + themes.size + resourceIds.size +
            (if (region != null) 1 else 0) +
            (if (civilizationId != null) 1 else 0) +
            (if (favoritesOnly) 1 else 0)
}

class ResearchFilterStore {
    private val _selection = MutableStateFlow(ResearchFilterSelection())
    val selection: StateFlow<ResearchFilterSelection> = _selection.asStateFlow()

    fun toggleSubject(subject: ResearchSubject) = _selection.update {
        it.copy(subjects = it.subjects.toggle(subject))
    }

    fun toggleTheme(theme: String) = _selection.update {
        it.copy(themes = it.themes.toggle(theme))
    }

    fun toggleResource(resourceId: String) = _selection.update {
        it.copy(resourceIds = it.resourceIds.toggle(resourceId))
    }

    fun setRegion(region: ResearchRegion?) = _selection.update { it.copy(region = region) }

    fun setCivilization(civilizationId: String?) = _selection.update {
        it.copy(civilizationId = civilizationId)
    }

    fun toggleFavoritesOnly() = _selection.update {
        it.copy(favoritesOnly = !it.favoritesOnly)
    }

    fun clear() = _selection.update { ResearchFilterSelection() }

    /** Every API-backed database the current filters select. */
    fun selectedApiSources(
        notes: Map<String, ResearchResourceNote> = emptyMap(),
    ): List<ScientificSource> = filterResources(
        // Favorites is a browsing filter; it must not shrink the searched set.
        selection = _selection.value.copy(favoritesOnly = false),
        notes = notes,
        query = "",
    ).mapNotNull { it.apiSource }.distinct()

    /** Selected databases that have no API and need the web-search bridge. */
    fun selectedWebResources(
        notes: Map<String, ResearchResourceNote> = emptyMap(),
    ): List<ResearchResource> = currentResources(notes).filter { it.apiSource == null }

    /** Every resource that survives the current non-browsing filters. */
    fun currentResources(
        notes: Map<String, ResearchResourceNote> = emptyMap(),
    ): List<ResearchResource> = filterResources(
        selection = _selection.value.copy(favoritesOnly = false),
        notes = notes,
        query = "",
    )

    fun filterResources(
        selection: ResearchFilterSelection,
        notes: Map<String, ResearchResourceNote>,
        query: String,
    ): List<ResearchResource> {
        val tokens = query.trim().lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val civilizationResources = selection.civilizationId
            ?.let { id -> ResearchDirectoryData.civilizations.firstOrNull { it.id == id } }
            ?.resourceIds
            ?.toSet()
        val regionResources = selection.region
            ?.takeIf { selection.civilizationId == null }
            ?.let { region ->
                ResearchDirectoryData.civilizations
                    .filter { it.region == region }
                    .flatMap { it.resourceIds }
                    .toSet()
            }
            ?.takeIf { it.isNotEmpty() }

        return ResearchDirectoryData.resources.filter { resource ->
            (selection.subjects.isEmpty() || selection.subjects.any { it in resource.subjects }) &&
                (selection.themes.isEmpty() || selection.themes.any { theme ->
                    resource.themes.any { it.equals(theme, ignoreCase = true) }
                }) &&
                (selection.resourceIds.isEmpty() || resource.id in selection.resourceIds) &&
                (civilizationResources == null || resource.id in civilizationResources) &&
                (regionResources == null || resource.id in regionResources) &&
                (!selection.favoritesOnly || notes[resource.id]?.favorite == true) &&
                (tokens.isEmpty() || tokens.all { token ->
                    resource.matches(token, notes[resource.id]?.note)
                })
        }
    }

    fun filterCivilizations(
        selection: ResearchFilterSelection,
        query: String,
    ): List<Civilization> {
        val tokens = query.trim().lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return ResearchDirectoryData.civilizations.filter { civilization ->
            (selection.region == null || civilization.region == selection.region) &&
                (selection.civilizationId == null || civilization.id == selection.civilizationId) &&
                (tokens.isEmpty() || tokens.all { token ->
                    civilization.name.lowercase().contains(token) ||
                        civilization.region.label.lowercase().contains(token) ||
                        civilization.resourceIds.any { resourceId ->
                            ResearchDirectoryData.resources
                                .firstOrNull { it.id == resourceId }
                                ?.name?.lowercase()?.contains(token) == true
                        }
                })
        }
    }

    private fun ResearchResource.matches(token: String, note: String?): Boolean =
        name.lowercase().contains(token) ||
            description.lowercase().contains(token) ||
            url.lowercase().contains(token) ||
            themes.any { it.contains(token) } ||
            subjects.any { it.label.lowercase().contains(token) } ||
            (!note.isNullOrBlank() && note.lowercase().contains(token))

    private fun <T> Set<T>.toggle(value: T): Set<T> =
        if (value in this) this - value else this + value
}
