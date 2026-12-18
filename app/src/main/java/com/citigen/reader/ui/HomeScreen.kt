package com.citigen.reader.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.citigen.reader.data.model.Book
import com.citigen.reader.domain.LibraryFormatGroup
import com.citigen.reader.domain.ReadingGoals
import com.citigen.reader.domain.readingGoalsOf
import com.citigen.reader.CitigenApp
import com.citigen.reader.ui.components.ShelfCover
import com.citigen.reader.viewmodel.HomeViewModel
import com.citigen.reader.news.NewsRegion
import com.citigen.reader.news.NewsViewModel
import com.citigen.reader.news.NewsArticleItem
import com.citigen.reader.news.AddCustomTopicDialog
import com.citigen.reader.news.CustomizableTopMovingNewsTicker
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** Home deck surfaces are see-through; text and telemetry accents keep their Sci‑Fi colors. */
private val DeckSurface = Color.Transparent

/** Transparent cards must state a light content color, otherwise text can fall back to black. */
@Composable
private fun deckCardColors() = CardDefaults.cardColors(
    containerColor = DeckSurface,
    contentColor = MaterialTheme.colorScheme.onSurface,
)

/**
 * Home command deck.
 *
 * The layout takes Liseur's "home is derived from the whole shelf, not a
 * filtered view" idea and Citigen's quick-access philosophy, then presents it
 * with a sci-fi telemetry shell unique to CITIGEN.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenBook: (String) -> Unit,
    onOpenFormat: (LibraryFormatGroup) -> Unit,
    onOpenLibrary: () -> Unit,
    onFindBooks: () -> Unit,
    onScientificArticles: () -> Unit,
    onAudiobooks: () -> Unit = {},
    onRadio: () -> Unit = {},
    newsViewModel: NewsViewModel? = null,
    onOpenNewspapers: () -> Unit = {},
    onReadNewsArticle: (NewsArticleItem) -> Unit = {},
    dailyGoal: Int,
    weeklyGoal: Int,
    onStats: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dashboard = state.dashboard
    val goals = readingGoalsOf(dashboard.stats, dailyGoal, weeklyGoal)
    val hero = dashboard.continueReading ?: dashboard.starter
    val app = LocalContext.current.applicationContext as CitigenApp
    val scope = rememberCoroutineScope()
    var showAddTopicDialog by remember { mutableStateOf(false) }
    val artBackground by app.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)

    ArtworkBackdrop(
        store = app.artWallpaperStore,
        cache = app.artImageCache,
        enabled = artBackground,
        scrimColor = Color(0x66080D12),
    ) {
        Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
        Scaffold(
            containerColor = Color.Transparent,
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                HomeHeader()

                newsViewModel?.let { vm ->
                    val newsState by vm.uiState.collectAsStateWithLifecycle()
                    CustomizableTopMovingNewsTicker(
                        articles = newsState.articles,
                        topics = newsState.topics,
                        selectedTopic = newsState.selectedTickerTopic,
                        isRefreshingTopic = newsState.selectedTickerTopic.id in newsState.refreshingTopicIds,
                        onTopicSelected = vm::selectTickerTopic,
                        onRequestAddTopic = { showAddTopicDialog = true },
                        onRequestTopicRefresh = vm::requestTopicRefresh,
                        onArticleClick = onReadNewsArticle,
                    )
                    if (showAddTopicDialog) {
                        AddCustomTopicDialog(
                            onDismiss = { showAddTopicDialog = false },
                            onCreateTopic = { label, keywords, url ->
                                showAddTopicDialog = false
                                vm.addCustomTopic(label, keywords, url, NewsRegion.ALL)
                            },
                        )
                    }
                }

                HeroCard(
                    book = hero,
                    isContinue = dashboard.continueReading != null,
                    onOpen = { hero?.let { onOpenBook(it.id) } },
                    onImport = onOpenLibrary,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        value = dashboard.totalBooks.toString(),
                        label = "Books",
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        value = dashboard.readingCount.toString(),
                        label = "Reading",
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        value = dashboard.notesCount.toString(),
                        label = "Notes",
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        value = dashboard.pagesRead.toString(),
                        label = "Pages read",
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                }

                ReadingPulseCard(dashboard = dashboard, goals = goals, onDetails = onStats)

                FindBooksCard(onSearch = onFindBooks)

                ScientificArticlesCard(onOpen = onScientificArticles)

                AudiobooksCard(onOpen = onAudiobooks)

                RadioCard(onOpen = onRadio)

                SectionTitle("Format modules", "Open a filtered shelf")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FormatTile(
                        label = "EPUB",
                        icon = Icons.Filled.MenuBook,
                        count = dashboard.formatCounts[LibraryFormatGroup.EPUB] ?: 0,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = { onOpenFormat(LibraryFormatGroup.EPUB) },
                    )
                    FormatTile(
                        label = "PDF",
                        icon = Icons.Filled.PictureAsPdf,
                        count = dashboard.formatCounts[LibraryFormatGroup.PDF] ?: 0,
                        accent = MaterialTheme.colorScheme.secondary,
                        onClick = { onOpenFormat(LibraryFormatGroup.PDF) },
                    )
                    FormatTile(
                        label = "DjVu",
                        icon = Icons.Filled.Image,
                        count = dashboard.formatCounts[LibraryFormatGroup.DJVU] ?: 0,
                        accent = MaterialTheme.colorScheme.tertiary,
                        onClick = { onOpenFormat(LibraryFormatGroup.DJVU) },
                    )
                    FormatTile(
                        label = "Text",
                        icon = Icons.Filled.Article,
                        count = dashboard.formatCounts[LibraryFormatGroup.TEXT] ?: 0,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = { onOpenFormat(LibraryFormatGroup.TEXT) },
                    )
                    FormatTile(
                        label = "Comics",
                        icon = Icons.Filled.AutoStories,
                        count = dashboard.formatCounts[LibraryFormatGroup.COMICS] ?: 0,
                        accent = MaterialTheme.colorScheme.secondary,
                        onClick = { onOpenFormat(LibraryFormatGroup.COMICS) },
                    )
                }

                SectionTitle("Recent activity", "Last opened documents")
                if (dashboard.recent.isEmpty()) {
                    GlassCard {
                        Text(
                            "Your library is empty. Import a document to begin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    dashboard.recent.forEach { book ->
                        RecentBookRow(book = book, onClick = { onOpenBook(book.id) })
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
        }
    }
}
}

@Composable
private fun FindBooksCard(onSearch: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Find books",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Search public-domain books and add them to your library",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSearch) { Text("Search") }
        }
    }
}

@Composable
private fun ScientificArticlesCard(onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Science,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Scientific articles",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Search arXiv, Europe PMC, DOAJ, PubMed and OpenAlex",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onOpen) { Text("Open") }
        }
    }
}

@Composable
private fun AudiobooksCard(onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Audiobooks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Stream and download LibriVox recordings from the Internet Archive",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onOpen) { Text("Listen") }
        }
    }
}

@Composable
private fun RadioCard(onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Radio,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Internet radio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Live stations with mirror failover, HLS and saved favorites",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onOpen) { Text("Tune") }
        }
    }
}

@Composable
private fun SciFiBackdrop() {
    // No opaque gradient here: the active artwork/wallpaper shows through the
    // deck. Only the low-alpha telemetry grid and glow remain.
    val gridColor = MaterialTheme.colorScheme.primary
    val glowColor = MaterialTheme.colorScheme.secondary
    Canvas(modifier = Modifier.fillMaxSize()) {
        val step = 52.dp.toPx()
        var x = 0f
        while (x <= size.width) {
            drawLine(
                color = gridColor.copy(alpha = 0.055f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f,
            )
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(
                color = gridColor.copy(alpha = 0.045f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            y += step
        }
        drawCircle(
            center = Offset(size.width * 0.86f, size.height * 0.07f),
            radius = 190.dp.toPx(),
            color = gridColor.copy(alpha = 0.07f),
        )
        drawCircle(
            center = Offset(size.width * 0.86f, size.height * 0.07f),
            radius = 120.dp.toPx(),
            color = glowColor.copy(alpha = 0.05f),
        )
    }
}

@Composable
private fun HomeHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondary),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "CITIGEN // COMMAND DECK",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Your reading system online",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun HeroCard(
    book: Book?,
    isContinue: Boolean,
    onOpen: () -> Unit,
    onImport: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = deckCardColors(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
    ) {
        if (book == null) {
            Column(Modifier.padding(24.dp)) {
                Text(
                    "No active mission",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Import a document or open your library to choose a book.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onImport) { Text("Open library") }
            }
            return@Card
        }

        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            ShelfCover(
                book = book,
                modifier = Modifier
                    .width(112.dp)
                    .height(160.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (isContinue) "Continue reading" else "Start reading",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!book.author.isNullOrBlank()) {
                    Text(
                        book.author.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { book.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = DeckSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Page ${(book.progress * book.pageCount).toInt().coerceAtLeast(0)} of ${book.pageCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpen) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Continue")
                }
            }
        }
    }
}

@Composable
private fun ReadingPulseCard(
    dashboard: com.citigen.reader.domain.HomeDashboard,
    goals: ReadingGoals,
    onDetails: () -> Unit,
) {
    val stats = dashboard.stats
    val dailyAnim by animateFloatAsState(
        targetValue = goals.daily.fraction.coerceIn(0f, 1f),
        label = "dailyPulse",
    )
    val weeklyAnim by animateFloatAsState(
        targetValue = goals.weekly.fraction.coerceIn(0f, 1f),
        label = "weeklyPulse",
    )
    val streakAnim by animateFloatAsState(
        targetValue = (stats.streakDays.toFloat() / 7f).coerceIn(0f, 1f),
        label = "streakPulse",
    )
    val pulseAccent = Color(0xFF10B981)
    val pulseTrack = Color(0xFF1F2937)

    GlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(82.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val outerR = size.minDimension * 0.44f
                    val midR = size.minDimension * 0.31f
                    val innerR = size.minDimension * 0.18f
                    val strokeW = 5.5.dp.toPx()

                    drawCircle(
                        color = pulseAccent.copy(alpha = 0.08f + (dailyAnim * 0.14f)),
                        radius = outerR + 6.dp.toPx(),
                        center = center,
                    )

                    fun drawRing(radius: Float, progress: Float, alpha: Float) {
                        val topLeft = Offset(center.x - radius, center.y - radius)
                        val arcSize = Size(radius * 2f, radius * 2f)
                        val style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        drawArc(
                            color = pulseTrack,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = style,
                        )
                        if (progress > 0f) {
                            drawArc(
                                color = pulseAccent.copy(alpha = alpha),
                                startAngle = -90f,
                                sweepAngle = (360f * progress).coerceAtLeast(8f),
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = style,
                            )
                        }
                    }

                    drawRing(outerR, dailyAnim, 1f)
                    drawRing(midR, weeklyAnim, 0.72f)
                    drawRing(innerR, streakAnim, 0.48f)
                }
                Text(
                    text = "${(dailyAnim * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = pulseAccent,
                )
            }

            Spacer(Modifier.width(16.dp))

            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Reading Pulse",
                        style = MaterialTheme.typography.labelMedium,
                        color = pulseAccent,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = onDetails) {
                        Text("Details")
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
                Text(
                    "${stats.todayPages} / ${goals.daily.target} pages today",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${stats.streakDays}-day streak · ${stats.weekMinutes} min this week",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    stats.weeklyPages.forEach { pages ->
                        val active = pages > 0
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(if (active) pulseAccent else Color.Transparent)
                                .border(
                                    width = 1.5.dp,
                                    color = if (active) pulseAccent else Color(0xFF4B5563),
                                    shape = CircleShape,
                                ),
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        content = { Column(Modifier.padding(16.dp), content = { content() }) },
    )
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = accent, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FormatTile(
    label: String,
    icon: ImageVector,
    count: Int,
    accent: Color,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.width(104.dp),
        shape = RoundedCornerShape(18.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        onClick = onClick,
    ) {
        Column(
            Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null, tint = accent)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text("$count documents", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecentBookRow(book: Book, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = deckCardColors(),
        // Elevation creates a graphics layer; these cards sit on a wallpaper.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        onClick = onClick,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ShelfCover(
                book = book,
                modifier = Modifier
                    .width(46.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    book.format.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { book.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = DeckSurface,
                )
            }
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = onClick) { Text("Open") }
        }
    }
}
