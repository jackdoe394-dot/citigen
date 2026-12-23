package com.citigen.reader.ui.ai
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt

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
    val keyboardController = LocalSoftwareKeyboardController.current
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
        keyboardController?.hide()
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

    var showApiMenu by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var headerH by remember { mutableStateOf(0) }
    var headerCol by remember { mutableStateOf(0f) }

    LaunchedEffect(messages.size, isSending) {
        if (messages.isEmpty()) headerCol = 0f
        else listState.animateScrollToItem(if (isSending) messages.size else messages.lastIndex)
    }

    val headerScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (headerH <= 0 || available.y >= 0f || headerCol >= headerH) return Offset.Zero
                val next = (headerCol - available.y).coerceIn(0f, headerH.toFloat())
                return Offset(0f, headerCol - next).also { headerCol = next }
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (headerH <= 0 || available.y <= 0f || headerCol <= 0f) return Offset.Zero
                val next = (headerCol - available.y).coerceIn(0f, headerH.toFloat())
                return Offset(0f, headerCol - next).also { headerCol = next }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxSize().background(Color.Transparent).statusBarsPadding().imePadding()
            .padding(top = 6.dp, start = 10.dp, end = 10.dp, bottom = 8.dp).nestedScroll(headerScroll),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = emerald, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("AI Assistant", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                Text(activeEngineLabel, color = Color(0xFFCBD5E1), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { showApiMenu = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.VpnKey, contentDescription = "API keys", tint = emerald, modifier = Modifier.size(19.dp))
                }
                DropdownMenu(expanded = showApiMenu, onDismissRequest = { showApiMenu = false }) {
                    DropdownMenuItem(text = { Text("API keys guide") }, onClick = { showApiMenu = false; onOpenApiKeysGuide?.invoke() })
                    DropdownMenuItem(text = { Text("API settings") }, onClick = { showApiMenu = false; onOpenSettings?.invoke() })
                }
            }
            IconButton(onClick = { showSavedNotes = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Filled.Bookmarks, contentDescription = if (savedNotes.isEmpty()) "Saved notes" else "Saved notes (${savedNotes.size})", tint = emerald, modifier = Modifier.size(19.dp))
            }
            Box {
                IconButton(onClick = { showOverflowMenu = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Chat actions", tint = Color.White, modifier = Modifier.size(19.dp))
                }
                DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                    DropdownMenuItem(text = { Text("Copy chat") }, enabled = messages.isNotEmpty(), onClick = { showOverflowMenu = false; copyAiText(context, formatConversation(messages), "Citigen AI chat") })
                    DropdownMenuItem(text = { Text("Save chat") }, enabled = messages.isNotEmpty(), onClick = {
                        showOverflowMenu = false
                        val firstQ = messages.firstOrNull { it.isUser }?.text ?: "AI Conversation"
                        noteDraft = Triple(firstQ.take(60), formatConversation(messages), activeEngineLabel)
                    })
                    DropdownMenuItem(text = { Text("Clear") }, enabled = messages.isNotEmpty(), onClick = { showOverflowMenu = false; messages.clear() })
                }
            }
        }

        if (availableEngines.isNotEmpty() && onSelectPreferredEngine != null) {
            Box(modifier = Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                val pl = m.measure(c.copy(minHeight = 0)); val col = headerCol.roundToInt().coerceIn(0, pl.height)
                layout(pl.width, (pl.height - col).coerceAtLeast(0)) { pl.placeRelative(0, -col) }
            }.onSizeChanged { headerH = it.height }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 2.dp)) {
                    item { AiProviderPill("Auto", preferredEngine == null, null, emerald, cardBg, borderCol, Color.White) { onSelectPreferredEngine(null) } }
                    items(availableEngines, key = { it.first.name }) { (engine, configured) ->
                        AiProviderPill(engine.displayName, preferredEngine == engine, if (configured) emerald else Color(0xFF94A3B8), emerald, cardBg, borderCol, if (configured) Color(0xFFE2E8F0) else Color(0xFF94A3B8)) { onSelectPreferredEngine(engine) }
                    }
                }
            }
        }

        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
            if (messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Try asking:", color = Color(0xFFE2E8F0), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            STARTER_PROMPTS.forEach { prompt ->
                                Box(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(999.dp)).clickable { submitQuestion(prompt) }.padding(horizontal = 10.dp, vertical = 6.dp)) {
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
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bubbleBg).border(1.dp, bubbleBorder, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (msg.isUser) "You" else (msg.engineLabel ?: "AI Assistant"), color = if (msg.isUser) emerald else Color(0xFFE2E8F0), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { copyAiText(context, msg.text, "Citigen AI message") }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy message", tint = Color(0xFFE2E8F0), modifier = Modifier.size(15.dp))
                        }
                        if (!msg.isUser) {
                            IconButton(onClick = {
                                val prevQ = messages.getOrNull(index - 1)?.takeIf { it.isUser }?.text
                                val label = msg.engineLabel ?: activeEngineLabel
                                noteDraft = Triple((prevQ ?: msg.text).take(60), if (prevQ != null) "Q: $prevQ\n\nA ($label):\n${msg.text}" else msg.text, label)
                            }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.BookmarkAdd, contentDescription = "Save note", tint = emerald, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    SelectionContainer { Text(msg.text, color = Color.White, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            if (isSending) {
                item(key = "thinking") {
                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cardBg).border(1.dp, borderCol, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = emerald, strokeWidth = 2.dp)
                        Text("Thinking…", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        AiComposerBar(query = query, onQueryChange = { query = it }, isSending = isSending, emerald = emerald, cardBg = cardBg, onSend = { submitQuestion() })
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

@Composable
private fun AiProviderPill(
    label: String, selected: Boolean, dotColor: Color?, accent: Color, cardBg: Color, borderCol: Color, textColor: Color, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = if (selected) accent.copy(alpha = 0.28f) else cardBg,
        contentColor = if (selected) Color.White else textColor,
        border = BorderStroke(1.dp, if (selected) accent else borderCol),
        modifier = Modifier.heightIn(min = 28.dp).clip(shape).clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            if (dotColor != null) Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AiComposerBar(
    query: String, onQueryChange: (String) -> Unit, isSending: Boolean, emerald: Color, cardBg: Color, onSend: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(14.dp))
            .background(cardBg).border(1.dp, emerald.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.weight(1f).padding(vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Ask a question…", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = query, onValueChange = onQueryChange, singleLine = false, maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                cursorBrush = SolidColor(emerald),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VoiceMicButton(onTranscript = { spoken -> onQueryChange(if (query.isBlank()) spoken else "$query $spoken") })
        Box(
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                .background(if (query.isNotBlank() && !isSending) emerald else emerald.copy(alpha = 0.30f))
                .clickable(enabled = query.isNotBlank() && !isSending, onClick = onSend),
            contentAlignment = Alignment.Center,
        ) {
            if (isSending) CircularProgressIndicator(modifier = Modifier.size(17.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}
