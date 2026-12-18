package com.citigen.reader.ui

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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.repository.DefinitionResult
import com.citigen.reader.data.repository.DictionaryUrl
import com.citigen.reader.viewmodel.DictionaryUiState
import com.citigen.reader.viewmodel.DictionaryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryScreen(
    viewModel: DictionaryViewModel,
    onBack: () -> Unit,
    onVocabulary: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Dictionary") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onVocabulary) { Text("Vocabulary") }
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Look up a word", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    label = { Text("Word or phrase") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::lookup, enabled = state.query.isNotBlank() && !state.isLoading) {
                        Text(if (state.isLoading) "Looking up…" else "Look up")
                    }
                    if (state.isLoading) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterVertically))
                }
                if (!state.status.isNullOrBlank()) {
                    Text(
                        state.status.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                state.result?.let { result ->
                    DefinitionCard(
                        result = result,
                        inVocabulary = state.inVocabulary,
                        onSaveVocabulary = viewModel::saveToVocabulary,
                        onOpenEntry = { uriHandler.openUri(result.entryUrl) },
                    )
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add a word manually", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.manualWord,
                    onValueChange = viewModel::setManualWord,
                    label = { Text("Word") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.manualDefinition,
                    onValueChange = viewModel::setManualDefinition,
                    label = { Text("Definition or translation") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
                OutlinedButton(
                    onClick = viewModel::addManual,
                    enabled = state.manualWord.isNotBlank() && state.manualDefinition.isNotBlank(),
                ) {
                    Text("Save word")
                }
            }

            HorizontalDivider()

            Text(
                "Saved words (${entries.distinctBy { it.word.lowercase() }.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            if (entries.isEmpty()) {
                Text(
                    "Words you look up in the reader will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                entries.distinctBy { it.word.lowercase() }.forEach { entry ->
                    DictionaryEntryCard(entry = entry, onDelete = { viewModel.delete(entry) })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DefinitionCard(
    result: DefinitionResult,
    inVocabulary: Boolean,
    onSaveVocabulary: () -> Unit,
    onOpenEntry: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(result.word, style = MaterialTheme.typography.titleLarge)
            Text(
                "${DictionaryUrl.host(result.baseUrl)} · ${result.sourceLanguage.uppercase()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            result.senses.forEach { sense ->
                Text(
                    sense.partOfSpeech.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                sense.definitions.forEach { definition ->
                    Text("• $definition", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (result.translations.isNotEmpty()) {
                HorizontalDivider()
                Text("Translations", style = MaterialTheme.typography.titleSmall)
                result.translations.forEach { group ->
                    Text(
                        "${group.language.uppercase()}: ${group.terms.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSaveVocabulary, enabled = !inVocabulary) {
                    Text(if (inVocabulary) "In vocabulary" else "Save to vocabulary")
                }
                TextButton(onClick = onOpenEntry) { Text("Open full entry") }
            }
        }
    }
}

@Composable
private fun DictionaryEntryCard(
    entry: DictionaryEntry,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(entry.word, style = MaterialTheme.typography.titleMedium)
                if (!entry.phonetic.isNullOrBlank()) {
                    Text(entry.phonetic!!, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(4.dp))
                Text(entry.definition, style = MaterialTheme.typography.bodyMedium, maxLines = 6)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${entry.word}")
            }
        }
    }
}
