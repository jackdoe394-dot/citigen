package com.citigen.reader.ui.ai

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

data class StandaloneAiSessionState(
    val query: String = "",
    val messages: List<GeneralAiChatMessage> = emptyList(),
    val isSending: Boolean = false,
)

/** Process-scoped + disk-backed state for the standalone AI Assistant tab only. */
object StandaloneAiSessionStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(StandaloneAiSessionState())
    val state: StateFlow<StandaloneAiSessionState> = _state.asStateFlow()
    @Volatile private var initialized = false
    @Volatile private var sessionFile: File? = null

    fun ensureLoaded(context: Context) {
        if (initialized) return
        initialized = true
        val file = File(context.applicationContext.filesDir, "standalone_ai_session.json")
        sessionFile = file
        scope.launch(Dispatchers.IO) {
            val loaded = runCatching { readFromDisk(file) }.getOrNull() ?: return@launch
            _state.update { cur ->
                if (cur.messages.isEmpty() && cur.query.isEmpty()) cur.copy(query = loaded.first, messages = loaded.second) else cur
            }
        }
    }

    fun setQuery(value: String) { _state.update { it.copy(query = value) }; persistAsync() }
    fun clearMessages() { _state.update { it.copy(messages = emptyList()) }; persistAsync() }

    fun submit(
        rawPrompt: String,
        activeEngineLabel: String,
        ask: suspend (String, List<Pair<Boolean, String>>) -> Result<Pair<String, String>>,
    ) {
        val trimmed = rawPrompt.trim()
        val snap = _state.value
        if (trimmed.isEmpty() || snap.isSending) return
        val history = snap.messages.map { it.isUser to it.text }
        _state.update { it.copy(query = "", isSending = true, messages = it.messages + GeneralAiChatMessage(isUser = true, text = trimmed)) }
        persistAsync()
        scope.launch {
            val out = runCatching { ask(trimmed, history) }.fold({ it }, { Result.failure(it) })
            val reply = out.fold(
                onSuccess = { (eng, txt) -> GeneralAiChatMessage(isUser = false, text = txt, engineLabel = eng.ifBlank { activeEngineLabel }) },
                onFailure = { e -> GeneralAiChatMessage(isUser = false, text = "Error: ${e.message ?: "Unable to reach AI provider."}", engineLabel = activeEngineLabel) },
            )
            _state.update { it.copy(isSending = false, messages = it.messages + reply) }
            persistAsync()
        }
    }

    private fun persistAsync() {
        val file = sessionFile ?: return
        val snap = _state.value
        scope.launch(Dispatchers.IO) {
            runCatching {
                val root = buildJsonObject {
                    put("query", snap.query)
                    put("messages", buildJsonArray {
                        snap.messages.takeLast(80).forEach { m ->
                            add(buildJsonObject {
                                put("id", m.id); put("isUser", m.isUser); put("text", m.text)
                                m.engineLabel?.let { put("engineLabel", it) }
                            })
                        }
                    })
                }
                file.writeText(root.toString())
            }
        }
    }

    private fun readFromDisk(file: File): Pair<String, List<GeneralAiChatMessage>>? {
        if (!file.isFile) return null
        val root = json.parseToJsonElement(file.readText()) as? JsonObject ?: return null
        val q = (root["query"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val msgs = (root["messages"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val txt = (o["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val u = (o["isUser"] as? JsonPrimitive)?.booleanOrNull ?: return@mapNotNull null
            GeneralAiChatMessage(id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: UUID.randomUUID().toString(), isUser = u, text = txt, engineLabel = (o["engineLabel"] as? JsonPrimitive)?.contentOrNull)
        }
        return q to msgs
    }
}
