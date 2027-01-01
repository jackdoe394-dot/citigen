package com.citigen.reader.ui
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.citigen.reader.data.opds.*
import com.citigen.reader.viewmodel.OpdsCatalogViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpdsCatalogScreen(
    viewModel: OpdsCatalogViewModel,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenWebUrl: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val feed = state.currentFeed
    val active = state.selectedCatalog
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (state.isAllBooksMode) "Find books" else active?.name ?: "OPDS Catalogs", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = if (state.isAllBooksMode) {
                            listOfNotNull(
                                if (state.downloadableOnly) "Downloadable only" else "All entries",
                                "Pref: ${state.globalPreferredFormat.name}",
                            ).joinToString(" · ")
                        } else {
                            buildList {
                                feed?.let { add(if (it.isOpds20) "OPDS 2.0" else "OPDS 1.2") }
                                if (feed?.isOffline == true) add("Offline")
                                else if (feed?.isFromCache == true) add("Cached")
                                add("Pref: ${state.globalPreferredFormat.name}")
                            }.joinToString(" · ")
                        }
                        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (!viewModel.navigateBack()) onBack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(Icons.Default.Refresh, "Refresh") }
                    IconButton(onClick = viewModel::openAddCatalog) { Icon(Icons.Default.Add, "Add catalog") }
                    IconButton(onClick = viewModel::openSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
    ) { padding ->
        var headerH by remember { mutableStateOf(0) }
        var directWebUrl by remember { mutableStateOf<String?>(null) }
        val openInAppWeb: (String) -> Unit = { url -> directWebUrl = url }
        val submitSearchOrUrl: () -> Unit = {
            val direct = normalizeDirectWebUrl(state.searchQuery)
            if (direct != null) directWebUrl = direct else viewModel.submitSearch()
        }
        var headerCol by remember { mutableStateOf(0f) }
        LaunchedEffect(state.isLoading, state.isAllBooksMode, active?.id) { if (state.isLoading) headerCol = 0f }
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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                    val pl = m.measure(c.copy(minHeight = 0)); val col = 0
                    layout(pl.width, (pl.height - col).coerceAtLeast(0)) { pl.placeRelative(0, -col) }
                }.onSizeChanged { headerH = it.height }.padding(top = 4.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item(key = OpdsCatalogViewModel.ALL_BOOKS_ID) {
                        OpdsCompactPill("All Books", state.isAllBooksMode, if (state.isAllBooksMode) Icons.Default.Search else null, viewModel::selectAllBooks)
                    }
                    items(state.visibleCatalogs, key = { it.id }) { cfg ->
                        val needsKey = cfg.requiresLogin && cfg.id !in state.configuredAuthIds
                        OpdsCompactPill(cfg.name, !state.isAllBooksMode && cfg.id == active?.id, if (needsKey) Icons.Default.Lock else null) { viewModel.selectCatalog(cfg.id) }
                    }
                }
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 38.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp)) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            val hint = if (state.isAllBooksMode) "Search books…" else "Search ${active?.name ?: "catalog"}…"
                            if (state.searchQuery.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            BasicTextField(value = state.searchQuery, onValueChange = viewModel::updateSearchQuery, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submitSearchOrUrl() }), modifier = Modifier.fillMaxWidth())
                        }
                        if (state.searchQuery.isNotEmpty()) IconButton(onClick = { viewModel.updateSearchQuery("") }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, "Clear", modifier = Modifier.size(16.dp)) }
                        IconButton(onClick = submitSearchOrUrl, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Search, "Search", modifier = Modifier.size(18.dp)) }
                    }
                }
                if (state.isAllBooksMode) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OpdsCompactPill("Downloadable", state.downloadableOnly, if (state.downloadableOnly) Icons.Default.Check else null, viewModel::toggleDownloadableOnly)
                        state.sourceSummary?.let { summary ->
                            Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            state.statusMessage?.let { msg ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = viewModel::clearStatusMessage, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, "Dismiss", Modifier.size(16.dp)) }
                    }
                }
            }
            val activeWebUrl = directWebUrl
            if (activeWebUrl != null) {
                val webDlStatus by viewModel.webDownloadStatus.collectAsState()
                val webCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
                OpdsWebBrowserOverlay(
                    initialUrl = activeWebUrl,
                    onClose = { directWebUrl = null },
                    downloadStatus = webDlStatus,
                    onDismissDownloadStatus = viewModel::clearWebDownloadStatus,
                    onDownloadHttpUrl = { url, ua, cd, mime, cookies, referer -> viewModel.downloadWebUrl(webCtx, url, ua, cd, mime, cookies, referer) },
                    onDownloadDataUrl = { dataUrl, name, mime, srcUrl -> viewModel.downloadWebDataUrl(webCtx, dataUrl, name, mime, srcUrl) },
                    onDownloadError = viewModel::reportWebDownloadError,
                )
            } else if (state.isLoading && feed == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (state.errorMessage != null && feed == null) {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(state.errorMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    if (state.needsLoginPrompt && active != null) {
                        Button(onClick = { viewModel.openAuthEditor(active) }) { Text(active.prelistedNotice ?: "Add login in Settings") }
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = viewModel::refresh) { Text("Retry") }
                        val fallbackUrl = active?.rootUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                        if (fallbackUrl != null) {
                            Button(onClick = { directWebUrl = fallbackUrl }) { Text("Open in WebView") }
                        }
                    }
                }
            } else {
                if (state.isLoading) TinyProgressBar(0.55f)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp, 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (feed != null && feed.navigationLinks.isNotEmpty()) {
                        item(key = "nav_links") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(feed.navigationLinks) { nav ->
                                    OutlinedButton(onClick = { viewModel.openUrl(nav.url) }) { Text(nav.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                    feed?.facets?.forEachIndexed { idx, facet ->
                        item(key = "facet_$idx") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(facet.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(facet.links) { fl -> FilterChip(fl.active, { viewModel.openUrl(fl.url) }, label = { Text(fl.title, maxLines = 1) }) }
                                }
                            }
                        }
                    }
                    feed?.groups?.forEachIndexed { gIdx, group ->
                        item(key = "gh_$gIdx") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                group.moreUrl?.let { more -> TextButton(onClick = { viewModel.openUrl(more) }) { Text("More") } }
                            }
                        }
                        if (group.links.isNotEmpty()) item(key = "gl_$gIdx") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(group.links) { nav -> OutlinedButton(onClick = { viewModel.openUrl(nav.url) }) { Text(nav.title, maxLines = 1) } }
                            }
                        }
                        itemsIndexed(group.entries, key = { i, e -> "g${gIdx}_${i}_${e.id}" }) { _, entry ->
                            CatalogEntryCard(entry, state.matchStates[entry.id] ?: LibraryMatchState.NotOwned, state.resolvingEntryId == entry.id, state.globalPreferredFormat, { viewModel.onDownloadTapped(entry, openInAppWeb) }, { viewModel.onFormatsTapped(entry, openInAppWeb) }, { viewModel.cancelDownload(entry.id) }, onOpenBook, { entry.webFallbackUrl()?.let(openInAppWeb) }, sourceLabel = if (state.isAllBooksMode) state.catalogs.firstOrNull { it.id == entry.sourceId }?.name else null)
                        }
                    }
                    itemsIndexed(feed?.entries.orEmpty(), key = { i, e -> "e_${i}_${e.id}" }) { _, entry ->
                        CatalogEntryCard(entry, state.matchStates[entry.id] ?: LibraryMatchState.NotOwned, state.resolvingEntryId == entry.id, state.globalPreferredFormat, { viewModel.onDownloadTapped(entry, openInAppWeb) }, { viewModel.onFormatsTapped(entry, openInAppWeb) }, { viewModel.cancelDownload(entry.id) }, onOpenBook, { entry.webFallbackUrl()?.let(openInAppWeb) }, sourceLabel = if (state.isAllBooksMode) state.catalogs.firstOrNull { it.id == entry.sourceId }?.name else null)
                    }
                    if (feed != null && feed.entries.isEmpty() && feed.groups.isEmpty() && feed.navigationLinks.isEmpty()) item(key = "empty") { Text(when { state.isLoading -> "Checking remaining catalogs…"; state.isAllBooksMode && state.downloadableOnly -> "No downloadable books matched. Turn off \"Downloadable only\" or try another search."; else -> "No results returned. Try another search or Refresh." }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
                    if (feed != null && (feed.prevUrl != null || feed.nextUrl != null)) item(key = "pager") {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            OutlinedButton(enabled = feed.prevUrl != null, onClick = { feed.prevUrl?.let { viewModel.openUrl(it) } }) { Icon(Icons.Default.KeyboardArrowLeft, null); Text("Prev") }
                            OutlinedButton(enabled = feed.nextUrl != null, onClick = { feed.nextUrl?.let { viewModel.openUrl(it) } }) { Text("Next"); Icon(Icons.Default.KeyboardArrowRight, null) }
                        }
                    }
                }
            }
        }
    }
    state.formatPickerEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = viewModel::dismissFormatPicker,
            title = { Text("Choose format", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    entry.acquisitionLinks.filterNot { it.isBorrowOrWeb }.forEach { link ->
                        OutlinedButton(onClick = { viewModel.downloadChosenFormat(entry, link) }, modifier = Modifier.fillMaxWidth()) {
                            Text(link.format.name + (link.title?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = viewModel::dismissFormatPicker) { Text("Close") } },
        )
    }
    if (state.showSettingsDialog) CatalogSettingsDialog(state.catalogs, state.disabledIds, state.configuredAuthIds, state.globalPreferredFormat, viewModel::setGlobalFormat, viewModel::setCatalogEnabled, { cfg -> viewModel.closeSettings(); viewModel.openAuthEditor(cfg) }, viewModel::removeCustomCatalog, viewModel::clearFeedCache, viewModel::closeSettings)
    if (state.showAddCatalogDialog) AddCustomCatalogDialog(viewModel::addCustomCatalog, viewModel::closeAddCatalog)
    state.editingAuthCatalog?.let { cfg -> CatalogAuthDialog(cfg, { u, p, t -> viewModel.saveCredentials(cfg.id, u, p, t) }, viewModel::closeAuthEditor) }
}

@Composable
private fun CatalogEntryCard(
    entry: CatalogEntry, match: LibraryMatchState, isResolving: Boolean, preferredFormat: CatalogFormat,
    onDownload: () -> Unit, onFormats: () -> Unit, onCancel: () -> Unit, onOpenBook: (String) -> Unit, onOpenWeb: () -> Unit, sourceLabel: String? = null,
) {
    val directLinks = entry.acquisitionLinks.filterNot { it.isBorrowOrWeb }
    val defaultLink = entry.preferredAcquisition(preferredFormat)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(50.dp).height(72.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (!entry.coverUrl.isNullOrBlank()) AsyncImage(entry.coverUrl, entry.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(entry.title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (entry.authors.isNotEmpty()) Text(entry.authors.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(sourceLabel, entry.published?.take(4), entry.language?.uppercase(), entry.series?.let { s -> entry.seriesIndex?.let { "$s #$it" } ?: s }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                entry.summary?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(3.dp))
                when (match) {
                    is LibraryMatchState.Owned -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primaryContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))) {
                            Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.Check, null, Modifier.size(13.dp)); Text("In Library", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            }
                        }
                        OpdsActionButton("Open", primary = false, tonal = true, onClick = { onOpenBook(match.bookId) })
                    }
                    is LibraryMatchState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        TinyProgressBar(match.progress)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloading ${(match.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            OpdsActionButton("Cancel", primary = false, onClick = onCancel)
                        }
                    }
                    LibraryMatchState.NotOwned -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isResolving) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("Checking files…", style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                        else if (entry.isBorrowOnly) OpdsActionButton("Borrow / Web", primary = false, onClick = onOpenWeb)
                        else {
                            OpdsActionButton(if (entry.isLazyMetadata) "Download" else defaultLink?.let { "Get ${it.format.name}" } ?: "Download", primary = true, onClick = onDownload)
                            if (directLinks.size > 1) OpdsActionButton("Formats", primary = false, onClick = onFormats)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TinyProgressBar(progress: Float) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0.05f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun CatalogSettingsDialog(
    catalogs: List<CatalogSourceConfig>, disabledIds: Set<String>, configuredAuthIds: Set<String>, globalFormat: CatalogFormat,
    onSetGlobalFormat: (CatalogFormat) -> Unit, onToggleEnabled: (String, Boolean) -> Unit, onEditAuth: (CatalogSourceConfig) -> Unit,
    onRemoveCustom: (String) -> Unit, onClearCache: () -> Unit, onDismiss: () -> Unit,
) {
    val fmts = listOf(CatalogFormat.EPUB, CatalogFormat.PDF, CatalogFormat.DJVU, CatalogFormat.MOBI, CatalogFormat.TXT)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OPDS Catalog Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Preferred Format", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(fmts) { f -> FilterChip(f == globalFormat, { onSetGlobalFormat(f) }, label = { Text(f.name) }) }
                }
                Text("Catalogs", style = MaterialTheme.typography.titleSmall)
                catalogs.forEach { cfg ->
                    val hasLogin = cfg.id in configuredAuthIds
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cfg.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            val note = when { cfg.requiresLogin && !hasLogin -> cfg.prelistedNotice ?: "Add login"; hasLogin && cfg.id == DefaultCatalogs.STANDARD_EBOOKS_ID -> "Patrons OPDS enabled"; hasLogin && (cfg.id == DefaultCatalogs.EUROPEANA_ID || cfg.id == DefaultCatalogs.DPLA_ID) -> "API key saved"; hasLogin -> "Login saved"; else -> cfg.prelistedNotice ?: cfg.description }
                            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        if (cfg.requiresLogin || cfg.isCustom || cfg.authType != CatalogAuthType.NONE) { val lbl = when { hasLogin -> "Edit"; cfg.id == DefaultCatalogs.STANDARD_EBOOKS_ID -> "Patrons"; cfg.id == DefaultCatalogs.EUROPEANA_ID || cfg.id == DefaultCatalogs.DPLA_ID -> "API key"; else -> "Login" }; TextButton(onClick = { onEditAuth(cfg) }) { Text(lbl) } }
                        if (cfg.isCustom) IconButton(onClick = { onRemoveCustom(cfg.id) }) { Icon(Icons.Default.Delete, "Remove") }
                        Switch(checked = cfg.id !in disabledIds, onCheckedChange = { onToggleEnabled(cfg.id, it) })
                    }
                }
                OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) { Text("Clear offline feed cache") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun AddCustomCatalogDialog(onAdd: (String, String, String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }; var url by remember { mutableStateOf("https://") }
    var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Add Custom OPDS Catalog") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("OPDS 1.2 or 2.0 URL") }, singleLine = true)
                OutlinedTextField(user, { user = it }, label = { Text("Username / email (optional)") }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text("Password (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
        },
        confirmButton = { Button(onClick = { onAdd(name, url, user, pass) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CatalogAuthDialog(config: CatalogSourceConfig, onSave: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    val isSe = config.id == DefaultCatalogs.STANDARD_EBOOKS_ID
    val isKey = config.id == DefaultCatalogs.EUROPEANA_ID || config.id == DefaultCatalogs.DPLA_ID
    var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (isKey) "${config.name} API Key" else "${config.name} Login") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(when {
                    config.id == DefaultCatalogs.EUROPEANA_ID -> "Optional personal key (leave blank for api2demo)."
                    config.id == DefaultCatalogs.DPLA_ID -> "Enter your free DPLA API key (blank to clear)."
                    isSe -> "Optional Patrons email for full OPDS (blank stays open)."
                    else -> "Enter Basic Auth credentials (blank to clear)."
                }, style = MaterialTheme.typography.bodySmall)
                if (isKey) OutlinedTextField(user, { user = it }, label = { Text("API key") }, singleLine = true)
                else {
                    OutlinedTextField(user, { user = it }, label = { Text(if (isSe) "Patrons email" else "Username") }, singleLine = true)
                    OutlinedTextField(pass, { pass = it }, label = { Text("Password (optional)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                }
            }
        },
        confirmButton = { Button(onClick = { if (isKey) onSave("", "", user) else onSave(user, pass, "") }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun OpdsCompactPill(label: String, selected: Boolean, icon: ImageVector?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 28.dp).clip(shape).clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OpdsActionButton(label: String, primary: Boolean, tonal: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when { primary -> MaterialTheme.colorScheme.primary; tonal -> MaterialTheme.colorScheme.secondaryContainer; else -> Color.Transparent }
    val fg = when { primary -> MaterialTheme.colorScheme.onPrimary; tonal -> MaterialTheme.colorScheme.onSecondaryContainer; else -> MaterialTheme.colorScheme.onSurface }
    val border = if (primary || tonal) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Surface(shape = shape, color = bg, contentColor = fg, border = border, modifier = Modifier.heightIn(min = 30.dp).clip(shape).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}
