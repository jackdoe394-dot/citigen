package com.citigen.reader.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.GeneralAiNote
import com.citigen.reader.data.repository.GeneralAiNotesStore
import com.citigen.reader.ui.ApplyApiKeysInfoButton
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.VoiceMicButton
import com.citigen.reader.ui.theme.LocalAppTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class GeneralAiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val engineLabel: String? = null,
)

private val STARTER_PROMPTS = listOf(
    "Summarize a complex concept simply",
    "Explain a historical event in 5 bullet points",
    "Help me outline a reading plan",
    "Translate and explain an idiom",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StandaloneAiScreen(
    activeEngineLabel: String = "Auto AI",
    onAskGeneralAi: suspend (question: String, history: List<Pair<Boolean, String>>) -> Result<String>,
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
    preferredEngine: ActiveAiEngine? = null,
    availableEngines: List<Pair<ActiveAiEngine, Boolean>> = emptyList(),
    onSelectPreferredEngine: ((ActiveAiEngine?) -> Unit)? = null,
    onAskGeneralAiWithEngine: (suspend (question: String, history: List<Pair<Boolean, String>>) -> Result<Pair<String, String>>)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val notesStore = remember(context) { GeneralAiNotesStore(context) }
    val savedNotes by notesStore.notes.collectAsState()
    var query by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var showSavedNotes by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    val messages = remember { mutableStateListOf<GeneralAiChatMessage>() }
    val appTheme = LocalAppTheme.current
    val emerald = appTheme.accent
    val cardBg = appTheme.cardSurface.copy(alpha = 0.46f)
    val borderCol = appTheme.cardBorder

    fun submitQuestion(rawPrompt: String = query) {
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty() || isSending) return
        query = ""
        val historySnapshot = messages.map { it.isUser to it.text }
        messages += GeneralAiChatMessage(isUser = true, text = trimmed)
        isSending = true
        scope.launch {
            val outcome = if (onAskGeneralAiWithEngine != null) {
                onAskGeneralAiWithEngine(trimmed, historySnapshot)
            } else {
                onAskGeneralAi(trimmed, historySnapshot).map { activeEngineLabel to it }
            }
            isSending = false
            outcome.onSuccess { (usedEngine, reply) ->
                messages += GeneralAiChatMessage(
                    isUser = false,
                    text = reply,
                    engineLabel = usedEngine.ifBlank { activeEngineLabel },
                )
            }.onFailure { err ->
                messages += GeneralAiChatMessage(
                    isUser = false,
                    text = "Error: ${err.message ?: "Unable to reach AI provider."}",
                    engineLabel = activeEngineLabel,
                )
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .statusBarsPadding()
            .padding(top = 28.dp, start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ApplyApiKeysInfoButton(onOpenSettings = onOpenSettings, onOpenApiKeysGuide = onOpenApiKeysGuide)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .border(1.dp, borderCol, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(emerald.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = emerald, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("General AI Assistant", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(activeEngineLabel, color = Color(0xFFE2E8F0), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { showSavedNotes = true }) {
                Icon(Icons.Filled.Bookmarks, contentDescription = "Saved notes", tint = emerald, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (savedNotes.isEmpty()) "Notes" else "Notes (${savedNotes.size})", color = Color.White, fontSize = 12.sp)
            }
        }

        if (availableEngines.isNotEmpty() && onSelectPreferredEngine != null) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                item {
                    FilterChip(
                        selected = preferredEngine == null,
                        onClick = { onSelectPreferredEngine(null) },
                        label = { Text("Auto", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = emerald.copy(alpha = 0.25f),
                            selectedLabelColor = Color.White,
                            containerColor = cardBg,
                            labelColor = Color(0xFFE2E8F0),
                        ),
                    )
                }
                items(availableEngines, key = { it.first.name }) { (engine, configured) ->
                    FilterChip(
                        selected = preferredEngine == engine,
                        onClick = { onSelectPreferredEngine(engine) },
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (configured) emerald else Color(0xFF94A3B8)),
                            )
                        },
                        label = { Text(engine.displayName, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = emerald.copy(alpha = 0.25f),
                            selectedLabelColor = Color.White,
                            containerColor = cardBg,
                            labelColor = if (configured) Color(0xFFE2E8F0) else Color(0xFF94A3B8),
                        ),
                    )
                }
            }
        }

        if (messages.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChatActionPill(Icons.Filled.ContentCopy, "Copy chat", cardBg, borderCol, Color.White) {
                    copyAiText(context, formatConversation(messages), "Citigen AI chat")
                }
                ChatActionPill(Icons.Filled.BookmarkAdd, "Save chat", cardBg, borderCol, emerald) {
                    val firstQ = messages.firstOrNull { it.isUser }?.text ?: "AI Conversation"
                    noteDraft = Triple(firstQ.take(60), formatConversation(messages), activeEngineLabel)
                }
                ChatActionPill(Icons.Filled.DeleteOutline, "Clear", cardBg, borderCol, Color(0xFFE2E8F0)) {
                    messages.clear()
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .border(1.dp, emerald.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Ask a general question…", color = Color(0xFFE2E8F0), fontSize = 14.sp) },
                singleLine = false,
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = emerald,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitQuestion() }),
                modifier = Modifier.weight(1f),
            )
            VoiceMicButton(onTranscript = { spoken -> query = if (query.isBlank()) spoken else "$query $spoken" })
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (query.isNotBlank() && !isSending) emerald else emerald.copy(alpha = 0.30f))
                    .clickable(enabled = query.isNotBlank() && !isSending) { submitQuestion() },
                contentAlignment = Alignment.Center,
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Try asking:", color = Color(0xFFE2E8F0), style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            STARTER_PROMPTS.forEach { prompt ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(cardBg)
                                        .border(1.dp, borderCol, RoundedCornerShape(999.dp))
                                        .clickable { submitQuestion(prompt) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text(prompt, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            itemsIndexed(items = messages, key = { _, m -> m.id }) { index, msg ->
                val bubbleBg = if (msg.isUser) emerald.copy(alpha = 0.16f) else cardBg
                val bubbleBorder = if (msg.isUser) emerald.copy(alpha = 0.40f) else borderCol
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(bubbleBg)
                        .border(1.dp, bubbleBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (msg.isUser) "You" else (msg.engineLabel ?: "AI Assistant"),
                            color = if (msg.isUser) emerald else Color(0xFFE2E8F0),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { copyAiText(context, msg.text, "Citigen AI message") },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy message", tint = Color(0xFFE2E8F0), modifier = Modifier.size(16.dp))
                        }
                        if (!msg.isUser) {
                            IconButton(
                                onClick = {
                                    val prevQ = messages.getOrNull(index - 1)?.takeIf { it.isUser }?.text
                                    val label = msg.engineLabel ?: activeEngineLabel
                                    val body = if (prevQ != null) "Q: $prevQ\n\nA ($label):\n${msg.text}" else msg.text
                                    val title = (prevQ ?: msg.text).take(60)
                                    noteDraft = Triple(title, body, label)
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Filled.BookmarkAdd, contentDescription = "Save note", tint = emerald, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Text(msg.text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    noteDraft?.let { (initialTitle, initialBody, engineLabel) ->
        SaveAiNoteDialog(
            initialTitle = initialTitle,
            initialBody = initialBody,
            onSave = { title, body ->
                notesStore.add(title, body, engineLabel)
                Toast.makeText(context, "Saved to AI Notes", Toast.LENGTH_SHORT).show()
                noteDraft = null
            },
            onDismiss = { noteDraft = null },
        )
    }
    if (showSavedNotes) {
        SavedAiNotesDialog(
            notes = savedNotes,
            emerald = emerald,
            onCopy = { copyAiText(context, it, "Citigen AI note") },
            onShare = { t, b -> shareAiText(context, t, b) },
            onDelete = { notesStore.delete(it) },
            onDismiss = { showSavedNotes = false },
        )
    }
}

@Composable
private fun ChatActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    bg: Color,
    border: Color,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
private fun SaveAiNoteDialog(
    initialTitle: String,
    initialBody: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var body by remember(initialBody) { mutableStateOf(initialBody) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save AI Note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Note") }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onSave(title, body) }, enabled = body.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SavedAiNotesDialog(
    notes: List<GeneralAiNote>,
    emerald: Color,
    onCopy: (String) -> Unit,
    onShare: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved AI Notes (${notes.size})") },
        text = {
            if (notes.isEmpty()) {
                Text("No saved AI notes yet. Tap the bookmark icon on any reply or Save chat.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(notes, key = { it.id }) { note ->
                        val isExpanded = expandedId == note.id
                        val dateText = remember(note.createdAtMillis) {
                            if (note.createdAtMillis > 0L) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(note.createdAtMillis)) else ""
                        }
                        val preview = if (isExpanded || note.content.length <= 180) note.content else note.content.take(180) + "…"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, emerald.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .clickable { expandedId = if (isExpanded) null else note.id }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(note.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            Text("${note.engineLabel}${if (dateText.isNotBlank()) " · $dateText" else ""}", style = MaterialTheme.typography.labelSmall)
                            SelectionContainer { Text(preview, style = MaterialTheme.typography.bodySmall) }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onCopy("${note.title}\n\n${note.content}") }) { Text("Copy", fontSize = 12.sp) }
                                TextButton(onClick = { onShare(note.title, "${note.title}\n\n${note.content}") }) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share", fontSize = 12.sp)
                                }
                                TextButton(onClick = { onDelete(note.id) }) { Text("Delete", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

private fun formatConversation(messages: List<GeneralAiChatMessage>): String =
    messages.joinToString("\n\n") { m ->
        val speaker = if (m.isUser) "You" else (m.engineLabel ?: "AI Assistant")
        "$speaker:\n${m.text}"
    }

private fun copyAiText(context: Context, text: String, label: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}

private fun shareAiText(context: Context, title: String, body: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(Intent.createChooser(intent, "Share AI note"))
}
