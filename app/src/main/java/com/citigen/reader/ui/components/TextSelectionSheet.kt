package com.citigen.reader.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.repository.DefinitionQuery

/**
 * Sheet for text selected in the reader. Provides Copy, dictionary lookup and
 * the AI tools without saving highlights or quotes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextSelectionSheet(
    title: String,
    text: String?,
    loading: Boolean,
    dictionaryMessage: String?,
    onLookup: (String) -> Unit,
    onAi: (String) -> Unit,
    onClearMessage: () -> Unit,
    onDismiss: () -> Unit,
    onOpenFullScreenOcr: (() -> Unit)? = null,
    onUseOcrText: (() -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    var passageText by remember { mutableStateOf("") }
    var lookupWord by remember { mutableStateOf("") }

    LaunchedEffect(text) {
        val clean = text?.trim().orEmpty()
        // No truncation: the sheet must show and copy exactly what the user
        // selected, including a whole PDF page or every page of a document.
        passageText = clean
        lookupWord = DefinitionQuery.firstWord(clean)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
        ) {
            Text("Select text", style = MaterialTheme.typography.titleLarge)
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = !text.isNullOrBlank(),
                    onClick = { clipboard.setText(AnnotatedString(text.orEmpty())) },
                ) {
                    Text("Copy all")
                }
                OutlinedButton(
                    enabled = passageText.isNotBlank(),
                    onClick = { onLookup(DefinitionQuery.firstWord(passageText.trim())) },
                ) {
                    Text("Dictionary")
                }
            }
            if (onOpenFullScreenOcr != null || onUseOcrText != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    onOpenFullScreenOcr?.let { open ->
                        Button(onClick = open) { Text("Full-screen OCR") }
                    }
                    onUseOcrText?.let { use ->
                        OutlinedButton(onClick = use) { Text("Use full OCR text") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (loading) {
                CircularProgressIndicator()
            } else {
                SelectionContainer {
                    Text(
                        text = text?.takeIf { it.isNotBlank() }
                            ?: "No selectable text was found in this item.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text("AI tools", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Open the passage in the AI assistant for explanation, definition, translation, perspective analysis, or a mind map.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                listOf("Explain", "Define", "Translate", "Perspectives", "Mind map").forEach { action ->
                    OutlinedButton(
                        enabled = passageText.isNotBlank(),
                        onClick = { onAi("$action this passage:\n${passageText.trim()}") },
                    ) {
                        Text(action)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text("Dictionary", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = lookupWord,
                onValueChange = { lookupWord = it },
                label = { Text("Word to look up") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = lookupWord.isNotBlank(),
                onClick = { onLookup(lookupWord) },
            ) {
                Text("Look up")
            }
            if (!dictionaryMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = dictionaryMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedButton(onClick = onClearMessage) { Text("Dismiss message") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
