package com.citigen.reader.data.repository

import android.app.ActivityManager
import android.content.Context
import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException

/**
 * Application-scoped owner of the LiteRT-LM engine. Model loading, inference,
 * cancellation and close all happen on one background thread because the
 * native LiteRT objects are not thread-safe.
 *
 * The load path follows the safeguards used by vengateshk18/TinyModels:
 * one process-wide engine, an explicit context budget, a memory headroom
 * check, a GPU → CPU fallback, and an atomic swap that keeps the old engine
 * alive until the new one has initialized.
 *
 * Chat keeps one live [Conversation] per book/chapter. That is the important
 * difference from a one-shot completion: LiteRT caches the prefill in the
 * conversation, so follow-up questions do not re-read the whole book context.
 */
object TinyModelEngine {
    const val CHAT_MAX_OUTPUT_TOKENS = 512
    const val TEST_MAX_OUTPUT_TOKENS = 256

    private const val DEFAULT_CONTEXT_TOKENS = 2_048
    private const val DEFAULT_MAX_OUTPUT_TOKENS = 1_024
    private const val CHARS_PER_TOKEN = 4
    private const val GENERATION_HEADROOM_RATIO = 0.25
    private const val CHAT_KV_HIGH_WATER_RATIO = 0.82
    private const val MIN_FREE_BYTES = 400L * 1024L * 1024L
    private const val MODEL_MEMORY_MULTIPLIER = 1.25

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "citigen-litert-lm").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()

    private var engine: Engine? = null
    private var loadedPath: String? = null
    private var loadedContextTokens: Int? = null
    @Volatile private var loadedBackendLabel: String? = null
    private var activeConversation: Conversation? = null
    private var activeChatKey: String? = null
    private var activeTemplateIndex: Int = -1
    @Volatile private var lastTemplateLabel: String? = null

    private data class TemplateCandidate(val label: String, val value: String?)

    /**
     * One-shot completion. Used by translation, summaries and model tests.
     * A live chat session is closed first so only one KV cache is resident.
     */
    suspend fun complete(
        modelPath: String,
        system: String,
        user: String,
        maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    ): String = withContext(dispatcher) {
        mutex.withLock {
            val model = validateModel(modelPath)
            closeActiveConversationLocked()
            val contextTokens = detectContextTokens(model)
            val (effectiveSystem, effectiveUser) = fitPrompt(system, user, contextTokens)
            try {
                val activeEngine = ensureEngineLocked(model, contextTokens)
                val templates = chatTemplatesFor(model)
                var lastFailure: Throwable? = null
                for (candidate in templates) {
                    val conversation = activeEngine.createConversation(
                        conversationConfig(effectiveSystem, candidate.value, maxOutputTokens),
                    )
                    try {
                        val reply = collectReply(conversation, effectiveUser, maxOutputTokens)
                        lastTemplateLabel = candidate.label
                        return@withLock reply
                    } catch (error: CancellationException) {
                        runCatching { conversation.cancelProcess() }
                        throw error
                    } catch (error: Throwable) {
                        val hasAnother = candidate !== templates.last()
                        if (hasAnother && isRetryable(error)) {
                            lastFailure = error
                            continue
                        }
                        throw error
                    } finally {
                        conversation.closeQuietly("TinyModel conversation")
                    }
                }
                throw lastFailure ?: IllegalStateException("No usable TinyModel chat template")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw friendlyError(error)
            }
        }
    }

    /**
     * Persistent conversation for the AI assistant. [sessionKey] must identify
     * the book and chapter; changing it discards the old KV cache and starts a
     * fresh conversation with the latest book context.
     */
    suspend fun chat(
        modelPath: String,
        sessionKey: String,
        system: String,
        user: String,
        maxOutputTokens: Int = CHAT_MAX_OUTPUT_TOKENS,
    ): String = withContext(dispatcher) {
        mutex.withLock {
            val model = validateModel(modelPath)
            val contextTokens = detectContextTokens(model)
            val (effectiveSystem, effectiveUser) = fitPrompt(system, user, contextTokens)
            val targetKey = listOf(model.absolutePath, sessionKey, contextTokens).joinToString("|")
            try {
                val activeEngine = ensureEngineLocked(model, contextTokens)
                val templates = chatTemplatesFor(model)

                val reusable = activeConversation
                var failedTemplateIndex = -1
                if (
                    activeChatKey == targetKey &&
                    reusable != null &&
                    reusable.isAlive &&
                    reusable.contextUsage(contextTokens) < CHAT_KV_HIGH_WATER_RATIO
                ) {
                    try {
                        val reply = collectReply(reusable, effectiveUser, maxOutputTokens)
                        lastTemplateLabel = templates.getOrNull(activeTemplateIndex)?.label
                            ?: lastTemplateLabel
                        return@withLock reply
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        if (!isRetryable(error)) throw error
                        failedTemplateIndex = activeTemplateIndex
                        closeActiveConversationLocked()
                    }
                } else {
                    closeActiveConversationLocked()
                }

                var lastFailure: Throwable? = null
                val firstIndex = (failedTemplateIndex + 1).coerceAtLeast(0)
                for (index in firstIndex until templates.size) {
                    val candidate = templates[index]
                    val conversation = activeEngine.createConversation(
                        conversationConfig(effectiveSystem, candidate.value, maxOutputTokens),
                    )
                    try {
                        val reply = collectReply(conversation, effectiveUser, maxOutputTokens)
                        activeConversation = conversation
                        activeChatKey = targetKey
                        activeTemplateIndex = index
                        lastTemplateLabel = candidate.label
                        return@withLock reply
                    } catch (error: CancellationException) {
                        runCatching { conversation.cancelProcess() }
                        conversation.closeQuietly("TinyModel chat conversation")
                        throw error
                    } catch (error: Throwable) {
                        conversation.closeQuietly("TinyModel chat conversation")
                        val hasAnother = index < templates.lastIndex
                        if (hasAnother && isRetryable(error)) {
                            lastFailure = error
                            continue
                        }
                        throw error
                    }
                }
                throw lastFailure ?: IllegalStateException("No usable TinyModel chat template")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw friendlyError(error)
            }
        }
    }

    /** Lets the repository avoid resending the stored history on every turn. */
    suspend fun hasChatSession(sessionKey: String): Boolean = withContext(dispatcher) {
        mutex.withLock {
            activeConversation?.isAlive == true && activeChatKey?.endsWith("|$sessionKey|${detectContextTokens(File(loadedPath.orEmpty()))}") == true
        }
    }

    /** Called when the user clears AI history or changes the selected model. */
    suspend fun invalidateChatSessions() = withContext(dispatcher) {
        mutex.withLock { closeActiveConversationLocked() }
    }

    private fun validateModel(modelPath: String): File {
        val model = File(modelPath)
        require(model.isFile && model.length() > 0L) {
            "The selected TinyModel is missing or empty. Download it again in Settings → AI assistant."
        }
        return model
    }

    private fun ensureEngineLocked(model: File, contextTokens: Int): Engine {
        val current = engine
        if (current != null && loadedPath == model.absolutePath && loadedContextTokens == contextTokens) {
            return current
        }
        // Memory was already checked when this exact model was loaded. Checking
        // it on every turn adds latency and can reject an already-resident model.
        ensureMemoryHeadroom(model)
        closeActiveConversationLocked()
        val created = createEngine(model, contextTokens)
        val previous = engine
        engine = created
        loadedPath = model.absolutePath
        loadedContextTokens = contextTokens
        previous?.closeQuietly("previous TinyModel engine")
        return created
    }

    private fun createEngine(model: File, contextTokens: Int): Engine {
        val cacheDir = CitigenApp.instanceOrNull()?.cacheDir?.path
            ?: System.getProperty("java.io.tmpdir")
        var lastFailure: Throwable? = null
        for (backend in preferredBackends()) {
            try {
                val created = Engine(
                    EngineConfig(
                        modelPath = model.absolutePath,
                        backend = backend,
                        maxNumTokens = contextTokens,
                        cacheDir = cacheDir,
                    ),
                )
                // Publish only after initialize succeeds: closing a partially
                // initialized native engine can itself throw.
                created.initialize()
                loadedBackendLabel = when (backend.name) {
                    "CPU" -> "CPU"
                    "GPU" -> "GPU"
                    else -> backend.name
                }
                return created
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastFailure = error
            }
        }
        throw IllegalStateException(
            "TinyModel could not load on GPU or CPU: ${lastFailure?.message ?: "unknown native error"}",
            lastFailure,
        )
    }

    /** Mirrors TinyModels' AUTO default: try GPU, fall back to CPU. */
    private fun preferredBackends(): List<Backend> = buildList {
        runCatching { Backend.GPU() }.onSuccess { add(it) }
        runCatching { Backend.CPU() }.onSuccess { add(it) }
        if (isEmpty()) add(Backend.CPU())
    }

    private fun conversationConfig(
        system: String,
        chatTemplate: String?,
        maxOutputTokens: Int,
    ): ConversationConfig = ConversationConfig(
        systemInstruction = Contents.of(Content.Text(system)),
        samplerConfig = SamplerConfig(
            topK = 20,
            topP = 0.9,
            temperature = 0.2,
        ),
        // Keeps reasoning models such as Qwen3/DeepSeek from spending their
        // answer on a hidden <think> block.
        thinkingConfig = ThinkingConfig(enableThinking = false),
        maxOutputToken = maxOutputTokens,
        chatTemplate = chatTemplate,
    )

    private suspend fun collectReply(
        conversation: Conversation,
        user: String,
        maxOutputTokens: Int,
    ): String {
        val reply = StringBuilder()
        conversation.sendMessageAsync(user, maxOutputToken = maxOutputTokens).collect { message ->
            // LiteRT-LM 0.18 emits typed content parts. Do not append
            // Message.toString(): that includes JSON/metadata, not just text.
            val delta = message.contents.contents
                .filterIsInstance<Content.Text>()
                .joinToString(separator = "") { it.text }
            reply.append(delta)
        }
        val text = stripThinking(reply.toString())
        require(text.isNotBlank()) { "The local model returned an empty answer." }
        return text
    }

    private fun Conversation.contextUsage(contextTokens: Int): Float =
        runCatching { getTokenCount().toFloat() / contextTokens.coerceAtLeast(1) }
            .getOrDefault(0f)
            .coerceIn(0f, 1f)

    private fun stripThinking(text: String): String {
        var cleaned = THINK_BLOCK.replace(text, "")
        val openIndex = cleaned.indexOf("<think>")
        if (openIndex >= 0) cleaned = cleaned.substring(0, openIndex)
        return cleaned.trim()
    }

    /**
     * Community Qwen3 bundles often ship a template written for the old
     * string-content API; LiteRT 0.18 passes a list of typed parts. The
     * fallbacks below never use `+` on template content, which avoids the
     * native `string + sequence` error reported by the model.
     */
    private fun chatTemplatesFor(model: File): List<TemplateCandidate> {
        val name = model.name.lowercase()
        return when {
            "qwen3" in name -> listOf(
                TemplateCandidate("ChatML fallback", SIMPLE_CHAT_TEMPLATE),
                TemplateCandidate("Qwen3 template", QWEN3_CHAT_TEMPLATE),
            )
            "deepseek" in name -> listOf(
                TemplateCandidate("bundled template", null),
                TemplateCandidate("DeepSeek-R1 fallback", DEEPSEEK_SAFE_TEMPLATE),
            )
            else -> listOf(
                TemplateCandidate("bundled template", null),
                TemplateCandidate("ChatML fallback", SIMPLE_CHAT_TEMPLATE),
            )
        }
    }

    private fun isRetryable(error: Throwable): Boolean {
        val message = generateSequence(error) { it.cause }
            .joinToString(" ") { it.message.orEmpty() }
        return message.contains("template", ignoreCase = true) ||
            message.contains("jinja", ignoreCase = true) ||
            message.contains("minja", ignoreCase = true) ||
            message.contains("unsupported types", ignoreCase = true) ||
            message.contains("empty answer", ignoreCase = true)
    }

    private fun friendlyError(error: Throwable): Throwable {
        if (error is IllegalArgumentException || error is IllegalStateException) return error
        val detail = error.message?.takeIf { it.isNotBlank() }
            ?: error::class.simpleName
            ?: "unknown native error"
        return IllegalStateException("TinyModel could not answer: $detail", error)
    }

    /** Context is encoded in community file names (e.g. `_ekv4096`). */
    private fun detectContextTokens(model: File): Int =
        CONTEXT_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(model.name)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
                ?.takeIf { it in 256..131_072 }
        } ?: DEFAULT_CONTEXT_TOKENS

    /** Leaves a quarter of the context for generation, like TinyModels does. */
    private fun fitPrompt(
        system: String,
        user: String,
        contextTokens: Int,
    ): Pair<String, String> {
        val budgetChars = (contextTokens * (1.0 - GENERATION_HEADROOM_RATIO) * CHARS_PER_TOKEN)
            .toInt()
            .coerceAtLeast(1_024)
        if (system.length + user.length <= budgetChars) return system to user
        val systemChars = system.length.coerceAtMost(budgetChars / 2)
        val userChars = (budgetChars - systemChars).coerceAtLeast(512)
        return system.take(systemChars) to user.takeLast(userChars)
    }

    /** Fails early with a clear message instead of letting native code exhaust RAM. */
    private fun ensureMemoryHeadroom(model: File) {
        val context = CitigenApp.instanceOrNull()?.applicationContext ?: return
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val required = (model.length().toDouble() * MODEL_MEMORY_MULTIPLIER).toLong()
        val freeAfterLoad = info.availMem - required
        if (info.lowMemory || freeAfterLoad < MIN_FREE_BYTES) {
            throw IllegalStateException(
                "Not enough free memory to load this model " +
                    "(need about ${required / (1024 * 1024)} MB plus ${
                        MIN_FREE_BYTES / (1024 * 1024)
                    } MB free; available ${info.availMem / (1024 * 1024)} MB). " +
                    "Close other apps and try again."
            )
        }
    }

    /** Short runtime description shown by the Test model action and diagnostics. */
    fun describe(): String {
        val path = loadedPath ?: return "No TinyModel engine is loaded yet"
        val model = File(path)
        return "${loadedBackendLabel ?: "CPU"} engine · ${detectContextTokens(model)} context tokens · " +
            "template=${lastTemplateLabel ?: "bundled"} · " +
            "chat=${if (activeChatKey != null) "live" else "idle"}"
    }

    suspend fun release() = withContext(dispatcher) {
        mutex.withLock { releaseLocked() }
    }

    private fun releaseLocked() {
        closeActiveConversationLocked()
        engine?.closeQuietly("TinyModel engine")
        engine = null
        loadedPath = null
        loadedContextTokens = null
        loadedBackendLabel = null
        lastTemplateLabel = null
    }

    private fun closeActiveConversationLocked() {
        activeConversation?.closeQuietly("TinyModel chat conversation")
        activeConversation = null
        activeChatKey = null
        activeTemplateIndex = -1
    }

    private fun Engine.closeQuietly(label: String) {
        runCatching { close() }.onFailure { error ->
            CitigenApp.instanceOrNull()?.let { app ->
                CrashLogger.noteAiError(app.applicationContext, "Closing $label", error)
            }
        }
    }

    private fun Conversation.closeQuietly(label: String) {
        runCatching { close() }.onFailure { error ->
            CitigenApp.instanceOrNull()?.let { app ->
                CrashLogger.noteAiError(app.applicationContext, "Closing $label", error)
            }
        }
    }

    private val CONTEXT_PATTERNS = listOf(
        Regex("""(?:^|[_\-.])ekv(\d{3,6})(?:[_\-.]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[_\-.])ctx(\d{3,6})(?:[_\-.]|$)""", RegexOption.IGNORE_CASE),
    )

    val THINK_BLOCK = Regex("""<think>.*?</think>""", RegexOption.DOT_MATCHES_ALL)

    /**
     * No `+` operators: every fragment is emitted separately so a native
     * Jinja implementation cannot concatenate a string with a content list.
     */
    val SIMPLE_CHAT_TEMPLATE = """
        {%- macro text_of(content) -%}
            {%- if content is string -%}
                {{- content -}}
            {%- else -%}
                {%- for item in content -%}
                    {%- if item['type'] == 'text' -%}{{- item['text'] -}}{%- endif -%}
                {%- endfor -%}
            {%- endif -%}
        {%- endmacro -%}
        {%- set start = messages[1:] if messages and messages[0]['role'] == 'system' else messages -%}
        {%- if messages and messages[0]['role'] == 'system' -%}
            {{- '<|im_start|>system' -}}
            {{- '\n' -}}
            {{- text_of(messages[0]['content']) -}}
            {{- '<|im_end|>' -}}
            {{- '\n' -}}
        {%- endif -%}
        {%- for message in start -%}
            {{- '<|im_start|>' -}}
            {{- message['role'] -}}
            {{- '\n' -}}
            {{- text_of(message['content']) -}}
            {{- '<|im_end|>' -}}
            {{- '\n' -}}
        {%- endfor -%}
        {%- if add_generation_prompt -%}
            {{- '<|im_start|>assistant' -}}
            {{- '\n' -}}
            {{- '<think>\n\n</think>\n\n' -}}
        {%- endif -%}
    """.trimIndent()

    val QWEN3_CHAT_TEMPLATE = """
        {%- macro format_content(content) -%}
            {%- if content is string -%}
                {{- content -}}
            {%- else -%}
                {%- for item in content -%}
                    {%- if item['type'] == 'text' -%}
                        {{- item['text'] -}}
                    {%- elif item['type'] == 'tool_response' -%}
                        {%- if item['response'] is mapping or item['response'] is sequence -%}
                            {{- item['response'] | tojson -}}
                        {%- else -%}
                            {{- item['response'] | string -}}
                        {%- endif -%}
                    {%- endif -%}
                {%- endfor -%}
            {%- endif -%}
        {%- endmacro -%}
        {%- set loop_messages = messages[1:] if messages and messages[0]['role'] == 'system' else messages -%}
        {%- if messages and messages[0]['role'] == 'system' -%}
            {{- '<|im_start|>system' -}}
            {{- '\n' -}}
            {{- format_content(messages[0]['content']) -}}
            {{- '<|im_end|>' -}}
            {{- '\n' -}}
        {%- endif -%}
        {%- for message in loop_messages -%}
            {%- set content = format_content(message['content']) -%}
            {%- if message['role'] == 'user' or message['role'] == 'system' -%}
                {{- '<|im_start|>' -}}
                {{- message['role'] -}}
                {{- '\n' -}}
                {{- content -}}
                {{- '<|im_end|>' -}}
                {{- '\n' -}}
            {%- elif message['role'] == 'assistant' -%}
                {{- '<|im_start|>assistant' -}}
                {{- '\n' -}}
                {{- content -}}
                {{- '<|im_end|>' -}}
                {{- '\n' -}}
            {%- endif -%}
        {%- endfor -%}
        {%- if add_generation_prompt -%}
            {{- '<|im_start|>assistant' -}}
            {{- '\n' -}}
            {{- '<think>\n\n</think>\n\n' -}}
        {%- endif -%}
    """.trimIndent()

    val DEEPSEEK_SAFE_TEMPLATE = """
        {%- macro text_of(content) -%}
            {%- if content is string -%}
                {{- content -}}
            {%- else -%}
                {%- for item in content -%}
                    {%- if item['type'] == 'text' -%}{{- item['text'] -}}{%- endif -%}
                {%- endfor -%}
            {%- endif -%}
        {%- endmacro -%}
        {%- set system_text = '' -%}
        {%- if messages and messages[0]['role'] == 'system' -%}
            {%- set system_text = text_of(messages[0]['content']) -%}
        {%- endif -%}
        {{- '<｜begin▁of▁sentence｜>' -}}
        {{- system_text -}}
        {%- for message in messages -%}
            {%- if message['role'] == 'user' -%}
                {{- '<｜User｜>' -}}
                {{- text_of(message['content']) -}}
            {%- elif message['role'] == 'assistant' -%}
                {{- '<｜Assistant｜>' -}}
                {{- text_of(message['content']) -}}
                {{- '<｜end▁of▁sentence｜>' -}}
            {%- endif -%}
        {%- endfor -%}
        {%- if add_generation_prompt -%}
            {{- '<｜Assistant｜>' -}}
            {{- '<think>\n\n</think>\n\n' -}}
        {%- endif -%}
    """.trimIndent()
}
