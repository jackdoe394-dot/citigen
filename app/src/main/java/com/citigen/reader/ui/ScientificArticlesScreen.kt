@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui

import com.citigen.reader.data.scientific.FeedMode
import com.citigen.reader.data.scientific.PublicationWindow
import com.citigen.reader.data.scientific.ScienceSubFilters
import com.citigen.reader.data.scientific.ScienceTaxonomy
import com.citigen.reader.data.scientific.SubjectPreset
import com.citigen.reader.ui.scientific.ScienceTaxonomyBottomSheet
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TopAppBarDefaults
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.scientific.CitationFormatter
import com.citigen.reader.data.scientific.ScientificArticle
import com.citigen.reader.data.scientific.ScientificSearchType
import com.citigen.reader.data.scientific.ScientificSource
import com.citigen.reader.ui.scientific.CitationBottomSheet
import com.citigen.reader.ui.scientific.CleanReaderSheet
import com.citigen.reader.ui.scientific.SnowballSheet
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.viewmodel.SavedListPosition
import com.citigen.reader.viewmodel.ScientificArticlesUiState
import com.citigen.reader.viewmodel.ScientificArticlesViewModel

@Composable
fun ScientificArticlesEntryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, modifier = modifier) {
        Icon(Icons.Filled.Science, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Scientific articles")
    }
}

@Composable
fun ScientificArticlesScreen(
    viewModel: ScientificArticlesViewModel,
    onBack: () -> Unit,
    onOpenDownloadedPapers: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenResearchDirectory: () -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as CitigenApp
    val artBackground by app.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    var webUrl by remember { mutableStateOf<String?>(null) }
    var citingArticle by remember { mutableStateOf<ScientificArticle?>(null) }
    // Hoisted so opening a web page or a book and coming back keeps the
    // reader at the same result instead of jumping to the top of the list.
    val resultsListState = rememberLazyListState()
    // The composition is recreated when the reader returns, so the position is
    // restored from the ViewModel before tracking further scrolling.
    LaunchedEffect(resultsListState, viewModel) {
        val saved = viewModel.savedListPosition()
        val savedIndex = saved.articleId
            ?.let { id -> state.results.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: saved.index
        if (savedIndex > 0 || saved.offset > 0) {
            runCatching { resultsListState.scrollToItem(savedIndex, saved.offset) }
        }
        snapshotFlow {
            val index = resultsListState.firstVisibleItemIndex
            SavedListPosition(
                index = index,
                offset = resultsListState.firstVisibleItemScrollOffset,
                articleId = state.results.getOrNull(index)?.id,
            )
        }.collect { position -> viewModel.rememberListPosition(position.index, position.offset, position.articleId) }
    }

    LaunchedEffect(viewModel) {
        viewModel.openBookEvents.collect { bookId -> onOpenBook(bookId) }
    }

    val openWeb: (String) -> Unit = { url -> webUrl = url }
    val loadedUrl = webUrl
    if (loadedUrl != null) {
        ScientificWebView(url = loadedUrl, onBack = { webUrl = null })
        return
    }

    val appTheme = LocalAppTheme.current
    var sortMode by remember { mutableStateOf(ScienceSortMode.RELEVANCE) }
    var showApiMenu by remember { mutableStateOf(false) }
    var showTaxonomySheet by remember { mutableStateOf(false) }
    val taxCtx = androidx.compose.ui.platform.LocalContext.current
    val taxonomyCatalog = remember(taxCtx) { ScienceTaxonomy.load(taxCtx) }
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
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Science", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) } },
                actions = {
                    Box {
                        IconButton(onClick = { showApiMenu = true }, modifier = Modifier.size(38.dp)) { Icon(Icons.Filled.VpnKey, contentDescription = "API keys", tint = appTheme.accent, modifier = Modifier.size(20.dp)) }
                        DropdownMenu(expanded = showApiMenu, onDismissRequest = { showApiMenu = false }) {
                            DropdownMenuItem(text = { Text("API keys guide") }, onClick = { showApiMenu = false; onOpenApiKeysGuide?.invoke() })
                            DropdownMenuItem(text = { Text("API settings") }, onClick = { showApiMenu = false; onOpenSettings?.invoke() })
                        }
                    }
                    IconButton(onClick = onOpenResearchDirectory, modifier = Modifier.size(38.dp)) { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Research directory", tint = appTheme.accent, modifier = Modifier.size(21.dp)) }
                    IconButton(onClick = onOpenDownloadedPapers, modifier = Modifier.size(38.dp)) { Icon(Icons.Filled.Folder, contentDescription = "Saved papers", tint = appTheme.accent, modifier = Modifier.size(21.dp)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = appTheme.cardSurface.copy(alpha = 0.42f)),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).padding(horizontal = 10.dp, vertical = 6.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                SearchCard(state = state, viewModel = viewModel, sortMode = sortMode, onSortSelected = { sortMode = it }, onOpenResearchDirectory = onOpenResearchDirectory, onOpenTaxonomy = { showTaxonomySheet = true })
            }
            if (state.isSearching && state.totalSources > 1) {
                Text("Answered ${state.completedSources} of ${state.totalSources} databases…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.isSearching) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            ResultsPane(state = state, viewModel = viewModel, sortMode = sortMode, openWeb = openWeb, onCite = { citingArticle = it }, onSnowball = viewModel::loadSnowball, listState = resultsListState, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }

    state.cleanReaderArticle?.let { article ->
        CleanReaderSheet(
            article = article,
            extracted = state.extractedArticle,
            isExtracting = state.isExtractingClean,
            isSavingPdf = state.downloadingId == article.id,
            onSaveAsPdf = { extracted ->
                viewModel.saveWebArticleToLibrary(article, extracted)
            },
            onOpenWeb = {
                viewModel.closeCleanReader()
                article.landingUrl?.let(openWeb)
            },
            onDismiss = viewModel::closeCleanReader,
        )
    }

    if (state.isSnowballing || state.snowballResult != null) {
        SnowballSheet(
            result = state.snowballResult,
            isLoading = state.isSnowballing,
            downloadedIds = state.downloadedIds,
            onDownloadAndRead = { article ->
                viewModel.closeSnowball()
                viewModel.downloadAndOpen(article)
            },
            onOpenClean = { article ->
                viewModel.closeSnowball()
                viewModel.openCleanReader(article)
            },
            onOpenWeb = { article ->
                viewModel.closeSnowball()
                article.landingUrl?.let(openWeb)
            },
            onCite = { article -> citingArticle = article },
            onSnowball = { article -> viewModel.loadSnowball(article) },
            onDismiss = viewModel::closeSnowball,
        )
    }

    if (showTaxonomySheet) { ScienceTaxonomyBottomSheet(catalog = taxonomyCatalog, selectedNode = state.taxonomyNode, onSelect = viewModel::setTaxonomyNode, onDismiss = { showTaxonomySheet = false }) }

    citingArticle?.let { article ->
        CitationBottomSheet(
            article = article,
            onDismiss = { citingArticle = null },
        )
    }
}

@Composable
private fun SearchCard(
    state: ScientificArticlesUiState,
    viewModel: ScientificArticlesViewModel,
    sortMode: ScienceSortMode,
    onSortSelected: (ScienceSortMode) -> Unit,
    onOpenResearchDirectory: () -> Unit,
    onOpenTaxonomy: () -> Unit,
) {
    val accent = LocalAppTheme.current.accent
    val activeDbs = state.selectedSources.size + if (state.webBridgeActive) state.webResourceCount else 0
    val dbPill = when {
        state.activeFilterCount > 0 -> "Filters: ${state.activeFilterCount}"
        state.webBridgeActive -> "${state.selectedSources.size}+${state.webResourceCount} DBs"
        else -> "${state.selectedSources.size} DBs"
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Surface(shape = RoundedCornerShape(10.dp), color = SciFiPanel.copy(alpha = 0.45f), border = BorderStroke(1.dp, accent.copy(alpha = 0.85f)), modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) Text("Search articles, authors, DOI…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    BasicTextField(value = state.query, onValueChange = viewModel::setQuery, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White), cursorBrush = SolidColor(accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { viewModel.search() }), modifier = Modifier.fillMaxWidth())
                }
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setQuery("") }, modifier = Modifier.size(30.dp)) { Icon(Icons.Filled.Close, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp)) }
                }
                IconButton(onClick = viewModel::search, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(19.dp)) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScienceMenuPill("Field: ${state.subjectPreset.shortLabel}", SubjectPreset.entries.toList(), { it.displayName }, viewModel::setSubjectPreset)
            SciencePill(state.taxonomyNode?.name?.take(18) ?: "Subjects", selected = state.taxonomyNode != null, onClick = onOpenTaxonomy)
            ScienceMenuPill(state.publicationWindow.label(), PublicationWindow.PRESETS, { it.label() }, viewModel::setPublicationWindow)
            SciencePill("PDF only", selected = state.pdfOnly, onClick = { viewModel.setPdfOnly(!state.pdfOnly) })
            SciencePill("All in field", selected = state.expandPresetSources, onClick = { viewModel.setExpandPresetSources(!state.expandPresetSources) })
            SciencePill("Hot", selected = state.feedMode == FeedMode.HOT, onClick = { viewModel.loadTrending(FeedMode.HOT) })
            SciencePill("Popular", selected = state.feedMode == FeedMode.POPULAR, onClick = { viewModel.loadTrending(FeedMode.POPULAR) })
        }
        val subFilters = remember(state.subjectPreset) { ScienceSubFilters.forPreset(state.subjectPreset) }
        if (subFilters.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SciencePill("All ${state.subjectPreset.shortLabel}", selected = state.subFilter == null && state.taxonomyNode == null, onClick = { viewModel.setSubFilter(null) })
                subFilters.forEach { sf ->
                    SciencePill(sf.label, selected = state.subFilter?.id == sf.id, onClick = { viewModel.setSubFilter(if (state.subFilter?.id == sf.id) null else sf) })
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScienceMenuPill(state.searchType.displayName, ScientificSearchType.entries.toList(), { it.displayName }, viewModel::setSearchType)
            ScienceMenuPill(state.source.displayName, ScientificSource.entries.filter { it != ScientificSource.WEB_SEARCH }, { it.displayName }, viewModel::setSource)
            ScienceMenuPill("Sort: ${sortMode.label}", ScienceSortMode.entries.toList(), { it.label }, onSortSelected)
            SciencePill("Curated", selected = state.curatedOnly, onClick = { viewModel.setCuratedOnly(!state.curatedOnly) })
            SciencePill(dbPill, selected = state.activeFilterCount > 0, onClick = onOpenResearchDirectory)
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            val status = state.activeRouteNote ?: if (state.source != ScientificSource.ALL) "Searching ${state.source.displayName}" else "${state.subjectPreset.shortLabel} preset · $activeDbs total DBs"
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpenResearchDirectory).padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text("Directory", style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1, softWrap = false)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun ResultsPane(
    state: ScientificArticlesUiState,
    viewModel: ScientificArticlesViewModel,
    sortMode: ScienceSortMode,
    openWeb: (String) -> Unit,
    onCite: (ScientificArticle) -> Unit,
    onSnowball: (ScientificArticle) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    when {
        state.message != null -> {
            Card(
                modifier = modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SciFiPanel.copy(alpha = 0.42f)),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(state.message.orEmpty())
                    TextButton(onClick = viewModel::clearMessage) { Text("Dismiss") }
                }
            }
        }

        state.results.isEmpty() && !state.isSearching -> {
            Text(
                "Most sources need no key. Optional keys only raise rate limits.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier.padding(vertical = 6.dp),
            )
        }

        else -> {
            val visibleResults = remember(state.results, sortMode) {
                fun yearNum(a: ScientificArticle) = a.year?.filter { it.isDigit() }?.take(4)?.toIntOrNull()
                when (sortMode) {
                    ScienceSortMode.RELEVANCE -> state.results
                    ScienceSortMode.NEWEST -> state.results.sortedByDescending { yearNum(it) ?: Int.MIN_VALUE }
                    ScienceSortMode.OLDEST -> state.results.sortedBy { yearNum(it) ?: Int.MAX_VALUE }
                    ScienceSortMode.PDF_FIRST -> state.results.sortedByDescending { !it.pdfUrl.isNullOrBlank() }
                }
            }
            LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items = visibleResults.distinctBy { it.id }, key = { it.id }) { article ->
                    ArticleItem(article = article, viewModel = viewModel, state = state, openWeb = openWeb, onCite = onCite, onSnowball = onSnowball)
                }
                if (!state.isSearching && state.canLoadMore && state.results.isNotEmpty()) {
                    item(key = "load_more_footer") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            if (state.isLoadingMore) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            else androidx.compose.material3.OutlinedButton(onClick = viewModel::loadMore) { Text("Load more (page ${state.currentPage + 1})") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleItem(
    article: ScientificArticle,
    viewModel: ScientificArticlesViewModel,
    state: ScientificArticlesUiState,
    openWeb: (String) -> Unit,
    onCite: (ScientificArticle) -> Unit,
    onSnowball: (ScientificArticle) -> Unit,
) {
    val isDownloading = state.downloadingId == article.id
    ScientificArticleCard(
        article = article,
        isDownloading = isDownloading,
        isDownloaded = article.id in state.downloadedIds,
        progress = if (isDownloading) state.downloadProgress else 0f,
        onDownloadAndRead = { viewModel.downloadAndOpen(article) },
        onOpenClean = { viewModel.openCleanReader(article) },
        onOpenWeb = article.landingUrl?.let { url -> { openWeb(url) } },
        onCite = { onCite(article) },
        onSnowball = { onSnowball(article) },
    )
}

@Composable
private fun ScientificArticleCard(
    article: ScientificArticle,
    isDownloading: Boolean,
    isDownloaded: Boolean,
    progress: Float,
    onDownloadAndRead: () -> Unit,
    onOpenClean: () -> Unit,
    onOpenWeb: (() -> Unit)?,
    onCite: () -> Unit,
    onSnowball: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SciFiPanelStrong.copy(alpha = 0.48f)),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        sourceLabel(article),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                article.year?.let { year ->
                    Text(
                        year,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!article.pdfUrl.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            "Open PDF",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                article.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            article.journal?.takeIf { it.isNotBlank() }?.let { journal ->
                Spacer(Modifier.height(4.dp))
                Text(
                    journal,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (article.authors.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    article.authors.take(6).joinToString(", ") +
                        if (article.authors.size > 6) " et al." else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            article.abstractText?.takeIf { it.isNotBlank() }?.let { abstract ->
                Spacer(Modifier.height(8.dp))
                Text(
                    abstract,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            article.doi?.let { doi ->
                Spacer(Modifier.height(4.dp))
                Text(
                    "DOI: $doi",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isDownloading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val shape = RoundedCornerShape(10.dp)
                val primaryText = when {
                    article.pdfUrl != null && isDownloading -> "Downloading…"
                    article.pdfUrl != null && isDownloaded -> "Read PDF"
                    article.pdfUrl != null -> "Download"
                    else -> "Clean read"
                }
                if (article.pdfUrl != null || article.landingUrl != null) {
                    val enabled = article.pdfUrl == null || !isDownloading
                    Surface(shape = shape, color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.6f), contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.weight(1f).heightIn(min = 34.dp).clip(shape).clickable(enabled = enabled) { if (article.pdfUrl != null) onDownloadAndRead() else onOpenClean() }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            if (article.pdfUrl != null && isDownloading) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp), color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(if (article.pdfUrl == null || isDownloaded) Icons.AutoMirrored.Filled.MenuBook else Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(primaryText, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (onOpenWeb != null) {
                    Surface(shape = shape, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.heightIn(min = 34.dp).clip(shape).clickable(onClick = onOpenWeb)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Web", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Surface(shape = shape, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.size(34.dp).clip(shape).clickable(onClick = onCite)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { Icon(Icons.Filled.FormatQuote, contentDescription = "Cite", modifier = Modifier.size(17.dp)) }
                }
                if (!article.doi.isNullOrBlank() || article.id.startsWith("oa_")) {
                    Surface(shape = shape, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.size(34.dp).clip(shape).clickable(onClick = onSnowball)) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) { Icon(Icons.Filled.AccountTree, contentDescription = "Citation graph", modifier = Modifier.size(17.dp)) }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(CitationFormatter.toApa(article)))
                        Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "APA citation copied"), Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Copy APA", style = MaterialTheme.typography.labelSmall) }
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(CitationFormatter.toBibTeX(article)))
                        Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "BibTeX entry copied"), Toast.LENGTH_SHORT).show()
                    },
                ) { Text("BibTeX", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

private fun sourceLabel(article: ScientificArticle): String {
    if (article.source == ScientificSource.WEB_SEARCH) {
        return article.journal?.takeIf { it.isNotBlank() } ?: "Web result"
    }
    val extras = article.additionalSources.take(2).joinToString(", ") { it.displayName }
    val suffix = when {
        extras.isBlank() -> ""
        article.additionalSources.size > 2 -> " +$extras +${article.additionalSources.size - 2}"
        else -> " +$extras"
    }
    return article.source.displayName + suffix
}

@Composable
fun ScientificWebView(
    url: String,
    onBack: () -> Unit,
) {
    // Cleartext is disabled app-wide. Upgrade legacy provider links instead of
    // letting the WebView fail with ERR_CLEARTEXT_NOT_PERMITTED.
    val targetUrl = remember(url) {
        if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substringAfter("://")
        } else {
            url
        }
    }
    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        targetUrl.substringAfter("://").substringBefore('/').take(48),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SciFiPanelStrong.copy(alpha = 0.48f),
                ),
            )
        },
    ) { padding ->
        Surface(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            color = SciFiPanel,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean = openExternalScheme(view.context, request.url)

                            @Suppress("DEPRECATION")
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                url: String,
                            ): Boolean = openExternalScheme(view.context, Uri.parse(url))
                        }
                        loadUrl(targetUrl)
                    }
                },
                update = { webView ->
                    if (webView.url != targetUrl) webView.loadUrl(targetUrl)
                },
            )
        }
    }
}

/**
 * WebView only understands http(s). Links such as mailto:, tel: and sms: must
 * be handed to the matching app, otherwise Android shows
 * ERR_UNKNOWN_URL_SCHEME inside the page.
 */
private fun openExternalScheme(context: android.content.Context, uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase().orEmpty()
    if (scheme == "http" || scheme == "https" || scheme.isBlank()) return false

    val intent = when (scheme) {
        "mailto" -> Intent(Intent.ACTION_SENDTO, uri)
        "tel" -> Intent(Intent.ACTION_DIAL, uri)
        "sms", "smsto" -> Intent(Intent.ACTION_SENDTO, uri)
        "geo" -> Intent(Intent.ACTION_VIEW, uri)
        else -> null
    }
    if (intent == null) {
        Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "This link cannot be opened."), Toast.LENGTH_SHORT).show()
        return true
    }
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "No app can handle this link."), Toast.LENGTH_SHORT).show()
        true
    }
}

private enum class ScienceSortMode(val label: String) { RELEVANCE("Relevance"), NEWEST("Newest"), OLDEST("Oldest"), PDF_FIRST("PDF first") }

@Composable
private fun SciencePill(label: String, selected: Boolean = false, trailingArrow: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(shape = shape, color = if (selected) MaterialTheme.colorScheme.secondaryContainer else SciFiPanel.copy(alpha = 0.45f), contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else Color.White, border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.heightIn(min = 28.dp).clip(shape).clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, end = if (trailingArrow) 4.dp else 8.dp, top = 4.dp, bottom = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            if (trailingArrow) Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun <T> ScienceMenuPill(label: String, options: List<T>, optionLabel: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SciencePill(label = label, trailingArrow = true, onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { opt -> DropdownMenuItem(text = { Text(optionLabel(opt)) }, onClick = { open = false; onSelect(opt) }) }
        }
    }
}
