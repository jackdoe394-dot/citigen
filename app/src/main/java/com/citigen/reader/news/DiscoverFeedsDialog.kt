package com.citigen.reader.news

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.util.Locale

private enum class DiscoverSourceMode(val label: String) {
    BUNDLES("Bundles"), URL("OPML URL"), FILE("File"),
}

@Composable
fun DiscoverFeedsDialog(
    existingFeeds: List<NewspaperFeed>,
    onApplyFeedChanges: suspend (List<NewspaperFeed>, Set<String>) -> Result<Int>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existingUrls = remember(existingFeeds) {
        existingFeeds.filter { it.enabled }.mapTo(HashSet()) { GlobalNewsFeedCatalog.normalizeRssUrl(it.feedUrl) }
    }
    var mode by remember { mutableStateOf(DiscoverSourceMode.BUNDLES) }
    var selectedSource by remember { mutableStateOf(OpmlFeedImporter.curatedSources.first()) }
    var refreshTick by remember { mutableStateOf(0) }
    var bundles by remember { mutableStateOf<List<RemoteOpmlBundle>>(emptyList()) }
    var isLoadingBundles by remember { mutableStateOf(false) }
    var bundleFilter by remember { mutableStateOf("") }
    var opmlUrlInput by remember { mutableStateOf("") }
    var isLoadingPreview by remember { mutableStateOf(false) }
    var previewTitle by remember { mutableStateOf("") }
    var previewEntries by remember { mutableStateOf<List<OpmlFeedEntry>?>(null) }
    var feedFilter by remember { mutableStateOf("") }
    val selectedKeys = remember { mutableStateListOf<String>() }
    val disabledKeys = remember { mutableStateListOf<String>() }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isImporting by remember { mutableStateOf(false) }

    fun showPreview(title: String, list: List<OpmlFeedEntry>) {
        previewTitle = title; previewEntries = list; feedFilter = ""; selectedKeys.clear(); disabledKeys.clear()
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isLoadingPreview = true; errorText = null
            OpmlFeedImporter.readLocalOpml(context, uri).fold(
                onSuccess = { showPreview(uri.lastPathSegment?.substringAfterLast('/') ?: "Local OPML", it) },
                onFailure = { errorText = it.message ?: "Could not parse OPML file." },
            )
            isLoadingPreview = false
        }
    }

    LaunchedEffect(selectedSource.id, refreshTick, mode) {
        if (mode != DiscoverSourceMode.BUNDLES) return@LaunchedEffect
        isLoadingBundles = true; errorText = null
        OpmlFeedImporter.listBundles(selectedSource, forceRefresh = refreshTick > 0).fold(
            onSuccess = { bundles = it },
            onFailure = { bundles = emptyList(); errorText = it.message ?: "Failed to load bundles." },
        )
        isLoadingBundles = false
    }

    fun openBundle(b: RemoteOpmlBundle) {
        scope.launch {
            isLoadingPreview = true; errorText = null
            OpmlFeedImporter.fetchRemoteOpml(
                b.downloadUrl, "${b.groupLabel}${b.title}", b.defaultRegion, b.defaultLanguage,
            ).fold(
                onSuccess = { showPreview(b.title, it) },
                onFailure = { errorText = it.message ?: "Failed to load ${b.title}." },
            )
            isLoadingPreview = false
        }
    }

    fun loadUrl() {
        val typed = opmlUrlInput.trim().ifEmpty { return }
        scope.launch {
            isLoadingPreview = true; errorText = null
            OpmlFeedImporter.fetchRemoteOpml(url = typed).fold(
                onSuccess = { showPreview(typed.substringAfterLast('/').ifBlank { "OPML List" }, it) },
                onFailure = { errorText = it.message ?: "Failed to load OPML URL." },
            )
            isLoadingPreview = false
        }
    }

    Dialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f).imePadding().padding(horizontal = 10.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    if (previewEntries != null) {
                        IconButton(
                            onClick = { previewEntries = null; selectedKeys.clear(); disabledKeys.clear(); errorText = null },
                            modifier = Modifier.size(34.dp),
                        ) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "Back") }
                    }
                    Text(
                        text = if (previewEntries != null) previewTitle else "Discover Feeds",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { if (!isImporting) onDismiss() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
                if (previewEntries == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        DiscoverSourceMode.entries.forEach { entry ->
                            val sel = mode == entry
                            val bg = if (sel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            val fg = if (sel) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                            val bd = if (sel) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            Surface(
                                shape = RoundedCornerShape(8.dp), color = bg, contentColor = fg, border = bd,
                                modifier = Modifier.weight(1f).heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp))
                                    .clickable { mode = entry; errorText = null },
                            ) { Box(contentAlignment = Alignment.Center) { Text(entry.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) } }
                        }
                    }
                }
                if (isLoadingBundles || isLoadingPreview || isImporting) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                errorText?.let { msg ->
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp, 8.dp))
                    }
                }

                val entries = previewEntries
                if (entries != null) {
                    val needle = feedFilter.trim().lowercase(Locale.ROOT)
                    val shown = remember(entries, needle) {
                        if (needle.isEmpty()) entries else entries.filter {
                            needle in it.title.lowercase(Locale.ROOT) || needle in it.category.lowercase(Locale.ROOT) || needle in it.host.lowercase(Locale.ROOT)
                        }
                    }
                    val newShown = shown.filter { it.normalizedUrl !in existingUrls }
                    OutlinedTextField(
                        value = feedFilter, onValueChange = { feedFilter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Filter ${entries.size} feeds…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("${shown.size - newShown.size} active · +${selectedKeys.size} / -${disabledKeys.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { newShown.forEach { if (it.normalizedUrl !in selectedKeys) selectedKeys.add(it.normalizedUrl) } },
                            contentPadding = PaddingValues(6.dp, 0.dp), modifier = Modifier.heightIn(min = 30.dp),
                        ) { Text("Select new", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall) }
                        TextButton(
                            onClick = { selectedKeys.clear(); disabledKeys.clear() },
                            contentPadding = PaddingValues(6.dp, 0.dp), modifier = Modifier.heightIn(min = 30.dp),
                        ) { Text("Clear", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                        items(shown, key = { it.normalizedUrl }) { entry ->
                            val added = entry.normalizedUrl in existingUrls
                            val checked = if (added) entry.normalizedUrl !in disabledKeys else entry.normalizedUrl in selectedKeys
                            val toggle: () -> Unit = { val l = if (added) disabledKeys else selectedKeys; if (entry.normalizedUrl in l) l.remove(entry.normalizedUrl) else l.add(entry.normalizedUrl) }
                            Surface(
                                shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (checked) 0.45f else 0.25f),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !isImporting) { toggle() },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(6.dp, 6.dp)) {
                                    Checkbox(checked = checked, enabled = !isImporting, onCheckedChange = { toggle() })
                                    Spacer(Modifier.width(4.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val meta = listOfNotNull(entry.category.ifBlank { null }, entry.host.ifBlank { null }, when { added && !checked -> "Will disable"; added -> "Active"; checked -> "Will add"; else -> null }).joinToString(" · ")
                                        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall, color = if (added && !checked) MaterialTheme.colorScheme.error else if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { if (!isImporting) onDismiss() }, contentPadding = PaddingValues(10.dp, 0.dp), modifier = Modifier.weight(0.75f).heightIn(min = 38.dp)) {
                            Text("Cancel", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            enabled = (selectedKeys.isNotEmpty() || disabledKeys.isNotEmpty()) && !isImporting,
                            onClick = {
                                val chosen = entries.filter { it.normalizedUrl in selectedKeys && it.normalizedUrl !in existingUrls }.map { it.toNewspaperFeed(previewTitle) }
                                val dis = disabledKeys.toSet(); if (chosen.isNotEmpty() || dis.isNotEmpty()) scope.launch {
                                    isImporting = true; errorText = null
                                    onApplyFeedChanges(chosen, dis).fold(
                                        onSuccess = { isImporting = false; onDismiss() },
                                        onFailure = { isImporting = false; errorText = it.message ?: "Failed to add feeds." },
                                    )
                                }
                            },
                            contentPadding = PaddingValues(10.dp, 0.dp), modifier = Modifier.weight(1.25f).heightIn(min = 38.dp),
                        ) { Text(when { isImporting -> "Saving…"; selectedKeys.isNotEmpty() && disabledKeys.isNotEmpty() -> "Apply (+${selectedKeys.size}/-${disabledKeys.size})"; disabledKeys.isNotEmpty() -> "Disable ${disabledKeys.size}"; else -> "Add ${selectedKeys.size}" }, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium) }
                    }
                } else {
                    when (mode) {
                        DiscoverSourceMode.BUNDLES -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                                    OpmlFeedImporter.curatedSources.forEach { src ->
                                        val sel = selectedSource.id == src.id
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                            contentColor = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.heightIn(min = 30.dp).clip(RoundedCornerShape(8.dp)).clickable { selectedSource = src; bundleFilter = "" },
                                        ) { Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp, 0.dp)) { Text(src.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) } }
                                    }
                                }
                                IconButton(onClick = { refreshTick++ }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Refresh, "Refresh bundles", Modifier.size(18.dp))
                                }
                            }
                            Text(selectedSource.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            OutlinedTextField(
                                value = bundleFilter, onValueChange = { bundleFilter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Filter bundles…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                            )
                            val needle = bundleFilter.trim().lowercase(Locale.ROOT)
                            val shownBundles = remember(bundles, needle) {
                                if (needle.isEmpty()) bundles else bundles.filter { needle in it.title.lowercase(Locale.ROOT) || needle in it.groupLabel.lowercase(Locale.ROOT) }
                            }
                            if (isLoadingBundles && bundles.isEmpty()) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().weight(1f)) { CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp) }
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    items(shownBundles, key = { it.id }) { b ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !isLoadingPreview) { openBundle(b) },
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp, 10.dp)) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(b.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(b.groupLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Text("Browse", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        DiscoverSourceMode.URL -> Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                            Text("Paste a direct link to any .opml or .xml feed list to preview and pick feeds.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(value = opmlUrlInput, onValueChange = { opmlUrlInput = it }, label = { Text("OPML URL") }, placeholder = { Text("https://.../feeds.opml") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(enabled = opmlUrlInput.isNotBlank() && !isLoadingPreview, onClick = { loadUrl() }, modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp)) {
                                Text(if (isLoadingPreview) "Loading…" else "Load OPML", maxLines = 1, softWrap = false)
                            }
                        }
                        DiscoverSourceMode.FILE -> Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
                            Text("Import an .opml or .opml.xml file saved on your phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(enabled = !isLoadingPreview, onClick = { filePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)) {
                                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text(if (isLoadingPreview) "Reading…" else "Choose .opml file", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
