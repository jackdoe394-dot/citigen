package com.citigen.reader.data.repository

import android.os.SystemClock
import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.data.translation.ChatCompletionHttpException
import com.citigen.reader.data.translation.ChatCompletionRequest
import com.citigen.reader.data.translation.ChatMessage
import com.citigen.reader.data.translation.CloudflareCredentials
import com.citigen.reader.data.translation.OpenAiChatClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class ActiveAiEngine(val displayName: String) {
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter"),
    GROQ("Groq"),
    CLOUDFLARE("Cloudflare AI"),
    NVIDIA_NIM("NVIDIA NIM"),
    KILO_FREE("Kilo Auto Free"),
    TINY_MODEL("Local TinyModel"),
    NONE("Not Configured"),
}

data class AiRoutingConfig(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    val openRouterApiKey: String = "",
    val openRouterModel: String = "openrouter/free",
    val groqApiKey: String = "",
    val groqModel: String = "openai/gpt-oss-120b",
    val cloudflareAccountId: String = "",
    val cloudflareApiToken: String = "",
    val cloudflareModel: String = "@cf/zai-org/glm-4.7-flash",
    val nvidiaApiKey: String = "",
    val nvidiaModel: String = "nvidia/nemotron-3-ultra-550b-a55b",
    val kiloFallbackEnabled: Boolean = true,
    val tavilyApiKey: String = "",
    val localModelPath: String = "",
    val localModelLabel: String = "",
    val preferredEngine: ActiveAiEngine? = null,
)

fun routingConfigFrom(
    ai: AiSettings,
    translation: TranslationSettings,
): AiRoutingConfig = mergeRoutingConfig(ai, translation, stored = null)

fun mergeRoutingConfig(
    ai: AiSettings,
    translation: TranslationSettings,
    stored: AiRoutingConfig?,
): AiRoutingConfig {
    val active = ai.provider
    val defaults = AiRoutingConfig()

    fun keyFor(provider: AiProvider, storedVal: String, translationVal: String): String = listOf(
        storedVal,
        if (active == provider) ai.apiKey else "",
        ai.providerKeys[provider.name].orEmpty(),
        translationVal,
    ).firstOrNull { it.isNotBlank() }.orEmpty().trim()

    fun modelFor(provider: AiProvider, storedVal: String, translationVal: String, fallback: String): String {
        val raw = listOf(
            if (active == provider) ai.model else "",
            translationVal,
            storedVal,
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        return sanitizeModelId(raw, fallback)
    }

    return AiRoutingConfig(
        geminiApiKey = keyFor(AiProvider.GEMINI, stored?.geminiApiKey.orEmpty(), translation.geminiKey),
        geminiModel = modelFor(AiProvider.GEMINI, stored?.geminiModel.orEmpty(), translation.geminiModel, defaults.geminiModel),
        openRouterApiKey = keyFor(AiProvider.OPENROUTER, stored?.openRouterApiKey.orEmpty(), ""),
        openRouterModel = modelFor(AiProvider.OPENROUTER, stored?.openRouterModel.orEmpty(), "", defaults.openRouterModel),
        groqApiKey = keyFor(AiProvider.GROQ, stored?.groqApiKey.orEmpty(), translation.groqKey),
        groqModel = modelFor(AiProvider.GROQ, stored?.groqModel.orEmpty(), translation.groqModel, defaults.groqModel),
        cloudflareAccountId = listOf(
            stored?.cloudflareAccountId.orEmpty(),
            translation.cloudflareAccountId,
        ).firstOrNull { it.isNotBlank() }.orEmpty().trim(),
        cloudflareApiToken = keyFor(AiProvider.CLOUDFLARE_WORKERS_AI, stored?.cloudflareApiToken.orEmpty(), translation.cloudflareToken),
        cloudflareModel = modelFor(AiProvider.CLOUDFLARE_WORKERS_AI, stored?.cloudflareModel.orEmpty(), translation.cloudflareModel, defaults.cloudflareModel),
        nvidiaApiKey = keyFor(AiProvider.NVIDIA_NIM, stored?.nvidiaApiKey.orEmpty(), ""),
        nvidiaModel = modelFor(AiProvider.NVIDIA_NIM, stored?.nvidiaModel.orEmpty(), "", defaults.nvidiaModel),
        kiloFallbackEnabled = stored?.kiloFallbackEnabled ?: defaults.kiloFallbackEnabled,
        tavilyApiKey = stored?.tavilyApiKey.orEmpty().trim(),
        localModelPath = ai.localModelPath.trim().ifBlank { stored?.localModelPath.orEmpty().trim() },
        localModelLabel = ai.model.trim().ifBlank { stored?.localModelLabel.orEmpty().trim() },
        preferredEngine = if (stored != null) stored.preferredEngine else when (active) {
            AiProvider.GEMINI -> ActiveAiEngine.GEMINI
            AiProvider.OPENROUTER -> ActiveAiEngine.OPENROUTER
            AiProvider.GROQ -> ActiveAiEngine.GROQ
            AiProvider.CLOUDFLARE_WORKERS_AI -> ActiveAiEngine.CLOUDFLARE
            AiProvider.NVIDIA_NIM -> ActiveAiEngine.NVIDIA_NIM
            AiProvider.KILO_FREE -> ActiveAiEngine.KILO_FREE
            AiProvider.TINY_MODEL -> ActiveAiEngine.TINY_MODEL
            else -> null
        },
    )
}

internal fun sanitizeModelId(raw: String, fallback: String): String {
    if (raw.contains('\n') || raw.contains('\r')) return fallback
    val token = raw.trim()
    return token.takeIf { it.isNotEmpty() && !it.contains(' ') && !it.contains('\t') } ?: fallback
}

object AiProviderRouter {

    private val HTTP_CODE_REGEX = Regex("""\bHTTP\s+(\d{3})\b""", RegexOption.IGNORE_CASE)

    val GROQ_FREE_MODELS = listOf(
        "openai/gpt-oss-120b",
        "qwen/qwen3.8-27b",
        "openai/gpt-oss-20b",
    )

    val GEMINI_FREE_MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemma-3-27b-it",
    )

    val OPENROUTER_FREE_MODELS = listOf(
        "openrouter/free",
        "google/gemma-4-31b-it:free",
        "nvidia/nemotron-3-ultra-550b-a55b:free",
    )

    val CLOUDFLARE_FREE_MODELS = listOf(
        "@cf/zai-org/glm-4.7-flash",
        "@cf/google/gemma-4-26b-a4b-it",
        "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
        "@cf/mistralai/mistral-small-3.1-24b-instruct",
        "@cf/meta/llama-3.2-3b-instruct",
    )

    val NVIDIA_FREE_MODELS = listOf(
        "nvidia/nemotron-3-ultra-550b-a55b",
        "deepseek-ai/deepseek-v4.1-flash",
        "moonshotai/kimi-k3.1-pro",
        "nvidia/nemotron-3.5-lightning-30b-a3b",
    )

    fun resolveChatEngine(config: AiRoutingConfig): ActiveAiEngine {
        config.preferredEngine?.let { chosen -> if (isConfigured(chosen, config)) return chosen }
        return when {
            config.geminiApiKey.isNotBlank() -> ActiveAiEngine.GEMINI
            config.nvidiaApiKey.isNotBlank() -> ActiveAiEngine.NVIDIA_NIM
            config.openRouterApiKey.isNotBlank() -> ActiveAiEngine.OPENROUTER
            config.groqApiKey.isNotBlank() -> ActiveAiEngine.GROQ
            config.cloudflareAccountId.isNotBlank() && config.cloudflareApiToken.isNotBlank() -> ActiveAiEngine.CLOUDFLARE
            config.kiloFallbackEnabled -> ActiveAiEngine.KILO_FREE
            else -> ActiveAiEngine.NONE
        }
    }

    fun resolveWholeBookEngine(config: AiRoutingConfig): ActiveAiEngine {
        config.preferredEngine?.let { chosen -> if (isConfigured(chosen, config)) return chosen }
        return when {
            config.nvidiaApiKey.isNotBlank() -> ActiveAiEngine.NVIDIA_NIM
            config.geminiApiKey.isNotBlank() -> ActiveAiEngine.GEMINI
            config.cloudflareAccountId.isNotBlank() && config.cloudflareApiToken.isNotBlank() -> ActiveAiEngine.CLOUDFLARE
            config.groqApiKey.isNotBlank() -> ActiveAiEngine.GROQ
            config.openRouterApiKey.isNotBlank() -> ActiveAiEngine.OPENROUTER
            config.kiloFallbackEnabled -> ActiveAiEngine.KILO_FREE
            else -> ActiveAiEngine.NONE
        }
    }

    fun mapBatchCharBudget(engine: ActiveAiEngine): Int = when (engine) {
        ActiveAiEngine.GEMINI -> 180_000
        ActiveAiEngine.OPENROUTER -> 100_000
        ActiveAiEngine.GROQ -> 14_000
        ActiveAiEngine.CLOUDFLARE -> 20_000
        ActiveAiEngine.NVIDIA_NIM -> 40_000
        ActiveAiEngine.KILO_FREE -> 24_000
        ActiveAiEngine.TINY_MODEL -> 6_000
        ActiveAiEngine.NONE -> 20_000
    }

    fun translationBatchCharBudget(engine: ActiveAiEngine): Int = when (engine) {
        ActiveAiEngine.GEMINI -> 24_000
        ActiveAiEngine.OPENROUTER -> 18_000
        ActiveAiEngine.GROQ -> 8_000
        ActiveAiEngine.CLOUDFLARE -> 12_000
        ActiveAiEngine.NVIDIA_NIM -> 16_000
        ActiveAiEngine.KILO_FREE -> 12_000
        ActiveAiEngine.TINY_MODEL -> 4_000
        ActiveAiEngine.NONE -> 12_000
    }

    fun mapInterBatchDelayMs(engine: ActiveAiEngine): Long = when (engine) {
        ActiveAiEngine.GEMINI -> 500L
        ActiveAiEngine.OPENROUTER -> 1_200L
        ActiveAiEngine.GROQ -> 2_200L
        ActiveAiEngine.CLOUDFLARE -> 1_500L
        ActiveAiEngine.NVIDIA_NIM -> 1_500L
        ActiveAiEngine.KILO_FREE -> 2_000L
        ActiveAiEngine.TINY_MODEL -> 0L
        ActiveAiEngine.NONE -> 0L
    }

    fun isConfigured(engine: ActiveAiEngine, c: AiRoutingConfig): Boolean = when (engine) {
        ActiveAiEngine.GEMINI -> c.geminiApiKey.isNotBlank()
        ActiveAiEngine.OPENROUTER -> c.openRouterApiKey.isNotBlank()
        ActiveAiEngine.GROQ -> c.groqApiKey.isNotBlank()
        ActiveAiEngine.CLOUDFLARE -> c.cloudflareAccountId.isNotBlank() && c.cloudflareApiToken.isNotBlank()
        ActiveAiEngine.NVIDIA_NIM -> c.nvidiaApiKey.isNotBlank()
        ActiveAiEngine.KILO_FREE -> c.kiloFallbackEnabled
        ActiveAiEngine.TINY_MODEL -> c.localModelPath.isNotBlank() && java.io.File(c.localModelPath).isFile
        ActiveAiEngine.NONE -> false
    }

    suspend fun generateCompletion(
        config: AiRoutingConfig,
        systemPrompt: String,
        userMessage: String,
        history: List<Pair<Boolean, String>> = emptyList(),
        temperature: Double = 0.25,
        maxTokens: Int? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseOrder = AiCircuitBreaker.prioritize(engineOrder(config))
        val order = config.preferredEngine?.let { chosen ->
            if (isConfigured(chosen, config)) listOf(chosen) + baseOrder.filterNot { it == chosen } else baseOrder
        } ?: baseOrder
        if (order.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "No AI provider configured. Add a free Gemini, NVIDIA NIM, OpenRouter, Groq, or Cloudflare AI key in Settings, or enable Kilo Auto Free.",
                ),
            )
        }
        val healthyOrder = order.filterNot { AiCircuitBreaker.isTripped(it) }
        val attemptOrder = healthyOrder.ifEmpty { order }
        var lastError: Throwable? = null
        for (engine in attemptOrder) {
            try {
                val answer = callEngine(engine, config, systemPrompt, userMessage, history, temperature, maxTokens)
                AiCircuitBreaker.recordSuccess(engine)
                return@withContext Result.success(answer)
            } catch (ce: CancellationException) {
                throw ce
            } catch (error: Throwable) {
                recordEngineFailure(engine, error)
                lastError = error
            }
        }
        Result.failure(lastError ?: IllegalStateException("Every configured AI module failed."))
    }

    suspend fun generateCompletionWithEngine(
        config: AiRoutingConfig,
        systemPrompt: String,
        userMessage: String,
        history: List<Pair<Boolean, String>> = emptyList(),
        temperature: Double = 0.25,
        maxTokens: Int? = null,
    ): Result<Pair<ActiveAiEngine, String>> = withContext(Dispatchers.IO) {
        val baseOrder = AiCircuitBreaker.prioritize(engineOrder(config))
        val order = config.preferredEngine?.let { chosen ->
            if (isConfigured(chosen, config)) listOf(chosen) + baseOrder.filterNot { it == chosen } else baseOrder
        } ?: baseOrder
        if (order.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "No AI provider configured. Add a free Gemini, NVIDIA NIM, OpenRouter, Groq, or Cloudflare AI key in Settings, or enable Kilo Auto Free.",
                ),
            )
        }
        val healthyOrder = order.filterNot { AiCircuitBreaker.isTripped(it) }
        val attemptOrder = healthyOrder.ifEmpty { order }
        val failures = mutableListOf<String>()
        for (engine in attemptOrder) {
            try {
                val answer = callEngine(engine, config, systemPrompt, userMessage, history, temperature, maxTokens)
                AiCircuitBreaker.recordSuccess(engine)
                return@withContext Result.success(engine to answer)
            } catch (ce: CancellationException) {
                throw ce
            } catch (error: Throwable) {
                recordEngineFailure(engine, error)
                val msg = error.message?.take(140)?.ifBlank { error.javaClass.simpleName }
                    ?: error.javaClass.simpleName
                failures += "${engine.displayName}: $msg"
            }
        }
        Result.failure(IllegalStateException(failures.joinToString(" | ").ifBlank { "Every configured AI module failed." }))
    }

    suspend fun generateCompletionForEngine(
        engine: ActiveAiEngine,
        config: AiRoutingConfig,
        systemPrompt: String,
        userMessage: String,
        history: List<Pair<Boolean, String>> = emptyList(),
        temperature: Double = 0.25,
        maxTokens: Int? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured(engine, config)) {
            return@withContext Result.failure(IllegalStateException("Add credentials for ${engine.displayName} in Settings."))
        }
        try {
            val answer = callEngine(engine, config, systemPrompt, userMessage, history, temperature, maxTokens)
            AiCircuitBreaker.recordSuccess(engine)
            Result.success(answer)
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Throwable) {
            recordEngineFailure(engine, error)
            Result.failure(error)
        }
    }

    private fun recordEngineFailure(engine: ActiveAiEngine, error: Throwable) {
        val httpCode = extractHttpCode(error)
        val retryAfterMs = (error as? ChatCompletionHttpException)
            ?.retryAfterSeconds
            ?.takeIf { it > 0.0 }
            ?.let { (it * 1_000.0).toLong() }
        val cooldownMs = when {
            httpCode == 429 -> (retryAfterMs ?: 65_000L).coerceIn(30_000L, 180_000L)
            httpCode in listOf(401, 402, 403) -> 5 * 60 * 1000L
            else -> null
        }
        AiCircuitBreaker.recordFailure(engine = engine, isRateLimit = httpCode == 429, cooldownMs = cooldownMs)
    }

    private fun engineOrder(config: AiRoutingConfig): List<ActiveAiEngine> {
        val primary = resolveChatEngine(config)
        val all = listOf(
            ActiveAiEngine.GEMINI,
            ActiveAiEngine.NVIDIA_NIM,
            ActiveAiEngine.OPENROUTER,
            ActiveAiEngine.GROQ,
            ActiveAiEngine.CLOUDFLARE,
            ActiveAiEngine.KILO_FREE,
            ActiveAiEngine.TINY_MODEL,
        ).filter { isConfigured(it, config) }
        return if (primary == ActiveAiEngine.NONE) all else listOf(primary) + all.filter { it != primary }
    }

    internal var testEngineInvoker: ((engine: ActiveAiEngine, model: String, systemPrompt: String, userMessage: String) -> String)? = null

    internal fun extractHttpCodeForTest(t: Throwable): Int? = extractHttpCode(t)
    internal fun recordFailureForTest(engine: ActiveAiEngine, error: Throwable) = recordEngineFailure(engine, error)

    private val cooldown = ConcurrentHashMap<String, Long>()

    fun clearCooldowns(e: ActiveAiEngine) {
        cooldown.keys.removeIf { it.startsWith("${e.name}:") }
    }

    private fun extractHttpCode(t: Throwable): Int? {
        if (t is ChatCompletionHttpException) return t.code
        val cause = t.cause
        if (cause is ChatCompletionHttpException) return cause.code
        return HTTP_CODE_REGEX.find(t.message.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private suspend fun rotate(
        e: ActiveAiEngine,
        c: AiRoutingConfig,
        models: List<String>,
        run: suspend (AiRoutingConfig) -> String,
    ): String {
        val list = models.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (list.isEmpty()) error("No models configured for ${e.displayName}.")

        val now = SystemClock.elapsedRealtime()
        val tries = list.filter { (cooldown["${e.name}:$it"] ?: 0L) <= now }.ifEmpty {
            listOf(list.minBy { cooldown["${e.name}:$it"] ?: 0L })
        }

        var lastErr: Throwable? = null
        for (m in tries) {
            val cfg = when (e) {
                ActiveAiEngine.GEMINI -> c.copy(geminiModel = m)
                ActiveAiEngine.OPENROUTER -> c.copy(openRouterModel = m)
                ActiveAiEngine.GROQ -> c.copy(groqModel = m)
                ActiveAiEngine.CLOUDFLARE -> c.copy(cloudflareModel = m)
                ActiveAiEngine.NVIDIA_NIM -> c.copy(nvidiaModel = m)
                else -> c
            }
            try {
                return run(cfg).also { cooldown.remove("${e.name}:$m") }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val httpCode = extractHttpCode(t)
                if (httpCode in listOf(401, 402, 403)) throw t
                val retryAfterMs = (t as? ChatCompletionHttpException)
                    ?.retryAfterSeconds
                    ?.takeIf { it > 0.0 }
                    ?.let { (it * 1_000.0).toLong().coerceIn(15_000L, 600_000L) }
                val waitMs = when (httpCode) {
                    404 -> 21_600_000L
                    429 -> retryAfterMs ?: 65_000L
                    else -> 25_000L
                }
                val until = SystemClock.elapsedRealtime() + waitMs
                cooldown.merge("${e.name}:$m", until) { old, fresh -> maxOf(old, fresh) }
                lastErr = t
            }
        }
        throw lastErr ?: IllegalStateException("${e.displayName} request failed.")
    }

    private suspend fun callEngine(
        e: ActiveAiEngine,
        c: AiRoutingConfig,
        sys: String,
        msg: String,
        h: List<Pair<Boolean, String>>,
        temperature: Double = 0.25,
        maxTokens: Int? = null,
    ): String {
        return when (e) {
            ActiveAiEngine.GEMINI -> rotate(e, c, listOf(sanitizeModelId(c.geminiModel, GEMINI_FREE_MODELS.first())) + GEMINI_FREE_MODELS) {
                testEngineInvoker?.invoke(e, it.geminiModel, sys, msg) ?: callGemini(it, sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.OPENROUTER -> rotate(e, c, listOf(sanitizeModelId(c.openRouterModel, OPENROUTER_FREE_MODELS.first())) + OPENROUTER_FREE_MODELS) {
                testEngineInvoker?.invoke(e, it.openRouterModel, sys, msg) ?: callOpenRouter(it, sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.GROQ -> rotate(e, c, listOf(sanitizeModelId(c.groqModel, GROQ_FREE_MODELS.first())) + GROQ_FREE_MODELS) {
                testEngineInvoker?.invoke(e, it.groqModel, sys, msg) ?: callGroq(it, sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.CLOUDFLARE -> rotate(e, c, listOf(sanitizeModelId(c.cloudflareModel, CLOUDFLARE_FREE_MODELS.first())) + CLOUDFLARE_FREE_MODELS) {
                testEngineInvoker?.invoke(e, it.cloudflareModel, sys, msg) ?: callCloudflare(it, sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.NVIDIA_NIM -> rotate(e, c, listOf(sanitizeModelId(c.nvidiaModel, NVIDIA_FREE_MODELS.first())) + NVIDIA_FREE_MODELS) {
                testEngineInvoker?.invoke(e, it.nvidiaModel, sys, msg) ?: callNvidiaNim(it, sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.KILO_FREE -> {
                testEngineInvoker?.invoke(e, "kilo-auto/free", sys, msg) ?: callKiloAutoFree(sys, msg, h, temperature, maxTokens)
            }
            ActiveAiEngine.TINY_MODEL -> {
                testEngineInvoker?.invoke(e, c.localModelLabel.ifBlank { "local" }, sys, msg) ?: TinyModelEngine.chat(c.localModelPath, "general_ai", sys, msg)
            }
            ActiveAiEngine.NONE -> error("No AI engine selected.")
        }
    }

    suspend fun testProvider(engine: ActiveAiEngine, config: AiRoutingConfig): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured(engine, config)) {
            return@withContext Result.failure(IllegalArgumentException("Enter credentials for ${engine.displayName} first."))
        }
        clearCooldowns(engine)
        val startMs = SystemClock.elapsedRealtime()
        try {
            if (engine == ActiveAiEngine.GEMINI) {
                testGeminiKey(config)
            } else {
                callEngine(engine, config, "Reply with the single word OK.", "Ping", emptyList(), temperature = 0.0, maxTokens = 32)
            }
            Result.success("Connected (${SystemClock.elapsedRealtime() - startMs} ms)")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun testGeminiKey(config: AiRoutingConfig): String {
        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("x-goog-api-key", config.geminiApiKey.trim())
        try {
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                throw ChatCompletionHttpException(code, connection.getHeaderField("retry-after")?.toDoubleOrNull(), "HTTP $code${if (msg != null) ": $msg" else ""}")
            }
            val models = JSONObject(raw).optJSONArray("models")
            if (models == null || models.length() == 0) error("Gemini returned no models.")
            return "Gemini"
        } finally {
            connection.disconnect()
        }
    }

    suspend fun translateSmart(
        text: String,
        targetLanguageCode: String,
        targetLanguageName: String,
        config: AiRoutingConfig,
    ): Result<String> = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext Result.success("")
        if (clean.toByteArray(Charsets.UTF_8).size <= 480) {
            try {
                return@withContext Result.success(callMyMemory(clean, targetLanguageCode))
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Fall through to configured LLMs.
            }
        }
        generateCompletion(
            config = config,
            systemPrompt = "Translate the following text from auto-detected language into $targetLanguageName. Output ONLY the translation in $targetLanguageName. Do not keep the source language, do not proofread or normalize the original text, and do not add commentary.",
            userMessage = clean,
            temperature = 0.1,
            maxTokens = 4096,
        )
    }

    private fun callGemini(
        config: AiRoutingConfig,
        systemPrompt: String,
        userMessage: String,
        history: List<Pair<Boolean, String>>,
        temperature: Double,
        maxTokens: Int?,
    ): String {
        val cleanModel = sanitizeModelId(config.geminiModel.removePrefix("models/"), GEMINI_FREE_MODELS.first())
        val contents = JSONArray().apply {
            history.takeLast(8).forEach { (isUser, text) ->
                put(JSONObject().put("role", if (isUser) "user" else "model").put("parts", JSONArray().put(JSONObject().put("text", text))))
            }
            put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userMessage))))
        }
        val genConfig = JSONObject().apply {
            put("temperature", temperature)
            maxTokens?.takeIf { it > 0 }?.let { put("maxOutputTokens", it) }
        }
        val payload = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            }
            put("contents", contents)
            put("generationConfig", genConfig)
        }.toString()
        val raw = OpenAiChatClient.postJson(
            endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent",
            body = payload,
            headers = mapOf("x-goog-api-key" to config.geminiApiKey.trim()),
        )
        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: error("Gemini returned an empty response.")
        val combined = buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                val chunk = part.optString("text").orEmpty()
                if (chunk.isNotEmpty()) append(chunk)
            }
        }.trim()
        return combined.ifBlank { error("Gemini returned an empty response.") }
    }

    private fun callOpenRouter(c: AiRoutingConfig, sp: String, um: String, h: List<Pair<Boolean, String>>, temp: Double, maxT: Int?): String =
        callOpenAiCompatible(
            endpoint = "https://openrouter.ai/api/v1/chat/completions",
            apiKey = c.openRouterApiKey,
            model = sanitizeModelId(c.openRouterModel, OPENROUTER_FREE_MODELS.first()),
            systemPrompt = sp,
            userMessage = um,
            history = h,
            temperature = temp,
            maxTokens = maxT,
            extraHeaders = mapOf("HTTP-Referer" to "https://citigen.app", "X-Title" to "Citigen"),
        )

    private fun callNvidiaNim(c: AiRoutingConfig, sp: String, um: String, h: List<Pair<Boolean, String>>, temp: Double, maxT: Int?): String =
        callOpenAiCompatible("https://integrate.api.nvidia.com/v1/chat/completions", c.nvidiaApiKey, sanitizeModelId(c.nvidiaModel, NVIDIA_FREE_MODELS.first()), sp, um, h, temp, maxT)

    private fun callKiloAutoFree(sp: String, um: String, h: List<Pair<Boolean, String>>, temp: Double, maxT: Int?): String =
        callOpenAiCompatible("https://ai-gateway.kilo.ai/api/v1/chat/completions", "", "kilo-auto/free", sp, um, h, temp, maxT)

    private fun callGroq(c: AiRoutingConfig, sp: String, um: String, h: List<Pair<Boolean, String>>, temp: Double, maxT: Int?): String =
        callOpenAiCompatible("https://api.groq.com/openai/v1/chat/completions", c.groqApiKey, sanitizeModelId(c.groqModel, GROQ_FREE_MODELS.first()), sp, um, h, temp, maxT)

    private fun callCloudflare(c: AiRoutingConfig, sp: String, um: String, h: List<Pair<Boolean, String>>, temp: Double, maxT: Int?): String {
        val cleanAccount = c.cloudflareAccountId.trim()
        require(CloudflareCredentials.isValid(cleanAccount)) { CloudflareCredentials.INVALID_MESSAGE }
        val model = sanitizeModelId(c.cloudflareModel, CLOUDFLARE_FREE_MODELS.first())
        return try {
            callOpenAiCompatible(
                endpoint = "https://api.cloudflare.com/client/v4/accounts/$cleanAccount/ai/v1/chat/completions",
                apiKey = c.cloudflareApiToken,
                model = model,
                systemPrompt = sp,
                userMessage = um,
                history = h.takeLast(6),
                temperature = temp,
                maxTokens = maxT ?: 4096,
                reasoningEffort = "low",
                enableThinking = false,
            )
        } catch (error: ChatCompletionHttpException) {
            if (error.code == 401 || error.code == 403) {
                throw ChatCompletionHttpException(error.code, error.retryAfterSeconds, CloudflareCredentials.authMessage(error.code))
            }
            throw error
        }
    }

    private fun callOpenAiCompatible(
        endpoint: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userMessage: String,
        history: List<Pair<Boolean, String>>,
        temperature: Double,
        maxTokens: Int?,
        extraHeaders: Map<String, String> = emptyMap(),
        reasoningEffort: String? = null,
        enableThinking: Boolean? = null,
    ): String {
        val messages = buildList {
            if (systemPrompt.isNotBlank()) add(ChatMessage("system", systemPrompt))
            history.takeLast(8).forEach { (isUser, text) -> add(ChatMessage(if (isUser) "user" else "assistant", text)) }
            add(ChatMessage("user", userMessage))
        }
        return OpenAiChatClient.complete(
            endpoint = endpoint,
            bearerToken = apiKey,
            request = ChatCompletionRequest(
                model = model,
                messages = messages,
                temperature = temperature,
                maxTokens = maxTokens,
                reasoningEffort = reasoningEffort,
                enableThinking = enableThinking,
            ),
            extraHeaders = extraHeaders,
        )
    }

    private suspend fun callMyMemory(text: String, targetLang: String): String {
        val q = URLEncoder.encode(text, "UTF-8")
        val langPair = URLEncoder.encode("autodetect|$targetLang", "UTF-8")
        val raw = PublicBookHttp.get("https://api.mymemory.translated.net/get?q=$q&langpair=$langPair")
        return JSONObject(raw).optJSONObject("responseData")?.optString("translatedText")?.takeIf { it.isNotBlank() }
            ?: error("MyMemory translation failed.")
    }
}
