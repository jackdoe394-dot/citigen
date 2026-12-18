@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.citigen.reader.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.research.Civilization
import com.citigen.reader.data.research.ResearchDirectoryData
import com.citigen.reader.data.research.ResearchRegion
import com.citigen.reader.data.research.ResearchResource
import com.citigen.reader.data.research.ResearchResourceKind
import com.citigen.reader.data.research.ResearchSubject
import com.citigen.reader.data.scientific.ScientificSource
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.ui.research.CivilizationFactsSheet
import com.citigen.reader.viewmodel.ResearchDirectoryUiState
import com.citigen.reader.viewmodel.ResearchDirectoryViewModel

/**
 * The research directory is deliberately a screen of its own, not a tab inside
 * Scientific articles. Everything in it is equal: no resource is primary.
 * Filters are the three requested axes - Subjects, Themes and Search engines
 * (resources) - plus separate Region and Civilization filters.
 */
@Composable
fun ResearchDirectoryScreen(
    viewModel: ResearchDirectoryViewModel,
    onBack: () -> Unit,
    onSearchInApp: (ScientificSource, String) -> Unit,
    onSearchAll: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var webUrl by remember { mutableStateOf<String?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<ResearchResource?>(null) }
    var factsCivilization by remember { mutableStateOf<Civilization?>(null) }

    val loadedUrl = webUrl
    if (loadedUrl != null) {
        ScientificWebView(url = loadedUrl, onBack = { webUrl = null })
        return
    }

    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Research directory") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleFavoritesOnly) {
                        Icon(
                            if (state.favoritesOnly) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = if (state.favoritesOnly) {
                                "Show all resources"
                            } else {
                                "Show favorites only"
                            },
                        )
                    }
                    IconButton(onClick = { showFilters = true }) {
                        BadgedBox(
                            badge = {
                                if (state.activeFilters > 0) {
                                    Badge { Text("${state.activeFilters}") }
                                }
                            },
                        ) {
                            Icon(Icons.Filled.FilterList, contentDescription = "Filters")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SciFiPanelStrong),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                label = { Text("Word, person, place, deity, motif or archive") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (state.query.isNotBlank()) onSearchAll(state.query.trim())
                    },
                ),
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    }
                },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterSummaryButton(
                    label = "Subjects",
                    selectedCount = state.subjects.size,
                    onClick = { showFilters = true },
                )
                FilterSummaryButton(
                    label = "Themes",
                    selectedCount = state.themes.size,
                    onClick = { showFilters = true },
                )
                FilterSummaryButton(
                    label = "Engines",
                    selectedCount = state.resourceIds.size,
                    onClick = { showFilters = true },
                )
                RegionMenu(
                    state = state,
                    onSelect = viewModel::setRegion,
                )
                CivilizationMenu(
                    state = state,
                    onSelect = viewModel::setCivilization,
                    onShowFacts = { factsCivilization = it },
                )
                val selectedCivilization = state.civilizationId?.let { id ->
                    ResearchDirectoryData.civilizations.firstOrNull { it.id == id }
                }
                if (selectedCivilization != null) {
                    OutlinedButton(
                        onClick = { factsCivilization = selectedCivilization },
                        modifier = Modifier.height(36.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Facts", style = MaterialTheme.typography.labelMedium)
                    }
                }
                FilterChip(
                    selected = state.favoritesOnly,
                    onClick = viewModel::toggleFavoritesOnly,
                    label = { Text("Favorites") },
                )
                if (state.activeFilters > 0) {
                    TextButton(onClick = viewModel::clearFilters) {
                        Text("Clear")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = buildString {
                        append(state.resources.size)
                        append(" of ")
                        append(ResearchDirectoryData.resources.size)
                        append(" resources")
                        if (state.civilizations.size != ResearchDirectoryData.civilizations.size) {
                            append(" • ")
                            append(state.civilizations.size)
                            append(" civilizations")
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (state.query.isNotBlank() && state.resources.isNotEmpty()) {
                    Button(
                        onClick = { onSearchAll(state.query.trim()) },
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Text("Search all", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = { showSearchSheet = true }) {
                        Text("Per site")
                    }
                }
            }

            if (state.resources.isEmpty()) {
                Text(
                    "No resource matches the chosen filters. Remove one subject, theme or engine.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    items(state.resources, key = { it.id }) { resource ->
                        ResourceCard(
                            resource = resource,
                            note = state.notes[resource.id]?.note.orEmpty(),
                            favorite = state.notes[resource.id]?.favorite == true,
                            query = state.query.trim(),
                            onOpen = { webUrl = resource.url },
                            onSearch = { webUrl = siteSearchUrl(resource, state.query.trim()) },
                            onSearchInApp = resource.apiSource?.let { source ->
                                { onSearchInApp(source, state.query.trim()) }
                            },
                            onToggleFavorite = {
                                viewModel.setFavorite(
                                    resource.id,
                                    !(state.notes[resource.id]?.favorite == true),
                                )
                            },
                            onEditNote = { noteTarget = resource },
                            onSubject = viewModel::toggleSubject,
                        )
                    }
                }
            }
        }
    }

    if (showFilters) {
        FilterSheet(
            state = state,
            viewModel = viewModel,
            onDismiss = { showFilters = false },
        )
    }

    if (showSearchSheet) {
        SearchSheet(
            state = state,
            onDismiss = { showSearchSheet = false },
            onSearchSite = { resource ->
                showSearchSheet = false
                webUrl = siteSearchUrl(resource, state.query.trim())
            },
            onSearchInApp = { source ->
                showSearchSheet = false
                onSearchInApp(source, state.query.trim())
            },
        )
    }

    noteTarget?.let { resource ->
        NoteDialog(
            resource = resource,
            initialNote = state.notes[resource.id]?.note.orEmpty(),
            onDismiss = { noteTarget = null },
            onSave = { text ->
                viewModel.saveNote(resource.id, text)
                noteTarget = null
            },
            onDelete = {
                viewModel.saveNote(resource.id, "")
                noteTarget = null
            },
        )
    }

    factsCivilization?.let { civilization ->
        CivilizationFactsSheet(
            civilization = civilization,
            onDismiss = { factsCivilization = null },
        )
    }
}

@Composable
private fun FilterSummaryButton(
    label: String,
    selectedCount: Int,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(36.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        Text(
            text = if (selectedCount == 0) "$label: All" else "$label: $selectedCount",
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun RegionMenu(
    state: ResearchDirectoryUiState,
    onSelect: (ResearchRegion?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.height(36.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        ) {
            Text(
                text = state.region?.let { "Region: ${it.label}" } ?: "Region: All",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 420.dp),
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("All regions") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            ResearchRegion.entries.forEach { region ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(region.label) },
                    onClick = {
                        onSelect(region)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun CivilizationMenu(
    state: ResearchDirectoryUiState,
    onSelect: (String?) -> Unit,
    onShowFacts: (Civilization) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = state.civilizationId?.let { id ->
        state.civilizations.firstOrNull { it.id == id }
            ?: ResearchDirectoryData.civilizations.firstOrNull { it.id == id }
    }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.height(36.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        ) {
            Text(
                text = selected?.let { "Civilization: ${it.name}" } ?: "Civilization: All",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 420.dp),
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("All civilizations") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            state.civilizations.forEach { civilization ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(civilization.name) },
                    onClick = {
                        onSelect(civilization.id)
                        expanded = false
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                onShowFacts(civilization)
                                expanded = false
                            },
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = "Read facts about ${civilization.name}",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ResourceCard(
    resource: ResearchResource,
    note: String,
    favorite: Boolean,
    query: String,
    onOpen: () -> Unit,
    onSearch: () -> Unit,
    onSearchInApp: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onEditNote: () -> Unit,
    onSubject: (ResearchSubject) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = SciFiPanel),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        resource.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        resource.url.substringAfter("://").substringBefore('/'),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (resource.kind == ResearchResourceKind.API_ENGINE) {
                    Text(
                        "in-app",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = if (favorite) "Remove favorite" else "Favorite",
                        tint = if (favorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(
                    onClick = onEditNote,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = "Research note",
                        tint = if (note.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }

            Text(
                resource.description,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                resource.subjects.forEach { subject ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.clickable { onSubject(subject) },
                    ) {
                        Text(
                            subject.label,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (resource.themes.isNotEmpty()) {
                Text(
                    "Themes: " + resource.themes.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (note.isNotBlank()) {
                Text(
                    "Note: $note",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onOpen,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) {
                    Text("Open", style = MaterialTheme.typography.labelMedium)
                }
                if (query.isNotBlank()) {
                    Button(
                        onClick = onSearch,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Text("Search site", style = MaterialTheme.typography.labelMedium)
                    }
                    if (onSearchInApp != null) {
                        OutlinedButton(
                            onClick = onSearchInApp,
                            modifier = Modifier.height(34.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) {
                            Text("In app", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterSheet(
    state: ResearchDirectoryUiState,
    viewModel: ResearchDirectoryViewModel,
    onDismiss: () -> Unit,
) {
    val subjectCounts = remember {
        ResearchSubject.entries.associateWith { subject ->
            ResearchDirectoryData.resources.count { subject in it.subjects }
        }
    }
    val themeCounts = remember {
        ResearchDirectoryData.resources
            .flatMap { resource -> resource.themes.map { it.lowercase() } }
            .groupingBy { it }
            .eachCount()
    }
    var engineQuery by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Filters",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.activeFilters > 0) {
                        TextButton(onClick = viewModel::clearFilters) { Text("Clear all") }
                    }
                }
            }
            item {
                Text(
                    "Subjects — ${state.subjects.size} selected",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ResearchSubject.entries.forEach { subject ->
                        FilterChip(
                            selected = subject in state.subjects,
                            onClick = { viewModel.toggleSubject(subject) },
                            label = {
                                Text("${subject.label} (${subjectCounts[subject] ?: 0})")
                            },
                        )
                    }
                }
            }
            item {
                Text(
                    "Themes — ${state.themes.size} selected",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    state.allThemes.forEach { theme ->
                        FilterChip(
                            selected = theme in state.themes,
                            onClick = { viewModel.toggleTheme(theme) },
                            label = { Text("$theme (${themeCounts[theme] ?: 0})") },
                        )
                    }
                }
            }
            item {
                Text(
                    "Search engines & resources — ${state.resourceIds.size} selected",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item {
                OutlinedTextField(
                    value = engineQuery,
                    onValueChange = { engineQuery = it },
                    label = { Text("Find an engine or resource") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val needle = engineQuery.trim().lowercase()
                    ResearchDirectoryData.resources
                        .filter { resource ->
                            needle.isEmpty() ||
                                resource.name.lowercase().contains(needle) ||
                                resource.subjects.any {
                                    it.label.lowercase().contains(needle)
                                } ||
                                resource.themes.any { it.contains(needle) }
                        }
                        .forEach { resource ->
                            FilterChip(
                                selected = resource.id in state.resourceIds,
                                onClick = { viewModel.toggleResource(resource.id) },
                                label = { Text(resource.name) },
                            )
                        }
                }
            }
            item {
                Text(
                    "Region — one at a time",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    FilterChip(
                        selected = state.region == null,
                        onClick = { viewModel.setRegion(null) },
                        label = { Text("All regions") },
                    )
                    ResearchRegion.entries.forEach { region ->
                        FilterChip(
                            selected = state.region == region,
                            onClick = { viewModel.setRegion(region) },
                            label = { Text(region.label) },
                        )
                    }
                }
            }
            item {
                Text(
                    "Civilization — one at a time, separate from region",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    FilterChip(
                        selected = state.civilizationId == null,
                        onClick = { viewModel.setCivilization(null) },
                        label = { Text("All civilizations") },
                    )
                    state.civilizations.forEach { civilization ->
                        FilterChip(
                            selected = state.civilizationId == civilization.id,
                            onClick = {
                                viewModel.setCivilization(
                                    if (state.civilizationId == civilization.id) {
                                        null
                                    } else {
                                        civilization.id
                                    },
                                )
                            },
                            label = { Text(civilization.name) },
                        )
                    }
                }
            }
            item {
                Spacer8()
            }
        }
    }
}

@Composable
private fun SearchSheet(
    state: ResearchDirectoryUiState,
    onDismiss: () -> Unit,
    onSearchSite: (ResearchResource) -> Unit,
    onSearchInApp: (ScientificSource) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text(
                        "Search ${state.resources.size} selected resources",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        "\"${state.query.trim()}\" — pick a resource. Results stay on each site; this directory does not merge them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.resources, key = { it.id }) { resource ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            resource.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            resource.subjects.take(3).joinToString(" · ") { it.label },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    TextButton(onClick = { onSearchSite(resource) }) { Text("Site") }
                    resource.apiSource?.let { source ->
                        TextButton(onClick = { onSearchInApp(source) }) { Text("In app") }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteDialog(
    resource: ResearchResource,
    initialNote: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var draft by remember(resource.id) { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(resource.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Research note") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) { Text("Save") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initialNote.isNotBlank()) {
                    TextButton(onClick = onDelete) { Text("Delete") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun Spacer8() {
    Box(Modifier.height(8.dp))
}

/** Site search when the site's own pattern is known, otherwise a scoped web search. */
private fun siteSearchUrl(resource: ResearchResource, query: String): String {
    val encoded = Uri.encode(query)
    val template = SEARCH_TEMPLATES[resource.id]
    if (template != null) return template.replace("%s", encoded)
    val host = resource.url.substringAfter("://").substringBefore('/')
    return "https://duckduckgo.com/?q=" + Uri.encode("site:$host $query")
}

private val SEARCH_TEMPLATES: Map<String, String> = mapOf(
    "engine_openalex" to "https://openalex.org/works?search=%s",
    "engine_arxiv" to "https://arxiv.org/search/?query=%s&searchtype=all",
    "engine_europepmc" to "https://europepmc.org/search?query=%s",
    "engine_pubmed" to "https://pubmed.ncbi.nlm.nih.gov/?term=%s",
    "engine_semantic_scholar" to "https://www.semanticscholar.org/search?q=%s",
    "engine_core" to "https://core.ac.uk/search?q=%s",
    "engine_eric" to "https://eric.ed.gov/?q=%s",
    "engine_dpla" to "https://dp.la/search?q=%s",
    "engine_openedition" to "https://search.openedition.org/results?q=%s",
    "engine_zenodo" to "https://zenodo.org/search?q=%s",
    "engine_pubchem" to "https://pubchem.ncbi.nlm.nih.gov/#query=%s",
    "engine_nasa_ads" to "https://ui.adsabs.harvard.edu/search/q=%s",
    "engine_federal_register" to "https://www.federalregister.gov/documents/search?conditions%5Bterm%5D=%s",
    "perseus" to "https://www.perseus.tufts.edu/hopper/searchresults?q=%s",
    "ctext" to "https://ctext.org/searchbooks.pl?if=en&searchu=%s",
    "sefaria" to "https://www.sefaria.org/search?q=%s",
    "gutenberg" to "https://www.gutenberg.org/ebooks/search/?query=%s",
    "europeana" to "https://www.europeana.eu/en/search?query=%s",
    "world_history" to "https://www.worldhistory.org/search/?q=%s",
    "british_museum" to "https://www.britishmuseum.org/collection/search?keyword=%s",
    "met_museum" to "https://www.metmuseum.org/art/collection/search?q=%s",
    "jstor" to "https://www.jstor.org/action/doBasicSearch?Query=%s",
    "opencontext" to "https://opencontext.org/search/?q=%s",
)
