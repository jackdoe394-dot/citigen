package com.citigen.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.domain.achievementsOf
import com.citigen.reader.domain.readingGoalsOf
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.theme.SciFiBorder
import com.citigen.reader.ui.theme.SciFiCyan
import com.citigen.reader.ui.theme.SciFiGreen
import com.citigen.reader.ui.theme.SciFiMuted
import com.citigen.reader.viewmodel.StatsViewModel
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    dailyGoal: Int,
    weeklyGoal: Int,
    onBack: () -> Unit,
    onOpenHistoryEvent: (PageHistoryEvent) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = state.stats
    val goals = readingGoalsOf(stats, dailyGoal, weeklyGoal)
    val achievements = achievementsOf(stats)
    val bookTitles = state.books.associate { it.id to (it.title ?: it.filePath.substringAfterLast('/')) }
    val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reading statistics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::refresh) { Text("Refresh") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Streak", "${stats.streakDays}", "days", SciFiGreen, Modifier.weight(1f))
                    StatCard("Today", "${stats.todayPages}", "pages", SciFiCyan, Modifier.weight(1f))
                    StatCard("This week", "${stats.weekMinutes}", "minutes", SciFiCyan, Modifier.weight(1f))
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Reading goals",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(12.dp))
                        GoalBar(
                            label = "Daily goal",
                            current = goals.daily.current,
                            target = goals.daily.target,
                            fraction = goals.daily.fraction,
                            complete = goals.daily.complete,
                        )
                        Spacer(Modifier.height(10.dp))
                        GoalBar(
                            label = "Weekly goal",
                            current = goals.weekly.current,
                            target = goals.weekly.target,
                            fraction = goals.weekly.fraction,
                            complete = goals.weekly.complete,
                        )
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Pages this week",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(12.dp))
                        WeeklyBars(stats.weeklyPages)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "${stats.sessionsThisWeek} sessions · ${stats.totalPages} pages tracked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                Text(
                    "By book",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            val bookStats = stats.pagesByBook.entries
                .sortedByDescending { it.value }
                .associate { it.key to it.value }
                .filterValues { it > 0 }
            if (bookStats.isEmpty()) {
                item { Text("No page history yet.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(bookStats.toList()) { (id, pages) ->
                    StatRow(bookTitles[id] ?: id, "$pages pages")
                }
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Achievements",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            items(achievements) { achievement ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (achievement.unlocked) "UNLOCKED" else "IN PROGRESS",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (achievement.unlocked) SciFiGreen else SciFiMuted,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${(achievement.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = SciFiCyan,
                            )
                        }
                        Text(
                            achievement.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            achievement.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { achievement.progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = if (achievement.unlocked) SciFiGreen else SciFiCyan,
                            trackColor = SciFiBorder.copy(alpha = 0.4f),
                        )
                    }
                }
            }
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Recent page history",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (stats.recentEvents.isEmpty()) {
                item { Text("Turn a page to start your history.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(stats.recentEvents.take(40)) { event ->
                    val label = bookTitles[event.bookId] ?: event.bookId
                    val position = if (event.locatorJson != null) {
                        "Chapter ${event.chapterIndex + 1}"
                    } else {
                        "Page ${event.pageIndex + 1}"
                    }
                    StatRow(
                        title = "$label · $position",
                        trailing = formatter.format(event.createdAt),
                        onClick = { onOpenHistoryEvent(event) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeeklyBars(values: List<Int>) {
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
    ) {
        val slot = size.width / values.size
        val barWidth = slot * 0.55f
        values.forEachIndexed { index, value ->
            val barHeight = (value.toFloat() / max) * (size.height - 24f)
            val left = index * slot + (slot - barWidth) / 2f
            drawRect(
                color = if (index == values.lastIndex) SciFiGreen else SciFiCyan,
                topLeft = Offset(left, size.height - barHeight),
                size = Size(barWidth, barHeight),
            )
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GoalBar(
    label: String,
    current: Int,
    target: Int,
    fraction: Float,
    complete: Boolean,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = SciFiMuted,
                modifier = Modifier.weight(1f),
            )
            Text(
                "$current / $target",
                style = MaterialTheme.typography.bodySmall,
                color = if (complete) SciFiGreen else SciFiCyan,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (complete) SciFiGreen else SciFiCyan,
            trackColor = SciFiBorder.copy(alpha = 0.4f),
        )
    }
}

@Composable
private fun StatRow(
    title: String,
    trailing: String,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                RoundedCornerShape(10.dp),
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(SciFiCyan, RoundedCornerShape(3.dp)),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            trailing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
