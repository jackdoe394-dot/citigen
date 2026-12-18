package com.citigen.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.dictionary.InstalledDictionary
import com.citigen.reader.data.dictionary.OfflineDictionaryCatalog
import com.citigen.reader.viewmodel.DictionariesViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionariesScreen(
    viewModel: DictionariesViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val customUrl by viewModel.customUrl.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val language = LocalAppLanguage.current

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(AppStrings.translate(message, language))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Dictionaries") },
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
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Download offline dictionaries for word lookups in PDF, DjVu, EPUB, DOC and MOBI.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.progress?.let { progress ->
                if (progress.fraction < 1f && progress.dictionaryId in state.busyIds) {
                    Text(
                        "${progress.label}: ${progress.stage}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            SectionTitle("Installed")
            if (state.installed.isEmpty()) {
                Text(
                    "No offline dictionaries are installed yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.installed.forEach { dictionary ->
                    InstalledDictionaryRow(
                        dictionary = dictionary,
                        busy = dictionary.id in state.busyIds,
                        onRemove = { viewModel.remove(dictionary) },
                    )
                }
            }

            SectionTitle("Custom dictionary URL")
            Text(
                "Paste a public HTTPS .zip or .tar.xz dictionary archive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = customUrl,
                onValueChange = viewModel::onCustomUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Dictionary archive URL") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Done,
                ),
            )
            Button(
                onClick = viewModel::installCustomUrl,
                enabled = customUrl.isNotBlank(),
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Install custom dictionary")
            }

            SectionTitle("Available dictionaries")
            OfflineDictionaryCatalog.entries.forEach { entry ->
                val installed = state.installed.any { it.id.equals(entry.id, ignoreCase = true) }
                val busy = entry.id in state.busyIds
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(entry.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${entry.id} · ${AppStrings.translate(entry.source, language)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${AppStrings.translate(entry.wordCountLabel, language)} · " +
                                AppStrings.translate(entry.sizeLabel, language),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            if (installed) {
                                Text(
                                    "Installed",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Button(
                                    onClick = { viewModel.installCatalogEntry(entry) },
                                    enabled = !busy,
                                ) {
                                    Text(if (busy) "Installing…" else "Download")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun InstalledDictionaryRow(
    dictionary: InstalledDictionary,
    busy: Boolean,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(dictionary.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${dictionary.id} · ${formatCount(dictionary.entryCount)} · ${formatBytes(dictionary.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onRemove, enabled = !busy) {
                Text("Remove")
            }
        }
    }
}

private fun formatCount(value: Int): String = String.format(java.util.Locale.getDefault(), "%,d", value)

private fun formatBytes(value: Long): String = when {
    value >= 1_048_576L -> String.format(java.util.Locale.getDefault(), "%.1f MB", value / 1_048_576.0)
    value >= 1_024L -> String.format(java.util.Locale.getDefault(), "%.0f KB", value / 1_024.0)
    else -> "$value B"
}
