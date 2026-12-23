package com.citigen.reader.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.repository.Recall
import com.citigen.reader.viewmodel.VocabularyTab
import com.citigen.reader.viewmodel.VocabularyUiState
import com.citigen.reader.viewmodel.VocabularyViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabularyScreen(
    viewModel: VocabularyViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val words by viewModel.words.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = viewModel.exportCsv()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
        }
    }
    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = viewModel.exportJson()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
        }
    }
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (text != null) runCatching { viewModel.importJson(text) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vocabulary") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VocabularyTab.entries.forEach { tab ->
                    Button(
                        onClick = { viewModel.setTab(tab) },
                        enabled = state.tab != tab,
                    ) { Text(tabLabel(tab)) }
                }
            }
            if (!state.status.isNullOrBlank()) {
                Text(state.status.orEmpty(), style = MaterialTheme.typography.bodySmall)
            }

            when (state.tab) {
                VocabularyTab.REVIEW -> ReviewTab(state, words, viewModel)
                VocabularyTab.WORDS -> WordsTab(state, words, viewModel)
                VocabularyTab.STATS -> StatsTab(stats, viewModel, exportCsv, exportJson, importJson)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReviewTab(
    state: VocabularyUiState,
    words: List<com.citigen.reader.data.model.VocabularyWord>,
    viewModel: VocabularyViewModel,
) {
    val now = System.currentTimeMillis()
    val due = words.filter { it.dueAt <= now && it.repetitions > 0 }
        .sortedBy { it.dueAt }
        .ifEmpty { words.filter { it.dueAt <= now }.take(20) }
        .firstOrNull()
    if (due == null) {
        Text(
            "Nothing is due right now. Save words from the dictionary or reader selection to build your queue.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(due.word, style = MaterialTheme.typography.titleLarge)
            Text(
                "${due.language.uppercase()} · streak ${due.streak} · ${due.repetitions} reviews",
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.reveal) {
                Text(due.definition.orEmpty().ifBlank { "No definition saved." }, style = MaterialTheme.typography.bodyMedium)
                if (!due.contextSentence.isNullOrBlank()) {
                    Text(due.contextSentence!!, style = MaterialTheme.typography.bodySmall)
                }
            } else {
                OutlinedButton(onClick = viewModel::reveal) { Text("Reveal") }
            }
            if (state.reveal) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.review(due, Recall.AGAIN) }) { Text("Again") }
                    OutlinedButton(onClick = { viewModel.review(due, Recall.HARD) }) { Text("Hard") }
                    Button(onClick = { viewModel.review(due, Recall.GOOD) }) { Text("Good") }
                    Button(onClick = { viewModel.review(due, Recall.EASY) }) { Text("Easy") }
                }
            }
        }
    }
}

@Composable
private fun WordsTab(
    state: VocabularyUiState,
    words: List<com.citigen.reader.data.model.VocabularyWord>,
    viewModel: VocabularyViewModel,
) {
    OutlinedTextField(
        value = state.search,
        onValueChange = viewModel::setSearch,
        label = { Text("Search words, definitions and notes") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    val query = state.search.trim().lowercase()
    val filtered = words.filter { word ->
        query.isBlank() || listOf(word.word, word.definition.orEmpty(), word.notes, word.contextSentence.orEmpty())
            .any { it.contains(query, ignoreCase = true) }
    }
    filtered.forEach { word ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(word.word, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${word.language.uppercase()} · streak ${word.streak} · ${word.repetitions} reviews",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!word.definition.isNullOrBlank()) {
                    Text(word.definition!!, style = MaterialTheme.typography.bodySmall, maxLines = 5)
                }
                if (word.notes.isNotBlank()) {
                    Text("Note: ${word.notes}", style = MaterialTheme.typography.bodySmall, maxLines = 3)
                }
                var editing by remember(word.id) { mutableStateOf(false) }
                var draftDef by remember(word.id, word.definition) { mutableStateOf(word.definition.orEmpty()) }
                var draftNotes by remember(word.id, word.notes) { mutableStateOf(word.notes) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { editing = !editing }) {
                        Text(if (editing) "Close" else "Edit note / definition")
                    }
                }
                if (editing) {
                    OutlinedTextField(
                        value = draftDef,
                        onValueChange = { draftDef = it },
                        label = { Text("Definition") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                    OutlinedTextField(
                        value = draftNotes,
                        onValueChange = { draftNotes = it },
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                    TextButton(
                        onClick = {
                            viewModel.saveDefinition(word, draftDef.trim())
                            viewModel.saveNotes(word, draftNotes.trim())
                            editing = false
                        },
                    ) {
                        Text("Save")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { viewModel.remove(word) }) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
private fun StatsTab(
    stats: com.citigen.reader.data.model.VocabularyStats?,
    viewModel: VocabularyViewModel,
    exportCsv: androidx.activity.result.ActivityResultLauncher<String>,
    exportJson: androidx.activity.result.ActivityResultLauncher<String>,
    importJson: androidx.activity.result.ActivityResultLauncher<String>,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Vocabulary stats", style = MaterialTheme.typography.titleMedium)
            Text("Total words: ${stats?.total ?: 0}")
            Text("New: ${stats?.newWords ?: 0} · Learning: ${stats?.learning ?: 0} · Learned: ${stats?.learned ?: 0}")
            Text("Due now: ${stats?.due ?: 0} · Reviews today: ${stats?.reviewsToday ?: 0}")
        }
    }
    HorizontalDivider()
    Text("Import and export", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { exportCsv.launch("citigen-vocabulary.csv") }) { Text("Export CSV") }
        OutlinedButton(onClick = { exportJson.launch("citigen-vocabulary.json") }) { Text("Export JSON") }
        Button(onClick = { importJson.launch("application/json") }) { Text("Import JSON") }
    }
}

private fun tabLabel(tab: VocabularyTab): String = when (tab) {
    VocabularyTab.REVIEW -> "Review"
    VocabularyTab.WORDS -> "Words"
    VocabularyTab.STATS -> "Stats"
}
