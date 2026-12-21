package com.citigen.reader.ui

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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = OpdsCatalogViewModel.ALL_BOOKS_ID) {
                    FilterChip(
                        selected = state.isAllBooksMode,
                        onClick = viewModel::selectAllBooks,
                        label = { Text("All Books", maxLines = 1) },
                        leadingIcon = if (state.isAllBooksMode) ({ Icon(Icons.Default.Search, null, Modifier.size(16.dp)) }) else null,
                    )
                }
                items(state.visibleCatalogs, key = { it.id }) { cfg ->
                    val needsKey = cfg.requiresLogin && cfg.id !in state.configuredAuthIds
                    FilterChip(
                        selected = !state.isAllBooksMode && cfg.id == active?.id,
                        onClick = { viewModel.selectCatalog(cfg.id) },
                        label = { Text(cfg.name, maxLines = 1) },
                        leadingIcon = if (needsKey) ({ Icon(Icons.Default.Lock, null, Modifier.size(16.dp)) }) else null,
                    )
                }
            }
            OutlinedTextField(
                value = state.searchQuery, onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text(if (state.isAllBooksMode) "Search all books (title, author)…" else "Search ${active?.name ?: "catalog"}…") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.searchQuery.isNotEmpty()) IconButton(onClick = { viewModel.updateSearchQuery("") }) { Icon(Icons.Default.Close, "Clear") }
                        IconButton(onClick = viewModel::submitSearch) { Icon(Icons.Default.Search, "Search") }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (state.isAllBooksMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.downloadableOnly,
                        onClick = viewModel::toggleDownloadableOnly,
                        label = { Text("Downloadable only", maxLines = 1) },
                        leadingIcon = if (state.downloadableOnly) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                    )
                    state.sourceSummary?.let { summary ->
                        Text(
                            summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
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
            if (state.isLoading && feed == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (state.errorMessage != null && feed == null) {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(state.errorMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    if (state.needsLoginPrompt && active != null) {
                        Button(onClick = { viewModel.openAuthEditor(active) }) { Text(active.prelistedNotice ?: "Add login in Settings") }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(onClick = viewModel::refresh) { Text("Retry") }
                }
            } else {
                if (state.isLoading) TinyProgressBar(0.55f)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            CatalogEntryCard(entry, state.matchStates[entry.id] ?: LibraryMatchState.NotOwned, state.resolvingEntryId == entry.id, state.globalPreferredFormat, { viewModel.onDownloadTapped(entry, onOpenWebUrl) }, { viewModel.onFormatsTapped(entry, onOpenWebUrl) }, { viewModel.cancelDownload(entry.id) }, onOpenBook, { entry.webFallbackUrl()?.let(onOpenWebUrl) }, sourceLabel = if (state.isAllBooksMode) state.catalogs.firstOrNull { it.id == entry.sourceId }?.name else null)
                        }
                    }
                    itemsIndexed(feed?.entries.orEmpty(), key = { i, e -> "e_${i}_${e.id}" }) { _, entry ->
                        CatalogEntryCard(entry, state.matchStates[entry.id] ?: LibraryMatchState.NotOwned, state.resolvingEntryId == entry.id, state.globalPreferredFormat, { viewModel.onDownloadTapped(entry, onOpenWebUrl) }, { viewModel.onFormatsTapped(entry, onOpenWebUrl) }, { viewModel.cancelDownload(entry.id) }, onOpenBook, { entry.webFallbackUrl()?.let(onOpenWebUrl) }, sourceLabel = if (state.isAllBooksMode) state.catalogs.firstOrNull { it.id == entry.sourceId }?.name else null)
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
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(64.dp).height(92.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (!entry.coverUrl.isNullOrBlank()) AsyncImage(entry.coverUrl, entry.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(entry.title.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (entry.authors.isNotEmpty()) Text(entry.authors.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(sourceLabel, entry.published?.take(4), entry.language?.uppercase(), entry.series?.let { s -> entry.seriesIndex?.let { "$s #$it" } ?: s }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                entry.summary?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(2.dp))
                when (match) {
                    is LibraryMatchState.Owned -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Check, null, Modifier.size(14.dp)); Text("In Library", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        FilledTonalButton(onClick = { onOpenBook(match.bookId) }) { Text("Open") }
                    }
                    is LibraryMatchState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TinyProgressBar(match.progress)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Downloading ${(match.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = onCancel) { Text("Cancel") }
                        }
                    }
                    LibraryMatchState.NotOwned -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isResolving) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("Checking files…", style = MaterialTheme.typography.labelSmall) }
                        else if (entry.isBorrowOnly) OutlinedButton(onClick = onOpenWeb) { Text("Borrow / Web") }
                        else {
                            Button(onClick = onDownload) { Text(if (entry.isLazyMetadata) "Download" else defaultLink?.let { "Get ${it.format.name}" } ?: "Download") }
                            if (directLinks.size > 1) OutlinedButton(onClick = onFormats) { Text("Formats") }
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
