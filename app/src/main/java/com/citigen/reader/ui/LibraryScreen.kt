package com.citigen.reader.ui
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import com.citigen.reader.ui.AppStrings
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.EpubReaderActivity
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.isEpub
import com.citigen.reader.data.repository.LibraryLayout
import com.citigen.reader.domain.LibraryFormatGroup
import com.citigen.reader.domain.LibrarySortMode
import com.citigen.reader.domain.LibraryStatusFilter
import com.citigen.reader.ui.components.BookActionsDialog
import com.citigen.reader.ui.components.BookShareHelper
import com.citigen.reader.ui.components.BookshelfView
import com.citigen.reader.ui.components.ShelfCover
import com.citigen.reader.ui.components.displayFileName
import com.citigen.reader.viewmodel.LibraryViewModel
import com.citigen.reader.ui.modern.ModernLibraryLayoutBar
import androidx.compose.material.icons.automirrored.filled.StickyNote2

private const val SUPPORTED_FORMATS =
    "EPUB, PDF, DOC, CBZ, ZIP, MOBI, DjVu, DOCX, CBR, RAR, AZW3, RTF, FB2, ODT, TXT, CHM, and MD"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    libraryLayout: LibraryLayout,
    onSelectLayout: (LibraryLayout) -> Unit = {},
    onOpenBook: (String) -> Unit,
    onAi: (String) -> Unit,
    onSearchEverything: () -> Unit,
    onOpenNotebook: () -> Unit = {},
    onScanDevice: () -> Unit = {},
    isScanningDevice: Boolean = false,
) {
    val books by viewModel.visibleBooks.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val artApp = context.applicationContext as com.citigen.reader.CitigenApp
    val artBackground by artApp.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val onShare: (Book) -> Unit = { BookShareHelper.share(context, it) }
    val snackbarHostState = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.import(uri)
    }
    LaunchedEffect(state.error) {
        state.error?.let { message ->
            snackbarHostState.showSnackbar(AppStrings.tr(context, message))
            viewModel.clearError()
        }
    }
    LaunchedEffect(Unit) {
        if (libraryLayout != LibraryLayout.BOOKCASE) {
            onSelectLayout(LibraryLayout.BOOKCASE)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.openBookEvents.collect { book ->
            onOpenBook(book.id)
        }
    }

    ArtworkBackdrop(
        store = artApp.artWallpaperStore,
        cache = artApp.artImageCache,
        enabled = artBackground,
        scrimColor = shelfArtworkScrim(),
    ) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Text(
                        text = if (libraryLayout == LibraryLayout.BOOKCASE) "My bookshelf" else "My library",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    TextButton(
                        onClick = onScanDevice,
                        enabled = !isScanningDevice,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "Scan device for books",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isScanningDevice) "Scanning..." else "Scan",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    TextButton(
                        onClick = { picker.launch(arrayOf("*/*")) },
                        enabled = !state.isImporting,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Import a document",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Import",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    IconButton(onClick = onOpenNotebook, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.StickyNote2,
                            contentDescription = "Notebook",
                            tint = Color(0xFFFBBF24),
                        )
                    }
                    IconButton(onClick = onSearchEverything, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Filled.Search, contentDescription = "Search everything")
                    }
                },
            )
        },

        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        var filterH by remember { mutableStateOf(0) }
        var filterCol by remember { mutableStateOf(0f) }
        LaunchedEffect(books.isEmpty()) { if (books.isEmpty()) filterCol = 0f }
        val filterScrollConnection = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (filterH <= 0 || available.y >= 0f || filterCol >= filterH) return Offset.Zero
                    val next = (filterCol - available.y).coerceIn(0f, filterH.toFloat())
                    return Offset(0f, filterCol - next).also { filterCol = next }
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (filterH <= 0 || available.y <= 0f || filterCol <= 0f) return Offset.Zero
                    val next = (filterCol - available.y).coerceIn(0f, filterH.toFloat())
                    return Offset(0f, filterCol - next).also { filterCol = next }
                }
            }
        }
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize().nestedScroll(filterScrollConnection)) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .heightIn(min = 38.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
                ) {
                    Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                    }
                    Box(modifier = Modifier.weight(1f).padding(horizontal = 2.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.text.isEmpty()) {
                            Text("Search title or author", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        androidx.compose.foundation.text.BasicTextField(
                            value = query.text,
                            onValueChange = viewModel::setQueryText,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.text.isNotBlank()) {
                        IconButton(onClick = { viewModel.setQueryText("") }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            ModernLibraryLayoutBar(
                current = libraryLayout,
                onSelect = onSelectLayout,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            Column(
                modifier = Modifier.fillMaxWidth().clipToBounds()
                    .layout { measurable, c ->
                        val pl = measurable.measure(c.copy(minHeight = 0))
                        val col = filterCol.roundToInt().coerceIn(0, pl.height)
                        layout(pl.width, (pl.height - col).coerceAtLeast(0)) { pl.placeRelative(0, -col) }
                    }
                    .onSizeChanged { filterH = it.height }
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    LibraryFormatGroup.entries.forEach { g ->
                        CompactLibraryFilterPill(g.name.toCompactFilterLabel(), query.format == g, { viewModel.setFormat(g) })
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    LibraryStatusFilter.entries.forEach { st ->
                        CompactLibraryFilterPill(st.name.toCompactFilterLabel(), query.status == st, { viewModel.setStatus(st) })
                    }
                    CompactLibraryFilterPill("Sort: ${query.sort.name.toCompactFilterLabel()}", true, {
                        viewModel.setSort(LibrarySortMode.entries[(query.sort.ordinal + 1) % LibrarySortMode.entries.size])
                    }, isSort = true)
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    books.isEmpty() && state.isImporting -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                    )

                    books.isEmpty() -> EmptyLibrary(
                        onScanDevice = onScanDevice,
                        isScanningDevice = isScanningDevice,
                        modifier = Modifier.align(Alignment.Center),
                    )

                    libraryLayout == LibraryLayout.BOOKCASE -> BookshelfView(
                        books = books,
                        onClick = { openBook(book = it, context = context, onOpenBook = onOpenBook) },
                        onAi = { onAi(it.id) },
                        onDelete = { viewModel.delete(it) },
                        onShare = onShare,
                        modifier = Modifier.fillMaxSize(),
                    )

                    libraryLayout == LibraryLayout.GRID -> LazyVerticalGrid(
                        columns = GridCells.Fixed(
                            LocalAdaptiveMetrics.current.columnsForMinCardWidth(300f),
                        ),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        gridItems(books, key = { it.id }) { book ->
                            GridBookCard(
                                book = book,
                                onClick = { openBook(book, context, onOpenBook) },
                                onAi = { onAi(book.id) },
                                onDelete = { viewModel.delete(book) },
                                onShare = { onShare(book) },
                            )
                        }
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(books, key = { it.id }) { book ->
                            when (libraryLayout) {
                                LibraryLayout.BRIEF -> BriefBookRow(
                                    book = book,
                                    onClick = { openBook(book, context, onOpenBook) },
                                    onAi = { onAi(book.id) },
                                    onDelete = { viewModel.delete(book) },
                                    onShare = { onShare(book) },
                                )
                                LibraryLayout.THUMBNAILS -> ThumbnailBookRow(
                                    book = book,
                                    onClick = { openBook(book, context, onOpenBook) },
                                    onAi = { onAi(book.id) },
                                    onDelete = { viewModel.delete(book) },
                                    onShare = { onShare(book) },
                                )
                                else -> FullBookCard(
                                    book = book,
                                    onClick = { openBook(book, context, onOpenBook) },
                                    onAi = { onAi(book.id) },
                                    onDelete = { viewModel.delete(book) },
                                    onShare = { onShare(book) },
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

private fun openBook(book: Book, context: Context, onOpenBook: (String) -> Unit) {
    // EPUBs use the Readium navigator. Every other format keeps the unified
    // Compose reader and its shared menus. The extension check also catches
    // older library rows whose format column was misclassified on import.
    if (book.isEpub) {
        Toast.makeText(context, AppStrings.tr(context, "Opening with Readium"), Toast.LENGTH_SHORT).show()
        context.startActivity(
            Intent(context, EpubReaderActivity::class.java).apply {
                putExtra(EpubReaderActivity.EXTRA_PATH, book.filePath)
            },
        )
    } else {
        onOpenBook(book.id)
    }
}


@Composable
private fun EmptyLibrary(
    onScanDevice: () -> Unit,
    isScanningDevice: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No books yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Use Import or Scan device to add any of these formats: $SUPPORTED_FORMATS.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onScanDevice,
            enabled = !isScanningDevice,
        ) {
            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (isScanningDevice) "Scanning device..." else "Scan device")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FullBookCard(
    book: Book,
    onClick: () -> Unit,
    onAi: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xDE101622),
            contentColor = Color.White,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FormatBadge(book)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = book.displayFileName(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bookSubtitle(book),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onAi) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = "AI assistant for ${book.displayFileName()}", tint = Color(0xFF38BDF8))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${book.displayFileName()}", tint = Color(0xFFF87171))
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { book.progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (showMenu) {
        BookActionsDialog(
            book = book,
            onDismiss = { showMenu = false },
            onOpen = onClick,
            onShare = onShare,
            onAi = onAi,
            onDelete = onDelete,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BriefBookRow(
    book: Book,
    onClick: () -> Unit,
    onAi: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xDE101622),
            contentColor = Color.White,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(book.displayFileName(), style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(bookSubtitle(book), style = MaterialTheme.typography.labelSmall, color = Color(0xFFD8E0EA), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onAi) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = "AI assistant for ${book.displayFileName()}", tint = Color(0xFF38BDF8))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${book.displayFileName()}", tint = Color(0xFFF87171))
            }
        }
    }
    if (showMenu) {
        BookActionsDialog(
            book = book,
            onDismiss = { showMenu = false },
            onOpen = onClick,
            onShare = onShare,
            onAi = onAi,
            onDelete = onDelete,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ThumbnailBookRow(
    book: Book,
    onClick: () -> Unit,
    onAi: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xDE101622),
            contentColor = Color.White,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, modifier = Modifier.size(width = 52.dp, height = 72.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(book.displayFileName(), style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(bookSubtitle(book), style = MaterialTheme.typography.labelSmall, color = Color(0xFFD8E0EA), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { book.progress }, modifier = Modifier.fillMaxWidth())
            }
            IconButton(onClick = onAi) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = "AI assistant for ${book.displayFileName()}", tint = Color(0xFF38BDF8))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${book.displayFileName()}", tint = Color(0xFFF87171))
            }
        }
    }
    if (showMenu) {
        BookActionsDialog(
            book = book,
            onDismiss = { showMenu = false },
            onOpen = onClick,
            onShare = onShare,
            onAi = onAi,
            onDelete = onDelete,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun GridBookCard(
    book: Book,
    onClick: () -> Unit,
    onAi: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xDE101622),
            contentColor = Color.White,
        ),
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BookCover(book, modifier = Modifier.size(width = 84.dp, height = 112.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                book.displayFileName(),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(book.format.displayName, style = MaterialTheme.typography.labelSmall, color = Color(0xFFD8E0EA))
            LinearProgressIndicator(progress = { book.progress }, modifier = Modifier.fillMaxWidth())
            IconButton(onClick = onAi) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = "AI assistant for ${book.displayFileName()}", tint = Color(0xFF38BDF8))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${book.displayFileName()}", tint = Color(0xFFF87171))
            }
        }
    }
    if (showMenu) {
        BookActionsDialog(
            book = book,
            onDismiss = { showMenu = false },
            onOpen = onClick,
            onShare = onShare,
            onAi = onAi,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun BookCover(book: Book, modifier: Modifier) {
    ShelfCover(book, modifier)
}

@Composable
private fun FormatBadge(book: Book) {
    androidx.compose.material3.Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(44.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = book.format.displayName.take(3).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

private fun bookSubtitle(book: Book): String = buildList {
    book.author?.takeIf { it.isNotBlank() }?.let(::add)
    add(book.format.displayName)
    when {
        book.pageCount > 0 -> add("${book.pageCount} pages")
        book.chapterCount > 0 -> add("${book.chapterCount} chapters")
    }
    if (book.progress > 0f) add("${(book.progress * 100).toInt()}%")
}.joinToString(" • ")

@Composable
private fun CompactLibraryFilterPill(label: String, selected: Boolean, onClick: () -> Unit, isSort: Boolean = false) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        isSort -> MaterialTheme.colorScheme.primaryContainer
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    val fg = when {
        isSort -> MaterialTheme.colorScheme.onPrimaryContainer
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val border = if (selected || isSort) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Surface(shape = shape, color = bg, contentColor = fg, border = border, modifier = Modifier.heightIn(min = 26.dp).clip(shape).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun String.toCompactFilterLabel(): String = when (uppercase(java.util.Locale.ROOT)) {
    "DJVU" -> "DjVu"
    "EPUB", "PDF", "TXT", "CBZ", "CBR", "FB2", "MOBI", "AZW3", "RTF", "DOC", "DOCX", "HTML" -> uppercase(java.util.Locale.ROOT)
    else -> replace('_', ' ').lowercase(java.util.Locale.ROOT).replaceFirstChar { it.titlecase(java.util.Locale.ROOT) }
}
