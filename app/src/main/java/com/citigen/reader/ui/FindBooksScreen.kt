@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.DownloadQueueItem
import com.citigen.reader.data.publicbooks.CanonicalBook
import com.citigen.reader.data.publicbooks.PublicBookFormat
import com.citigen.reader.data.publicbooks.PublicBookResult
import com.citigen.reader.data.publicbooks.PublicBookSource
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernGlassCard
import com.citigen.reader.ui.modern.ModernStatusBadge
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.viewmodel.FindBooksUiState
import com.citigen.reader.viewmodel.FindBooksViewModel
import kotlin.math.roundToInt

private val languageFilters = listOf(
    null to "Any",
    "en" to "English",
    "ro" to "Romanian",
    "fr" to "French",
    "de" to "German",
    "es" to "Spanish",
)

private fun languageLabel(code: String?): String =
    languageFilters.firstOrNull { it.first == code }?.second ?: code ?: "Any"

@Composable
fun FindBooksScreen(
    viewModel: FindBooksViewModel,
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenBook: (DownloadQueueItem) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val appTheme = LocalAppTheme.current
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Find books", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                actions = {
                    TextButton(onClick = onOpenLibrary) { Text("Open library", color = appTheme.accent) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = appTheme.cardSurface,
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
                SearchCard(state = state, viewModel = viewModel)
                ResultsPane(
                    state = state,
                    viewModel = viewModel,
                    onOpenBook = onOpenBook,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
}

private val curatedClassicQueries = listOf(
    Triple("The Time Machine", "H.G. Wells", "Sci-Fi"),
    Triple("Pride and Prejudice", "Jane Austen", "Classic"),
    Triple("The Metamorphosis", "Franz Kafka", "Fiction"),
    Triple("Meditations", "Marcus Aurelius", "Philosophy"),
)

private val curatedCategories = listOf(
    "Sci-Fi & Fantasy",
    "Classic Literature",
    "Philosophy",
    "Historical Fiction",
    "Adventure",
    "Mystery",
)

@Composable
private fun SearchCard(state: FindBooksUiState, viewModel: FindBooksViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("Search Gutenberg, DOAB, OAPEN, Wikisource…") },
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PublicBookSource.entries.forEach { source ->
                val selected = state.source == source
                Surface(
                    onClick = { viewModel.setSource(source) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ModernTokens.AccentBlue.copy(alpha = 0.22f) else ModernTokens.CardSurface,
                    contentColor = if (selected) ModernTokens.AccentBlue else ModernTokens.TextPrimary,
                    border = BorderStroke(
                        1.dp,
                        if (selected) ModernTokens.AccentBlue else ModernTokens.SubtleBorder,
                    ),
                ) {
                    Text(
                        text = if (source == PublicBookSource.ALL) "All Catalogs" else source.label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactFilterMenu(
                label = "Lang",
                selected = state.language,
                options = languageFilters.map { it.first },
                optionLabel = ::languageLabel,
                onSelect = viewModel::setLanguage,
            )
            CompactFilterMenu(
                label = "Format",
                selected = state.format,
                options = listOf<PublicBookFormat?>(null) + PublicBookFormat.entries,
                optionLabel = { it?.label ?: "Any" },
                onSelect = viewModel::setFormat,
            )
        }
    }
}

@Composable
private fun ResultsPane(
    state: FindBooksUiState,
    viewModel: FindBooksViewModel,
    onOpenBook: (DownloadQueueItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    if (state.isSearching) {
        Box(modifier = modifier.fillMaxWidth()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SciFiPanel),
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Searching public-domain catalogs…")
                }
            }
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.message?.let { message ->
            item(key = "message") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = SciFiPanel),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(message)
                        Row {
                            TextButton(
                                onClick = { clipboard.setText(AnnotatedString(message)) },
                            ) { Text("Copy error") }
                            TextButton(onClick = viewModel::clearMessage) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
        if (state.results.isEmpty()) {
            if (state.query.isBlank()) {
                if (state.recentSearches.isNotEmpty()) {
                    item(key = "recent-header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Recent Searches",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(onClick = viewModel::clearRecentSearches) {
                                Text("Clear")
                            }
                        }
                    }
                    item(key = "recent-row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.recentSearches.forEach { recent ->
                                Surface(
                                    onClick = {
                                        viewModel.setQuery(recent)
                                        viewModel.search()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = ModernTokens.CardSurface,
                                    border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
                                ) {
                                    Text(
                                        text = recent,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "trending-header") {
                    Text(
                        text = "Trending Public Domain Classics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                item(key = "trending-row") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        curatedClassicQueries.forEach { (title, author, tag) ->
                            ModernGlassCard(
                                modifier = Modifier.width(152.dp),
                                accentBorder = ModernTokens.AccentBlue.copy(alpha = 0.35f),
                            ) {
                                ModernStatusBadge(text = tag, accent = ModernTokens.AccentBlue)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = author,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ModernTokens.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        viewModel.setQuery(title)
                                        viewModel.search()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text("Find EPUB", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                item(key = "categories-header") {
                    Text(
                        text = "Curated Categories",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                item(key = "categories-cloud") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        curatedCategories.forEach { category ->
                            Surface(
                                onClick = {
                                    viewModel.setQuery(category)
                                    viewModel.search()
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = ModernTokens.CardSurface,
                                border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
                            ) {
                                Text(
                                    text = category,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                item(key = "empty") {
                    Text(
                        "No matches yet. Try another title, author or catalog.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        } else {
            items(items = state.results, key = { it.key }) { book ->
                ResultCard(
                    book = book,
                    queue = state.queue,
                    queueProgress = state.queueProgress,
                    resolvingId = state.resolvingId,
                    onDownload = viewModel::download,
                    onFindDownload = viewModel::findDownload,
                )
            }
        }
        if (state.queue.isNotEmpty()) {
            item(key = "queue-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Downloads (${state.queue.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row {
                        if (state.queue.any { it.isFailed }) {
                            TextButton(onClick = viewModel::retryAllFailed) {
                                Text("Retry failed")
                            }
                        }
                        if (state.queue.any { it.isDone }) {
                            TextButton(onClick = viewModel::clearFinished) {
                                Text("Clear finished")
                            }
                        }
                    }
                }
            }
            items(items = state.queue, key = { "queue-${it.id}" }) { entry ->
                QueueRow(
                    entry = entry,
                    progress = state.queueProgress[entry.id] ?: entry.progress,
                    onOpenBook = { onOpenBook(entry) },
                    onRetry = { viewModel.retryQueued(entry) },
                    onRemove = { viewModel.removeQueued(entry) },
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    entry: DownloadQueueItem,
    progress: Float,
    onOpenBook: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SciFiPanel),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when {
                        entry.isDone -> "Done"
                        entry.isFailed -> "Failed"
                        entry.status == DownloadQueueItem.STATUS_RUNNING ->
                            "${(progress * 100).roundToInt()}%"
                        else -> "Waiting"
                    },
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (entry.status == DownloadQueueItem.STATUS_RUNNING) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            entry.error?.let { error ->
                Spacer(Modifier.height(4.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (entry.isFailed || entry.isDone ||
                entry.status == DownloadQueueItem.STATUS_WAITING
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.isDone) {
                        TextButton(onClick = onOpenBook) { Text("Open") }
                    }
                    if (entry.isFailed) {
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                    TextButton(onClick = onRemove) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(
    book: CanonicalBook,
    queue: List<DownloadQueueItem>,
    queueProgress: Map<Long, Float>,
    resolvingId: String?,
    onDownload: (PublicBookResult) -> Unit,
    onFindDownload: (PublicBookResult) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SciFiPanelStrong),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    if (book.coverUrl != null) {
                        AsyncImage(
                            model = book.coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Filled.Book, contentDescription = null)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${book.offers.size} source" +
                                (if (book.offers.size == 1) "" else "s"),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        if (book.downloadCount > 0) {
                            Text("·", style = MaterialTheme.typography.labelSmall)
                            Text(
                                "${book.downloadCount} download" +
                                    (if (book.downloadCount == 1) "" else "s"),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        if (!book.language.isNullOrBlank()) {
                            Text("·", style = MaterialTheme.typography.labelSmall)
                            Text(book.language, style = MaterialTheme.typography.labelSmall)
                        }
                        if (!book.year.isNullOrBlank()) {
                            Text("·", style = MaterialTheme.typography.labelSmall)
                            Text(book.year, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            var showAll by remember(book.key) { mutableStateOf(false) }
            val visible = if (showAll) book.offers else book.offers.take(3)
            visible.forEach { offer ->
                val queued = offer.downloadUrl?.let { url ->
                    queue.firstOrNull { it.isActive && it.downloadUrl == url }
                }
                OfferRow(
                    offer = offer,
                    queued = queued,
                    progress = queued?.let { queueProgress[it.id] ?: it.progress },
                    isResolving = resolvingId == offer.id,
                    onDownload = { onDownload(offer) },
                    onFindDownload = { onFindDownload(offer) },
                )
            }
            if (book.offers.size > 3) {
                TextButton(onClick = { showAll = !showAll }) {
                    Text(if (showAll) "Show less" else "Show all (${book.offers.size})")
                }
            }
        }
    }
}

@Composable
private fun OfferRow(
    offer: PublicBookResult,
    queued: DownloadQueueItem?,
    progress: Float?,
    isResolving: Boolean,
    onDownload: () -> Unit,
    onFindDownload: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                buildString {
                    append(offer.source.label)
                    offer.format?.let { append(" · ").append(it.label) }
                    if (!offer.language.isNullOrBlank()) append(" · ").append(offer.language)
                    if (!offer.year.isNullOrBlank()) append(" · ").append(offer.year)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                queued != null -> Text(
                    if (queued.status == DownloadQueueItem.STATUS_RUNNING) {
                        "${((progress ?: 0f) * 100).roundToInt()}%"
                    } else {
                        "Queued"
                    },
                    style = MaterialTheme.typography.labelSmall,
                )
                isResolving -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                offer.canDownload -> TextButton(onClick = onDownload) { Text("Download") }
                else -> TextButton(onClick = onFindDownload) { Text("Find download") }
            }
        }
        if (queued != null) {
            LinearProgressIndicator(
                progress = { (progress ?: 0f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )
        } else if (!offer.canDownload && offer.detailUrl != null) {
            TextButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(offer.detailUrl)),
                        )
                    }
                },
            ) { Text("Open in browser") }
        }
    }
}
