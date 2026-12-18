@file:OptIn(ExperimentalMaterial3Api::class)

package com.citigen.reader.ui

import android.text.format.Formatter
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.scientific.DownloadedPaperItem
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.theme.SciFiPanel
import com.citigen.reader.ui.theme.SciFiPanelStrong
import com.citigen.reader.viewmodel.DownloadedPapersViewModel
import java.util.Locale

@Composable
fun DownloadedPapersScreen(
    viewModel: DownloadedPapersViewModel,
    onBack: () -> Unit,
    onOpenBook: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as CitigenApp
    val artBackground by app.artWallpaperStore.backgroundEnabledFlow
        .collectAsStateWithLifecycle(initialValue = true)
    val snackbarHostState = remember { SnackbarHostState() }

    val papers by viewModel.papers.collectAsStateWithLifecycle()
    val totalStorageBytes by viewModel.totalStorageBytes.collectAsStateWithLifecycle()
    val deletingIds by viewModel.deletingIds.collectAsStateWithLifecycle()
    val isClearingAll by viewModel.isClearingAll.collectAsStateWithLifecycle()

    var pendingDelete by remember { mutableStateOf<DownloadedPaperItem?>(null) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    val isBusy = isClearingAll || deletingIds.isNotEmpty()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> snackbarHostState.showSnackbar(AppStrings.tr(context, message)) }
    }
    LaunchedEffect(viewModel) {
        viewModel.openBookEvents.collect { bookId -> onOpenBook(bookId) }
    }

    ArtworkBackdrop(
        store = app.artWallpaperStore,
        cache = app.artImageCache,
        enabled = artBackground,
        scrimColor = Color(0x99080D12),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Downloaded papers (${papers.size})") },
                    navigationIcon = {
                        IconButton(onClick = onBack, enabled = !isClearingAll) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                    actions = {
                        if (papers.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearAllDialog = true },
                                enabled = !isBusy,
                            ) { Text("Clear all") }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = SciFiPanelStrong,
                    ),
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
            ) {
                PapersStorageBanner(
                    paperCount = papers.size,
                    totalBytes = totalStorageBytes,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )

                if (papers.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                    ) {
                        Text(
                            "No downloaded scientific PDFs yet.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        items(papers, key = { it.id }) { item ->
                            DownloadedPaperCard(
                                item = item,
                                isDeleting = item.id in deletingIds || isClearingAll,
                                onRead = { viewModel.openPaper(item) },
                                onRequestDelete = { pendingDelete = item },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete downloaded paper?") },
            text = {
                Text("\"${target.title}\" will be removed from storage and your library.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        viewModel.deletePaper(target)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }

    if (showClearAllDialog) {
        val formatted = Formatter.formatShortFileSize(context, totalStorageBytes.coerceAtLeast(0L))
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Clear all downloaded papers?") },
            text = {
                Text(
                    "This permanently deletes ${papers.size} PDFs ($formatted) " +
                        "and removes them from your library.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllDialog = false
                        viewModel.clearAllPapers()
                    },
                ) { Text("Clear all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PapersStorageBanner(
    paperCount: Int,
    totalBytes: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val formatted = Formatter.formatShortFileSize(context, totalBytes.coerceAtLeast(0L))
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.FolderCopy, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (paperCount == 1) "1 downloaded PDF" else "$paperCount downloaded PDFs",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(formatted, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DownloadedPaperCard(
    item: DownloadedPaperItem,
    isDeleting: Boolean,
    onRead: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SciFiPanel),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item.sourceLabel?.takeIf { it.isNotBlank() }?.let { source ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            source,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    formatBytes(item.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            item.authors?.takeIf { it.isNotBlank() }?.let { authors ->
                Spacer(Modifier.height(3.dp))
                Text(
                    authors,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onRead,
                    enabled = !isDeleting && item.pdfFile.isFile,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Read")
                }
                OutlinedButton(
                    onClick = onRequestDelete,
                    enabled = !isDeleting,
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete paper")
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    return when {
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
