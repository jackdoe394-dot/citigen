package com.citigen.reader.ui.research

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.citigen.reader.data.db.CitigenDatabase
import com.citigen.reader.data.research.ArtifactFact
import com.citigen.reader.data.research.CivilizationFactsBundle
import com.citigen.reader.data.research.Civilization
import com.citigen.reader.data.research.HistoricalFactsFetcher
import kotlinx.coroutines.launch

/**
 * Native facts panel for a civilization: an encyclopedic History summary, a
 * Mythology/Religion overview and real museum objects, all fetched as JSON and
 * cached in Room. Nothing here opens a browser or renders remote HTML.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CivilizationFactsSheet(
    civilization: Civilization,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val dao = remember { CitigenDatabase.get(context).civilizationFactsDao() }
    val scope = rememberCoroutineScope()

    var facts by remember(civilization.id) { mutableStateOf<CivilizationFactsBundle?>(null) }
    var loading by remember(civilization.id) { mutableStateOf(true) }
    var error by remember(civilization.id) { mutableStateOf<String?>(null) }
    var selectedTab by remember(civilization.id) { mutableIntStateOf(0) }

    fun load(forceRefresh: Boolean) {
        scope.launch {
            loading = true
            error = null
            HistoricalFactsFetcher.getOrFetchFacts(
                dao = dao,
                civilizationId = civilization.id,
                civilizationName = civilization.name,
                forceRefresh = forceRefresh,
            ).onSuccess { loaded ->
                facts = loaded
            }.onFailure { failure ->
                error = failure.message ?: "Could not load facts while offline."
            }
            loading = false
        }
    }

    LaunchedEffect(civilization.id) {
        load(forceRefresh = false)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = civilization.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append(civilization.region.label)
                            if (facts?.isFromCache == true) append(" • Saved offline")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = { load(forceRefresh = true) },
                    enabled = !loading,
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh from Wikipedia and The Met")
                }
            }

            Spacer(Modifier.height(10.dp))

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("History") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Myths & Religion") },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Artifacts") },
                )
            }

            Spacer(Modifier.height(10.dp))

            when {
                loading && facts == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                error != null && facts == null -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = error.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Facts are cached after the first successful load. Connect to the internet and refresh.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                facts != null -> {
                    val loaded = facts ?: return@Column
                    when (selectedTab) {
                        0 -> FactsTextList(
                            text = loaded.historySummary,
                            footer = "Summary: Wikipedia (CC BY-SA 4.0)",
                        )
                        1 -> FactsTextList(
                            text = loaded.mythologyAndReligion,
                            footer = "Summary: Wikipedia (CC BY-SA 4.0)",
                        )
                        else -> ArtifactList(loaded.artifacts)
                    }
                }
            }
        }
    }
}

@Composable
private fun FactsTextList(text: String, footer: String) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            SelectionContainer {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            Text(
                text = footer,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ArtifactList(artifacts: List<ArtifactFact>) {
    if (artifacts.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No photographed museum objects were found for this civilization.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        items(artifacts, key = { it.id }) { artifact ->
            ArtifactCard(artifact)
        }
        item {
            Text(
                text = "Objects and images: The Metropolitan Museum of Art (Open Access).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ArtifactCard(artifact: ArtifactFact) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            artifact.imageUrl?.let { url ->
                AsyncImage(
                    model = url,
                    contentDescription = artifact.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artifact.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (artifact.date.isNotBlank() && artifact.date != "Unknown Date") {
                    Text(
                        text = artifact.date,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (artifact.medium.isNotBlank()) {
                    Text(
                        text = artifact.medium,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
