package com.citigen.reader.data.translation

import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.repository.AiProvider
import com.citigen.reader.data.repository.AiSettingsStore
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TinyModelEngine
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import com.citigen.reader.data.repository.mergeRoutingConfig
import kotlinx.coroutines.CancellationException
import com.citigen.reader.data.repository.sanitizeModelId
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Text returned by a provider, plus the provider that actually served it. */
data class TranslationResponse(
    val text: String,
    val providerLabel: String,
    /** Set when a module has a fallback and a different provider answered. */
    val providerModule: TranslationModule? = null,
)

/** One translation provider used by the side-by-side reader. */
interface ReaderTranslationModule {
    val label: String

    suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse>
}

data class TranslationLanguage(val code: String, val label: String)

/** Languages supported by side-by-side translation and MyMemory. */
object TranslationLanguages {
    val options: List<TranslationLanguage> = listOf(
        TranslationLanguage("auto", "Detect from device"),
        TranslationLanguage("af", "Afrikaans"),
        TranslationLanguage("sq", "Albanian"),
        TranslationLanguage("ar", "Arabic"),
        TranslationLanguage("be", "Belarusian"),
        TranslationLanguage("bn", "Bengali"),
        TranslationLanguage("bg", "Bulgarian"),
        TranslationLanguage("ca", "Catalan"),
        TranslationLanguage("zh", "Chinese"),
        TranslationLanguage("hr", "Croatian"),
        TranslationLanguage("cs", "Czech"),
        TranslationLanguage("da", "Danish"),
        TranslationLanguage("nl", "Dutch"),
        TranslationLanguage("en", "English"),
        TranslationLanguage("et", "Estonian"),
        TranslationLanguage("fi", "Finnish"),
        TranslationLanguage("fr", "French"),
        TranslationLanguage("gl", "Galician"),
        TranslationLanguage("de", "German"),
        TranslationLanguage("el", "Greek"),
        TranslationLanguage("he", "Hebrew"),
        TranslationLanguage("hi", "Hindi"),
        TranslationLanguage("hu", "Hungarian"),
        TranslationLanguage("is", "Icelandic"),
        TranslationLanguage("id", "Indonesian"),
        TranslationLanguage("it", "Italian"),
        TranslationLanguage("ja", "Japanese"),
        TranslationLanguage("kn", "Kannada"),
        TranslationLanguage("ko", "Korean"),
        TranslationLanguage("lt", "Lithuanian"),
        TranslationLanguage("lv", "Latvian"),
        TranslationLanguage("mk", "Macedonian"),
        TranslationLanguage("ml", "Malayalam"),
        TranslationLanguage("mr", "Marathi"),
        TranslationLanguage("no", "Norwegian"),
        TranslationLanguage("fa", "Persian"),
        TranslationLanguage("pl", "Polish"),
        TranslationLanguage("pt", "Portuguese"),
        TranslationLanguage("ro", "Romanian"),
        TranslationLanguage("ru", "Russian"),
        TranslationLanguage("sk", "Slovak"),
        TranslationLanguage("sl", "Slovenian"),
        TranslationLanguage("es", "Spanish"),
        TranslationLanguage("sv", "Swedish"),
        TranslationLanguage("th", "Thai"),
        TranslationLanguage("tr", "Turkish"),
        TranslationLanguage("uk", "Ukrainian"),
        TranslationLanguage("ur", "Urdu"),
        TranslationLanguage("vi", "Vietnamese"),
    )

    fun label(code: String): String = options.firstOrNull { it.code == code }?.label ?: code

    fun resolve(code: String): String = when (code) {
        "auto" -> "auto"
        else -> code
    }

    /** Converts the Settings target language name into a translation code. */
    fun codeForName(name: String): String {
        val lower = name.trim().lowercase(Locale.ROOT)
        val known = options.firstOrNull { it.label.lowercase(Locale.ROOT) == lower }?.code
        if (known != null) return known
        return when (lower) {
            "romanian", "română" -> "ro"
            "english" -> "en"
            "french", "français" -> "fr"
            "german", "deutsch" -> "de"
            "spanish", "español" -> "es"
            "italian", "italiano" -> "it"
            "portuguese", "português" -> "pt"
            "russian", "русский" -> "ru"
            "turkish", "türkçe" -> "tr"
            "chinese", "中文" -> "zh"
            "japanese", "日本語" -> "ja"
            "korean", "한국어" -> "ko"
            else -> Locale.forLanguageTag(name.trim()).language.lowercase(Locale.ROOT)
                .takeIf { it in codes() } ?: "en"
        }
    }

    /** A human-readable target name for providers that want prose, not a code. */
    fun targetPrompt(target: String): String {
        val resolvedCode = resolve(target)
        if (resolvedCode == "auto") return "auto-detected language"
        val known = options.firstOrNull { it.code == resolvedCode }?.label
        if (known != null) return known
        when (target.trim().lowercase(Locale.ROOT)) {
            "english", "en" -> return "English"
            "romanian", "ro", "română" -> return "Romanian"
            "french", "fr" -> return "French"
            "german", "de" -> return "German"
            "spanish", "es" -> return "Spanish"
            "italian", "it" -> return "Italian"
            "portuguese", "pt" -> return "Portuguese"
            "russian", "ru" -> return "Russian"
            "turkish", "tr" -> return "Turkish"
            "chinese", "zh" -> return "Chinese"
            "japanese", "ja" -> return "Japanese"
            "korean", "ko" -> return "Korean"
        }
        val labelled = label(target)
        return if (labelled != target) labelled else target
    }

    private fun codes(): Set<String> = options.map { it.code }.toSet()
}

/**
 * Keyless public translation memory. Each request is capped at
 * [maxChunkBytes], so long text is split on paragraph, line and word
 * boundaries before it is sent.
 */
class MyMemoryTranslationModule(
    private val maxChunkBytes: Int = 450,
) : ReaderTranslationModule {
    override val label = "MyMemory (online)"

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> =
        withContext(Dispatchers.IO) {
            val cleaned = text.trim()
            if (cleaned.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Text is empty"))
            }
            val source = if (sourceLang.isBlank()) "auto" else sourceLang
            val target = TranslationLanguages.resolve(targetLang)
            if (source != "auto" && source == target) {
                return@withContext Result.failure(IllegalArgumentException("Source and target languages are the same."))
            }

            runCatching {
                cleaned.split(Regex("\\n\\s*\\n")).joinToString("\n\n") { paragraph ->
                    paragraph.split('\n').filter { it.isNotBlank() }.joinToString("\n") { line ->
                        chunkByUtf8Bytes(line, maxChunkBytes)
                            .map { chunk -> fetchChunk(chunk, source, target) }
                            .joinToString(" ")
                    }
                }.trim()
            }.map { TranslationResponse(it, label) }
        }

    private fun fetchChunk(chunk: String, source: String, target: String): String {
        val langPair = if (source == "auto" || source.isBlank()) "autodetect|$target" else "$source|$target"
        val query = buildString {
            append("https://api.mymemory.translated.net/get?q=")
            append(encode(chunk))
            append("&langpair=")
            append(encode(langPair))
        }
        val connection = URL(query).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("MyMemory HTTP $code")
            val json = runCatching { JSONObject(raw) }.getOrNull()
                ?: throw IllegalStateException("MyMemory returned an unreadable response")
            if (json.optBoolean("quotaFinished", false)) {
                throw IllegalStateException(json.optString("responseDetails", "MyMemory quota exceeded"))
            }
            val status = json.optInt("responseStatus", 200)
            if (status != 200) {
                throw IllegalStateException(json.optString("responseDetails", "MyMemory status $status"))
            }
            return json.optJSONObject("responseData")?.optString("translatedText").takeUnless { it.isNullOrBlank() }
                ?: throw IllegalStateException("MyMemory returned no translation")
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun chunkByUtf8Bytes(source: String, limit: Int): List<String> {
        val safeLimit = limit.coerceAtLeast(64)
        if (source.toByteArray(Charsets.UTF_8).size <= safeLimit) return listOf(source)
        val chunks = mutableListOf<String>()
        val builder = StringBuilder()
        var bytes = 0

        fun flush() {
            if (builder.isNotBlank()) {
                chunks += builder.toString()
                builder.clear()
                bytes = 0
            }
        }

        source.split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { word ->
            val wordBytes = word.toByteArray(Charsets.UTF_8).size
            val spaceBytes = if (builder.isEmpty()) 0 else 1
            if (wordBytes > safeLimit) {
                flush()
                var segment = StringBuilder()
                var segmentBytes = 0
                word.forEach { c ->
                    val charBytes = c.toString().toByteArray(Charsets.UTF_8).size
                    if (segmentBytes + charBytes > safeLimit && segment.isNotEmpty()) {
                        chunks += segment.toString()
                        segment = StringBuilder()
                        segmentBytes = 0
                    }
                    segment.append(c)
                    segmentBytes += charBytes
                }
                if (segment.isNotEmpty()) chunks += segment.toString()
                return@forEach
            }
            if (bytes + spaceBytes + wordBytes > safeLimit) {
                flush()
            }
            if (builder.isNotEmpty()) {
                builder.append(' ')
                bytes++
            }
            builder.append(word)
            bytes += wordBytes
        }
        flush()
        return chunks.ifEmpty { listOf(source) }
    }
}

/** A downloaded TinyModels checkpoint used through the offline AI assistant. */
class LocalAiTranslationModule(
    private val settingsRepository: SettingsRepository,
) : ReaderTranslationModule {
    override val label = "Offline AI (TinyModel)"

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val ai = settingsRepository.settings.value.ai
            require(ai.enabled) { "Enable the AI assistant in Settings first." }
            require(ai.localModelPath.isNotBlank()) {
                "Choose an installed TinyModel for the AI assistant in Settings."
            }
            val source = TranslationLanguages.targetPrompt(sourceLang)
            val target = TranslationLanguages.targetPrompt(targetLang)
            val user = buildString {
                append("Translate the following text from $source into $target. ")
                append("Output ONLY the translation in $target. Do not keep the source language, do not proofread or normalize the original text, and do not add commentary.\n\n")
                append(text)
            }
            TinyModelEngine.complete(
                ai.localModelPath,
                "You are a precise translation engine.",
                user,
            )
        }.map { TranslationResponse(it, label) }
    }
}

/** Gemini's generateContent endpoint. */
class GeminiTranslationModule(
    private val apiKey: String,
    private val model: String,
) : ReaderTranslationModule {
    override val label = "Gemini (API key)"

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Add a Gemini API key in the translation menu." }
            require(text.isNotBlank()) { "Text is empty" }
            val cleanModel = sanitizeModelId(
                model.removePrefix("models/"),
                "gemini-3.5-flash-lite",
            )
            val target = TranslationLanguages.targetPrompt(targetLang)
            val source = TranslationLanguages.targetPrompt(sourceLang)
            val prompt = buildString {
                append("Translate the following text from $source into $target. ")
                append("Output ONLY the translation in $target. Do not keep the source language, do not proofread or normalize the original text, and do not add commentary.\n\n")
                append(text.take(12_000))
            }
            val body = JSONObject().apply {
                put(
                    "contents",
                    org.json.JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", org.json.JSONArray().put(JSONObject().put("text", prompt))),
                    ),
                )
                put(
                    "generationConfig",
                    JSONObject().put("temperature", 0.1).put("maxOutputTokens", 4096),
                )
            }
            val connection = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent",
            ).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 120_000
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.doOutput = true
            try {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val message = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().takeUnless { it.isNullOrBlank() } ?: "HTTP $code"
                    throw IllegalStateException("Gemini: $message")
                }
                val json = JSONObject(raw)
                val parts = json.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                    ?: throw IllegalStateException("Gemini returned no translation")
                val translated = buildString {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (part.isNotBlank()) append(part)
                    }
                }.trim()
                translated.ifBlank { throw IllegalStateException("Gemini returned an empty translation") }
            } finally {
                connection.disconnect()
            }
        }.map { TranslationResponse(it, label) }
    }
}

/**
 * Groq chat completions with a Cloudflare Workers AI fallback.
 *
 * Groq is tried first. A 429 rate limit, a transient 5xx or an IOException
 * switches to Cloudflare until the retry-after window (or a 60 s default)
 * expires, so later translations skip the doomed Groq round-trip.
 */
class GroqTranslationModule(
    private val apiKey: String,
    private val model: String,
    private val defaultCooldownMs: Long = 60_000L,
    private val nowProvider: () -> Long = { SystemClock.elapsedRealtime() },
) : ReaderTranslationModule {
    override val label = "Groq"

    /** Groq only: the Cloudflare fallback belongs to the Automatic router. */
    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Text is empty"))
        }
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Add a Groq API key in Settings → Translation."),
            )
        }
        if (GroqCooldown.isCoolingDown(nowProvider())) {
            val seconds = (GroqCooldown.remainingMs(nowProvider()) / 1000).coerceAtLeast(1)
            return@withContext Result.failure(
                IllegalStateException(
                    "Groq is cooling down after a rate limit. Try again in about " +
                        "${seconds}s or choose another module.",
                ),
            )
        }
        runCatching {
            OpenAiChatClient.complete(
                endpoint = "https://api.groq.com/openai/v1/chat/completions",
                bearerToken = apiKey,
                request = ChatCompletionRequest(
                    model = sanitizeModelId(model, "openai/gpt-oss-120b"),
                    messages = buildChatTranslationMessages(cleaned, sourceLang, targetLang),
                    temperature = 0.1,
                    maxTokens = 4096,
                ),
            )
        }.onFailure { error ->
            if (error is ChatCompletionHttpException && error.code == 429) {
                activateCooldown(error.retryAfterSeconds)
            }
        }.map { translated ->
            TranslationResponse(translated, "Groq", TranslationModule.GROQ)
        }
    }

    /** Remaining Groq cooldown in milliseconds (0 when Groq is ready). */
    fun remainingGroqCooldownMs(): Long = GroqCooldown.remainingMs(nowProvider())

    /** Call after the user changes the Groq key so the next attempt is immediate. */
    fun resetGroqCooldown() {
        GroqCooldown.reset()
    }

    private fun activateCooldown(retryAfterSeconds: Double?) {
        GroqCooldown.activate(retryAfterSeconds, defaultCooldownMs, nowProvider())
    }
}

/** Direct Cloudflare Workers AI translation, no Groq attempt. */
class CloudflareWorkersAiTranslationModule(
    private val accountId: String,
    private val token: String,
    private val model: String,
) : ReaderTranslationModule {
    override val label = "Cloudflare Workers AI"

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAccount = accountId.trim()
            require(cleanAccount.isNotBlank()) {
                "Add your Cloudflare account ID in the translation settings."
            }
            require(CloudflareCredentials.isValid(cleanAccount)) {
                CloudflareCredentials.INVALID_MESSAGE
            }
            require(token.isNotBlank()) {
                "Add a Cloudflare API token with Workers AI permission."
            }
            val cleaned = text.trim()
            require(cleaned.isNotEmpty()) { "Text is empty" }
            try {
                OpenAiChatClient.complete(
                    endpoint = "https://api.cloudflare.com/client/v4/accounts/$cleanAccount/ai/v1/chat/completions",
                    bearerToken = token,
                    request = ChatCompletionRequest(
                        model = sanitizeModelId(model, "@cf/zai-org/glm-4.7-flash"),
                        messages = buildChatTranslationMessages(cleaned, sourceLang, targetLang),
                        temperature = 0.1,
                        maxTokens = 4096,
                        reasoningEffort = "low",
                        enableThinking = false,
                    ),
                )
            } catch (error: ChatCompletionHttpException) {
                if (error.code == 401 || error.code == 403) {
                    throw IllegalStateException(CloudflareCredentials.authMessage(error.code), error)
                }
                throw error
            }
        }.map {
            TranslationResponse(
                text = it,
                providerLabel = label,
                providerModule = TranslationModule.CLOUDFLARE_WORKERS_AI,
            )
        }
    }
}

private fun buildChatTranslationMessages(
    text: String,
    sourceLang: String,
    targetLang: String,
): List<ChatMessage> {
    val source = TranslationLanguages.targetPrompt(sourceLang)
    val target = TranslationLanguages.targetPrompt(targetLang)
    return listOf(
        ChatMessage(
            role = "system",
            content = "Translate the following text from $source into $target. " +
                "Output ONLY the translation in $target. Do not keep the source language, " +
                "do not proofread or normalize the original text, and do not add commentary.",
        ),
        ChatMessage(role = "user", content = text.take(12_000)),
    )
}

/**
 * One OpenAI-compatible chat provider (OpenRouter) for the
 * side-by-side window. Keys and models come from the reading companion's
 * settings, so every AI module is configured in one place.
 */
class OpenAiCompatibleTranslationModule(
    private val endpoint: String,
    private val apiKey: String,
    private val model: String,
    providerLabel: String,
    private val module: TranslationModule,
) : ReaderTranslationModule {

    override val label: String = providerLabel

    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Text is empty"))
        }
        if (apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Add a $label API key in the AI Reading Companion settings.",
                ),
            )
        }
        suspend fun completeWith(chosenModel: String): String = OpenAiChatClient.complete(
            endpoint = endpoint,
            bearerToken = apiKey,
            request = ChatCompletionRequest(
                model = chosenModel,
                messages = buildChatTranslationMessages(cleaned, sourceLang, targetLang),
                temperature = 0.1,
                maxTokens = 4096,
            ),
        )
        runCatching {
            completeWith(model)
        }.map { translated ->
            TranslationResponse(translated, label, module)
        }
    }
}

data class TranslationOutput(
    val text: String,
    val module: TranslationModule,
    val attempts: List<String> = emptyList(),
    /** The provider that actually served the text when a module has a fallback. */
    val providerLabel: String = "",
)

private class RoutedAiTranslationModule(
    private val engine: ActiveAiEngine,
    private val config: AiRoutingConfig,
    override val label: String,
    private val module: TranslationModule,
) : ReaderTranslationModule {
    override suspend fun translate(
        text: String,
        sourceLang: String,
        targetLang: String,
    ): Result<TranslationResponse> = withContext(Dispatchers.IO) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Text is empty"))
        val src = TranslationLanguages.targetPrompt(sourceLang)
        val tgt = TranslationLanguages.targetPrompt(targetLang)
        val sys = "Translate the following text from $src into $tgt. Output ONLY the translation in $tgt. Do not keep the source language, do not proofread or normalize the original text, and do not add commentary."
        val budget = AiProviderRouter.translationBatchCharBudget(engine).coerceAtLeast(3_000)
        val out = mutableListOf<String>()
        for (chunk in splitChunks(cleaned, budget)) {
            val res = AiProviderRouter.generateCompletionForEngine(engine, config, sys, chunk, temperature = 0.1, maxTokens = 4096)
            out += res.getOrElse { return@withContext Result.failure(it) }.trim()
        }
        Result.success(TranslationResponse(out.joinToString("\n\n"), label, module))
    }

    private fun splitChunks(text: String, max: Int): List<String> {
        if (text.length <= max) return listOf(text)
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.isNotBlank()) { out += cur.toString().trim(); cur.clear() } }
        fun add(p: String, sep: String) {
            if (p.length > max) {
                flush(); var s = 0
                while (s < p.length) {
                    var e = (s + max).coerceAtMost(p.length)
                    if (e < p.length) p.lastIndexOf(' ', e).takeIf { it > s + max / 2 }?.let { e = it }
                    out += p.substring(s, e).trim(); s = e
                    while (s < p.length && p[s].isWhitespace()) s++
                }; return
            }
            if (cur.length + (if (cur.isEmpty()) 0 else sep.length) + p.length > max) flush()
            if (cur.isNotEmpty()) cur.append(sep); cur.append(p)
        }
        for (para in text.split(Regex("\\n\\s*\\n"))) {
            val t = para.trim(); if (t.isEmpty()) continue
            if (t.length <= max) add(t, "\n\n") else para.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it, "\n") }
        }
        flush(); return out.ifEmpty { listOf(text) }
    }
}

/** Chooses the provider in the side-by-side window and falls back on failure. */
class TranslationModuleRouter(
    private val settingsRepository: SettingsRepository,
    private val aiSettingsStore: AiSettingsStore? = null,
) {
    private fun unifiedConfig(s: com.citigen.reader.data.repository.ReaderSettings): AiRoutingConfig =
        mergeRoutingConfig(s.ai, s.translation, aiSettingsStore?.currentConfig())

    private fun automaticOrder(): List<TranslationModule> {
        val s = settingsRepository.settings.value
        val c = unifiedConfig(s)
        val ai = s.ai
        return listOfNotNull(
            TranslationModule.GEMINI.takeIf { c.geminiApiKey.isNotBlank() },
            TranslationModule.OPENROUTER.takeIf { c.openRouterApiKey.isNotBlank() },
            TranslationModule.MY_MEMORY,
            TranslationModule.CLOUDFLARE_WORKERS_AI.takeIf { c.cloudflareAccountId.isNotBlank() && c.cloudflareApiToken.isNotBlank() },
            TranslationModule.GROQ.takeIf { c.groqApiKey.isNotBlank() },
            TranslationModule.NVIDIA_NIM.takeIf { c.nvidiaApiKey.isNotBlank() },
            TranslationModule.KILO_FREE.takeIf { c.kiloFallbackEnabled },
            TranslationModule.LOCAL_AI.takeIf { ai.enabled && ai.provider == AiProvider.TINY_MODEL && ai.localModelPath.isNotBlank() },
        )
    }

    private fun modulesForSelectedSetting(): List<TranslationModule> {
        val m = settingsRepository.settings.value.translation.module
        return if (m == TranslationModule.AUTOMATIC) automaticOrder() else listOf(m)
    }

    suspend fun translate(
        text: String, sourceLanguage: String, targetLanguage: String, wholeBook: Boolean = false,
    ): Result<TranslationOutput> = withContext(Dispatchers.IO) {
        val s = settingsRepository.settings.value
        val (src, tgt) = validateLangs(sourceLanguage, targetLanguage).getOrElse { return@withContext Result.failure(it) }
        translateWithOrder(text, src, tgt, targetLanguage, modulesForSelectedSetting(), s)
    }

    suspend fun translateWholeBook(
        pages: List<Pair<String, String>>, sourceLanguage: String, targetLanguage: String,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<TranslationOutput> = withContext(Dispatchers.IO) {
        val s = settingsRepository.settings.value
        if (pages.isEmpty()) return@withContext Result.failure(IllegalStateException("This book has no readable text."))
        val (src, tgt) = validateLangs(sourceLanguage, targetLanguage).getOrElse { return@withContext Result.failure(it) }
        val ordered = modulesForSelectedSetting()
        val attempts = mutableListOf<String>(); val out = StringBuilder()
        var usedModule: TranslationModule? = null; var usedLabel = ""
        pages.forEachIndexed { idx, (title, text) ->
            onProgress(idx + 1, pages.size)
            val sec = translateWithOrder(text, src, tgt, targetLanguage, ordered, s).getOrElse { e ->
                return@withContext Result.failure(IllegalStateException("Page \"$title\" could not be translated: ${e.message}", e))
            }
            attempts += sec.attempts; usedModule = sec.module; usedLabel = sec.providerLabel.ifBlank { usedLabel }
            out.appendLine("### [$title]").appendLine(sec.text.trim()).appendLine()
        }
        Result.success(TranslationOutput(out.toString().trim(), usedModule ?: TranslationModule.MY_MEMORY, attempts.distinct(), usedLabel))
    }

    private fun validateLangs(srcRaw: String, tgtRaw: String): Result<Pair<String, String>> {
        if (srcRaw.isBlank()) return Result.failure(IllegalStateException("Choose a source language before translating."))
        if (tgtRaw.isBlank()) return Result.failure(IllegalStateException("Choose a target language before translating."))
        val src = TranslationLanguages.resolve(srcRaw); val tgt = TranslationLanguages.resolve(tgtRaw)
        if (src != "auto" && src == tgt) return Result.failure(IllegalStateException("Source and target languages are the same. Choose a different target language."))
        return Result.success(src to tgt)
    }

    private suspend fun translateWithOrder(
        text: String, sourceCode: String, targetCode: String, targetLanguageName: String,
        ordered: List<TranslationModule>, settings: com.citigen.reader.data.repository.ReaderSettings,
    ): Result<TranslationOutput> {
        val attempts = mutableListOf<String>(); var lastError: Throwable? = null
        for (module in ordered) {
            val p = moduleFor(module, settings)
            val res = try {
                p.translate(text, sourceCode, targetCode)
            } catch (ce: CancellationException) { throw ce } catch (t: Throwable) { Result.failure(t) }
            res.fold(
                onSuccess = { o -> return Result.success(TranslationOutput(o.text, o.providerModule ?: module, attempts, o.providerLabel)) },
                onFailure = { e ->
                    lastError = e
                    attempts += "${p.label}: ${e.message ?: "failed"}"
                    logTranslationFailure(p.label, e)
                    val mappedEngine = when (module) {
                        TranslationModule.GEMINI -> ActiveAiEngine.GEMINI
                        TranslationModule.GROQ -> ActiveAiEngine.GROQ
                        TranslationModule.OPENROUTER -> ActiveAiEngine.OPENROUTER
                        TranslationModule.CLOUDFLARE_WORKERS_AI -> ActiveAiEngine.CLOUDFLARE
                        TranslationModule.NVIDIA_NIM -> ActiveAiEngine.NVIDIA_NIM
                        TranslationModule.KILO_FREE -> ActiveAiEngine.KILO_FREE
                        else -> null
                    }
                    if (mappedEngine != null) {
                        AiProviderRouter.recordFailureForTest(mappedEngine, e)
                    }
                },
            )
        }
        return Result.failure(lastError ?: IllegalStateException("No translation module is available"))
    }

    suspend fun testModule(module: TranslationModule): Result<TranslationOutput> = withContext(Dispatchers.IO) {
        val p = moduleFor(module, settingsRepository.settings.value)
        val res = try { p.translate("Hello, world.", "en", "ro") } catch (ce: CancellationException) { throw ce } catch (t: Throwable) { Result.failure(t) }
        res.fold(
            onSuccess = { o -> Result.success(TranslationOutput(o.text, o.providerModule ?: module, providerLabel = o.providerLabel.ifBlank { p.label })) },
            onFailure = { e -> logTranslationFailure(p.label, e); Result.failure(e) },
        )
    }

    private fun logTranslationFailure(provider: String, error: Throwable) {
        val ctx = CitigenApp.instanceOrNull()?.applicationContext ?: return
        CrashLogger.noteAiError(ctx, "Translation ($provider)", error)
    }

    private fun moduleFor(module: TranslationModule, settings: com.citigen.reader.data.repository.ReaderSettings): ReaderTranslationModule {
        val c = unifiedConfig(settings)
        return when (module) {
            TranslationModule.MY_MEMORY -> MyMemoryTranslationModule()
            TranslationModule.LOCAL_AI -> LocalAiTranslationModule(settingsRepository)
            TranslationModule.GEMINI -> RoutedAiTranslationModule(ActiveAiEngine.GEMINI, c, "Gemini", TranslationModule.GEMINI)
            TranslationModule.GROQ -> RoutedAiTranslationModule(ActiveAiEngine.GROQ, c, "Groq", TranslationModule.GROQ)
            TranslationModule.OPENROUTER -> RoutedAiTranslationModule(ActiveAiEngine.OPENROUTER, c, "OpenRouter", TranslationModule.OPENROUTER)
            TranslationModule.CLOUDFLARE_WORKERS_AI -> RoutedAiTranslationModule(ActiveAiEngine.CLOUDFLARE, c, "Cloudflare Workers AI", TranslationModule.CLOUDFLARE_WORKERS_AI)
            TranslationModule.NVIDIA_NIM -> RoutedAiTranslationModule(ActiveAiEngine.NVIDIA_NIM, c, "NVIDIA NIM", TranslationModule.NVIDIA_NIM)
            TranslationModule.KILO_FREE -> RoutedAiTranslationModule(ActiveAiEngine.KILO_FREE, c, "Kilo Auto Free", TranslationModule.KILO_FREE)
            TranslationModule.AUTOMATIC -> MyMemoryTranslationModule()
        }
    }

    fun close() {}
}
