package com.citigen.reader.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiDiagnostics
import com.citigen.reader.data.repository.routingConfigFrom
import com.citigen.reader.data.repository.AiProvider
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import com.citigen.reader.data.repository.AiSettings
import com.citigen.reader.data.repository.AiSettingsStore
import com.citigen.reader.data.repository.ScientificSettings
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.TranslationSettings
import com.citigen.reader.data.scientific.ScientificArticlesRepository
import com.citigen.reader.data.scientific.ScientificSource
import com.citigen.reader.data.scientific.WebSearchBridge
import com.citigen.reader.data.translation.TranslationModuleRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Sections of the Source health screen. */
enum class HealthGroup(val title: String) {
    AI("AI assistant modules & API keys"),
    TRANSLATION("Translation modules"),
    SCIENCE_KEYS("Science & Search API keys"),
    CATALOGS("Find books catalogs"),
    SCIENTIFIC("Scientific databases"),
    WEB("Web search"),
}

/** One checked source or module, with enough detail to debug a failure. */
data class HealthCheck(
    val id: String,
    val group: HealthGroup,
    val name: String,
    val ok: Boolean,
    val label: String,
    val detail: String,
    val millis: Long = 0,
    /** True when an optional key or model is not configured; not a failure. */
    val skipped: Boolean = false,
)

data class SourceHealthUiState(
    val checking: Boolean = false,
    val rows: List<HealthCheck> = emptyList(),
    val error: String? = null,
    val lastCheckedAtMs: Long = 0L,
)

/**
 * Process-wide persistent store for Source Health checks.
 *
 * Keeps checks running in the background even when the user closes
 * SourceHealthScreen, and persists the latest report in SharedPreferences so
 * returning later shows the saved report without resetting.
 */
class SourceHealthStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("citigen_source_health_report", Context.MODE_PRIVATE)
    private val scope: CoroutineScope =
        CitigenApp.instanceOrNull()?.backgroundHealthScope
            ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(loadPersistedReport())
    val uiState: StateFlow<SourceHealthUiState> = _uiState.asStateFlow()

    fun startBackgroundCheck(
        repository: PublicBookRepository,
        settingsRepository: SettingsRepository,
        scientificRepository: ScientificArticlesRepository,
        translationRouter: TranslationModuleRouter,
        aiSettingsStore: AiSettingsStore,
    ) {
        if (_uiState.value.checking) return
        scope.launch {
            _uiState.value = SourceHealthUiState(
                checking = true,
                lastCheckedAtMs = System.currentTimeMillis(),
            )
            val settings = settingsRepository.settings.value
            val scientific = settings.scientific
            WebSearchBridge.configure(scientific.webSearchEndpoint, scientific.webSearchApiKey)

            // Phase 1 (fast, parallel, 1-3s): AI modules, API keys, and Translation modules
            coroutineScope {
                val aiJob = async { checkAllAiModules(settings.ai, settings.translation, aiSettingsStore.currentConfig()) }
                val trJob = async { checkTranslationModules(settingsRepository, aiSettingsStore, translationRouter) }
                val keysJob = async { checkConfiguredScienceKeys(scientific, settings.art.smithsonianApiKey) }
                val webJob = async { checkWebSearch() }
                awaitAll(aiJob, trJob, keysJob, webJob)
            }

            // Phase 2 (background): Book catalogs & Scientific databases
            coroutineScope {
                val catJob = async { checkCatalogs(repository, scientific) }
                val sciJob = async { checkScientificDatabases(scientificRepository, scientific, settings.art.smithsonianApiKey) }
                awaitAll(catJob, sciJob)
            }

            val finishedAt = System.currentTimeMillis()
            _uiState.update { it.copy(checking = false, lastCheckedAtMs = finishedAt) }
            persistReport(_uiState.value)
        }
    }

    private fun record(row: HealthCheck) {
        _uiState.update { current ->
            val filtered = current.rows.filterNot { it.id == row.id }
            current.copy(rows = filtered + row)
        }
    }

    private suspend fun checkAllAiModules(
        ai: AiSettings,
        translation: TranslationSettings,
        storeConfig: AiRoutingConfig,
    ) = coroutineScope {
        val merged = routingConfigFrom(ai, translation)
        fun keyFor(provider: AiProvider, fallback: String): String = listOf(
            if (ai.provider == provider) ai.apiKey else "",
            ai.providerKeys[provider.name].orEmpty(),
            fallback,
        ).firstOrNull { it.isNotBlank() }.orEmpty().trim()

        val geminiKey = keyFor(AiProvider.GEMINI, storeConfig.geminiApiKey)
        val openRouterKey = keyFor(AiProvider.OPENROUTER, storeConfig.openRouterApiKey)
        val groqKey = keyFor(AiProvider.GROQ, storeConfig.groqApiKey)
        val cfAccount = translation.cloudflareAccountId.ifBlank { storeConfig.cloudflareAccountId }.trim()
        val cfToken = keyFor(AiProvider.CLOUDFLARE_WORKERS_AI, storeConfig.cloudflareApiToken)
        val openAiKey = keyFor(AiProvider.OPENAI, "")
        val claudeKey = keyFor(AiProvider.CLAUDE, "")
        val deepSeekKey = keyFor(AiProvider.DEEPSEEK, "")
        val customKey = keyFor(AiProvider.OPENAI_COMPATIBLE, "")

        data class ProbeSpec(
            val id: String,
            val name: String,
            val configured: Boolean,
            val probe: suspend () -> Result<String>,
        )

        val probes = listOf(
            ProbeSpec("ai:GEMINI", "Google Gemini", geminiKey.isNotBlank()) {
                AiProviderRouter.testProvider(ActiveAiEngine.GEMINI, merged.copy(geminiApiKey = geminiKey))
            },
            ProbeSpec("ai:OPENROUTER", "OpenRouter", openRouterKey.isNotBlank()) {
                AiProviderRouter.testProvider(ActiveAiEngine.OPENROUTER, merged.copy(openRouterApiKey = openRouterKey))
            },
            ProbeSpec("ai:GROQ", "Groq", groqKey.isNotBlank()) {
                AiProviderRouter.testProvider(ActiveAiEngine.GROQ, merged.copy(groqApiKey = groqKey))
            },
            ProbeSpec("ai:CLOUDFLARE", "Cloudflare Workers AI", cfAccount.isNotBlank() && cfToken.isNotBlank()) {
                AiProviderRouter.testProvider(
                    ActiveAiEngine.CLOUDFLARE,
                    merged.copy(cloudflareAccountId = cfAccount, cloudflareApiToken = cfToken),
                )
            },
            ProbeSpec("ai:OPENAI", "OpenAI", openAiKey.isNotBlank()) {
                AiDiagnostics.testSettingsProvider(
                    ai.copy(provider = AiProvider.OPENAI, baseUrl = "https://api.openai.com/v1", apiKey = openAiKey),
                    translation,
                )
            },
            ProbeSpec("ai:CLAUDE", "Anthropic Claude", claudeKey.isNotBlank()) {
                AiDiagnostics.testSettingsProvider(
                    ai.copy(provider = AiProvider.CLAUDE, apiKey = claudeKey),
                    translation,
                )
            },
            ProbeSpec("ai:DEEPSEEK", "DeepSeek", deepSeekKey.isNotBlank()) {
                AiDiagnostics.testSettingsProvider(
                    ai.copy(provider = AiProvider.DEEPSEEK, baseUrl = "https://api.deepseek.com/v1", apiKey = deepSeekKey),
                    translation,
                )
            },
            ProbeSpec("ai:CUSTOM", "OpenAI-Compatible Endpoint", customKey.isNotBlank() && ai.baseUrl.isNotBlank()) {
                AiDiagnostics.testSettingsProvider(
                    ai.copy(provider = AiProvider.OPENAI_COMPATIBLE, apiKey = customKey),
                    translation,
                )
            },
            ProbeSpec("ai:OLLAMA", "Ollama (Local / LAN Server)", ai.provider == AiProvider.OLLAMA || ai.baseUrl.contains("11434")) {
                val ollamaUrl = if (ai.baseUrl.contains("11434")) ai.baseUrl else "http://127.0.0.1:11434"
                AiDiagnostics.testSettingsProvider(
                    ai.copy(provider = AiProvider.OLLAMA, baseUrl = ollamaUrl, model = ai.model.ifBlank { "llama3.1" }),
                    translation,
                )
            },
        )

        probes.map { spec ->
            async(Dispatchers.IO) {
                if (!spec.configured) {
                    record(
                        HealthCheck(
                            id = spec.id,
                            group = HealthGroup.AI,
                            name = spec.name,
                            ok = false,
                            label = "Not configured",
                            detail = "No API key or local server configured.",
                            skipped = true,
                        ),
                    )
                    return@async
                }
                val started = System.currentTimeMillis()
                val res = runCatching {
                    withTimeout(AI_TIMEOUT_MS) { spec.probe() }
                }.getOrElse { Result.failure(it) }
                val elapsed = System.currentTimeMillis() - started
                res.fold(
                    onSuccess = { msg ->
                        record(
                            HealthCheck(
                                id = spec.id,
                                group = HealthGroup.AI,
                                name = spec.name,
                                ok = true,
                                label = "OK",
                                detail = msg,
                                millis = elapsed,
                            ),
                        )
                    },
                    onFailure = { err ->
                        record(failureCheck(spec.id, HealthGroup.AI, spec.name, err, elapsed))
                    },
                )
            }
        }.awaitAll()
    }

    private suspend fun checkConfiguredScienceKeys(
        scientific: ScientificSettings,
        smithsonianKey: String,
    ) = coroutineScope {
        data class KeyProbe(val id: String, val name: String, val key: String, val testUrl: String?)
        val keyProbes = listOf(
            KeyProbe("key:smithsonian", "Smithsonian Open Access Key", smithsonianKey, "https://api.si.edu/openaccess/api/v1.0/search?q=art&rows=1&api_key=${smithsonianKey.trim()}"),
            KeyProbe("key:googlebooks", "Google Books API Key", scientific.googleBooksApiKey, "https://www.googleapis.com/books/v1/volumes?q=science&maxResults=1&key=${scientific.googleBooksApiKey.trim()}"),
            KeyProbe("key:openalex", "OpenAlex API Key", scientific.openAlexApiKey, "https://api.openalex.org/works?search=science&per-page=1&api_key=${scientific.openAlexApiKey.trim()}"),
            KeyProbe("key:semanticscholar", "Semantic Scholar API Key", scientific.semanticScholarApiKey, null),
            KeyProbe("key:core", "CORE API Key", scientific.coreApiKey, null),
            KeyProbe("key:nasaads", "NASA ADS Token", scientific.nasaAdsToken, null),
            KeyProbe("key:scopus", "Elsevier Scopus API Key", scientific.scopusApiKey, null),
            KeyProbe("key:lens", "Lens Scholarly Token", scientific.lensApiToken, null),
        )
        keyProbes.map { kp ->
            async(Dispatchers.IO) {
                if (kp.key.isBlank()) {
                    record(
                        HealthCheck(
                            id = kp.id,
                            group = HealthGroup.SCIENCE_KEYS,
                            name = kp.name,
                            ok = false,
                            label = "Not configured",
                            detail = "Optional key not set.",
                            skipped = true,
                        ),
                    )
                    return@async
                }
                if (kp.testUrl == null) {
                    record(
                        HealthCheck(
                            id = kp.id,
                            group = HealthGroup.SCIENCE_KEYS,
                            name = kp.name,
                            ok = true,
                            label = "Configured",
                            detail = "Key saved locally (verified during database search).",
                        ),
                    )
                    return@async
                }
                val started = System.currentTimeMillis()
                val outcome = runCatching {
                    withTimeout(AI_TIMEOUT_MS) { PublicBookHttp.get(kp.testUrl) }
                }
                val elapsed = System.currentTimeMillis() - started
                outcome.fold(
                    onSuccess = {
                        record(
                            HealthCheck(
                                id = kp.id,
                                group = HealthGroup.SCIENCE_KEYS,
                                name = kp.name,
                                ok = true,
                                label = "OK",
                                detail = "API key verified and responding.",
                                millis = elapsed,
                            ),
                        )
                    },
                    onFailure = { err ->
                        record(failureCheck(kp.id, HealthGroup.SCIENCE_KEYS, kp.name, err, elapsed))
                    },
                )
            }
        }.awaitAll()
    }

    private suspend fun checkTranslationModules(
        settingsRepository: SettingsRepository,
        aiSettingsStore: AiSettingsStore,
        translationRouter: TranslationModuleRouter,
    ) = coroutineScope {
        val settings = settingsRepository.settings.value
        val translation = settings.translation
        val ai = settings.ai
        val aiConfig = aiSettingsStore.currentConfig()
        TranslationModule.entries.filter { it != TranslationModule.AUTOMATIC }.map { module ->
            async(Dispatchers.IO) {
                val name = moduleName(module)
                val configured = when (module) {
                    TranslationModule.AUTOMATIC -> true
                    TranslationModule.MY_MEMORY -> true
                    TranslationModule.GEMINI ->
                        translation.geminiKey.isNotBlank() ||
                            aiConfig.geminiApiKey.isNotBlank() ||
                            (ai.provider == AiProvider.GEMINI && ai.apiKey.isNotBlank())
                    TranslationModule.OPENROUTER ->
                        aiConfig.openRouterApiKey.isNotBlank() ||
                            ai.providerKeys[AiProvider.OPENROUTER.name]?.isNotBlank() == true ||
                            (ai.provider == AiProvider.OPENROUTER && ai.apiKey.isNotBlank())
                    TranslationModule.GROQ ->
                        translation.groqKey.isNotBlank() ||
                            aiConfig.groqApiKey.isNotBlank() ||
                            (ai.provider == AiProvider.GROQ && ai.apiKey.isNotBlank())
                    TranslationModule.CLOUDFLARE_WORKERS_AI ->
                        (translation.cloudflareAccountId.isNotBlank() || aiConfig.cloudflareAccountId.isNotBlank()) &&
                            (translation.cloudflareToken.isNotBlank() || aiConfig.cloudflareApiToken.isNotBlank())
                    TranslationModule.NVIDIA_NIM ->
                        aiConfig.nvidiaApiKey.isNotBlank() ||
                            ai.providerKeys[AiProvider.NVIDIA_NIM.name]?.isNotBlank() == true ||
                            (ai.provider == AiProvider.NVIDIA_NIM && ai.apiKey.isNotBlank())
                    TranslationModule.KILO_FREE -> aiConfig.kiloFallbackEnabled
                    TranslationModule.LOCAL_AI ->
                        ai.localModelPath.isNotBlank()
                }
                if (!configured) {
                    record(
                        HealthCheck(
                            id = "tr:${module.name}",
                            group = HealthGroup.TRANSLATION,
                            name = name,
                            ok = false,
                            label = "Not configured",
                            detail = "Add this module's key or model to test it.",
                            skipped = true,
                        ),
                    )
                    return@async
                }
                val started = System.currentTimeMillis()
                val result = runCatching {
                    withTimeout(TRANSLATION_TIMEOUT_MS) { translationRouter.testModule(module) }
                }.getOrElse { Result.failure(it) }
                val elapsed = System.currentTimeMillis() - started
                result.fold(
                    onSuccess = { output ->
                        record(
                            HealthCheck(
                                id = "tr:${module.name}",
                                group = HealthGroup.TRANSLATION,
                                name = name,
                                ok = true,
                                label = "OK",
                                detail = "${output.providerLabel.ifBlank { name }} answered: \"${output.text.take(60)}\"",
                                millis = elapsed,
                            ),
                        )
                    },
                    onFailure = { error ->
                        record(failureCheck("tr:${module.name}", HealthGroup.TRANSLATION, name, error, elapsed))
                    },
                )
            }
        }.awaitAll()
    }

    private suspend fun checkCatalogs(
        repository: PublicBookRepository,
        scientific: ScientificSettings,
    ) {
        runCatching {
            repository.healthCheck(
                europeanaKey = scientific.europeanaApiKey,
                dplaKey = scientific.dplaApiKey,
            )
        }.onSuccess { rows ->
            rows.forEach { row ->
                record(
                    HealthCheck(
                        id = "catalog:${row.source.name}",
                        group = HealthGroup.CATALOGS,
                        name = row.source.label,
                        ok = row.ok,
                        label = row.label,
                        detail = row.detail,
                        millis = row.millis,
                        skipped = row.skipped,
                    ),
                )
            }
        }.onFailure { error ->
            _uiState.update {
                it.copy(error = error.message ?: "Could not check the catalogs.")
            }
        }
    }

    private suspend fun checkScientificDatabases(
        scientificRepository: ScientificArticlesRepository,
        keys: ScientificSettings,
        smithsonianKey: String,
    ) = coroutineScope {
        val sources = ScientificSource.entries.filter {
            it != ScientificSource.ALL && it != ScientificSource.WEB_SEARCH
        }
        val semaphore = Semaphore(3)
        sources.map { source ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val id = "sci:${source.name}"
                    if (source.requiresApiKey && keyFor(source, keys, smithsonianKey).isBlank()) {
                        record(
                            HealthCheck(
                                id = id,
                                group = HealthGroup.SCIENTIFIC,
                                name = source.displayName,
                                ok = false,
                                label = "Not configured",
                                detail = "Optional API key is not set, so this database is skipped.",
                                skipped = true,
                            ),
                        )
                        return@withPermit
                    }
                    val started = System.currentTimeMillis()
                    val outcome = runCatching {
                        withTimeout(SOURCE_TIMEOUT_MS) {
                            scientificRepository.search(
                                query = "science",
                                source = source,
                                perSourceLimit = 1,
                                openAlexApiKey = keys.openAlexApiKey,
                                europeanaApiKey = keys.europeanaApiKey,
                                semanticScholarApiKey = keys.semanticScholarApiKey,
                                coreApiKey = keys.coreApiKey,
                                dplaApiKey = keys.dplaApiKey,
                                nasaAdsToken = keys.nasaAdsToken,
                                smithsonianApiKey = smithsonianKey,
                                troveApiKey = keys.troveApiKey,
                                scopusApiKey = keys.scopusApiKey,
                                lensApiToken = keys.lensApiToken,
                            ).getOrThrow()
                        }
                    }
                    val elapsed = System.currentTimeMillis() - started
                    outcome.fold(
                        onSuccess = { results ->
                            record(
                                HealthCheck(
                                    id = id,
                                    group = HealthGroup.SCIENTIFIC,
                                    name = source.displayName,
                                    ok = true,
                                    label = if (elapsed > SLOW_MS) "Slow" else "OK",
                                    detail = if (results.isEmpty()) {
                                        "Answered, but no results for the test query."
                                    } else {
                                        "Answered with ${results.size} result(s)."
                                    },
                                    millis = elapsed,
                                ),
                            )
                        },
                        onFailure = { error ->
                            record(failureCheck(id, HealthGroup.SCIENTIFIC, source.displayName, error, elapsed))
                        },
                    )
                }
            }
        }.awaitAll()
    }

    private suspend fun checkWebSearch() {
        val started = System.currentTimeMillis()
        val outcome = WebSearchBridge.testWebSearch()
        val elapsed = System.currentTimeMillis() - started
        outcome.fold(
            onSuccess = { message ->
                record(
                    HealthCheck(
                        id = "web:bridge",
                        group = HealthGroup.WEB,
                        name = "Web search provider",
                        ok = true,
                        label = "OK",
                        detail = "$message Individual websites use this provider.",
                        millis = elapsed,
                    ),
                )
            },
            onFailure = { error ->
                record(failureCheck("web:bridge", HealthGroup.WEB, "Web search provider", error, elapsed))
            },
        )
    }

    private fun persistReport(state: SourceHealthUiState) {
        runCatching {
            val arr = JSONArray()
            state.rows.forEach { row ->
                arr.put(
                    JSONObject().apply {
                        put("id", row.id)
                        put("group", row.group.name)
                        put("name", row.name)
                        put("ok", row.ok)
                        put("label", row.label)
                        put("detail", row.detail)
                        put("millis", row.millis)
                        put("skipped", row.skipped)
                    },
                )
            }
            val root = JSONObject().apply {
                put("lastCheckedAtMs", state.lastCheckedAtMs)
                put("error", state.error ?: JSONObject.NULL)
                put("rows", arr)
            }
            prefs.edit().putString("saved_report_json", root.toString()).apply()
        }
    }

    private fun loadPersistedReport(): SourceHealthUiState = runCatching {
        val raw = prefs.getString("saved_report_json", null) ?: return SourceHealthUiState()
        val root = JSONObject(raw)
        val ts = root.optLong("lastCheckedAtMs", 0L)
        val err = root.optString("error").takeIf { it.isNotBlank() && it != "null" }
        val arr = root.optJSONArray("rows") ?: JSONArray()
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val grp = runCatching { HealthGroup.valueOf(o.optString("group")) }.getOrNull() ?: continue
                add(
                    HealthCheck(
                        id = o.optString("id"),
                        group = grp,
                        name = o.optString("name"),
                        ok = o.optBoolean("ok"),
                        label = o.optString("label"),
                        detail = o.optString("detail"),
                        millis = o.optLong("millis", 0L),
                        skipped = o.optBoolean("skipped", false),
                    ),
                )
            }
        }
        SourceHealthUiState(checking = false, rows = list, error = err, lastCheckedAtMs = ts)
    }.getOrDefault(SourceHealthUiState())

    private fun keyFor(
        source: ScientificSource,
        keys: ScientificSettings,
        smithsonianKey: String,
    ): String = when (source) {
        ScientificSource.OPENALEX -> keys.openAlexApiKey
        ScientificSource.EUROPEANA -> keys.europeanaApiKey
        ScientificSource.SEMANTIC_SCHOLAR -> keys.semanticScholarApiKey
        ScientificSource.CORE -> keys.coreApiKey
        ScientificSource.DPLA -> keys.dplaApiKey
        ScientificSource.NASA_ADS -> keys.nasaAdsToken
        ScientificSource.SMITHSONIAN -> smithsonianKey
        ScientificSource.TROVE -> keys.troveApiKey
        ScientificSource.SCOPUS -> keys.scopusApiKey
        ScientificSource.LENS -> keys.lensApiToken
        else -> ""
    }

    private fun failureCheck(
        id: String,
        group: HealthGroup,
        name: String,
        error: Throwable,
        millis: Long,
    ): HealthCheck {
        val text = error.message ?: error.javaClass.simpleName
        val label = when {
            error is TimeoutCancellationException -> "Timed out"
            text.contains("bot-check", ignoreCase = true) -> "Bot check"
            text.contains("certificate", ignoreCase = true) -> "Certificate"
            text.contains("403") -> "Blocked (403)"
            text.contains("429") -> "Rate limited (429)"
            text.contains("401") -> "Auth failed (401)"
            text.contains("404") -> "Not found (404)"
            else -> "Failed"
        }
        return HealthCheck(id, group, name, false, label, text.take(300), millis)
    }

    private fun moduleName(module: TranslationModule): String =
        module.name.replace('_', ' ').lowercase()
            .replaceFirstChar { it.uppercase() }

    private companion object {
        const val SOURCE_TIMEOUT_MS = 20_000L
        const val TRANSLATION_TIMEOUT_MS = 18_000L
        const val AI_TIMEOUT_MS = 10_000L
        const val SLOW_MS = 6_000L
    }
}

class SourceHealthViewModel(
    private val repository: PublicBookRepository,
    private val settingsRepository: SettingsRepository,
    private val scientificRepository: ScientificArticlesRepository,
    private val translationRouter: TranslationModuleRouter,
    private val aiSettingsStore: AiSettingsStore,
    private val store: SourceHealthStore,
) : ViewModel() {

    val uiState: StateFlow<SourceHealthUiState> = store.uiState

    fun check() {
        store.startBackgroundCheck(
            repository = repository,
            settingsRepository = settingsRepository,
            scientificRepository = scientificRepository,
            translationRouter = translationRouter,
            aiSettingsStore = aiSettingsStore,
        )
    }
}
