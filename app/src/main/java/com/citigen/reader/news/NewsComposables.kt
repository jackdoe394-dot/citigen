package com.citigen.reader.news

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.RssFeed

import androidx.compose.material3.ButtonDefaults

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.text.TextUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.NewLabel
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.repository.AppLanguage
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.data.repository.displayLabel
import com.citigen.reader.data.repository.resolved
import com.citigen.reader.ui.AppStrings
import com.citigen.reader.ui.news.NewsFoldingPaperPager
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private data class QuickNewsCategory(val label: String, val topic: NewsTopicSpec)

private enum class NewsViewMode { FLIP, LIST, MAGAZINE, PRESSREADER }

@Composable
fun SearchNewspapersButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Icon(imageVector = Icons.Rounded.Newspaper, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Search Newspapers")
    }
}

@Composable
fun TopMovingNewsTicker(
    articles: List<NewsArticleItem>,
    selectedTopic: NewsTopicSpec,
    isRefreshingTopic: Boolean,
    onTopicSelected: (NewsTopicSpec) -> Unit,
    onRequestTopicRefresh: (NewsTopicSpec) -> Unit,
    onArticleClick: (NewsArticleItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tickerArticles = remember(articles, selectedTopic) {
        val filtered = if (selectedTopic.id == NewsTopicSpec.BUILTIN_ALL_ID) articles
        else articles.filter { selectedTopic.matchesArticle(it) }
        filtered.take(12)
    }
    val scrollState = rememberScrollState()
    var isUserDragging by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTopic) {
        scrollState.scrollTo(0)
        val cached = if (selectedTopic.id == NewsTopicSpec.BUILTIN_ALL_ID) articles.isNotEmpty()
        else articles.any { selectedTopic.matchesArticle(it) }
        if (!cached) onRequestTopicRefresh(selectedTopic)
    }

    LaunchedEffect(selectedTopic, tickerArticles.size, isUserDragging) {
        if (isUserDragging || tickerArticles.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(120L)
            val maxScroll = scrollState.maxValue
            if (maxScroll > 0) {
                val next = scrollState.value + 2
                if (next >= maxScroll) scrollState.scrollTo(0) else scrollState.scrollTo(next)
            }
        }
    }

    // A Surface with a shape creates a graphics layer for clipping. The ticker
    // re-lays out continuously, so keep it on a plain background to avoid
    // allocating/recreating layers on every scroll frame.
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.44f))
            .padding(vertical = 8.dp),
    ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(items = NewsTopicSpec.defaultTopics, key = { it.id }) { topic ->
                    FilterChip(
                        selected = selectedTopic == topic,
                        onClick = { onTopicSelected(topic) },
                        label = {
                            Text(
                                text = topic.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }

            if (isRefreshingTopic) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }

            if (tickerArticles.isEmpty()) {
                Text(
                    text = if (isRefreshingTopic) {
                        "Fetching ${selectedTopic.label} headlines..."
                    } else {
                        "No ${selectedTopic.label.lowercase()} stories available — tap Search Newspapers to add feeds."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    when (event.type) {
                                        PointerEventType.Press -> isUserDragging = true
                                        PointerEventType.Release -> isUserDragging = false
                                        PointerEventType.Exit -> isUserDragging = false
                                    }
                                }
                            }
                        }
                        .horizontalScroll(scrollState)
                        .padding(horizontal = 12.dp),
                ) {
                    // Plain rows with a background do not create the graphics
                    // layers that shaped Surfaces did on every scroll frame.
                    tickerArticles.forEach { article ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f))
                                .clickable { onArticleClick(article) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = article.newspaperName,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "•",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = article.title,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(240.dp),
                            )
                        }
                    }
                }
            }
        }
}

@Composable
fun AddNewspaperDialog(
    onDismiss: () -> Unit,
    onCheck: (
        url: String,
        sourceKind: NewsSourceKind,
        selectors: NewsSelectors,
        (Result<FeedProbeResult>) -> Unit,
    ) -> Unit,
    onAddNewspaper: (
        name: String,
        url: String,
        region: NewsRegion,
        topic: NewsTopicSpec,
        sourceKind: NewsSourceKind,
        selectors: NewsSelectors,
        resolvedFeedUrl: String?,
    ) -> Unit,
    onImportOpml: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var region by remember { mutableStateOf(NewsRegion.ALL) }
    var topic by remember { mutableStateOf(NewsTopicSpec.dailyNews) }
    var sourceKind by remember { mutableStateOf(NewsSourceKind.FEED) }
    var selectors by remember { mutableStateOf(NewsSelectors()) }
    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<FeedProbeResult?>(null) }
    var checkError by remember { mutableStateOf<String?>(null) }

    fun invalidateCheck() {
        checkResult = null
        checkError = null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Newspaper") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Step 1 — choose the source. Feed mode checks RSS, Atom, RDF and JSON Feed, including alternate links and common feed paths. Selector mode reads a normal HTML page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onImportOpml != null) {
                    TextButton(onClick = onImportOpml) { Text("Import OPML") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items = NewsSourceKind.entries, key = { it.name }) { kind ->
                        FilterChip(
                            selected = sourceKind == kind,
                            onClick = {
                                sourceKind = kind
                                invalidateCheck()
                            },
                            label = {
                                Text(
                                    if (kind == NewsSourceKind.FEED) "Feed / homepage" else "HTML selectors",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Newspaper Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        invalidateCheck()
                    },
                    label = {
                        Text(
                            if (sourceKind == NewsSourceKind.FEED) {
                                "RSS / Feed or Site URL"
                            } else {
                                "News listing page URL"
                            },
                        )
                    },
                    placeholder = { Text("https://example.com/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (sourceKind == NewsSourceKind.SELECTOR) {
                    Text(
                        text = "Step 2 — configure the structure before checking. Use CSS selectors for the story container, title and link; summary and date are optional.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = selectors.item,
                        onValueChange = {
                            selectors = selectors.copy(item = it)
                            invalidateCheck()
                        },
                        label = { Text("Item selector, e.g. .story") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.title,
                        onValueChange = {
                            selectors = selectors.copy(title = it)
                            invalidateCheck()
                        },
                        label = { Text("Title selector, e.g. h2") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.link,
                        onValueChange = {
                            selectors = selectors.copy(link = it)
                            invalidateCheck()
                        },
                        label = { Text("Link selector, e.g. a") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.summary,
                        onValueChange = {
                            selectors = selectors.copy(summary = it)
                            invalidateCheck()
                        },
                        label = { Text("Summary selector (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.date,
                        onValueChange = {
                            selectors = selectors.copy(date = it)
                            invalidateCheck()
                        },
                        label = { Text("Date selector (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.image,
                        onValueChange = {
                            selectors = selectors.copy(image = it)
                            invalidateCheck()
                        },
                        label = { Text("Image selector (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = selectors.author,
                        onValueChange = {
                            selectors = selectors.copy(author = it)
                            invalidateCheck()
                        },
                        label = { Text("Author selector (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedButton(
                    enabled = url.isNotBlank() && !checking &&
                        (sourceKind == NewsSourceKind.FEED || selectors.isConfigured),
                    onClick = {
                        checking = true
                        invalidateCheck()
                        onCheck(url, sourceKind, selectors) { result ->
                            checking = false
                            result.fold(
                                onSuccess = { checkResult = it },
                                onFailure = { checkError = it.message ?: "Check failed" },
                            )
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (checking) "Checking feed paths…" else "Check",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                checkResult?.let { result ->
                    Text(
                        text = "Found ${result.format.label}: ${result.details}\n${result.url}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                checkError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text("Step 3 — region and topic", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items = NewsRegion.entries, key = { it.name }) { item ->
                        FilterChip(
                            selected = region == item,
                            onClick = { region = item },
                            label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items = NewsTopicSpec.defaultTopics, key = { it.id }) { item ->
                        FilterChip(
                            selected = topic == item,
                            onClick = { topic = item },
                            label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank() &&
                    (sourceKind == NewsSourceKind.FEED || selectors.isConfigured),
                onClick = {
                    onAddNewspaper(
                        name,
                        url,
                        region,
                        topic,
                        sourceKind,
                        selectors,
                        checkResult?.url?.takeIf { sourceKind == NewsSourceKind.FEED },
                    )
                },
            ) {
                Text("Add & Fetch")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun FlipboardMagazineCard(
    section: FlipboardMagazineSection,
    onArticleClick: (NewsArticleItem) -> Unit,
    onSeeAllTopic: (NewsTopicSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val stories = section.articles
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.44f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        // Avoid a full-card graphics layer on slower devices.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = section.topic.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${stories.size} ${if (stories.size == 1) "story" else "stories"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (stories.size > 3) {
                    TextButton(onClick = { onSeeAllTopic(section.topic) }) {
                        Text("All")
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "See all ${section.topic.label}",
                        )
                    }
                }
            }

            if (stories.isEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "No fetched stories in ${section.topic.label} yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            val lead = stories.first()
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth().clickable { onArticleClick(lead) },
            ) {
                NewsThumbnail(url = lead.imageUrl, contentDescription = lead.title)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = formatSourceAndRegion(lead),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    PerspectiveBadge(lead.perspectiveTag)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = lead.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (lead.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lead.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val secondary = stories.drop(1).take(2)
            if (secondary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                secondary.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onArticleClick(item) }
                            .padding(vertical = 10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = formatSourceAndRegion(item),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                PerspectiveBadge(item.perspectiveTag)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun formatSourceAndRegion(item: NewsArticleItem): String = buildList {
    add(item.newspaperName)
    item.author?.takeIf { it.isNotBlank() }?.let { add(it) }
    if (item.region != NewsRegion.ALL) add(item.region.label)
}.joinToString(" · ")

@Composable
private fun PerspectiveBadge(tag: String) {
    if (tag.isBlank()) return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = tag,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun NewsThumbnail(
    url: String?,
    contentDescription: String,
) {
    if (url.isNullOrBlank()) return
    // Only reserve the thumbnail height once the image is actually available.
    // A failed or still-loading feed image used to leave a blank 150dp gap
    // between the topic chips/header and the article text.
    SubcomposeAsyncImage(
        model = url,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        loading = {},
        error = {},
        success = {
            SubcomposeAsyncImageContent(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            )
        },
    )
    Spacer(modifier = Modifier.height(10.dp))
}

@Composable
fun FlipboardMagazineSectionsList(
    articles: List<NewsArticleItem>,
    topics: List<NewsTopicSpec> = FlipboardMagazineGrouper.magazineTopics,
    onArticleClick: (NewsArticleItem) -> Unit,
    onSelectTopicFilter: (NewsTopicSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The caller has already applied the full search/region/topic predicate.
    // Grouping must not re-filter with a stricter substring match.
    val sections = remember(articles, topics) {
        FlipboardMagazineGrouper.groupByTopic(
            articles = articles,
            hideEmptySections = false,
            topics = topics,
        )
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(items = sections, key = { it.topic.id }) { section ->
            FlipboardMagazineCard(
                section = section,
                onArticleClick = onArticleClick,
                onSeeAllTopic = onSelectTopicFilter,
            )
        }
    }
}

/** Full page listing every story for a single topic. Feed diagnostics stay
 *  visible at the top so the user can still check if feeds are working. */
@Composable
fun NewsTopicDetailPage(
    topic: NewsTopicSpec,
    articles: List<NewsArticleItem>,
    onBack: () -> Unit,
    onArticleClick: (NewsArticleItem) -> Unit,
    viewModel: NewsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val topicArticles = articles.filter { topic.matchesArticle(it) }
    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                )
            }
            Text(
                text = "All ${topic.label} stories",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "${topicArticles.size} ${if (topicArticles.size == 1) "story" else "stories"}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))

        // Feed diagnostics — kept active so the user can check if feeds work.
        Text(
            text = "Feed status",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            TextButton(
                onClick = { viewModel.cycleFetchMode() },
                modifier = Modifier.weight(1f),
            ) {
                Text(text = state.fetchMode.label)
            }
            if (state.refreshingAll || topic.id in state.refreshingTopicIds) {
                CircularProgressIndicator(modifier = Modifier.width(16.dp).height(16.dp))
            } else {
                IconButton(onClick = viewModel::refreshAll) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh feeds",
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider()

        if (topicArticles.isEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No stories in ${topic.label.lowercase()} yet. Pull to refresh or add feeds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items = topicArticles, key = { it.id }) { article ->
                    NewsArticleRow(
                        article = article,
                        onRead = { onArticleClick(article) },
                    )
                }
            }
        }
    }
}

@Composable
fun FlipboardFilterChips(
    topics: List<NewsTopicSpec>,
    selectedRegion: NewsRegion,
    onSelectRegion: (NewsRegion) -> Unit,
    selectedTopic: NewsTopicSpec,
    onSelectTopic: (NewsTopicSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            NewsRegion.entries.forEach { region ->
                FilterChip(
                    selected = selectedRegion == region,
                    onClick = { onSelectRegion(region) },
                    label = { Text(region.label) },
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            topics.forEach { topic ->
                FilterChip(
                    selected = selectedTopic == topic,
                    onClick = { onSelectTopic(topic) },
                    label = { Text(topic.label) },
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
    }
}

@Composable
fun NewsDiscoverySettingsDialog(
    viewModel: NewsViewModel,
    onDismiss: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var callbackText by remember(state.webSubCallback) {
        mutableStateOf(state.webSubCallback)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("News discovery") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Feeds use conditional requests (ETag / Last-Modified) so unchanged feeds return 304 and do not re-download. GDELT and CC-NEWS are search engines; CC-NEWS reads an indexed archive instead of downloading 1 GB WARC files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = state.backgroundRefresh,
                        onCheckedChange = { viewModel.setBackgroundRefresh(it) },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Refresh cached papers in the background", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                Text("WebSub", style = MaterialTheme.typography.labelMedium)
                Text(
                    text = state.webSubSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = callbackText,
                    onValueChange = { callbackText = it },
                    label = { Text("Public HTTPS callback URL (optional)") },
                    placeholder = { Text("https://your-relay.example/websub") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "A phone cannot be a public WebSub endpoint. Without a callback, hubs are discovered and polling stays active. With a relay callback, CITIGEN subscribes and renews leases.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { viewModel.renewWebSub() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Renew WebSub subscriptions",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                viewModel.setWebSubCallback(callbackText)
                onDismiss()
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewspapersSearchScreen(
    viewModel: NewsViewModel,
    onBack: () -> Unit,
    onReadArticle: (NewsArticleItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var searchQuery by remember { mutableStateOf("") }
    var showFailingOnly by remember { mutableStateOf(false) }
    var selectedRegion by remember { mutableStateOf(NewsRegion.ALL) }
    var selectedTopic by remember { mutableStateOf(NewsTopicSpec.allTopic) }
    var selectedPaperId by remember { mutableStateOf<String?>(null) }
    /** Feeds open as a plain, compact article list directly under the topic
     *  chips. The magazine cards stay available from the top-bar toggle. */
    var viewMode by rememberSaveable { mutableStateOf(NewsViewMode.LIST) }
    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600
    /** When a topic card's "All" button is tapped, shows a full page listing every
     *  story for that topic while keeping feed diagnostics visible. */
    var topicDetail by remember { mutableStateOf<NewsTopicSpec?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showDiscoverDialog by remember { mutableStateOf(false) }
    var showAddTopicDialog by remember { mutableStateOf(false) }
    var showNewsSettings by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message -> snackbarHostState.showSnackbar(message) }
    }
    LaunchedEffect(Unit) {
        if (state.articles.isEmpty()) viewModel.requestTopicRefresh(NewsTopicSpec.allTopic)
    }

    val filteredArticles = remember(
        state.articles,
        searchQuery,
        selectedRegion,
        selectedTopic,
        selectedPaperId,
    ) {
        viewModel.searchArticles(searchQuery, selectedPaperId, selectedRegion, selectedTopic)
    }

    val magazineSections = remember(filteredArticles, state.topics) {
        FlipboardMagazineGrouper.groupByTopic(
            articles = filteredArticles,
            hideEmptySections = true,
            topics = state.topics,
        )
    }

    Scaffold(
        modifier = modifier,
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val hasActiveNewsSubwindow = topicDetail != null ||
                selectedPaperId != null ||
                selectedTopic != NewsTopicSpec.allTopic ||
                selectedRegion != NewsRegion.ALL ||
                searchQuery.isNotBlank()
            val handleNewsBack: () -> Unit = {
                if (hasActiveNewsSubwindow) {
                    topicDetail = null
                    selectedPaperId = null
                    selectedTopic = NewsTopicSpec.allTopic
                    selectedRegion = NewsRegion.ALL
                    searchQuery = ""
                } else {
                    onBack()
                }
            }
            androidx.activity.compose.BackHandler(enabled = hasActiveNewsSubwindow) {
                handleNewsBack()
            }
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Newspapers", style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        val flipOn = viewMode == NewsViewMode.FLIP
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (flipOn) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            contentColor = if (flipOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, if (flipOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.heightIn(min = 30.dp).clip(RoundedCornerShape(8.dp)).clickable {
                                viewMode = if (flipOn) NewsViewMode.LIST else NewsViewMode.FLIP
                            },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
                                Icon(Icons.Rounded.AutoStories, contentDescription = "Flip view", modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Flip", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = handleNewsBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (!state.refreshingAll) 0.55f else 0.25f),
                        modifier = Modifier.heightIn(min = 30.dp).clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !state.refreshingAll) { viewModel.cycleFetchMode() },
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
                            Text(state.fetchMode.label.substringBefore(" "), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (isWideScreen) {
                        TextButton(onClick = { showAddTopicDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.NewLabel,
                                contentDescription = "Add new subject",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Add new subject")
                        }
                        TextButton(onClick = { showAddDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Newspaper,
                                contentDescription = "Add new paper",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Add new paper")
                        }
                        TextButton(onClick = { showDiscoverDialog = true }) {
                            Icon(Icons.Rounded.RssFeed, contentDescription = "Discover feeds", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Discover")
                        }
                    }
                    IconButton(
                        enabled = !state.refreshingAll,
                        onClick = { viewModel.refreshAll() },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh feeds",
                        )
                    }
                    IconButton(onClick = { showNewsSettings = true }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "News discovery settings",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (topicDetail != null) {
            NewsTopicDetailPage(
                topic = topicDetail!!,
                articles = filteredArticles,
                onBack = { topicDetail = null },
                onArticleClick = onReadArticle,
                viewModel = viewModel,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (viewMode == NewsViewMode.PRESSREADER) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
            ) {
                NewsViewModeRow(selected = viewMode, onSelect = { viewMode = it })
                Spacer(Modifier.height(6.dp))
                PressReaderWebView(modifier = Modifier.fillMaxSize())
            }
        } else if (viewMode == NewsViewMode.FLIP) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
            ) {
                NewsViewModeRow(selected = viewMode, onSelect = { viewMode = it })
                Spacer(Modifier.height(6.dp))
                NewsCompactFilterBar(
                    engine = state.engine,
                    newspapers = state.newspapers,
                    topics = state.topics,
                    selectedPaperId = selectedPaperId,
                    selectedRegion = selectedRegion,
                    selectedTopic = selectedTopic,
                    onSelectEngine = { viewModel.setEngine(it); selectedPaperId = null; selectedTopic = NewsTopicSpec.allTopic },
                    onSelectPaper = { selectedPaperId = it; if (it != null) viewModel.requestNewspaperRefresh(it) },
                    onSelectRegion = { r ->
                        selectedRegion = r
                        if (selectedPaperId != null && state.newspapers.none { it.id == selectedPaperId && (r == NewsRegion.ALL || it.region == r) }) selectedPaperId = null
                        viewModel.requestRegionRefresh(r)
                    },
                    onSelectTopic = { selectedTopic = it },
                )
                Spacer(modifier = Modifier.height(6.dp))
                NewsFlipPager(
                    articles = filteredArticles,
                    feeds = state.newspapers,
                    onReadArticle = onReadArticle,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
            ) {
                item(key = "newsControls") {
                    NewsViewModeRow(selected = viewMode, onSelect = { viewMode = it })
                    if (!isWideScreen) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = { showAddTopicDialog = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 36.dp),
                            ) {
                                Icon(Icons.Rounded.NewLabel, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Subject", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showAddDialog = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(0.92f).heightIn(min = 36.dp),
                            ) {
                                Icon(Icons.Rounded.Newspaper, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Paper", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showDiscoverDialog = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1.08f).heightIn(min = 36.dp),
                            ) {
                                Icon(Icons.Rounded.RssFeed, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Discover", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = {
                            Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                    )
                                }
                            }
                        },
                        label = { Text("Search headlines, papers…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    NewsCompactFilterBar(
                        engine = state.engine,
                        newspapers = state.newspapers,
                        topics = state.topics,
                        selectedPaperId = selectedPaperId,
                        selectedRegion = selectedRegion,
                        selectedTopic = selectedTopic,
                        onSelectEngine = { viewModel.setEngine(it); selectedPaperId = null; selectedTopic = NewsTopicSpec.allTopic },
                        onSelectPaper = { selectedPaperId = it; if (it != null) viewModel.requestNewspaperRefresh(it) },
                        onSelectRegion = { r ->
                            selectedRegion = r
                            if (selectedPaperId != null && state.newspapers.none { it.id == selectedPaperId && (r == NewsRegion.ALL || it.region == r) }) selectedPaperId = null
                            viewModel.requestRegionRefresh(r)
                        },
                        onSelectTopic = { selectedTopic = it },
                    )
                    val failingTotal = state.newspapers.count { it.consecutiveFailures > 0 }
                    if (failingTotal > 0 || showFailingOnly) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Surface(
                                onClick = { showFailingOnly = !showFailingOnly },
                                shape = RoundedCornerShape(8.dp),
                                color = if (showFailingOnly) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, if (showFailingOnly) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text("Failing ($failingTotal)", style = MaterialTheme.typography.labelMedium, color = if (showFailingOnly) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (showFailingOnly && failingTotal > 0) {
                                Surface(
                                    onClick = { viewModel.retryFailingFeeds() },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.height(32.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 10.dp)) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(15.dp))
                                        Text("Retry all", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                    if (state.engine != NewsDiscoveryEngine.FEEDS) {
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            enabled = searchQuery.isNotBlank() && !state.searchingEngine,
                            onClick = {
                                viewModel.searchWithEngine(searchQuery, selectedRegion, selectedTopic)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (state.searchingEngine) {
                                    "Searching ${state.engine.label}…"
                                } else {
                                    when (state.engine) {
                                        NewsDiscoveryEngine.GDELT -> "Search GDELT live news"
                                        NewsDiscoveryEngine.CC_NEWS -> "Search CC-NEWS archive"
                                        NewsDiscoveryEngine.FEEDS -> ""
                                    }
                                },
                            )
                        }
                        Text(
                            text = if (state.engine == NewsDiscoveryEngine.CC_NEWS) {
                                "CC-NEWS is a historical archive (2017–2019 in the public index). Results are added to your cached papers."
                            } else {
                                "GDELT is live but rate-limited to about one request every five seconds."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.refreshingAll) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (showFailingOnly) {
                    val q = searchQuery.trim()
                    val failingRows = state.newspapers
                        .filter {
                            it.consecutiveFailures > 0 &&
                                (selectedRegion == NewsRegion.ALL || it.region == selectedRegion) &&
                                (q.isEmpty() || it.name.contains(q, true) || it.feedUrl.contains(q, true))
                        }
                        .sortedByDescending { it.consecutiveFailures }
                    if (failingRows.isEmpty()) {
                        item(key = "news_failing_empty") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (state.newspapers.none { it.consecutiveFailures > 0 }) "All feeds are healthy." else "No failing feeds match the current filter.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showFailingOnly = false }) { Text("Show news", maxLines = 1, softWrap = false) }
                            }
                        }
                    } else {
                        items(items = failingRows, key = { "fail_${it.id}" }) { paper ->
                            NewspaperSourceRow(
                                paper = paper,
                                canRemove = paper.isUserAdded,
                                onCheck = { viewModel.checkNewspaper(paper) },
                                onRetry = { viewModel.retryFailingFeeds(setOf(paper.id), paper.name) },
                                onRemove = { viewModel.removeNewspaper(paper.id, paper.name) },
                            )
                        }
                    }
                } else if (viewMode == NewsViewMode.MAGAZINE && selectedPaperId == null) {
                    if (magazineSections.isEmpty()) {
                        item(key = "news_magazines_empty") {
                            Text(
                                text = "No fetched articles yet. Add or refresh a feed to fill this list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(items = magazineSections, key = { it.topic.id }) { section ->
                        FlipboardMagazineCard(
                            section = section,
                            onArticleClick = onReadArticle,
                            onSeeAllTopic = { topic ->
                                selectedTopic = topic
                                selectedPaperId = null
                                selectedRegion = NewsRegion.ALL
                                searchQuery = ""
                                topicDetail = topic
                            },
                        )
                    }
                } else {
                    if (filteredArticles.isEmpty()) {
                        item(key = "news_empty") {
                            Text(
                                text = "No fetched articles yet. Add or refresh a feed to fill this list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                    }
                    items(items = filteredArticles, key = { it.id }) { article ->
                        NewsArticleRow(
                            article = article,
                            onRead = { onReadArticle(article) },
                        )
                    }
                }
            }
        }

        if (showDiscoverDialog) {
            DiscoverFeedsDialog(
                existingFeeds = state.newspapers,
                onImportFeeds = { feeds -> viewModel.importNewspapers(feeds) },
                onDismiss = { showDiscoverDialog = false },
            )
        }
        if (showAddDialog) {
            val opmlCtx = LocalContext.current
            val opmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    val stream = opmlCtx.contentResolver.openInputStream(uri)
                    if (stream != null) {
                        viewModel.importOpml(stream) { res ->
                            res.onSuccess { r ->
                                Toast.makeText(
                                    opmlCtx,
                                    "Imported ${r.feeds.size} feeds, skipped ${r.skippedDuplicates} duplicates",
                                    Toast.LENGTH_LONG,
                                ).show()
                                showAddDialog = false
                            }.onFailure {
                                Toast.makeText(opmlCtx, "OPML import failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            AddNewspaperDialog(
                onDismiss = { showAddDialog = false },
                onCheck = { sourceUrl, sourceKind, selectors, onResult ->
                    viewModel.checkNewspaperSource(sourceUrl, sourceKind, selectors, onResult)
                },
                onAddNewspaper = { paperName, paperUrl, region, topic, kind, selectors, resolvedUrl ->
                    showAddDialog = false
                    viewModel.addNewspaper(
                        paperName,
                        paperUrl,
                        region,
                        topic,
                        kind,
                        selectors,
                        resolvedUrl,
                    )
                },
                onImportOpml = { opmlPicker.launch(arrayOf("text/xml", "application/xml", "text/x-opml", "*/*")) },
            )
        }

        if (showAddTopicDialog) {
            AddCustomTopicDialog(
                onDismiss = { showAddTopicDialog = false },
                onCreateTopic = { label, keywords, url ->
                    showAddTopicDialog = false
                    viewModel.addCustomTopic(label, keywords, url, NewsRegion.ALL)
                },
            )
        }

        if (showNewsSettings) {
            NewsDiscoverySettingsDialog(
                viewModel = viewModel,
                onDismiss = { showNewsSettings = false },
            )
        }
    }
}

@Composable
private fun NewspaperSourceRow(
    paper: NewspaperFeed,
    canRemove: Boolean,
    onCheck: () -> Unit,
    onRemove: () -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.44f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Text(text = paper.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (paper.consecutiveFailures >= 1) {
                    val paused = paper.consecutiveFailures >= 3
                    val badge = when {
                        paper.lastErrorCode > 0 -> "${paper.lastErrorCode} · ${paper.consecutiveFailures}x"
                        paper.lastErrorCode == -1 -> "Bad XML · ${paper.consecutiveFailures}x"
                        paused -> "Dead · ${paper.consecutiveFailures}x"
                        else -> "Err · ${paper.consecutiveFailures}x"
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = if (paused) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(badge, style = MaterialTheme.typography.labelSmall, color = if (paused) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            Text(
                text = listOfNotNull(paper.perspectiveTag.takeIf { it.isNotBlank() }, paper.region.label, paper.topicLabel, paper.feedUrl).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                if (onRetry != null && paper.consecutiveFailures > 0) {
                    Surface(onClick = onRetry, shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.heightIn(min = 30.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(14.dp))
                            Text("Retry", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Surface(onClick = onCheck, shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface, modifier = Modifier.heightIn(min = 30.dp)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Check", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                }
                if (canRemove) {
                    IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove newspaper", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun NewsArticleRow(
    article: NewsArticleItem,
    onRead: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onRead),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            NewsThumbnail(url = article.imageUrl, contentDescription = article.title)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = formatSourceAndRegion(article),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false),
                )
                PerspectiveBadge(article.perspectiveTag)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = article.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (article.summary.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = article.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRead) { Text("Read") }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(article.articleUrl)),
                            )
                        }
                    },
                ) {
                    Text("Browser")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewspaperArticleReaderScreen(
    state: ArticleReaderUiState,
    settingsRepository: com.citigen.reader.data.repository.SettingsRepository,
    translationRouter: com.citigen.reader.data.translation.TranslationModuleRouter? = null,
    onBack: () -> Unit,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var translationVisible by remember { mutableStateOf(false) }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translationLoading by remember { mutableStateOf(false) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var translationModuleUsed by remember { mutableStateOf<TranslationModule?>(null) }
    var translationAttempts by remember { mutableStateOf<String?>(null) }
    var newsThemeMenuExpanded by remember { mutableStateOf(false) }
    val readerArticleUrl = state.article?.articleUrl.orEmpty()
    var jsOffWebMode by remember(readerArticleUrl) { mutableStateOf(false) }
    // SYSTEM is resolved here so the article body follows the phone setting,
    // while the default stays the original white paper look.
    val articleTheme = settings.newsArticleTheme.resolved(isSystemInDarkTheme())

    fun triggerTranslation() {
        val source = settings.translation.sourceLanguage
        val target = settings.translation.targetLanguage
        if (source.isBlank() || target.isBlank()) {
            translationError = "Choose source and target languages in translation settings."
            return
        }
        if (state.text.isBlank()) {
            translationError = "This article has no selectable text to translate."
            return
        }
        translationLoading = true
        translationError = null
        translationAttempts = null
        val articleUrl = state.article?.articleUrl.orEmpty()
        val cacheKey = NewsTranslationCache.key(articleUrl, source, target, state.text)
        val cached = NewsTranslationCache.get(cacheKey)
        if (cached != null) {
            translatedText = cached
            translationModuleUsed = null
            translationAttempts = null
            translationLoading = false
            return
        }
        scope.launch {
            translationRouter?.translate(state.text, source, target)?.fold(
                onSuccess = { output ->
                    translatedText = output.text
                    translationModuleUsed = output.module
                    translationAttempts = output.attempts.joinToString("; ").takeIf { it.isNotBlank() }
                    NewsTranslationCache.put(cacheKey, output.text)
                },
                onFailure = { error ->
                    translationError = error.message ?: "Translation failed."
                },
            ) ?: run {
                translationError = "Translation is not available."
            }
            translationLoading = false
        }
    }

    fun shareArticle() {
        val current = state.article ?: return
        val shareText = buildString {
            appendLine(current.title)
            if (current.newspaperName.isNotBlank()) {
                appendLine(current.newspaperName)
            }
            appendLine(current.articleUrl)
        }.trim()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, current.title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share article"))
        }
    }

    val article = state.article
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = article?.title.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { shareArticle() }) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share article",
                        )
                    }
                    TextButton(
                        onClick = {
                            settingsRepository.update {
                                it.copy(
                                    newsTextScale = (it.newsTextScale - 0.1f).coerceAtLeast(0.3f),
                                )
                            }
                        },
                    ) { Text("A-") }
                    TextButton(
                        onClick = {
                            settingsRepository.update {
                                it.copy(
                                    newsTextScale = (it.newsTextScale + 0.1f).coerceAtMost(1.4f),
                                )
                            }
                        },
                    ) { Text("A+") }
                    Box {
                        TextButton(onClick = { newsThemeMenuExpanded = true }) {
                            Text("Theme")
                        }
                        DropdownMenu(
                            expanded = newsThemeMenuExpanded,
                            onDismissRequest = { newsThemeMenuExpanded = false },
                        ) {
                            ReaderTheme.entries.forEach { theme ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (theme == settings.newsArticleTheme) {
                                                "✓ ${theme.displayLabel}"
                                            } else {
                                                theme.displayLabel
                                            },
                                        )
                                    },
                                    onClick = {
                                        // Only the News article body uses this
                                        // value; book themes are untouched.
                                        settingsRepository.update {
                                            it.copy(newsArticleTheme = theme)
                                        }
                                        newsThemeMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    TextButton(onClick = {
                        translationVisible = true
                        triggerTranslation()
                    }) { Text("Translate") }
                    if (readerArticleUrl.isNotBlank()) { TextButton(onClick = { jsOffWebMode = !jsOffWebMode }) { Text(if (jsOffWebMode) "Reader" else "JS-Off") } }
                    TextButton(onClick = onOpenBrowser) { Text("Browser") }
                },
            )
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (state.loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.error?.let { error ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(text = error, style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.height(8.dp))
                            NewsFallbackBanner(readerArticleUrl, { jsOffWebMode = true }, onOpenBrowser)
                        }
                    }
                }
                if (!jsOffWebMode) article?.let { current ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = formatSourceAndRegion(current) +
                                current.publishedLabel.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        PerspectiveBadge(current.perspectiveTag)
                    }
                    NewsThumbnail(
                        url = current.imageUrl,
                        contentDescription = current.title,
                    )
                }
                if (state.isFallbackSummary && !jsOffWebMode) {
                    NewsFallbackBanner(readerArticleUrl, { jsOffWebMode = true }, onOpenBrowser)
                }
                if (jsOffWebMode && readerArticleUrl.isNotBlank()) {
                    NewsJsOffWebView(url = readerArticleUrl, modifier = Modifier.fillMaxSize())
                } else                 if (state.text.isNotBlank()) {
                    com.citigen.reader.ui.components.HtmlReaderView(
                        html = TextUtils.htmlEncode(state.text).replace("\n", "<br>"),
                        readerSettings = settings.copy(theme = articleTheme),
                        // News bodies use the adjustable news scale; book pages
                        // keep their own font size untouched.
                        textScale = settings.newsTextScale,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (translationVisible) {
                com.citigen.reader.ui.SideBySideTranslationView(
                    original = state.text,
                    translation = translatedText,
                    loading = translationLoading,
                    message = translationError,
                    onClose = {
                        translationVisible = false
                        translatedText = null
                        translationError = null
                        translationModuleUsed = null
                        translationAttempts = null
                    },
                    onTranslate = { triggerTranslation() },
                    moduleUsed = translationModuleUsed,
                    attempts = translationAttempts,
                    translationSettings = settings.translation,
                    onTranslationSettings = { transform: (com.citigen.reader.data.repository.TranslationSettings) -> com.citigen.reader.data.repository.TranslationSettings ->
                        settingsRepository.updateTranslation(transform)
                    },
                )
            }
        }
    }
}

@Composable
fun AddCustomTopicDialog(
    onDismiss: () -> Unit,
    onCreateTopic: (label: String, keywords: String, optionalFeedUrl: String) -> Unit,
) {
    var topicName by remember { mutableStateOf("") }
    var keywords by remember { mutableStateOf("") }
    var feedUrl by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Interest Topic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Add a topic you follow. Optionally include keywords or an RSS/newspaper feed URL.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = topicName,
                    onValueChange = { topicName = it },
                    label = { Text("Topic Name (e.g. Space, AI, Cinema)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text("Keywords (optional, comma-separated)") },
                    placeholder = { Text("nasa, rocket, orbit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = feedUrl,
                    onValueChange = { feedUrl = it },
                    label = { Text("RSS / Site URL (optional)") },
                    placeholder = { Text("https://example.com/topic/rss.xml") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = topicName.isNotBlank(),
                onClick = { onCreateTopic(topicName, keywords, feedUrl) },
            ) {
                Text("Save Topic")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun CustomizableTopMovingNewsTicker(
    articles: List<NewsArticleItem>,
    topics: List<NewsTopicSpec>,
    selectedTopic: NewsTopicSpec,
    isRefreshingTopic: Boolean,
    onTopicSelected: (NewsTopicSpec) -> Unit,
    onRequestAddTopic: () -> Unit,
    onRequestTopicRefresh: (NewsTopicSpec) -> Unit,
    onArticleClick: (NewsArticleItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tickerArticles = remember(articles, selectedTopic) {
        articles.filter { selectedTopic.matchesArticle(it) }.take(12)
    }

    val scrollState = rememberScrollState()
    var isUserDragging by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTopic.id) {
        scrollState.scrollTo(0)
        val hasMatches = articles.any { selectedTopic.matchesArticle(it) }
        if (!hasMatches) {
            onRequestTopicRefresh(selectedTopic)
        }
    }

    LaunchedEffect(selectedTopic.id, tickerArticles.size, isUserDragging) {
        if (isUserDragging || tickerArticles.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(120L)
            val maxScroll = scrollState.maxValue
            if (maxScroll > 0) {
                val next = scrollState.value + 2
                if (next >= maxScroll) {
                    scrollState.scrollTo(0)
                } else {
                    scrollState.scrollTo(next)
                }
            }
        }
    }

    // No shaped Surface here: it would allocate a graphics layer on every
    // ticker scroll frame. A plain background is visually equivalent here.
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 8.dp),
    ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(items = topics, key = { it.id }) { topic ->
                    FilterChip(
                        selected = selectedTopic.id == topic.id,
                        onClick = { onTopicSelected(topic) },
                        label = {
                            Text(
                                text = topic.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }

                item(key = "add_custom_topic") {
                    AssistChip(
                        onClick = onRequestAddTopic,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add topic",
                            )
                        },
                        label = {
                            Text(
                                text = "Add Topic",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            if (isRefreshingTopic) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                )
            }

            if (tickerArticles.isEmpty()) {
                Text(
                    text = if (isRefreshingTopic) {
                        "Fetching ${selectedTopic.label} headlines..."
                    } else {
                        "No ${selectedTopic.label} stories yet — add a feed or keywords to populate."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    when (event.type) {
                                        PointerEventType.Press -> isUserDragging = true
                                        PointerEventType.Release -> isUserDragging = false
                                        PointerEventType.Exit -> isUserDragging = false
                                    }
                                }
                            }
                        }
                        .horizontalScroll(scrollState)
                        .padding(horizontal = 12.dp),
                ) {
                    tickerArticles.forEach { article ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable { onArticleClick(article) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = article.newspaperName,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "•",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = article.title,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(240.dp),
                            )
                        }
                    }
                }
            }
        }
}

@Composable
private fun NewsViewModeRow(
    selected: NewsViewMode,
    onSelect: (NewsViewMode) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        listOf(
            Triple(NewsViewMode.LIST, "List", Icons.Rounded.List),
            Triple(NewsViewMode.MAGAZINE, "Grid", Icons.Rounded.GridView),
            Triple(NewsViewMode.PRESSREADER, "PressReader", Icons.Rounded.Newspaper),
        ).forEach { (mode, label, icon) ->
            FilterChip(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                label = { Text(label, maxLines = 1, softWrap = false) },
                leadingIcon = {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
        }
    }
}

@Composable
private fun NewsFlipPager(
    articles: List<NewsArticleItem>,
    feeds: List<NewspaperFeed> = emptyList(),
    onReadArticle: (NewsArticleItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as CitigenApp
    val settings by app.settingsRepository.settings.collectAsStateWithLifecycle()
    val translationRouter = app.translationRouter
    val coroutineScope = rememberCoroutineScope()

    val translated = remember { mutableStateMapOf<String, Pair<String, String>>() }
    val translating = remember { mutableStateMapOf<String, Boolean>() }
    val translationErrors = remember { mutableStateMapOf<String, String>() }
    val showingOriginal = remember { mutableStateMapOf<String, Boolean>() }

    val sourceLanguage = settings.translation.sourceLanguage.ifBlank { "auto" }
    val targetLanguage = settings.translation.targetLanguage
        .ifBlank { settings.ai.targetLanguage }
        .ifBlank { if (settings.language == AppLanguage.ROMANIAN) "ro" else "en" }

    fun translateArticle(article: NewsArticleItem) {
        if (translating[article.id] == true) return
        translating[article.id] = true
        translationErrors.remove(article.id)
        coroutineScope.launch {
            val headlineKey = NewsTranslationCache.key(
                article.articleUrl, sourceLanguage, targetLanguage, article.title,
            )
            val summaryKey = article.summary.takeIf { it.isNotBlank() }?.let {
                NewsTranslationCache.key(article.articleUrl, sourceLanguage, targetLanguage, it)
            }
            val cachedHeadline = NewsTranslationCache.get(headlineKey)
            val cachedSummary = summaryKey?.let(NewsTranslationCache::get)
            if (cachedHeadline != null && (summaryKey == null || cachedSummary != null)) {
                translated[article.id] = cachedHeadline to (cachedSummary ?: "")
                translating[article.id] = false
                return@launch
            }
            translationRouter.translate(article.title, sourceLanguage, targetLanguage).fold(
                onSuccess = { output ->
                    NewsTranslationCache.put(headlineKey, output.text)
                    val summaryText = if (summaryKey == null) {
                        ""
                    } else {
                        translationRouter.translate(
                            article.summary, sourceLanguage, targetLanguage,
                        ).fold(
                            onSuccess = { summary ->
                                NewsTranslationCache.put(summaryKey, summary.text)
                                summary.text
                            },
                            onFailure = { "" },
                        )
                    }
                    translated[article.id] = output.text to summaryText
                },
                onFailure = { error ->
                    translationErrors[article.id] = error.message ?: "Translation failed."
                },
            )
            translating[article.id] = false
        }
    }

    fun openBrowser(article: NewsArticleItem) {
        val url = article.articleUrl.ifBlank {
            feeds.firstOrNull { it.id == article.newspaperId }?.siteUrl.orEmpty()
        }
        if (url.isBlank()) {
            Toast.makeText(
                context,
                AppStrings.tr(context, "This article has no link to open."),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(
                context,
                AppStrings.tr(context, "No browser is available on this device."),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    if (articles.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No fetched articles yet. Add or refresh a feed to fill this list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }
    NewsFoldingPaperPager(
        items = articles,
        key = { it.id },
        isTranslating = { translating[it.id] == true },
        isTranslated = { translated[it.id] != null && showingOriginal[it.id] != true },
        onRead = onReadArticle,
        onOpenBrowser = { article -> openBrowser(article) },
        onToggleTranslate = { article ->
            when {
                translated[article.id] == null -> translateArticle(article)
                showingOriginal[article.id] == true -> showingOriginal[article.id] = false
                else -> showingOriginal[article.id] = true
            }
        },
        modifier = modifier.fillMaxSize(),
        cardContent = { article ->
        val translation = translated[article.id]
        val isShowingOriginal = showingOriginal[article.id] ?: false
        val displayTitle = if (!isShowingOriginal && translation != null) {
            translation.first
        } else {
            article.title
        }
        val displaySummary = if (!isShowingOriginal && translation != null) {
            translation.second
        } else {
            article.summary
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = article.newspaperName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (article.topicLabel.isNotBlank()) {
                    Text(
                        text = "• ${article.topicLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            NewsThumbnail(url = article.imageUrl, contentDescription = article.title)
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                article.author?.takeIf { it.isNotBlank() },
                article.publishedLabel.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (displaySummary.isNotBlank()) {
                Text(
                    text = displaySummary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            translationErrors[article.id]?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    },
    )
}
