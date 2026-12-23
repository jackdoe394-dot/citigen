@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.citigen.reader.audio.AudiobookChapter
import com.citigen.reader.audio.AudiobookItem
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.viewmodel.AudiobookUiState
import com.citigen.reader.viewmodel.AudiobookViewModel
import java.util.Locale

private val audioLanguages = listOf(
    null to "Any",
    "en" to "English",
    "ro" to "Romanian",
    "fr" to "French",
    "de" to "German",
    "es" to "Spanish",
)

@Composable
fun AudiobooksScreen(
    viewModel: AudiobookViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as CitigenApp
    var showAddSiteDialog by remember { mutableStateOf(false) }
    var siteNameInput by remember { mutableStateOf("") }
    var siteUrlInput by remember { mutableStateOf("") }

    val localAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val tracks = uris.mapIndexed { idx, uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && nameIdx >= 0) c.getString(nameIdx) else null
                } ?: uri.lastPathSegment ?: "Chapter ${idx + 1}"
                displayName to uri.toString()
            }.sortedBy { it.first.lowercase(Locale.ROOT) }
            val bookTitle = if (tracks.size == 1) {
                tracks.first().first.substringBeforeLast('.')
            } else {
                tracks.first().first.substringBeforeLast('.').substringBefore(" - ").ifBlank { "Local Audiobook" }
            }
            viewModel.playLocalFiles(title = bookTitle, tracks = tracks)
        }
    }
    val artBackground by app.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)

    val appTheme = LocalAppTheme.current
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Audiobooks", color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    TextButton(onClick = { showAddSiteDialog = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = appTheme.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("Site", color = appTheme.accent, maxLines = 1, softWrap = false)
                    }
                    TextButton(onClick = { localAudioPicker.launch(arrayOf("audio/*")) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                        Text("Local", color = appTheme.accent, maxLines = 1, softWrap = false)
                    }
                    state.activeBook?.let { active ->
                        TextButton(onClick = { viewModel.openBookDetails(active) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                            Text("Chapters", color = appTheme.accent, maxLines = 1, softWrap = false)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = appTheme.cardSurface.copy(alpha = 0.42f),
                ),
            )
        },
    ) { padding ->
        var headerH by remember { mutableStateOf(0) }
        var headerCol by remember { mutableStateOf(0f) }
        LaunchedEffect(state.results.isEmpty(), state.isSearching) { if (state.results.isEmpty() || state.isSearching) headerCol = 0f }
        val headerScroll = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (headerH <= 0 || available.y >= 0f || headerCol >= headerH) return Offset.Zero
                    val next = (headerCol - available.y).coerceIn(0f, headerH.toFloat())
                    return Offset(0f, headerCol - next).also { headerCol = next }
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (headerH <= 0 || available.y <= 0f || headerCol <= 0f) return Offset.Zero
                    val next = (headerCol - available.y).coerceIn(0f, headerH.toFloat())
                    return Offset(0f, headerCol - next).also { headerCol = next }
                }
            }
        }
        Column(modifier = Modifier.padding(padding).padding(horizontal = 10.dp, vertical = 6.dp).fillMaxSize().nestedScroll(headerScroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.fillMaxWidth().clipToBounds().layout { measurable, c ->
                val pl = measurable.measure(c.copy(minHeight = 0)); val col = headerCol.roundToInt().coerceIn(0, pl.height)
                layout(pl.width, (pl.height - col).coerceAtLeast(0)) { pl.placeRelative(0, -col) }
            }.onSizeChanged { headerH = it.height }) {
                AudiobookSearchHeader(state = state, viewModel = viewModel)
            }

                state.message?.let { msg ->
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
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::clearMessage) {
                                Text("Dismiss")
                            }
                        }
                    }
                }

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
                            Text("Searching LibriVox & Internet Archive…")
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.query.isBlank()) {
                            item(key = "instant-header") {
                                Text(
                                    text = "Instant-Play Classics",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ModernTokens.TextPrimary,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                        }

                        if (state.results.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    text = "No audiobooks matched that search. Clear the search box to browse instant-play classics.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        } else {
                            items(items = state.results, key = { it.id }) { book ->
                                val isActive = state.activeBook?.id == book.id
                                val isPlayingThis = isActive && state.isPlaying
                                val isBufferingThis = isActive && state.isBuffering
                                AudiobookResultCard(
                                    book = book,
                                    isActive = isActive,
                                    isPlaying = isPlayingThis,
                                    isStarting = state.startingBookId == book.id || isBufferingThis,
                                    onCardClick = {
                                        if (isActive) {
                                            viewModel.openBookDetails(book)
                                        } else {
                                            viewModel.playBookImmediately(book)
                                        }
                                    },
                                    onPlayOrPause = {
                                        if (isPlayingThis) {
                                            viewModel.togglePlayPause()
                                        } else {
                                            viewModel.playBookImmediately(book)
                                        }
                                    },
                                    onOpenChapters = { viewModel.openBookDetails(book) },
                                    onDeleteCustom = if (book.id.startsWith("custom_")) {
                                        { viewModel.removeCustomWebsite(book.id) }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }
        }


        if (showAddSiteDialog) {
            AlertDialog(
                onDismissRequest = { showAddSiteDialog = false },
                title = { Text("Add Audiobook Website or Feed") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Paste any audiobook webpage URL (with MP3/M4B links) or a podcast RSS feed URL. It will appear at the top of your Audiobooks list.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedTextField(
                            value = siteNameInput,
                            onValueChange = { siteNameInput = it },
                            label = { Text("Site Name (optional)") },
                            placeholder = { Text("e.g., Storynory Feed or My Book") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = siteUrlInput,
                            onValueChange = { siteUrlInput = it },
                            label = { Text("Website or RSS URL") },
                            placeholder = { Text("https://www.storynory.com/feed/") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (siteUrlInput.isNotBlank()) {
                                viewModel.addCustomWebsite(siteNameInput, siteUrlInput)
                                siteNameInput = ""
                                siteUrlInput = ""
                                showAddSiteDialog = false
                            }
                        },
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddSiteDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        val selectedBook = state.selectedBook
        if (selectedBook != null) {
            val isSelectedActive = state.activeBook?.id == selectedBook.id
            AudiobookChaptersSheet(
                book = selectedBook,
                state = state,
                isActiveBook = isSelectedActive,
                chapters = state.selectedChapters,
                isLoading = state.isLoadingChapters,
                downloadedKeys = state.downloadedKeys,
                downloadingProgress = state.downloadingProgress,
                chapterKeyFor = viewModel::chapterKey,
                onDismiss = viewModel::dismissBookDetails,
                onPlayAll = { viewModel.playOrResumeBook(selectedBook, state.selectedChapters) },
                onPlayChapter = { index ->
                    viewModel.playOrResumeBook(
                        book = selectedBook,
                        chapters = state.selectedChapters,
                        startChapterIndex = index,
                    )
                },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipBack = viewModel::skipBackward15s,
                onSkipForward = viewModel::skipForward30s,
                onSeek = viewModel::seekTo,
                onCycleSpeed = viewModel::cyclePlaybackSpeed,
                onSetSleepMinutes = viewModel::setSleepTimerMinutes,
                onSetSleepEndOfChapter = viewModel::setSleepAtEndOfChapter,
                onDownloadChapter = { chapter ->
                    viewModel.downloadChapter(selectedBook.id, chapter)
                },
                onDownloadAll = {
                    viewModel.downloadAllChapters(selectedBook.id, state.selectedChapters)
                },
            )
        }
}

@Composable
private fun AudiobookSearchHeader(state: AudiobookUiState, viewModel: AudiobookViewModel) {
    val accent = LocalAppTheme.current.accent
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(10.dp), color = SciFiPanel.copy(alpha = 0.45f), border = BorderStroke(1.dp, ModernTokens.SubtleBorder), modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp)) {
                IconButton(onClick = viewModel::search, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = ModernTokens.TextPrimary, modifier = Modifier.size(18.dp))
                }
                Box(modifier = Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) Text("Search audiobooks…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    BasicTextField(value = state.query, onValueChange = viewModel::setQuery, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = ModernTokens.TextPrimary), cursorBrush = SolidColor(accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { viewModel.search() }), modifier = Modifier.fillMaxWidth())
                }
                if (state.query.isNotBlank()) {
                    IconButton(onClick = { viewModel.setQuery("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            audioLanguages.forEach { (code, label) ->
                val selected = state.language == code
                val shape = RoundedCornerShape(999.dp)
                Surface(shape = shape, color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface, contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary, border = BorderStroke(1.dp, if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder), modifier = Modifier.heightIn(min = 28.dp).clip(shape).clickable { viewModel.setLanguage(code) }) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun AudiobookResultCard(
    book: AudiobookItem, isActive: Boolean, isPlaying: Boolean, isStarting: Boolean,
    onCardClick: () -> Unit, onPlayOrPause: () -> Unit, onOpenChapters: () -> Unit, onDeleteCustom: (() -> Unit)? = null,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onCardClick), colors = CardDefaults.cardColors(containerColor = SciFiPanelStrong.copy(alpha = 0.48f))) {
        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = book.coverUrl, contentDescription = book.title, contentScale = ContentScale.Crop, modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val st = when { isStarting -> "Starting…"; isPlaying -> "Playing · Chapters"; isActive -> "Paused · Chapters"; else -> "Tap to play" }
                    val meta = listOfNotNull(st, book.language?.takeIf { it.isNotBlank() }, book.year?.takeIf { it.isNotBlank() }).joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (isActive || isStarting) ModernTokens.AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(8.dp)
                if (onDeleteCustom != null) {
                    Surface(shape = shape, color = Color.Transparent, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.size(30.dp).clip(shape).clickable(onClick = onDeleteCustom)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Delete, contentDescription = "Remove website", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp)) }
                    }
                }
                Surface(shape = shape, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.size(30.dp).clip(shape).clickable(onClick = onOpenChapters)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Chapters & controls", modifier = Modifier.size(16.dp)) }
                }
                Surface(shape = shape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.heightIn(min = 30.dp).clip(shape).clickable(onClick = onPlayOrPause)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        if (isStarting) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        else {
                            Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlaying) "Pause" else "Play", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudiobookChaptersSheet(
    book: AudiobookItem,
    state: AudiobookUiState,
    isActiveBook: Boolean,
    chapters: List<AudiobookChapter>,
    isLoading: Boolean,
    downloadedKeys: Set<String>,
    downloadingProgress: Map<String, Float>,
    chapterKeyFor: (String, String) -> String,
    onDismiss: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayChapter: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onSetSleepMinutes: (Int?) -> Unit,
    onSetSleepEndOfChapter: () -> Unit,
    onDownloadChapter: (AudiobookChapter) -> Unit,
    onDownloadAll: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSleepMenu by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = book.coverUrl,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (chapters.isNotEmpty()) {
                        Text(
                            text = "${chapters.size} chapters",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            if (isActiveBook) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = state.currentChapter?.title ?: book.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Ch. ${state.currentChapterIndex + 1}/${state.activeChapters.size.coerceAtLeast(1)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (state.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }

                        if (state.durationMs > 0L) {
                            Slider(
                                value = state.positionMs.coerceIn(0L, state.durationMs).toFloat(),
                                onValueChange = { onSeek(it.toLong()) },
                                valueRange = 0f..state.durationMs.toFloat(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = formatDurationMs(state.positionMs),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Text(
                                    text = formatDurationMs(state.durationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = onCycleSpeed) {
                                Text(String.format(Locale.US, "%.2gx", state.playbackSpeed))
                            }
                            TextButton(onClick = onSkipBack) {
                                Text("-15s")
                            }
                            Button(onClick = onTogglePlayPause) {
                                Text(if (state.isPlaying) "Pause" else "Play")
                            }
                            TextButton(onClick = onSkipForward) {
                                Text("+30s")
                            }
                            Box {
                                val sleepLabel = when {
                                    state.sleepAtEndOfChapter -> "Ch. end"
                                    state.sleepTimerRemainingMs != null ->
                                        "${(state.sleepTimerRemainingMs / 60_000L) + 1}m"
                                    else -> "Sleep"
                                }
                                TextButton(onClick = { showSleepMenu = true }) {
                                    Text(sleepLabel)
                                }
                                DropdownMenu(
                                    expanded = showSleepMenu,
                                    onDismissRequest = { showSleepMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Off") },
                                        onClick = {
                                            showSleepMenu = false
                                            onSetSleepMinutes(null)
                                        },
                                    )
                                    listOf(15, 30, 45, 60).forEach { mins ->
                                        DropdownMenuItem(
                                            text = { Text("$mins minutes") },
                                            onClick = {
                                                showSleepMenu = false
                                                onSetSleepMinutes(mins)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("End of chapter") },
                                        onClick = {
                                            showSleepMenu = false
                                            onSetSleepEndOfChapter()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlayAll,
                    enabled = !isLoading && chapters.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play / Resume")
                }
                OutlinedButton(
                    onClick = onDownloadAll,
                    enabled = !isLoading && chapters.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Download All")
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Loading chapters…")
                }
            } else if (chapters.isEmpty()) {
                Text(
                    text = "No playable audio tracks were found for this item.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(items = chapters, key = { it.index }) { chapter ->
                        val key = chapterKeyFor(book.id, chapter.fileName)
                        val isDownloaded = key in downloadedKeys
                        val progress = downloadingProgress[key]
                        val isCurrentChapter = isActiveBook && state.currentChapterIndex == chapter.index

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrentChapter) {
                                ModernTokens.AccentBlue.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = if (isCurrentChapter) {
                                BorderStroke(1.dp, ModernTokens.AccentBlue.copy(alpha = 0.55f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayChapter(chapter.index) },
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${chapter.index + 1}.",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrentChapter) {
                                            ModernTokens.AccentBlue
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.width(28.dp),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = chapter.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isCurrentChapter) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (chapter.durationSeconds > 0L) {
                                            Text(
                                                text = formatDurationMs(chapter.durationSeconds * 1_000L),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    when {
                                        isDownloaded -> Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = "Downloaded",
                                            tint = Color(0xFF10B981),
                                            modifier = Modifier.size(20.dp),
                                        )
                                        progress != null -> Text(
                                            text = "${(progress * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                        else -> TextButton(onClick = { onDownloadChapter(chapter) }) {
                                            Text("Save")
                                        }
                                    }
                                }
                                if (progress != null) {
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { progress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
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

private fun formatDurationMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
