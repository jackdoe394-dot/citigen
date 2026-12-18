package com.citigen.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.viewmodel.TranslationProgressViewModel
import com.citigen.reader.ui.modern.ModernStatusBadge
import com.citigen.reader.ui.modern.ModernTokens
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.citigen.reader.data.repository.ActiveAiEngine

/**
 * Lists every whole-book translation with its live progress. Jobs keep
 * running when this screen closes; it only observes and sends commands.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationProgressScreen(
    viewModel: TranslationProgressViewModel,
    onBack: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
) {
    val jobs by viewModel.jobsState.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Translation progress") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ApplyApiKeysInfoButton(
                    onOpenSettings = onOpenSettings,
                    onOpenApiKeysGuide = onOpenApiKeysGuide,
                )
            }
            item {
                Text(
                    "Whole-book translations run in the background and can run several at " +
                        "once. Pause or cancel them here, and continue after the provider is " +
                        "available again (for example after \"Out of tokens\"). Finished " +
                        "translations are saved to your library as EPUB files.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (jobs.isEmpty()) {
                item {
                    Text(
                        "No translations yet. Open a book, tap the AI button and choose " +
                            "Translate whole book → EPUB.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(jobs, key = { it.id }) { job ->
                TranslationJobCard(
                    job = job,
                    onPause = { viewModel.pause(job) },
                    onCancel = { viewModel.cancel(job) },
                    onResume = { viewModel.resume(job) },
                    onSwitchEngine = { engine -> viewModel.switchEngineAndResume(job, engine) },
                    onDelete = { viewModel.delete(job) },
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun TranslationJobCard(
    job: TranslationJob,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onResume: () -> Unit,
    onSwitchEngine: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var showEnginePicker by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = job.bookTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${TranslationJob.modeLabel(job.mode)} → ${job.targetLanguageName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val engineLabel = when (job.engineOverride) {
                        WholeBookTranslationOptions.ENGINE_AUTO -> "Auto model"
                        WholeBookTranslationOptions.ENGINE_MY_MEMORY -> "MyMemory"
                        else -> job.engineOverride.lowercase()
                            .replaceFirstChar { it.uppercase() }
                    }
                    val batchLabel = if (job.engineOverride == WholeBookTranslationOptions.ENGINE_MY_MEMORY) {
                        ""
                    } else {
                        " · batch " + when {
                            job.batchScale < 0.75f -> "small"
                            job.batchScale > 1.5f -> "large"
                            else -> "medium"
                        }
                    }
                    Text(
                        text = "$engineLabel$batchLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ModernStatusBadge(
                    text = TranslationJob.statusLabel(job.status),
                    accent = when (job.status) {
                        TranslationJob.STATUS_COMPLETED -> ModernTokens.AccentEmerald
                        TranslationJob.STATUS_RUNNING -> ModernTokens.AccentCyan
                        TranslationJob.STATUS_FAILED -> ModernTokens.AccentCrimson
                        else -> ModernTokens.AccentAmber
                    },
                    showDot = job.status == TranslationJob.STATUS_RUNNING,
                )
            }

            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { job.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (job.totalSegments > 0) {
                    "${job.doneSegments} of ${job.totalSegments} segments · ${(job.progress * 100).toInt()}%"
                } else {
                    "Waiting to start…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            job.message?.takeIf { it.isNotBlank() }?.let { message ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job.status == TranslationJob.STATUS_OUT_OF_TOKENS ||
                        job.status == TranslationJob.STATUS_FAILED
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    job.isActive -> {
                        OutlinedButton(onClick = onPause) { Text("Pause") }
                        TextButton(onClick = onCancel) { Text("Cancel") }
                    }
                    job.status == TranslationJob.STATUS_COMPLETED -> {
                        TextButton(onClick = onDelete) { Text("Remove") }
                    }
                    else -> {
                        OutlinedButton(onClick = onResume) { Text("Continue") }
                        OutlinedButton(onClick = { showEnginePicker = true }) { Text("Switch Engine & Resume") }
                        TextButton(onClick = onDelete) { Text("Delete") }
                    }
                }
            }
        }
    }
    if (showEnginePicker) {
        val options = listOf(
            WholeBookTranslationOptions.ENGINE_AUTO to "Auto (Best Free Engine)",
            ActiveAiEngine.GEMINI.name to "Gemini",
            ActiveAiEngine.OPENROUTER.name to "OpenRouter",
            ActiveAiEngine.GROQ.name to "Groq",
            ActiveAiEngine.CLOUDFLARE.name to "Cloudflare AI",
            WholeBookTranslationOptions.ENGINE_MY_MEMORY to "MyMemory",
        )
        AlertDialog(
            onDismissRequest = { showEnginePicker = false },
            title = { Text("Switch Translation Engine") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Your completed segments are saved. Choose another provider to resume right where it stopped:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    options.forEach { (code, label) ->
                        OutlinedButton(
                            onClick = {
                                showEnginePicker = false
                                onSwitchEngine(code)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEnginePicker = false }) { Text("Cancel") }
            },
        )
    }
}
