@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui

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
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Scientific articles", color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenResearchDirectory) {
                        Icon(
                            Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = "Research directory",
                            tint = appTheme.accent,
                        )
                    }
                    TextButton(onClick = onOpenDownloadedPapers) {
                        Text("Downloaded", color = appTheme.accent)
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
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ApplyApiKeysInfoButton(
                    onOpenSettings = onOpenSettings,
                    onOpenApiKeysGuide = onOpenApiKeysGuide,
                )
                SearchCard(
                    state = state,
                    viewModel = viewModel,
                    onOpenResearchDirectory = onOpenResearchDirectory,
                )
                OutlinedButton(
                    onClick = onOpenResearchDirectory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Research directory: subjects, themes, engines, civilizations",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = state.downloadedOnly,
                        onClick = { viewModel.setDownloadedOnly(!state.downloadedOnly) },
                        label = { Text("Downloaded only", style = MaterialTheme.typography.labelMedium) },
                    )
                    if (state.downloadedOnly) {
                        Text(
                            "${state.results.count { it.id in state.downloadedIds || viewModel.isDownloaded(it.id) }} saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                ResultsPane(
                    state = state,
                    viewModel = viewModel,
                    openWeb = openWeb,
                    onCite = { citingArticle = it },
                    onSnowball = viewModel::loadSnowball,
                    listState = resultsListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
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
    onOpenResearchDirectory: () -> Unit,
) {

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SciFiPanel.copy(alpha = 0.42f)),
    ) {
        Column(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                label = { Text("Subject, author, title or archive") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
                trailingIcon = {
                    IconButton(onClick = viewModel::search) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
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
                CompactFilterMenu(
                    label = "Search in",
                    selected = state.searchType,
                    options = ScientificSearchType.entries.toList(),
                    optionLabel = { it.displayName },
                    onSelect = viewModel::setSearchType,
                )
                CompactFilterMenu(
                    label = "Source",
                    selected = state.source,
                    options = ScientificSource.entries.filter {
                        it != ScientificSource.WEB_SEARCH
                    },
                    optionLabel = { it.displayName },
                    onSelect = viewModel::setSource,
                )
                FilterChip(
                    selected = state.curatedOnly,
                    onClick = { viewModel.setCuratedOnly(!state.curatedOnly) },
                    label = { Text("Curated only") },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = when {
                        state.source != ScientificSource.ALL ->
                            "Searching ${state.source.displayName}"
                        state.webBridgeActive ->
                            "${state.selectedSources.size} API databases + " +
                                "${state.webResourceCount} web databases"
                        state.webResourceCount > 0 ->
                            "${state.selectedSources.size} API databases · " +
                                "${state.webResourceCount} websites need a web key"
                        else ->
                            "${state.selectedSources.size} API databases"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenResearchDirectory) {
                    Text(if (state.activeFilterCount > 0) "Filters: ${state.activeFilterCount}" else "Choose databases")
                }
            }

            if (state.isSearching && state.totalSources > 1) {
                Text(
                    "Answered ${state.completedSources} of ${state.totalSources} databases…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.isSearching) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }

}

@Composable
private fun ResultsPane(
    state: ScientificArticlesUiState,
    viewModel: ScientificArticlesViewModel,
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
            val visibleResults = if (state.downloadedOnly) {
                state.results.filter { it.id in state.downloadedIds || viewModel.isDownloaded(it.id) }
            } else {
                state.results
            }
            if (visibleResults.isEmpty()) {
                Text(
                    "No downloaded papers in these results. Download a PDF first or turn off the filter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = modifier.padding(vertical = 6.dp),
                )
            } else {
                LazyColumn(
                    modifier = modifier,
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = visibleResults, key = { it.id }) { article ->
                        ArticleItem(
                            article = article,
                            viewModel = viewModel,
                            state = state,
                            openWeb = openWeb,
                            onCite = onCite,
                            onSnowball = onSnowball,
                        )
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
        Column(Modifier.padding(12.dp)) {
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
                maxLines = 4,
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
                    maxLines = 4,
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

            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (article.pdfUrl != null) {
                    Button(
                        onClick = onDownloadAndRead,
                        enabled = !isDownloading,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Downloading…")
                        } else {
                            Icon(
                                if (isDownloaded) Icons.AutoMirrored.Filled.MenuBook
                                else Icons.Filled.Download,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isDownloaded) "Read PDF" else "Download & Read")
                        }
                    }
                } else if (article.landingUrl != null) {
                    Button(
                        onClick = onOpenClean,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Clean read")
                    }
                }

                if (onOpenWeb != null) {
                    OutlinedButton(onClick = onOpenWeb) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Web")
                    }
                }

                IconButton(onClick = onCite) {
                    Icon(
                        Icons.Filled.FormatQuote,
                        contentDescription = "Cite",
                    )
                }

                if (!article.doi.isNullOrBlank() || article.id.startsWith("oa_")) {
                    IconButton(onClick = onSnowball) {
                        Icon(
                            Icons.Filled.AccountTree,
                            contentDescription = "Citation graph",
                        )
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
