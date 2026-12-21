@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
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
                    if (state.activeStation != null && state.totalStreamsCount > 1 &&
                        (state.isPlaying || state.isConnecting)
                    ) {
                        TextButton(onClick = viewModel::tryNextBackupStream) {
                            Text("Mirror ${state.activeStreamIndex + 1}/${state.totalStreamsCount}", color = appTheme.accent)
                        }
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
                                        "No stations found for this filter. Try another name, genre, or country."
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
                        }
                    }
                }
            }
        }
}

@Composable
private fun RadioFilterHeader(
    state: RadioUiState,
    viewModel: RadioViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("Search stations by name (e.g. FIP, Jazz, România)…") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
            leadingIcon = {
                IconButton(onClick = viewModel::search) {
                    Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            },
            trailingIcon = {
                if (state.query.isNotBlank()) {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                    }
                }
            },
        )

        // Country + Favorites row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = { viewModel.setShowFavoritesOnly(!state.showFavoritesOnly) },
                shape = RoundedCornerShape(999.dp),
                color = if (state.showFavoritesOnly) {
                    ModernTokens.AccentBlue.copy(alpha = 0.22f)
                } else {
                    ModernTokens.CardSurface
                },
                contentColor = if (state.showFavoritesOnly) {
                    ModernTokens.AccentBlue
                } else {
                    ModernTokens.TextPrimary
                },
                border = BorderStroke(
                    1.dp,
                    if (state.showFavoritesOnly) ModernTokens.AccentBlue else ModernTokens.SubtleBorder,
                ),
            ) {
                Text(
                    text = "Favorites (${state.favoriteStations.size})",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }

            radioCountries.forEach { (code, label) ->
                val selected = !state.showFavoritesOnly && state.countryCode == code
                Surface(
                    onClick = { viewModel.setCountry(code) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface,
                    contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary,
                    border = BorderStroke(
                        1.dp,
                        if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder,
                    ),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }

        // Genre tags row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            radioTags.forEach { (tag, label) ->
                val selected = !state.showFavoritesOnly && state.selectedTag == tag
                Surface(
                    onClick = { viewModel.setTag(if (selected) null else tag) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface,
                    contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary,
                    border = BorderStroke(
                        1.dp,
                        if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder,
                    ),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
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
