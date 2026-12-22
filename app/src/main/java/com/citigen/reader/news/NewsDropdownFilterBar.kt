package com.citigen.reader.news

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun <T> NewsFilterDropdown(
    label: String,
    selected: Boolean,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val fg = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Box {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = bg,
            contentColor = fg,
            border = border,
            modifier = Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).clickable { expanded = true },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp),
                )
                Text(text = " ▾", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, title) ->
                DropdownMenuItem(
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { expanded = false; onSelect(value) },
                )
            }
        }
    }
}

@Composable
fun NewsCompactFilterBar(
    engine: NewsDiscoveryEngine,
    newspapers: List<NewspaperFeed>,
    topics: List<NewsTopicSpec>,
    selectedPaperId: String?,
    selectedRegion: NewsRegion,
    selectedTopic: NewsTopicSpec,
    onSelectEngine: (NewsDiscoveryEngine) -> Unit,
    onSelectPaper: (String?) -> Unit,
    onSelectRegion: (NewsRegion) -> Unit,
    onSelectTopic: (NewsTopicSpec) -> Unit,
) {
    val engineText = if (engine == NewsDiscoveryEngine.FEEDS) "Feeds" else engine.label.substringBefore(" ")
    val filteredPapers = newspapers.filter { selectedRegion == NewsRegion.ALL || it.region == selectedRegion }
    val paperText = filteredPapers.firstOrNull { it.id == selectedPaperId }?.name ?: "Paper"
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        NewsFilterDropdown(engineText, true, NewsDiscoveryEngine.entries.map { it to it.label }, onSelectEngine)
        if (engine == NewsDiscoveryEngine.FEEDS) {
            NewsFilterDropdown(
                paperText,
                selectedPaperId != null,
                listOf<Pair<String?, String>>(null to "All Papers") + filteredPapers.map { it.id to it.name },
                onSelectPaper,
            )
        }
        NewsFilterDropdown(
            if (selectedRegion == NewsRegion.ALL) "Region" else selectedRegion.label,
            selectedRegion != NewsRegion.ALL,
            NewsRegion.entries.map { it to it.label },
            onSelectRegion,
        )
        NewsFilterDropdown(
            if (selectedTopic == NewsTopicSpec.allTopic) "Topic" else selectedTopic.label,
            selectedTopic != NewsTopicSpec.allTopic,
            topics.map { it to it.label },
            onSelectTopic,
        )
    }
}
