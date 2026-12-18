package com.citigen.reader.ui.notebook

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernGlassCard
import com.citigen.reader.ui.modern.ModernStatusBadge
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.viewmodel.NotebookFilter
import com.citigen.reader.viewmodel.NotebookViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookScreen(
    viewModel: NotebookViewModel,
    onOpenBook: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        containerColor = ModernTokens.OledBlack,
        topBar = {
            TopAppBar(
                title = { Text("Notebook") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = state.entries.isNotEmpty(),
                        onClick = {
                            val md = viewModel.exportMarkdown(state.entries)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_SUBJECT, "Reading Notebook Export")
                                putExtra(Intent.EXTRA_TEXT, md)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Export Notebook (.md)"))
                        },
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = "Export Markdown")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ModernTokens.CardSurface),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Search highlights, bookmarks, AI notes…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NotebookFilter.entries.forEach { item ->
                    FilterChip(
                        selected = state.filter == item,
                        onClick = { viewModel.setFilter(item) },
                        label = { Text(item.label) },
                    )
                }
            }

            if (state.entries.isEmpty()) {
                ModernGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No notes or highlights yet.",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Bookmarks, highlights, and AI notes from EPUB, PDF, and DjVu books will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ModernTokens.TextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.entries, key = { it.id }) { entry ->
                        val accent = when (entry.type) {
                            NotebookFilter.HIGHLIGHTS -> ModernTokens.AccentAmber
                            NotebookFilter.BOOKMARKS -> ModernTokens.AccentBlue
                            NotebookFilter.AI_NOTES -> ModernTokens.AccentViolet
                            NotebookFilter.ALL -> ModernTokens.AccentEmerald
                        }
                        ModernGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            accentBorder = accent.copy(alpha = 0.4f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${entry.bookTitle} · ${entry.locationLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                ModernStatusBadge(text = entry.type.label, accent = accent)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = entry.content,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!entry.note.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Note: ${entry.note}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ModernTokens.TextSecondary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            androidx.compose.material3.TextButton(
                                onClick = { onOpenBook(entry.bookId) },
                            ) {
                                Text("Open book")
                            }
                        }
                    }
                }
            }
        }
    }
}
