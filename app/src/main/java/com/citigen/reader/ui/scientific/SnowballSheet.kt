package com.citigen.reader.ui.scientific

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.scientific.ScientificArticle
import com.citigen.reader.data.scientific.SnowballResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnowballSheet(
    result: SnowballResult?,
    isLoading: Boolean,
    downloadedIds: Set<String>,
    onDownloadAndRead: (ScientificArticle) -> Unit,
    onOpenClean: (ScientificArticle) -> Unit,
    onOpenWeb: (ScientificArticle) -> Unit,
    onCite: (ScientificArticle) -> Unit,
    onSnowball: (ScientificArticle) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember(result) { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                "Citation Graph",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            result?.sourceArticle?.let { seed ->
                Text(
                    seed.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Fetching References & Cited By from OpenAlex…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (result != null) {
                val tabs = listOf(
                    "References (${result.references.size})",
                    "Cited By (${result.citedBy.size})",
                )
                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = {
                                Text(
                                    title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                val activeList = if (selectedTab == 0) result.references else result.citedBy
                if (activeList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (selectedTab == 0) {
                                "No references indexed in OpenAlex."
                            } else {
                                "No citing papers indexed yet."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp),
                    ) {
                        items(activeList.distinctBy { it.id }, key = { it.id }) { item ->
                            SnowballArticleCard(
                                article = item,
                                isDownloaded = item.id in downloadedIds,
                                onDownloadAndRead = { onDownloadAndRead(item) },
                                onOpenClean = { onOpenClean(item) },
                                onOpenWeb = { onOpenWeb(item) },
                                onCite = { onCite(item) },
                                onSnowball = { onSnowball(item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnowballArticleCard(
    article: ScientificArticle,
    isDownloaded: Boolean,
    onDownloadAndRead: () -> Unit,
    onOpenClean: () -> Unit,
    onOpenWeb: () -> Unit,
    onCite: () -> Unit,
    onSnowball: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                article.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                article.authors.take(2).joinToString(", ").takeIf { it.isNotBlank() },
                article.year,
                article.journal,
            ).joinToString(" • ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (article.pdfUrl != null) {
                    Button(
                        onClick = onDownloadAndRead,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            if (isDownloaded) {
                                Icons.AutoMirrored.Filled.MenuBook
                            } else {
                                Icons.Default.Download
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isDownloaded) "Read" else "PDF")
                    }
                } else if (article.landingUrl != null) {
                    FilledTonalButton(
                        onClick = onOpenClean,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text("Clean") }
                }
                if (article.landingUrl != null) {
                    OutlinedButton(
                        onClick = onOpenWeb,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Web")
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onCite, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.FormatQuote,
                        contentDescription = "Cite",
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (!article.doi.isNullOrBlank() || article.id.startsWith("oa_")) {
                    IconButton(onClick = onSnowball, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.AccountTree,
                            contentDescription = "Snowball this paper",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
