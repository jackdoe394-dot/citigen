package com.citigen.reader.ui
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.data.repository.BookCompanionPrompts
import com.citigen.reader.data.repository.CitationEvidence
import com.citigen.reader.data.translation.TranslationLanguage
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.viewmodel.BookCompanionUiState
import com.citigen.reader.ui.modern.ModernAiPassageCard

data class CompanionChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val evidence: List<CitationEvidence> = emptyList(),
    val followUps: List<String> = emptyList(),
)

private val CITATION_REGEX = Regex("""\[(Page\s+\d+|Web\s+\d+)]""", RegexOption.IGNORE_CASE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookCompanionScreen(
    state: BookCompanionUiState,
    defaultTargetLangCode: String = "en",
    defaultTargetLangName: String = "English",
    onToggleWebSearch: (Boolean) -> Unit,
    onTogglePageScope: (Boolean) -> Unit,
    onSelectEngine: (ActiveAiEngine?) -> Unit,
    onSendMessage: (String) -> Unit,
    onTranslateSelection: (String, String) -> Unit,
    onClearPassage: () -> Unit,
    onClearConversation: () -> Unit,
    onTranslateWholeBook: (WholeBookTranslationOptions) -> Unit,
    onStartEpubTranslation: (WholeBookTranslationOptions) -> Unit = {},
    onExportWholeBook: () -> Unit,
    onClearExportedText: () -> Unit,
    onDismissError: () -> Unit,
    onSaveNote: (String) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onOpenWebUrl: (String) -> Unit,
    onBack: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val ocrBlocked = !state.ocrMissingMessage.isNullOrBlank()
    var input by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var engineMenuExpanded by remember { mutableStateOf(false) }
    var inspectedEvidence by remember { mutableStateOf<CitationEvidence?>(null) }
    var epubDialogVisible by remember { mutableStateOf(false) }
    var epubMode by remember { mutableStateOf(TranslationJob.MODE_BILINGUAL) }
    var epubOutput by remember { mutableStateOf(true) }
    var engineOverride by remember { mutableStateOf("") }
    var batchScale by remember { mutableStateOf(1f) }
    var sourceLang by remember { mutableStateOf(TranslationLanguage("auto", "Detect from device")) }
    var targetLang by remember {
        mutableStateOf(
            TranslationLanguages.options.firstOrNull { it.code == defaultTargetLangCode }
                ?: TranslationLanguage(defaultTargetLangCode, defaultTargetLangName),
        )
    }

    val starters = remember(state.bookTitle, state.bookAuthor) {
        BookCompanionPrompts.starterSuggestions(state.bookTitle, state.bookAuthor)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Reading Companion", fontWeight = FontWeight.Bold)
Box {
    val chipLabel = when {
        state.activeEngine == ActiveAiEngine.NONE -> "Select AI"
        state.isAutoEngine -> "Auto Best"
        else -> state.activeEngine.displayName
    }
    SuggestionChip(
        onClick = { engineMenuExpanded = true },
        label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) },
        modifier = Modifier.height(22.dp),
    )
    DropdownMenu(expanded = engineMenuExpanded, onDismissRequest = { engineMenuExpanded = false }) {
        DropdownMenuItem(
            text = {
                Column {
                    Text((if (state.isAutoEngine) "✓ " else "") + "Auto Best")
                    Text("Rotates configured providers & models", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            onClick = { engineMenuExpanded = false; onSelectEngine(null) },
        )
        HorizontalDivider()
        ActiveAiEngine.entries.filter { it != ActiveAiEngine.NONE }.forEach { engine ->
            val ready = engine in state.availableEngines
            val sel = !state.isAutoEngine && state.activeEngine == engine
            DropdownMenuItem(
                text = {
                    Text(
                        text = when {
                            sel -> "✓ ${engine.displayName}"
                            ready -> engine.displayName
                            else -> "${engine.displayName} (Set key)"
                        },
                        color = if (ready) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = {
                    engineMenuExpanded = false
                    if (ready) onSelectEngine(engine) else onOpenSettings?.invoke()
                },
            )
        }
    }
}
}
                        Text(
                            text = state.bookTitle,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                },
                actions = {
                    if (state.messages.isNotEmpty()) {
                        IconButton(onClick = onClearConversation) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear chat")
                        }
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More tools")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Summarize Whole Book (Deep)") },
                                onClick = {
                                    menuExpanded = false
                                    onSendMessage("Summarize this entire book")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Export Clean Book Text") },
                                onClick = {
                                    menuExpanded = false
                                    onExportWholeBook()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            val hasKeyedEngine = state.availableEngines.any { it != ActiveAiEngine.KILO_FREE && it != ActiveAiEngine.NONE }
            if (!hasKeyedEngine) {
                ApplyApiKeysInfoButton(
                    onOpenSettings = onOpenSettings,
                    onOpenApiKeysGuide = onOpenApiKeysGuide,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(6.dp))
            }
            state.errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissError, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }

            state.ocrMissingMessage?.let { ocrMsg ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                            Text("OCR text layer required", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        Text(text = ocrMsg, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(onClick = onBack) { Text("Back to Book") }
                        }
                    }
                }
            }

            // Scope + Live Web Toggle Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !state.currentPageOnly,
                    onClick = { onTogglePageScope(false) },
                    label = { Text("Whole Book") },
                )
                FilterChip(
                    selected = state.currentPageOnly,
                    onClick = { onTogglePageScope(true) },
                    label = { Text("This Page") },
                )
                FilterChip(
                    selected = state.useWebSearch,
                    onClick = { onToggleWebSearch(!state.useWebSearch) },
                    leadingIcon = {
                        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("+ Web") },
                )
            }

            // Always visible: translation is a primary action, not a hidden
            // overflow item.
            FilledTonalButton(
                onClick = { epubDialogVisible = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                Icon(
                    Icons.Default.Translate,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Translate whole book…")
            }

            // Attached Highlighted Passage + Quick Translate Chip
            if (!state.attachedPassage.isNullOrBlank()) {
                ModernAiPassageCard(
                    passage = state.attachedPassage,
                    targetLanguageLabel = defaultTargetLangName,
                    onClear = onClearPassage,
                    onTranslate = { onTranslateSelection(defaultTargetLangCode, defaultTargetLangName) },
                    onQuickPrompt = { if (!ocrBlocked) onSendMessage(it) },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            // Unified Chat Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    enabled = !ocrBlocked,
                    placeholder = { Text(if (ocrBlocked) "Build OCR text layer from the book menu to ask questions…" else "Ask about this book, author, or themes…") },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                )
                if (!ocrBlocked) {
                    VoiceMicButton(
                        onTranscript = { spoken ->
                            input = if (input.isBlank()) spoken else "$input $spoken"
                        },
                    )
                }
                FilledIconButton(
                    onClick = {
                        val trimmed = input.trim()
                        if (trimmed.isNotEmpty() && !state.isThinking && !ocrBlocked) {
                            input = ""
                            onSendMessage(trimmed)
                        }
                    },
                    enabled = !ocrBlocked && input.isNotBlank() && !state.isThinking,
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }

            if (state.messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "How can I help with \"${state.bookTitle}\"?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "I can summarize the whole book with Map-Reduce, answer questions with clickable page citations, explore characters and themes, check author background, or recommend similar books.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(starters) { item ->
                            SuggestionChip(
                                onClick = { if (!ocrBlocked) onSendMessage(item.prompt) },
                                label = { Text(item.label) },
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        val isLastAssistant = !msg.isUser && msg == state.messages.lastOrNull()
                        CompanionBubble(
                            message = msg,
                            showFollowUps = isLastAssistant && !state.isThinking && !ocrBlocked,
                            onInspectEvidence = { inspectedEvidence = it },
                            onSaveNote = {
                                onSaveNote(msg.text)
                                Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "Saved to book notes"), Toast.LENGTH_SHORT).show()
                            },
                            onSelectFollowUp = { onSendMessage(it) },
                        )
                    }
                    if (state.isThinking) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                            ) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                state.batchProgress?.let { progress ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = progress,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

        }
    }

    // kotaemon-style Citation Evidence Sheet
    inspectedEvidence?.let { evidence ->
        EvidencePreviewSheet(
            evidence = evidence,
            onJumpToPage = { pageZeroBased ->
                inspectedEvidence = null
                onJumpToPage(pageZeroBased)
            },
            onOpenWebUrl = { url ->
                inspectedEvidence = null
                onOpenWebUrl(url)
            },
            onDismiss = { inspectedEvidence = null },
        )
    }

    // Exported / Whole-Book Translated Text Sheet
    state.exportedText?.let { text ->
        ExportedTextSheet(
            title = state.bookTitle,
            text = text,
            onDismiss = onClearExportedText,
        )
    }

    if (epubDialogVisible) {
        AlertDialog(
            onDismissRequest = { epubDialogVisible = false },
            title = { Text("Translate whole book") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Choose the languages and how the translated book is saved. " +
                            "EPUB runs in the background and keeps the page alignment.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    LanguagePicker(
                        label = "From",
                        selected = sourceLang,
                        options = TranslationLanguages.options,
                        onSelect = { sourceLang = it },
                    )
                    Spacer(Modifier.height(8.dp))
                    LanguagePicker(
                        label = "To",
                        selected = targetLang,
                        options = TranslationLanguages.options.filter { it.code != "auto" },
                        onSelect = { targetLang = it },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Format", style = MaterialTheme.typography.titleSmall)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { epubOutput = false }
                            .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = !epubOutput, onClick = { epubOutput = false })
                        Text("Text (shown in the chat)", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { epubOutput = true }
                            .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = epubOutput, onClick = { epubOutput = true })
                        Text("EPUB (saved on the library shelf)", style = MaterialTheme.typography.bodyMedium)
                    }

                    if (epubOutput) {
                        Spacer(Modifier.height(8.dp))
                        Text("Alignment", style = MaterialTheme.typography.titleSmall)
                        listOf(
                            TranslationJob.MODE_BILINGUAL to
                                "Bilingual, side by side (original + translation)",
                            TranslationJob.MODE_TRANSLATION_ONLY to "Translation only",
                            TranslationJob.MODE_FIXED_LAYOUT to
                                "Fixed layout with page images (PDF/DjVu/comics)",
                        ).forEach { (mode, label) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { epubMode = mode }
                                    .padding(vertical = 2.dp),
                            ) {
                                RadioButton(
                                    selected = epubMode == mode,
                                    onClick = { epubMode = mode },
                                )
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    val engineOptions = buildList {
                        add("" to "Auto (best configured)")
                        state.availableEngines.forEach { add(it.name to it.displayName) }
                        add(WholeBookTranslationOptions.ENGINE_MY_MEMORY to "MyMemory (free, no key)")
                    }
                    OptionPicker(
                        label = "Model / module",
                        selectedCode = engineOverride,
                        options = engineOptions,
                        onSelect = { engineOverride = it },
                    )

                    if (engineOverride != WholeBookTranslationOptions.ENGINE_MY_MEMORY) {
                        Spacer(Modifier.height(10.dp))
                        Text("Batch size", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                0.5f to "Small",
                                1f to "Medium",
                                2f to "Large",
                            ).forEach { (scale, label) ->
                                FilterChip(
                                    selected = batchScale == scale,
                                    onClick = { batchScale = scale },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Text(
                            "Small sends fewer pages per request (more requests, steadier); " +
                                "Large sends more pages per request (fewer requests, more tokens per call).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "MyMemory translates in small chunks and has no batch setting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        epubDialogVisible = false
                        val sourceCode = sourceLang.code.takeUnless { it == "auto" }.orEmpty()
                        val sourceName = if (sourceCode.isBlank()) "" else sourceLang.label
                        val options = WholeBookTranslationOptions(
                            targetLanguageCode = targetLang.code,
                            targetLanguageName = targetLang.label,
                            sourceLanguageCode = sourceCode,
                            sourceLanguageName = sourceName,
                            mode = epubMode,
                            epub = epubOutput,
                            engineOverride = engineOverride,
                            batchScale = batchScale,
                        )
                        if (epubOutput) {
                            onStartEpubTranslation(options)
                        } else {
                            onTranslateWholeBook(options)
                        }
                    },
                ) { Text("Start") }
            },
            dismissButton = {
                TextButton(onClick = { epubDialogVisible = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun LanguagePicker(
    label: String,
    selected: TranslationLanguage,
    options: List<TranslationLanguage>,
    onSelect: (TranslationLanguage) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    selected.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 320.dp),
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            expanded = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionPicker(
    label: String,
    selectedCode: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedCode }?.second ?: selectedCode
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    selectedLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 320.dp),
            ) {
                options.forEach { (code, text) ->
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            expanded = false
                            onSelect(code)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionBubble(
    message: CompanionChatMessage,
    showFollowUps: Boolean,
    onInspectEvidence: (CitationEvidence) -> Unit,
    onSaveNote: () -> Unit,
    onSelectFollowUp: (String) -> Unit,
) {
    val align = if (message.isUser) Alignment.End else Alignment.Start
    val bgColor = if (message.isUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val bubbleCtx = androidx.compose.ui.platform.LocalContext.current

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Surface(
            color = bgColor,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.widthIn(max = 330.dp),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                val annotated = remember(message.text, message.evidence, linkColor) {
                    if (message.isUser) {
                        AnnotatedString(message.text)
                    } else {
                        buildLinkedCitations(message.text, message.evidence, linkColor, onInspectEvidence)
                    }
                }
                SelectionContainer {
                    MaterialText(text = annotated, style = MaterialTheme.typography.bodyMedium)
                }

                if (!message.isUser) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { (bubbleCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Companion", message.text)); Toast.makeText(bubbleCtx, com.citigen.reader.ui.AppStrings.tr(bubbleCtx, "Copied to clipboard"), Toast.LENGTH_SHORT).show() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Copy", style = MaterialTheme.typography.labelSmall) }
                        TextButton(
                            onClick = onSaveNote,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Note", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        if (showFollowUps && message.followUps.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(message.followUps) { followUp ->
                    SuggestionChip(
                        onClick = { onSelectFollowUp(followUp) },
                        label = { Text(followUp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EvidencePreviewSheet(
    evidence: CitationEvidence,
    onJumpToPage: (Int) -> Unit,
    onOpenWebUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            when (evidence) {
                is CitationEvidence.BookChunk -> {
                    Text(
                        text = "Source Passage • ${evidence.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        tonalElevation = 2.dp,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp, max = 260.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = evidence.excerpt,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { onJumpToPage((evidence.pageNumber - 1).coerceAtLeast(0)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Jump to ${evidence.title}")
                    }
                }

                is CitationEvidence.WebHit -> {
                    Text(
                        text = "Web Source [Web ${evidence.index}]",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(evidence.title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    if (evidence.snippet.isNotBlank()) {
                        Text(
                            text = evidence.snippet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    Button(
                        onClick = { onOpenWebUrl(evidence.url) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Web Source")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportedTextSheet(
    title: String,
    text: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 360.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText(title, text))
                        Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "Copied to clipboard"), Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, title)
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share text"))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }
        }
    }
}

private fun buildLinkedCitations(
    raw: String,
    evidenceList: List<CitationEvidence>,
    linkColor: Color,
    onInspect: (CitationEvidence) -> Unit,
): AnnotatedString = buildAnnotatedString {
    var lastIndex = 0

    for (match in CITATION_REGEX.findAll(raw)) {
        val start = match.range.first
        val end = match.range.last + 1
        if (start > lastIndex) append(raw.substring(lastIndex, start))

        val label = match.groupValues[1]
        val matchedEvidence = evidenceList.firstOrNull {
            it.badgeText.equals("[$label]", ignoreCase = true)
        } ?: if (label.startsWith("Page", ignoreCase = true)) {
            val num = label.substringAfter(" ").trim().toIntOrNull() ?: 1
            CitationEvidence.BookChunk(num, "Page $num", "Open Page $num in the reader to view this passage.")
        } else {
            null
        }

        if (matchedEvidence != null) {
            withLink(
                LinkAnnotation.Clickable(
                    tag = label,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                    linkInteractionListener = { onInspect(matchedEvidence) },
                ),
            ) {
                append(match.value)
            }
        } else {
            append(match.value)
        }

        lastIndex = end
    }

    if (lastIndex < raw.length) append(raw.substring(lastIndex))
}
