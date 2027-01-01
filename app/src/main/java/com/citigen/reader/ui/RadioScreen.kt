@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.citigen.reader.CitigenApp
import com.citigen.reader.radio.RadioStation
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.viewmodel.RadioUiState
import com.citigen.reader.viewmodel.RadioViewModel

private val radioCountries = listOf(
    null to "All Countries",
    "RO" to "Romania",
    "US" to "USA",
    "GB" to "UK",
    "FR" to "France",
    "DE" to "Germany",
)

private val radioTags = listOf(
    "ambient" to "Ambient",
    "classical" to "Classical",
    "jazz" to "Jazz",
    "chill" to "Chill",
    "news" to "News",
    "lofi" to "Lo-Fi",
    "rock" to "Rock",
)

@Composable
fun RadioScreen(
    viewModel: RadioViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as CitigenApp
    val artBackground by app.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)

    val playlistPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importPlaylist(uri)
    }

    var showAddUrlDialog by remember { mutableStateOf(false) }

    val appTheme = LocalAppTheme.current
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Internet radio", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    if (state.activeStation != null && (state.isPlaying || state.isConnecting)) {
                        TextButton(onClick = viewModel::rewindLive15s) {
                            Text("-15s", color = Color.White)
                        }
                        TextButton(onClick = viewModel::jumpToLiveEdge) {
                            Text("Live", color = appTheme.accent)
                        }
                    }
                    if (state.activeStation != null && state.totalStreamsCount > 1 &&
                        (state.isPlaying || state.isConnecting)
                    ) {
                        TextButton(onClick = viewModel::tryNextBackupStream) {
                            Text("Mirror ${state.activeStreamIndex + 1}/${state.totalStreamsCount}", color = appTheme.accent)
                        }
                    }
                    TextButton(onClick = { showAddUrlDialog = true }) {
                        Text("+ URL", color = appTheme.accent)
                    }
                    TextButton(onClick = { playlistPicker.launch(arrayOf("*/*")) }) {
                        Text("Import", color = appTheme.accent)
                    }
                    TextButton(onClick = viewModel::loadSomaFm) {
                        Text("SomaFM", color = appTheme.accent)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = appTheme.cardSurface.copy(alpha = 0.42f),
                ),
            )
        },
    ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RadioFilterHeader(state = state, viewModel = viewModel)

                if (state.isSearching) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = SciFiPanel.copy(alpha = 0.42f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Loading live radio stations…")
                        }
                    }
                } else {
                    val displayed = state.displayedStations
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.statusBanner?.let { banner ->
                            item(key = "banner") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(containerColor = SciFiPanel.copy(alpha = 0.42f)),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = banner,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = viewModel::clearBanner) {
                                            Text("Dismiss")
                                        }
                                    }
                                }
                            }
                        }

                        if (displayed.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    text = if (state.showFavoritesOnly) {
                                        "No favorite stations saved yet. Tap the heart icon on any station to save it."
                                    } else {
                                        "No stations found for this filter. Try another name, country, language, or genre."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        } else {
                            items(items = displayed, key = { it.id }) { station ->
                                val isActive = state.activeStation?.id == station.id
                                val isPlayingThis = isActive && state.isPlaying
                                val isConnectingThis = isActive && state.isConnecting
                                RadioStationCard(
                                    station = station,
                                    isActive = isActive,
                                    isPlaying = isPlayingThis,
                                    isConnecting = isConnectingThis,
                                    isFavorite = station.id in state.favoriteIds,
                                    onPlayOrPause = {
                                        if (isPlayingThis) {
                                            viewModel.togglePlayPause()
                                        } else {
                                            viewModel.playStation(station)
                                        }
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(station) },
                                )
                            }
                            if (!state.showFavoritesOnly && (state.hasMore || state.isLoadingMore)) {
                                item(key = "load_more_stations") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (state.isLoadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            OutlinedButton(
                                                onClick = { viewModel.loadMore() },
                                                modifier = Modifier.height(36.dp),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                            ) {
                                                Text(
                                                    text = "Load more stations",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    if (showAddUrlDialog) {
        AddRadioUrlDialog(
            onDismiss = { showAddUrlDialog = false },
            onConfirm = { urlText, stationName ->
                showAddUrlDialog = false
                viewModel.importFromUrlOrText(urlText, stationName)
            },
        )
    }
}

@Composable
private fun RadioFilterHeader(
    state: RadioUiState,
    viewModel: RadioViewModel,
) {
    val favSelected = state.showFavoritesOnly
    val discoverSelected = !state.showFavoritesOnly && (
        state.discoverTop ||
            state.query.isNotBlank() ||
            state.selectedTag != null ||
            state.countryCode != null ||
            state.selectedLanguage != null
        )
    val curatedSelected = !favSelected && !discoverSelected

    val countryOptions = buildList<Pair<String?, String>> {
        if (radioCountries.none { it.first.isNullOrBlank() }) add(null to "All Countries")
        radioCountries.forEach { (code, label) ->
            add((if (code.isNullOrBlank()) null else code) to label)
        }
    }
    val tagOptions = buildList<Pair<String?, String>> {
        if (radioTags.none { it.first.isNullOrBlank() }) add(null to "All Genres")
        radioTags.forEach { (tag, label) ->
            add((if (tag.isNullOrBlank()) null else tag) to label)
        }
    }
    val langOptions = listOf<Pair<String?, String>>(
        null to "All Languages",
        "romanian" to "Romanian",
        "english" to "English",
        "french" to "French",
        "german" to "German",
        "spanish" to "Spanish",
        "italian" to "Italian",
        "portuguese" to "Portuguese",
        "dutch" to "Dutch",
        "polish" to "Polish",
        "greek" to "Greek",
        "hungarian" to "Hungarian",
    )
    val sortOptions = listOf(
        "clicktrend" to "Trending",
        "clickcount" to "Popular",
        "votes" to "Voted",
        "bitrate" to "Bitrate",
        "name" to "A-Z",
    )

    val countryLabel = state.countryCode?.let { c ->
        countryOptions.firstOrNull { it.first == c }?.second ?: c
    } ?: "Country"
    val langLabel = state.selectedLanguage?.let { l ->
        langOptions.firstOrNull { it.first == l }?.second ?: l
    } ?: "Lang"
    val genreLabel = state.selectedTag?.let { t ->
        tagOptions.firstOrNull { it.first == t }?.second ?: t
    } ?: "Genre"
    val sortLabel = sortOptions.firstOrNull { it.first == state.sortOrder }?.second ?: "Sort"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = SciFiPanel.copy(alpha = 0.45f),
            border = androidx.compose.foundation.BorderStroke(1.dp, ModernTokens.SubtleBorder),
            modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
            ) {
                IconButton(onClick = viewModel::search, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = ModernTokens.TextPrimary, modifier = Modifier.size(18.dp))
                }
                Box(modifier = Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) {
                        Text("Search name, tag, or stream URL…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = state.query,
                        onValueChange = viewModel::setQuery,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ModernTokens.TextPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(LocalAppTheme.current.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.query.isNotBlank()) {
                    IconButton(onClick = { viewModel.setQuery("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            listOf(
                Triple("Curated", curatedSelected, 0.95f) to { viewModel.showCurated() },
                Triple("Discover", discoverSelected, 0.95f) to { viewModel.setDiscoverTop(true) },
                Triple("Favorites (${state.favoriteStations.size})", favSelected, 1.15f) to { viewModel.setShowFavoritesOnly(true) },
            ).forEach { (meta, onClick) ->
                val (label, selected, w) = meta
                Surface(
                    onClick = onClick,
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface,
                    contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary,
                    border = BorderStroke(1.dp, if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder),
                    modifier = Modifier.weight(w).height(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            RadioFilterDropdown(
                label = countryLabel,
                selected = !state.showFavoritesOnly && state.countryCode != null,
                options = countryOptions,
                onSelect = { viewModel.setCountry(it) },
            )
            RadioFilterDropdown(
                label = langLabel,
                selected = !state.showFavoritesOnly && state.selectedLanguage != null,
                options = langOptions,
                onSelect = { viewModel.setLanguage(it) },
            )
            RadioFilterDropdown(
                label = genreLabel,
                selected = !state.showFavoritesOnly && state.selectedTag != null,
                options = tagOptions,
                onSelect = { viewModel.setTag(it) },
            )
            RadioFilterDropdown(
                label = sortLabel,
                selected = !state.showFavoritesOnly && state.sortOrder != "clicktrend",
                options = sortOptions,
                onSelect = { viewModel.setSortOrder(it) },
            )
        }
    }
}

@Composable
private fun <T> RadioFilterDropdown(
    label: String,
    selected: Boolean,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(8.dp),
            color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface,
            contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary,
            border = BorderStroke(1.dp, if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder),
            modifier = Modifier.height(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp)) {
                Text(
                    text = "$label ▾",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp),
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, title) ->
                DropdownMenuItem(
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { expanded = false; onSelect(value) },
                )
            }
        }
    }
}

@Composable
private fun RadioStationCard(
    station: RadioStation,
    isActive: Boolean,
    isPlaying: Boolean,
    isConnecting: Boolean,
    isFavorite: Boolean,
    onPlayOrPause: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlayOrPause),
        colors = CardDefaults.cardColors(containerColor = SciFiPanelStrong.copy(alpha = 0.48f)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (station.faviconUrl != null) {
                    AsyncImage(
                        model = station.faviconUrl,
                        contentDescription = station.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Filled.Radio, contentDescription = null)
                }
            }

            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = station.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildList {
                    if (station.countryCode.isNotBlank()) add(station.countryCode)
                    if (station.bitrateKbps > 0) add("${station.bitrateKbps} kbps")
                    if (station.streamUrls.size > 1) add("${station.streamUrls.size} mirrors")
                }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) ModernTokens.AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (station.tags.isNotEmpty()) {
                    Text(
                        text = station.tags.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove favorite" else "Favorite",
                    tint = if (isFavorite) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FilledTonalButton(onClick = onPlayOrPause) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPlaying) "Pause" else "Tune")
                }
            }
        }
    }
}

@Composable
private fun AddRadioUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (urlOrPlaylist: String, customName: String) -> Unit,
) {
    var nameInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add radio URL or playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a direct stream URL, a remote .m3u / .m3u8 / .pls link, or multi-line M3U/PLS text.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Station name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Stream URL or playlist") },
                    placeholder = { Text("https://.../stream.mp3 or .m3u / .pls") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = urlInput.isNotBlank(),
                onClick = { onConfirm(urlInput, nameInput) },
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
