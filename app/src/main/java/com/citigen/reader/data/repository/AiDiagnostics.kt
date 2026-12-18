package com.citigen.reader.data.repository

import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException

data class TinyModelTestStep(
    val label: String,
    val passed: Boolean,
    val reply: String,
)

data class TinyModelTestResult(
    val steps: List<TinyModelTestStep>,
    val elapsedMs: Long,
    val engine: String = "",
) {
    val passed: Boolean get() = steps.isNotEmpty() && steps.all { it.passed }
}

/**
 * Connection and local-model checks used by the AI settings screen. They live
 * outside the reading companion so its repository stays focused on documents.
 */
object AiDiagnostics {

    private val OK_TEST_REGEX = Regex("""\bok\b""")

    private fun Throwable.isCancellation(): Boolean =
        this is CancellationException ||
            generateSequence(cause) { it.cause }.any { it is CancellationException }

    suspend fun testConnection(config: AiRoutingConfig): Result<String> = runCatching {
        val engine = AiProviderRouter.resolveChatEngine(config)
        require(engine != ActiveAiEngine.NONE) {
            "No AI API key configured. Add a free Gemini, Groq, or Cloudflare AI key in Settings."
        }
        val completion = AiProviderRouter.generateCompletion(
            config = config,
            systemPrompt = "You are a connectivity test. Reply with exactly: OK",
            userMessage = "Test",
        ).getOrThrow()
        completion.takeIf { it.isNotBlank() }
            ?: error("The AI service returned an empty response.")
    }

    /**
     * Tests any provider configured in Settings (OpenAI, Gemini, Claude, DeepSeek,
     * OpenRouter, OpenAI-compatible, Groq, Cloudflare Workers AI, Ollama, or TinyModel)
     * directly with latency measurement.
     */
    suspend fun testSettingsProvider(
        ai: AiSettings,
        translation: TranslationSettings,
    ): Result<String> = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        when (ai.provider) {
            AiProvider.TINY_MODEL -> {
                testTinyModel(ai.localModelPath).map {
                    val elapsed = System.currentTimeMillis() - started
                    "Offline TinyModel OK (${elapsed} ms)"
                }
            }
            AiProvider.GEMINI -> AiProviderRouter.testProvider(
                ActiveAiEngine.GEMINI,
                routingConfigFrom(ai, translation),
            )
            AiProvider.OPENROUTER -> AiProviderRouter.testProvider(
                ActiveAiEngine.OPENROUTER,
                routingConfigFrom(ai, translation),
            )
            AiProvider.GROQ -> AiProviderRouter.testProvider(
                ActiveAiEngine.GROQ,
                routingConfigFrom(ai, translation),
            )
            AiProvider.CLOUDFLARE_WORKERS_AI -> AiProviderRouter.testProvider(
                ActiveAiEngine.CLOUDFLARE,
                routingConfigFrom(ai, translation),
            )
            AiProvider.NVIDIA_NIM -> AiProviderRouter.testProvider(
                ActiveAiEngine.NVIDIA_NIM,
                routingConfigFrom(ai, translation),
            )
            AiProvider.KILO_FREE -> AiProviderRouter.testProvider(
                ActiveAiEngine.KILO_FREE,
                routingConfigFrom(ai, translation),
            )
            AiProvider.CLAUDE -> runCatching {
                val key = ai.apiKey.trim()
                require(key.isNotBlank()) { "Enter your Claude API key first." }
                val model = ai.model.trim().ifBlank { "claude-3-5-haiku-latest" }
                val body = org.json.JSONObject().apply {
                    put("model", model)
                    put("max_tokens", 16)
                    put(
                        "messages",
                        org.json.JSONArray().put(
                            org.json.JSONObject()
                                .put("role", "user")
                                .put("content", "Reply with the single word OK."),
                        ),
                    )
                }.toString()
                val raw = com.citigen.reader.data.publicbooks.PublicBookHttp.postJson(
                    url = "https://api.anthropic.com/v1/messages",
                    body = body,
                    headers = mapOf(
                        "x-api-key" to key,
                        "anthropic-version" to "2023-06-01",
                        "Accept" to "application/json",
                    ),
                )
                val text = org.json.JSONObject(raw)
                    .optJSONArray("content")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    .orEmpty()
                require(text.isNotBlank()) { "Claude returned an empty response." }
                val elapsed = System.currentTimeMillis() - started
                "Connected (${elapsed} ms): ${text.take(40)}"
            }
            AiProvider.OPENAI,
            AiProvider.DEEPSEEK,
            AiProvider.OPENAI_COMPATIBLE,
            AiProvider.OLLAMA,
            -> runCatching {
                val base = ai.baseUrl.trim().trimEnd('/')
                require(base.isNotBlank()) { "Enter the provider Base URL first." }
                val key = ai.apiKey.trim()
                if (ai.provider != AiProvider.OLLAMA) {
                    require(key.isNotBlank()) { "Enter your API key first." }
                }
                val endpoint = when {
                    base.endsWith("/chat/completions") -> base
                    ai.provider == AiProvider.OLLAMA && !base.endsWith("/v1") -> "$base/v1/chat/completions"
                    else -> "$base/chat/completions"
                }
                val model = ai.model.trim().ifBlank {
                    when (ai.provider) {
                        AiProvider.DEEPSEEK -> "deepseek-chat"
                        AiProvider.OLLAMA -> "llama3.1"
                        else -> "gpt-4o-mini"
                    }
                }
                val payload = org.json.JSONObject().apply {
                    put("model", model)
                    put(
                        "messages",
                        org.json.JSONArray().put(
                            org.json.JSONObject()
                                .put("role", "user")
                                .put("content", "Reply with the single word OK."),
                        ),
                    )
                    put("max_tokens", 16)
                }.toString()
                val headers = buildMap {
                    if (key.isNotBlank()) put("Authorization", "Bearer $key")
                    put("Accept", "application/json")
                }
                val raw = com.citigen.reader.data.publicbooks.PublicBookHttp.postJson(
                    url = endpoint,
                    body = payload,
                    headers = headers,
                )
                val reply = org.json.JSONObject(raw)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
                require(reply.isNotBlank()) { "Provider returned an empty response." }
                val elapsed = System.currentTimeMillis() - started
                "Connected (${elapsed} ms): ${reply.take(40)}"
            }
        }
    }

    /** Checks basic HTTPS/DNS reachability independently of provider settings. */
    suspend fun checkNetwork(): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            listOf(
                "https://www.google.com",
                "https://generativelanguage.googleapis.com/v1beta/openai/models",
            ).joinToString("\n") { url -> probeUrl(url) }
        }
    }

    /**
     * Real offline proof for a TinyModel: load the local file and make it perform
     * two short verifiable tasks. No network call is made.
     */
    suspend fun testTinyModel(modelPath: String): Result<TinyModelTestResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(File(modelPath).isFile) {
                    "The selected TinyModel file is missing. Download it again in Settings."
                }
                val startedAt = System.nanoTime()
                val testSystem = "You are an offline assistant. Follow the user's instruction exactly."
                val steps = listOf(
                    runTinyModelTestStep(
                        modelPath = modelPath,
                        system = testSystem,
                        label = "Instruction",
                        prompt = "Reply with exactly: OK",
                    ) { reply -> OK_TEST_REGEX.containsMatchIn(reply.lowercase()) },
                    runTinyModelTestStep(
                        modelPath = modelPath,
                        system = testSystem,
                        label = "Translation",
                        prompt = "Translate this into French. Reply with only the translation: Good morning",
                    ) { reply ->
                        val lower = reply.lowercase()
                        lower.contains("bonjour") || lower.contains("bon matin")
                    },
                )
                val result = TinyModelTestResult(
                    steps = steps,
                    elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L),
                    engine = TinyModelEngine.describe(),
                )
                if (!result.passed) {
                    CitigenApp.instanceOrNull()?.let { app ->
                        CrashLogger.noteAiError(
                            app.applicationContext,
                            "TINY_MODEL test model",
                            IllegalStateException(
                                steps.filterNot { it.passed }
                                    .joinToString("; ") { "${it.label}: ${it.reply.take(120)}" },
                            ),
                        )
                    }
                }
                result
            }.onFailure { error ->
                if (!error.isCancellation()) {
                    CitigenApp.instanceOrNull()?.let { app ->
                        CrashLogger.noteAiError(app.applicationContext, "TINY_MODEL test model", error)
                    }
                }
            }
        }

    private suspend fun runTinyModelTestStep(
        modelPath: String,
        system: String,
        label: String,
        prompt: String,
        passed: (String) -> Boolean,
    ): TinyModelTestStep {
        val reply = TinyModelEngine.complete(
            modelPath = modelPath,
            system = system,
            user = prompt,
            maxOutputTokens = TinyModelEngine.TEST_MAX_OUTPUT_TOKENS,
        ).trim()
        return TinyModelTestStep(label = label, passed = passed(reply), reply = reply)
    }

    private fun probeUrl(url: String): String = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = true
            val code = connection.responseCode
            "$url → HTTP $code"
        } finally {
            connection.disconnect()
        }
    }.getOrElse { error -> "$url → ${error.javaClass.simpleName}: ${error.message.orEmpty()}" }
}
