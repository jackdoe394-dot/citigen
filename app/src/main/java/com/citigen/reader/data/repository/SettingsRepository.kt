package com.citigen.reader.data.repository

import android.content.Context
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.ui.theme.AppThemeCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Page palettes. The six explicit palettes match the warm/cold night pages
 * readers expect from Liseur; SYSTEM follows the Android night setting.
 * Colours are ARGB and stay in the data layer so every renderer (Readium,
 * Compose pages, the legacy PDF/DjVu views and the curl paper) agrees.
 */
enum class ReaderTheme(
    val pageBackground: Int = 0xFFFFFFFF.toInt(),
    val pageForeground: Int = 0xFF1A1A1A.toInt(),
    val isDarkPage: Boolean = false,
) {
    SYSTEM,
    LIGHT,
    SEPIA(0xFFF6EFDF.toInt(), 0xFF3D3229.toInt(), false),
    DARK(0xFF1F1F1F.toInt(), 0xFFCECECE.toInt(), true),
    BLACK(0xFF000000.toInt(), 0xFFB8B8B8.toInt(), true),
    AMBER(0xFF18120C.toInt(), 0xFFD4A373.toInt(), true),
    NIGHT_RED(0xFF000000.toInt(), 0xFFC8605A.toInt(), true),
    CHARCOAL(0xFF211E1A.toInt(), 0xFFC9BEAD.toInt(), true),
}

/** Resolves the follow-system choice for a renderer that knows night mode. */
fun ReaderTheme.resolved(night: Boolean): ReaderTheme = when (this) {
    ReaderTheme.SYSTEM -> if (night) ReaderTheme.DARK else ReaderTheme.LIGHT
    else -> this
}

/** Human label used by theme pickers and the EPUB radial menu. */
val ReaderTheme.displayLabel: String
    get() = when (this) {
        ReaderTheme.SYSTEM -> "Follow system"
        ReaderTheme.BLACK -> "OLED Black"
        ReaderTheme.NIGHT_RED -> "Night red"
        else -> name.lowercase().replaceFirstChar { it.uppercase() }
    }

enum class ReaderFont { SERIF, SANS_SERIF, CUSTOM }

enum class LibraryLayout { BOOKCASE, FULL, BRIEF, THUMBNAILS, GRID }

/** Interface language chosen in Settings. */
enum class AppLanguage { ENGLISH, ROMANIAN }

/** Read-aloud voice language. AUTO follows the interface language. */
enum class TtsLanguage { AUTO, ENGLISH, ROMANIAN }

/** Resolves AUTO from the interface language so EPUB and Compose readers agree. */
fun ReaderSettings.ttsLanguageTag(): String = when (ttsLanguage) {
    TtsLanguage.ENGLISH -> "en"
    TtsLanguage.ROMANIAN -> "ro"
    TtsLanguage.AUTO -> if (language == AppLanguage.ROMANIAN) "ro" else "en"
}

enum class AiProvider {
    OPENAI,
    GEMINI,
    CLAUDE,
    DEEPSEEK,
    OPENROUTER,
    OPENAI_COMPATIBLE,
    /** Groq chat completions only; Cloudflare is a separate provider. */
    GROQ,
    /** Cloudflare Workers AI chat completions. */
    CLOUDFLARE_WORKERS_AI,
    NVIDIA_NIM,
    KILO_FREE,
    OLLAMA,
    /** A downloaded .litertlm model running fully on this device. */
    TINY_MODEL,
}

/** How an external (web-derived) book summary is produced. */
enum class ExternalSummaryProvider {
    /** Gemini Google Search grounding when a Gemini key exists, otherwise public catalogs. */
    AUTOMATIC,
    /** Wikipedia, Open Library and Google Books, then the current AI provider writes the summary. */
    CATALOGS,
    /** Gemini with the google_search tool; the model searches and cites pages itself. */
    GEMINI_GROUNDING,
    /** A user-supplied OpenAI-compatible endpoint that performs its own web search. */
    CUSTOM_ENDPOINT,
}

/** LLM chosen on the AI screen to write book/chapter/web summaries. */
enum class SummaryProvider {
    GROQ,
    GEMINI,
    CLOUDFLARE_WORKERS_AI,
}

/** Groq key for summaries: the AI field when Groq is the provider, otherwise Translation. */
fun AiSettings.summaryGroqKey(translation: TranslationSettings): String =
    (if (provider == AiProvider.GROQ) apiKey.trim() else "")
        .ifBlank { translation.groqKey.trim() }

/** Gemini key for summaries: the AI field when Gemini is the provider, otherwise Translation. */
fun AiSettings.summaryGeminiKey(translation: TranslationSettings): String =
    (if (provider == AiProvider.GEMINI) apiKey.trim() else "")
        .ifBlank { translation.geminiKey.trim() }

/** Cloudflare token for summaries: the AI field when Cloudflare is the provider, otherwise Translation. */
fun AiSettings.summaryCloudflareToken(translation: TranslationSettings): String =
    (if (provider == AiProvider.CLOUDFLARE_WORKERS_AI) apiKey.trim() else "")
        .ifBlank { translation.cloudflareToken.trim() }

/** True when the provider has everything it needs to run, so the chooser can disable it otherwise. */
fun AiSettings.isSummaryProviderAvailable(
    provider: SummaryProvider,
    translation: TranslationSettings,
): Boolean = when (provider) {
    SummaryProvider.GROQ -> summaryGroqKey(translation).isNotBlank()
    SummaryProvider.GEMINI -> summaryGeminiKey(translation).isNotBlank()
    SummaryProvider.CLOUDFLARE_WORKERS_AI ->
        translation.cloudflareAccountId.isNotBlank() &&
            summaryCloudflareToken(translation).isNotBlank()
}

/**
 * Provider highlighted and used for summaries. An explicit choice wins while it
 * still has credentials; otherwise it follows the AI provider, then the first
 * configured option so a working provider is never silently ignored.
 */
fun AiSettings.resolvedSummaryProvider(translation: TranslationSettings): SummaryProvider {
    val chosen = summaryProvider
    if (chosen != null && isSummaryProviderAvailable(chosen, translation)) return chosen
    val fromAi = when (provider) {
        AiProvider.GROQ -> SummaryProvider.GROQ
        AiProvider.GEMINI -> SummaryProvider.GEMINI
        AiProvider.CLOUDFLARE_WORKERS_AI -> SummaryProvider.CLOUDFLARE_WORKERS_AI
        else -> null
    }
    if (fromAi != null && isSummaryProviderAvailable(fromAi, translation)) return fromAi
    return SummaryProvider.entries.firstOrNull { isSummaryProviderAvailable(it, translation) }
        ?: chosen
        ?: SummaryProvider.GROQ
}

/**
 * The order of the constants is the order shown in the pickers and the order
 * Automatic tries: OpenRouter, MyMemory, Groq, Cloudflare, Gemini,
 * then the optional offline TinyModel.
 */
enum class TranslationModule {
    /**
     * OpenRouter, MyMemory, Groq, Cloudflare, Gemini, then Offline AI.
     * Keyed modules are skipped until their key is saved.
     */
    AUTOMATIC,
    /** OpenRouter chat completions using the reading companion's key. */
    OPENROUTER,
    /** Keyless public translation memory, used a few hundred bytes at a time. */
    MY_MEMORY,
    /** OpenAI-compatible Groq chat completions. Automatic adds Cloudflare separately. */
    GROQ,
    /** OpenAI-compatible Cloudflare Workers AI chat completions. */
    CLOUDFLARE_WORKERS_AI,
    GEMINI,
    NVIDIA_NIM,
    KILO_FREE,
    /** A downloaded TinyModels checkpoint used through the offline AI assistant. */
    LOCAL_AI,
}

/** Side-by-side translation providers. No key is needed for the first two. */
data class TranslationSettings(
    val module: TranslationModule = TranslationModule.AUTOMATIC,
    /** MyMemory source language code; empty until the user chooses one. "auto" is an explicit option. */
    val sourceLanguage: String = "",
    /** Target language code for all side-by-side modules; empty until the user chooses one. */
    val targetLanguage: String = "",
    val geminiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    /** Groq API key for the OpenAI-compatible chat completions endpoint. */
    val groqKey: String = "",
    val groqModel: String = "openai/gpt-oss-120b",
    /** Cloudflare account id (the hex id in the dashboard URL). */
    val cloudflareAccountId: String = "",
    /** Bearer token with Workers AI permission. */
    val cloudflareToken: String = "",
    val cloudflareModel: String = "@cf/zai-org/glm-4.7-flash",
)

/** Optional keys and filter for the scientific-article sources. */
data class ScientificSettings(
    val openAlexApiKey: String = "",
    val europeanaApiKey: String = "",
    val semanticScholarApiKey: String = "",
    val coreApiKey: String = "",
    val dplaApiKey: String = "",
    /** Optional Google Books key; without it the shared quota often returns 429. */
    val googleBooksApiKey: String = "",
    /** Free personal token from ui.adsabs.harvard.edu; NASA ADS is skipped without it. */
    val nasaAdsToken: String = "",
    /** Free key from the National Library of Australia; Trove is skipped without it. */
    val troveApiKey: String = "",
    /** Elsevier Scopus API key; Scopus is skipped without it. */
    val scopusApiKey: String = "",
    /** The Lens scholarly API token; The Lens is skipped without it. */
    val lensApiToken: String = "",
    /** Key for the web-search bridge used by databases without a public API. */
    val webSearchApiKey: String = "",
    /** Optional endpoint override for that bridge. */
    val webSearchEndpoint: String = "",
    /** Optional Crawl4AI endpoint for the clean reader's rendered fallback. */
    val crawl4aiEndpoint: String = "",
    /** Optional bearer token for that Crawl4AI endpoint. */
    val crawl4aiApiToken: String = "",
    val curatedOnly: Boolean = false,
)

/** Optional keys for the museum collections used by the art rotation. */
data class ArtSettings(
    /** Free key from data.rijksmuseum.nl; without it the Rijksmuseum source is skipped. */
    val rijksmuseumApiKey: String = "",
    /** API key from the Smithsonian Open Access API; required by the Smithsonian source. */
    val smithsonianApiKey: String = "",
)

/** Liseur-style dictionary, vocabulary and offline-pack settings. */
data class DictionarySettings(
    val lookupEnabled: Boolean = true,
    val onLongPress: Boolean = true,
    val baseUrl: String = DictionaryUrl.DEFAULT_BASE_URL,
    /** Language shown in the Wiktionary translation table; "none" disables it. */
    val altLanguage: String = "none",
    val target: String = "BUILT_IN",
    val autoSaveVocabulary: Boolean = true,
    val saveContext: Boolean = true,
    val newWordLimit: Int = 20,
    val reviewLimit: Int = 0,
)

data class AiSettings(
    val enabled: Boolean = false,
    val provider: AiProvider = AiProvider.OPENAI_COMPATIBLE,
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    /** Absolute path of the installed .litertlm file when provider is TINY_MODEL. */
    val localModelPath: String = "",
    val targetLanguage: String = "English",
    /** Maximum book text characters sent in one request. Keeps phone memory and costs bounded. */
    val maxContextChars: Int = 12_000,
    /** How web-derived book summaries are produced. */
    val externalSummaryProvider: ExternalSummaryProvider = ExternalSummaryProvider.AUTOMATIC,
    /** Display name for the custom endpoint, shown in the summary and settings. */
    val externalSummaryName: String = "",
    /** Base URL of a custom OpenAI-compatible web-search endpoint. */
    val externalSummaryBaseUrl: String = "https://api.perplexity.ai",
    /** Model used by the custom web-search endpoint. */
    val externalSummaryModel: String = "sonar",
    /** Key for the custom web-search endpoint or for Gemini grounding when no other Gemini key exists. */
    val externalSummaryApiKey: String = "",
    /** Provider chosen on the AI screen for summaries. Null follows the AI provider. */
    val summaryProvider: SummaryProvider? = null,
    /**
     * Each provider's own API key (by [AiProvider.name]). Switching provider
     * restores that provider's key instead of deleting the previous one.
     */
    val providerKeys: Map<String, String> = emptyMap(),
)

data class ReaderSettings(
    /**
     * Legacy global theme kept only so old backups still deserialize. Reading
     * themes now live in [formatThemes] with optional per-book overrides, so
     * this value is deliberately ignored by every reader.
     */
    val theme: ReaderTheme = ReaderTheme.SYSTEM,
    /** Default reading theme for each document format. Missing means [ReaderTheme.SYSTEM]. */
    val formatThemes: Map<BookFormat, ReaderTheme> = emptyMap(),
    /**
     * Theme used only by the News article reader. It is deliberately separate
     * from book themes, so changing it never touches library books or the rest
     * of the app. Defaults to the white paper look the article reader had.
     */
    val newsArticleTheme: ReaderTheme = ReaderTheme.LIGHT,
    /**
     * Body text size multiplier used only by the News article reader. 0.5f
     * keeps articles at half the book font size without touching book pages.
     */
    val newsTextScale: Float = 0.5f,
    val fontSizeSp: Int = 18,
    val lineHeightMultiplier: Float = 1.45f,
    val fontFamily: ReaderFont = ReaderFont.SERIF,
    val volumeKeysTurnPages: Boolean = false,
    val textToSpeechEnabled: Boolean = true,
    /** Speech rate multiplier, 0.5x–2x. */
    val ttsRate: Float = 1f,
    /** Voice pitch multiplier, 0.5x–2x. */
    val ttsPitch: Float = 1f,
    /** Sleep timer in minutes; 0 disables it. */
    val ttsSleepMinutes: Int = 0,
    /** Narration voice language. AUTO follows the interface language. */
    val ttsLanguage: TtsLanguage = TtsLanguage.AUTO,
    /** Daily page target used by Home and Statistics. */
    val dailyPageGoal: Int = 20,
    /** Rolling seven-day page target. */
    val weeklyPageGoal: Int = 100,
    val libraryLayout: LibraryLayout = LibraryLayout.BOOKCASE,
    val customFontPath: String? = null,
    val defaultHighlightColor: String = "YELLOW",
    val language: AppLanguage = AppLanguage.ENGLISH,
    /** Vivid app theme used by Find books, Science, AI, Radio, Audiobooks and Settings. */
    val appThemePresetId: String = AppThemeCatalog.DEFAULT_ID,
    val customAppThemeAccentArgb: Long = 0xFF38BDF8L,
    val customAppThemeSurfaceArgb: Long = 0xFF0B192CL,
    val ai: AiSettings = AiSettings(),
    val dictionary: DictionarySettings = DictionarySettings(),
    val translation: TranslationSettings = TranslationSettings(),
    val scientific: ScientificSettings = ScientificSettings(),
    val art: ArtSettings = ArtSettings(),
)

class SettingsRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)

    /** Encrypted values that exist but could not be decrypted in this process. */
    private val unreadableSecrets = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** True when load() fell back to defaults; secrets are then never overwritten. */
    private var loadFailed = false
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    init {
        // Older builds stored keys in plaintext. Move them into Keystore-backed
        // ciphertext without changing the in-memory values already loaded.
        migrateLegacySecrets()
        // The old single global theme is replaced by per-format defaults and
        // per-book overrides. Clear it once, including EPUB's old per-file theme.
        resetReadingThemesOnce()
    }

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        save(next)
    }

    fun updateAi(transform: (AiSettings) -> AiSettings) {
        update { it.copy(ai = transform(it.ai)) }
    }

    /**
     * Stores the key for the active provider in both places, so it survives a
     * later provider switch and an app restart.
     */
    fun updateAiApiKey(value: String) {
        updateAi { current ->
            current.copy(
                apiKey = value,
                providerKeys = AiKeyBook.store(
                    current.providerKeys,
                    current.provider.name,
                    value,
                ),
            )
        }
    }

    fun updateDictionary(transform: (DictionarySettings) -> DictionarySettings) {
        update { it.copy(dictionary = transform(it.dictionary)) }
    }

    fun updateTranslation(transform: (TranslationSettings) -> TranslationSettings) {
        update { it.copy(translation = transform(it.translation)) }
    }

    fun updateScientific(transform: (ScientificSettings) -> ScientificSettings) {
        update { it.copy(scientific = transform(it.scientific)) }
    }

    fun updateArt(transform: (ArtSettings) -> ArtSettings) {
        update { it.copy(art = transform(it.art)) }
    }

    /** Default reading theme for a format, or Follow system when unset. */
    fun themeForFormat(format: BookFormat): ReaderTheme =
        _settings.value.formatThemes[format] ?: ReaderTheme.SYSTEM

    /** Changes the default for a format; books with their own override keep it. */
    fun setThemeForFormat(format: BookFormat, theme: ReaderTheme) {
        update { settings ->
            settings.copy(formatThemes = settings.formatThemes + (format to theme))
        }
    }

    /** A book's explicit theme, or null when it still follows its format default. */
    fun themeForBook(bookId: String): ReaderTheme? =
        enumValueOrNull<ReaderTheme>(preferences.getString(bookThemeKey(bookId), null))

    /** Resolves the exact theme a reader should use. */
    fun resolvedTheme(bookId: String?, format: BookFormat): ReaderTheme =
        bookId?.let(::themeForBook) ?: themeForFormat(format)

    /** Saves a per-book override; other books of the same format are untouched. */
    fun setThemeForBook(bookId: String, theme: ReaderTheme) {
        preferences.edit().putString(bookThemeKey(bookId), theme.name).apply()
    }

    fun clearThemeForBook(bookId: String) {
        preferences.edit().remove(bookThemeKey(bookId)).apply()
    }

    /** Replaces every persisted setting from a restored backup. */
    fun replace(settings: ReaderSettings) {
        _settings.value = settings
        save(settings)
    }

    private fun load(): ReaderSettings = try {
        val aiProvider = enumValueOrNull<AiProvider>(preferences.getString(KEY_AI_PROVIDER, null))
            ?: AiProvider.OPENAI_COMPATIBLE
        val aiProviderKeys = loadProviderKeys()
        ReaderSettings(
            theme = ReaderTheme.SYSTEM,
            formatThemes = loadFormatThemes(),
            newsArticleTheme = enumValueOrNull<ReaderTheme>(
                preferences.getString(KEY_NEWS_ARTICLE_THEME, null),
            ) ?: ReaderTheme.LIGHT,
            fontSizeSp = preferences.getInt(KEY_FONT_SIZE, 18).coerceIn(12, 32),
            lineHeightMultiplier = preferences.getFloat(KEY_LINE_HEIGHT, 1.45f).coerceIn(1.0f, 2.2f),
            fontFamily = enumValueOrNull<ReaderFont>(preferences.getString(KEY_FONT_FAMILY, null)) ?: ReaderFont.SERIF,
            volumeKeysTurnPages = preferences.getBoolean(KEY_VOLUME_KEYS, false),
            textToSpeechEnabled = preferences.getBoolean(KEY_TTS, true),
            ttsRate = preferences.getFloat(KEY_TTS_RATE, 1f).coerceIn(0.5f, 2f),
            ttsPitch = preferences.getFloat(KEY_TTS_PITCH, 1f).coerceIn(0.5f, 2f),
            ttsSleepMinutes = preferences.getInt(KEY_TTS_SLEEP, 0).coerceIn(0, 120),
            ttsLanguage = enumValueOrNull<TtsLanguage>(preferences.getString(KEY_TTS_LANGUAGE, null))
                ?: TtsLanguage.AUTO,
            dailyPageGoal = preferences.getInt(KEY_DAILY_GOAL, 20).coerceIn(1, 500),
            weeklyPageGoal = preferences.getInt(KEY_WEEKLY_GOAL, 100).coerceIn(1, 5_000),
            libraryLayout = enumValueOrNull<LibraryLayout>(preferences.getString(KEY_LIBRARY_LAYOUT, null))
                ?: LibraryLayout.BOOKCASE,
            customFontPath = preferences.getString(KEY_CUSTOM_FONT, null),
            defaultHighlightColor = preferences.getString(KEY_HIGHLIGHT_COLOR, "YELLOW") ?: "YELLOW",
            language = enumValueOrNull<AppLanguage>(preferences.getString(KEY_APP_LANGUAGE, null))
                ?: AppLanguage.ENGLISH,
            appThemePresetId = preferences.getString(KEY_APP_THEME_PRESET, null)
                ?.takeIf { it.isNotBlank() }
                ?: AppThemeCatalog.DEFAULT_ID,
            customAppThemeAccentArgb = preferences.getLong(
                KEY_CUSTOM_APP_THEME_ACCENT,
                0xFF38BDF8L,
            ),
            customAppThemeSurfaceArgb = preferences.getLong(
                KEY_CUSTOM_APP_THEME_SURFACE,
                0xFF0B192CL,
            ),
            ai = AiSettings(
                enabled = preferences.getBoolean(KEY_AI_ENABLED, false),
                provider = aiProvider,
                baseUrl = preferences.getString(KEY_AI_BASE_URL, "https://api.openai.com/v1")
                    ?: "https://api.openai.com/v1",
                apiKey = aiProviderKeys[aiProvider.name]
                    ?: readSecret(KEY_AI_API_KEY),
                model = migrateAiModel(
                    aiProvider,
                    preferences.getString(KEY_AI_MODEL, null),
                ),
                localModelPath = preferences.getString(KEY_AI_LOCAL_MODEL, "").orEmpty(),
                targetLanguage = preferences.getString(KEY_AI_LANGUAGE, "English") ?: "English",
                maxContextChars = preferences.getInt(KEY_AI_MAX_CONTEXT, 12_000).coerceIn(2_000, 40_000),
                externalSummaryProvider = enumValueOrNull(
                    preferences.getString(KEY_AI_EXTERNAL_PROVIDER, null),
                ) ?: ExternalSummaryProvider.AUTOMATIC,
                externalSummaryName = preferences.getString(KEY_AI_EXTERNAL_NAME, "")
                    ?.trim().orEmpty(),
                externalSummaryBaseUrl = preferences.getString(
                    KEY_AI_EXTERNAL_BASE_URL,
                    "https://api.perplexity.ai",
                ) ?: "https://api.perplexity.ai",
                externalSummaryModel = preferences.getString(KEY_AI_EXTERNAL_MODEL, "sonar")
                    ?.trim().orEmpty().ifBlank { "sonar" },
                externalSummaryApiKey = readSecret(KEY_AI_EXTERNAL_KEY).trim(),
                summaryProvider = enumValueOrNull<SummaryProvider>(
                    preferences.getString(KEY_AI_SUMMARY_PROVIDER, null),
                ),
                providerKeys = aiProviderKeys,
            ),
            dictionary = DictionarySettings(
                lookupEnabled = preferences.getBoolean(KEY_DICTIONARY_ENABLED, true),
                onLongPress = preferences.getBoolean(KEY_DICTIONARY_LONG_PRESS, true),
                baseUrl = DictionaryUrl.normalise(
                    preferences.getString(KEY_DICTIONARY_BASE_URL, DictionaryUrl.DEFAULT_BASE_URL)
                        ?: DictionaryUrl.DEFAULT_BASE_URL,
                ) ?: DictionaryUrl.DEFAULT_BASE_URL,
                altLanguage = preferences.getString(KEY_DICTIONARY_ALT_LANGUAGE, "none") ?: "none",
                target = preferences.getString(KEY_DICTIONARY_TARGET, "BUILT_IN") ?: "BUILT_IN",
                autoSaveVocabulary = preferences.getBoolean(KEY_VOCABULARY_AUTO_SAVE, true),
                saveContext = preferences.getBoolean(KEY_VOCABULARY_SAVE_CONTEXT, true),
                newWordLimit = preferences.getInt(KEY_VOCABULARY_NEW_LIMIT, 20).coerceIn(0, 9999),
                reviewLimit = preferences.getInt(KEY_VOCABULARY_REVIEW_LIMIT, 0).coerceIn(0, 9999),
            ),
            translation = TranslationSettings(
                module = enumValueOrNull<TranslationModule>(
                    preferences.getString(KEY_TRANSLATION_MODULE, null),
                ) ?: TranslationModule.AUTOMATIC,
                sourceLanguage = preferences.getString(KEY_TRANSLATION_SOURCE, "")
                    .orEmpty().trim().take(35),
                targetLanguage = preferences.getString(KEY_TRANSLATION_TARGET, "")
                    .orEmpty().trim().take(35),
                geminiKey = readSecret(KEY_TRANSLATION_GEMINI_KEY),
                geminiModel = preferences.getString(KEY_TRANSLATION_GEMINI_MODEL, "gemini-3.5-flash-lite")
                    ?: "gemini-3.5-flash-lite",
                groqKey = readSecret(KEY_TRANSLATION_GROQ_KEY).trim(),
                groqModel = preferences.getString(
                    KEY_TRANSLATION_GROQ_MODEL,
                    "openai/gpt-oss-120b",
                )?.trim().orEmpty().ifBlank { "openai/gpt-oss-120b" },
                cloudflareAccountId = preferences.getString(
                    KEY_TRANSLATION_CLOUDFLARE_ACCOUNT,
                    "",
                )?.trim().orEmpty(),
                cloudflareToken = readSecret(KEY_TRANSLATION_CLOUDFLARE_TOKEN).trim(),
                cloudflareModel = preferences.getString(
                    KEY_TRANSLATION_CLOUDFLARE_MODEL,
                    "@cf/zai-org/glm-4.7-flash",
                )?.trim().orEmpty().ifBlank { "@cf/zai-org/glm-4.7-flash" },
            ),
            scientific = ScientificSettings(
                openAlexApiKey = readSecret(KEY_SCIENTIFIC_OPENALEX_KEY).trim(),
                europeanaApiKey = readSecret(KEY_SCIENTIFIC_EUROPEANA_KEY).trim(),
                semanticScholarApiKey = readSecret(KEY_SCIENTIFIC_SEMANTIC_SCHOLAR_KEY).trim(),
                coreApiKey = readSecret(KEY_SCIENTIFIC_CORE_KEY).trim(),
                dplaApiKey = readSecret(KEY_SCIENTIFIC_DPLA_KEY).trim(),
                googleBooksApiKey = readSecret(KEY_SCIENTIFIC_GOOGLE_BOOKS_KEY).trim(),
                nasaAdsToken = readSecret(KEY_SCIENTIFIC_NASA_ADS_TOKEN).trim(),
                troveApiKey = readSecret(KEY_SCIENTIFIC_TROVE_KEY).trim(),
                scopusApiKey = readSecret(KEY_SCIENTIFIC_SCOPUS_KEY).trim(),
                lensApiToken = readSecret(KEY_SCIENTIFIC_LENS_TOKEN).trim(),
                webSearchApiKey = readSecret(KEY_SCIENTIFIC_WEB_SEARCH_KEY).trim(),
                webSearchEndpoint = preferences.getString(KEY_SCIENTIFIC_WEB_SEARCH_ENDPOINT, "")
                    ?.trim()
                    .orEmpty(),
                crawl4aiEndpoint = preferences.getString(KEY_SCIENTIFIC_CRAWL4AI_ENDPOINT, "")
                    ?.trim()
                    .orEmpty(),
                crawl4aiApiToken = readSecret(KEY_SCIENTIFIC_CRAWL4AI_TOKEN).trim(),
                curatedOnly = preferences.getBoolean(KEY_SCIENTIFIC_CURATED_ONLY, false),
            ),
            art = ArtSettings(
                rijksmuseumApiKey = readSecret(KEY_ART_RIJKSMUSEUM_KEY).trim(),
                smithsonianApiKey = readSecret(KEY_ART_SMITHSONIAN_KEY).trim(),
            ),
        )
    } catch (_: Exception) {
        // One unreadable preference must not make the next save erase every
        // stored API key. Defaults are used for the session, secrets are kept.
        loadFailed = true
        ReaderSettings()
    }

    private fun loadProviderKeys(): Map<String, String> = buildMap {
        AiProvider.entries.forEach { provider ->
            val key = providerKeyPref(provider)
            val stored = preferences.getString(key, null) ?: return@forEach
            val value = SecretStore.decryptOrNull(stored)
            if (value == null) {
                unreadableSecrets += key
                return@forEach
            }
            if (value.isNotEmpty()) put(provider.name, value)
        }
    }

    /** Reads a secret and remembers values that could not be decrypted. */
    private fun readSecret(key: String): String {
        val value = SecretStore.decryptOrNull(preferences.getString(key, ""))
        if (value == null) {
            unreadableSecrets += key
            return ""
        }
        return value
    }

    /**
     * Writes a secret unless the existing value is unreadable and the new one
     * is empty. That empty field means "could not decrypt", not "delete".
     */
    private fun android.content.SharedPreferences.Editor.putSecret(
        key: String,
        plain: String,
    ): android.content.SharedPreferences.Editor {
        if (plain.isEmpty() && (loadFailed || key in unreadableSecrets)) return this
        unreadableSecrets -= key
        return putString(key, SecretStore.encrypt(plain))
    }

    private fun providerKeyPref(provider: AiProvider) = "ai_provider_key_${provider.name}"

    private fun loadFormatThemes(): Map<BookFormat, ReaderTheme> = buildMap {
        BookFormat.entries.forEach { format ->
            val stored = preferences.getString(formatThemeKey(format), null)
            val theme = enumValueOrNull<ReaderTheme>(stored) ?: return@forEach
            put(format, theme)
        }
    }

    /**
     * One-time reset from the old app-wide theme to the new per-format and
     * per-book scheme. EPUB's legacy preference files are ignored from now on,
     * so clearing the book overrides here also clears those per-file themes.
     */
    private fun resetReadingThemesOnce() {
        if (preferences.getBoolean(KEY_THEME_RESET_DONE, false)) return
        val editor = preferences.edit()
        editor.putString(KEY_THEME, ReaderTheme.SYSTEM.name)
        BookFormat.entries.forEach { format ->
            editor.putString(formatThemeKey(format), ReaderTheme.SYSTEM.name)
        }
        preferences.all.keys
            .filter { it.startsWith(BOOK_THEME_PREFIX) }
            .forEach { key -> editor.remove(key) }
        editor.putBoolean(KEY_THEME_RESET_DONE, true)
        editor.apply()
        _settings.value = _settings.value.copy(
            theme = ReaderTheme.SYSTEM,
            formatThemes = emptyMap(),
        )
    }

    private fun save(settings: ReaderSettings) {
        val editor = preferences.edit()
            .putString(KEY_THEME, settings.theme.name)
            .putString(KEY_NEWS_ARTICLE_THEME, settings.newsArticleTheme.name)
            .putInt(KEY_FONT_SIZE, settings.fontSizeSp)
            .putFloat(KEY_LINE_HEIGHT, settings.lineHeightMultiplier)
            .putString(KEY_FONT_FAMILY, settings.fontFamily.name)
            .putBoolean(KEY_VOLUME_KEYS, settings.volumeKeysTurnPages)
            .putBoolean(KEY_TTS, settings.textToSpeechEnabled)
            .putFloat(KEY_TTS_RATE, settings.ttsRate)
            .putFloat(KEY_TTS_PITCH, settings.ttsPitch)
            .putInt(KEY_TTS_SLEEP, settings.ttsSleepMinutes)
            .putString(KEY_TTS_LANGUAGE, settings.ttsLanguage.name)
            .putInt(KEY_DAILY_GOAL, settings.dailyPageGoal)
            .putInt(KEY_WEEKLY_GOAL, settings.weeklyPageGoal)
            .putString(KEY_LIBRARY_LAYOUT, settings.libraryLayout.name)
            .putString(KEY_CUSTOM_FONT, settings.customFontPath)
            .putString(KEY_HIGHLIGHT_COLOR, settings.defaultHighlightColor)
            .putString(KEY_APP_LANGUAGE, settings.language.name)
            .putString(KEY_APP_THEME_PRESET, settings.appThemePresetId)
            .putLong(KEY_CUSTOM_APP_THEME_ACCENT, settings.customAppThemeAccentArgb)
            .putLong(KEY_CUSTOM_APP_THEME_SURFACE, settings.customAppThemeSurfaceArgb)
            .putBoolean(KEY_AI_ENABLED, settings.ai.enabled)
            .putString(KEY_AI_PROVIDER, settings.ai.provider.name)
            .putString(KEY_AI_BASE_URL, settings.ai.baseUrl)
            .putSecret(KEY_AI_API_KEY, settings.ai.apiKey)
            .putString(KEY_AI_MODEL, settings.ai.model)
            .putString(KEY_AI_LOCAL_MODEL, settings.ai.localModelPath)
            .putString(KEY_AI_LANGUAGE, settings.ai.targetLanguage)
            .putInt(KEY_AI_MAX_CONTEXT, settings.ai.maxContextChars)
            .putString(KEY_AI_EXTERNAL_PROVIDER, settings.ai.externalSummaryProvider.name)
            .putString(KEY_AI_EXTERNAL_NAME, settings.ai.externalSummaryName)
            .putString(KEY_AI_EXTERNAL_BASE_URL, settings.ai.externalSummaryBaseUrl)
            .putString(KEY_AI_EXTERNAL_MODEL, settings.ai.externalSummaryModel)
            .putSecret(KEY_AI_EXTERNAL_KEY, settings.ai.externalSummaryApiKey)
            .putString(KEY_AI_SUMMARY_PROVIDER, settings.ai.summaryProvider?.name.orEmpty())
            .putBoolean(KEY_DICTIONARY_ENABLED, settings.dictionary.lookupEnabled)
            .putBoolean(KEY_DICTIONARY_LONG_PRESS, settings.dictionary.onLongPress)
            .putString(KEY_DICTIONARY_BASE_URL, settings.dictionary.baseUrl)
            .putString(KEY_DICTIONARY_ALT_LANGUAGE, settings.dictionary.altLanguage)
            .putString(KEY_DICTIONARY_TARGET, settings.dictionary.target)
            .putBoolean(KEY_VOCABULARY_AUTO_SAVE, settings.dictionary.autoSaveVocabulary)
            .putBoolean(KEY_VOCABULARY_SAVE_CONTEXT, settings.dictionary.saveContext)
            .putInt(KEY_VOCABULARY_NEW_LIMIT, settings.dictionary.newWordLimit)
            .putInt(KEY_VOCABULARY_REVIEW_LIMIT, settings.dictionary.reviewLimit)
            .putString(KEY_TRANSLATION_MODULE, settings.translation.module.name)
            .putString(KEY_TRANSLATION_SOURCE, settings.translation.sourceLanguage)
            .putString(KEY_TRANSLATION_TARGET, settings.translation.targetLanguage)
            .putSecret(KEY_TRANSLATION_GEMINI_KEY, settings.translation.geminiKey)
            .putString(KEY_TRANSLATION_GEMINI_MODEL, settings.translation.geminiModel)
            .putSecret(KEY_TRANSLATION_GROQ_KEY, settings.translation.groqKey)
            .putString(KEY_TRANSLATION_GROQ_MODEL, settings.translation.groqModel)
            .putString(
                KEY_TRANSLATION_CLOUDFLARE_ACCOUNT,
                settings.translation.cloudflareAccountId,
            )
            .putSecret(KEY_TRANSLATION_CLOUDFLARE_TOKEN, settings.translation.cloudflareToken)
            .putString(KEY_TRANSLATION_CLOUDFLARE_MODEL, settings.translation.cloudflareModel)
            .putSecret(KEY_SCIENTIFIC_OPENALEX_KEY, settings.scientific.openAlexApiKey)
            .putSecret(KEY_SCIENTIFIC_EUROPEANA_KEY, settings.scientific.europeanaApiKey)
            .putSecret(KEY_SCIENTIFIC_SEMANTIC_SCHOLAR_KEY, settings.scientific.semanticScholarApiKey)
            .putSecret(KEY_SCIENTIFIC_CORE_KEY, settings.scientific.coreApiKey)
            .putSecret(KEY_SCIENTIFIC_DPLA_KEY, settings.scientific.dplaApiKey)
            .putSecret(KEY_SCIENTIFIC_GOOGLE_BOOKS_KEY, settings.scientific.googleBooksApiKey)
            .putSecret(KEY_SCIENTIFIC_NASA_ADS_TOKEN, settings.scientific.nasaAdsToken)
            .putSecret(KEY_SCIENTIFIC_TROVE_KEY, settings.scientific.troveApiKey)
            .putSecret(KEY_SCIENTIFIC_SCOPUS_KEY, settings.scientific.scopusApiKey)
            .putSecret(KEY_SCIENTIFIC_LENS_TOKEN, settings.scientific.lensApiToken)
            .putSecret(KEY_SCIENTIFIC_WEB_SEARCH_KEY, settings.scientific.webSearchApiKey)
            .putString(
                KEY_SCIENTIFIC_WEB_SEARCH_ENDPOINT,
                settings.scientific.webSearchEndpoint,
            )
            .putString(
                KEY_SCIENTIFIC_CRAWL4AI_ENDPOINT,
                settings.scientific.crawl4aiEndpoint,
            )
            .putSecret(
                KEY_SCIENTIFIC_CRAWL4AI_TOKEN,
                settings.scientific.crawl4aiApiToken,
            )
            .putBoolean(KEY_SCIENTIFIC_CURATED_ONLY, settings.scientific.curatedOnly)
            .putSecret(KEY_ART_RIJKSMUSEUM_KEY, settings.art.rijksmuseumApiKey)
            .putSecret(KEY_ART_SMITHSONIAN_KEY, settings.art.smithsonianApiKey)
        // One encrypted preference per provider, so no switch can overwrite
        // another provider's key.
        AiProvider.entries.forEach { provider ->
            editor.putSecret(
                providerKeyPref(provider),
                settings.ai.providerKeys[provider.name].orEmpty(),
            )
        }
        BookFormat.entries.forEach { format ->
            editor.putString(
                formatThemeKey(format),
                (settings.formatThemes[format] ?: ReaderTheme.SYSTEM).name,
            )
        }
        editor.apply()
        syncToAiSettingsStore(settings)
    }

    private fun syncToAiSettingsStore(settings: ReaderSettings) {
        runCatching {
            val store = com.citigen.reader.CitigenApp.instanceOrNull()?.aiSettingsStore ?: return
            val ai = settings.ai
            val tr = settings.translation
            val geminiKey = ai.providerKeys[AiProvider.GEMINI.name].orEmpty()
                .ifBlank { if (ai.provider == AiProvider.GEMINI) ai.apiKey else "" }
                .ifBlank { tr.geminiKey }
                .trim()
            val openRouterKey = ai.providerKeys[AiProvider.OPENROUTER.name].orEmpty()
                .ifBlank { if (ai.provider == AiProvider.OPENROUTER) ai.apiKey else "" }
                .trim()
            val groqKey = ai.providerKeys[AiProvider.GROQ.name].orEmpty()
                .ifBlank { if (ai.provider == AiProvider.GROQ) ai.apiKey else "" }
                .ifBlank { tr.groqKey }
                .trim()
            val cfToken = ai.providerKeys[AiProvider.CLOUDFLARE_WORKERS_AI.name].orEmpty()
                .ifBlank { if (ai.provider == AiProvider.CLOUDFLARE_WORKERS_AI) ai.apiKey else "" }
                .ifBlank { tr.cloudflareToken }
                .trim()
            val cfAccountId = tr.cloudflareAccountId.trim()
            val nvidiaKey = ai.providerKeys[AiProvider.NVIDIA_NIM.name].orEmpty()
                .ifBlank { if (ai.provider == AiProvider.NVIDIA_NIM) ai.apiKey else "" }
                .trim()
            val preferred = when (ai.provider) {
                AiProvider.GEMINI -> ActiveAiEngine.GEMINI
                AiProvider.OPENROUTER -> ActiveAiEngine.OPENROUTER
                AiProvider.GROQ -> ActiveAiEngine.GROQ
                AiProvider.CLOUDFLARE_WORKERS_AI -> ActiveAiEngine.CLOUDFLARE
                else -> null
            }
            store.update { current ->
                current.copy(
                    geminiApiKey = geminiKey.ifBlank { current.geminiApiKey },
                    geminiModel = if (ai.provider == AiProvider.GEMINI && ai.model.isNotBlank()) {
                        ai.model.trim()
                    } else {
                        tr.geminiModel.ifBlank { current.geminiModel }
                    },
                    openRouterApiKey = openRouterKey.ifBlank { current.openRouterApiKey },
                    openRouterModel = if (ai.provider == AiProvider.OPENROUTER && ai.model.isNotBlank()) {
                        ai.model.trim()
                    } else {
                        current.openRouterModel
                    },
                    groqApiKey = groqKey.ifBlank { current.groqApiKey },
                    groqModel = if (ai.provider == AiProvider.GROQ && ai.model.isNotBlank()) {
                        ai.model.trim()
                    } else {
                        tr.groqModel.ifBlank { current.groqModel }
                    },
                    cloudflareAccountId = cfAccountId.ifBlank { current.cloudflareAccountId },
                    cloudflareApiToken = cfToken.ifBlank { current.cloudflareApiToken },
                    nvidiaApiKey = nvidiaKey.ifBlank { current.nvidiaApiKey },
                    cloudflareModel = if (ai.provider == AiProvider.CLOUDFLARE_WORKERS_AI && ai.model.isNotBlank()) {
                        ai.model.trim()
                    } else {
                        tr.cloudflareModel.ifBlank { current.cloudflareModel }
                    },
                    preferredEngine = current.preferredEngine,
                )
            }
        }
    }


    private fun migrateLegacySecrets() {
        val secretKeys = listOf(
            KEY_AI_API_KEY,
            KEY_AI_EXTERNAL_KEY,
            KEY_TRANSLATION_GEMINI_KEY,
            KEY_TRANSLATION_GROQ_KEY,
            KEY_TRANSLATION_CLOUDFLARE_TOKEN,
            KEY_SCIENTIFIC_OPENALEX_KEY,
            KEY_SCIENTIFIC_EUROPEANA_KEY,
            KEY_SCIENTIFIC_SEMANTIC_SCHOLAR_KEY,
            KEY_SCIENTIFIC_CORE_KEY,
            KEY_SCIENTIFIC_DPLA_KEY,
            KEY_SCIENTIFIC_GOOGLE_BOOKS_KEY,
            KEY_SCIENTIFIC_NASA_ADS_TOKEN,
            KEY_SCIENTIFIC_TROVE_KEY,
            KEY_SCIENTIFIC_SCOPUS_KEY,
            KEY_SCIENTIFIC_LENS_TOKEN,
            KEY_SCIENTIFIC_WEB_SEARCH_KEY,
            KEY_SCIENTIFIC_CRAWL4AI_TOKEN,
            KEY_ART_RIJKSMUSEUM_KEY,
        )
        val legacy = secretKeys.mapNotNull { key ->
            val stored = preferences.getString(key, null)
            if (!stored.isNullOrEmpty() && !SecretStore.isStoredSecurely(stored)) {
                key to stored
            } else {
                null
            }
        }
        if (legacy.isEmpty()) return
        val editor = preferences.edit()
        legacy.forEach { (key, plaintext) ->
            editor.putString(key, SecretStore.encrypt(plaintext))
        }
        editor.apply()
    }

    private inline fun <reified T : Enum<T>> enumValueOrNull(value: String?): T? =
        value?.let { runCatching { enumValueOf<T>(it) }.getOrNull() }

    private fun migrateAiModel(provider: AiProvider, saved: String?): String {
        val model = saved?.takeIf { it.isNotBlank() } ?: return defaultAiModel(provider)
        return if (provider == AiProvider.GEMINI &&
            model in setOf("gemini-1.5-flash", "gemini-4-hydrogen")
        ) {
            "gemini-3.5-flash-lite"
        } else {
            model
        }
    }

    private fun defaultAiModel(provider: AiProvider): String = when (provider) {
        AiProvider.OPENAI -> "gpt-4o-mini"
        AiProvider.GEMINI -> "gemini-3.5-flash-lite"
        AiProvider.CLAUDE -> "claude-3-5-haiku-latest"
        AiProvider.DEEPSEEK -> "deepseek-chat"
        AiProvider.OPENROUTER -> "openai/gpt-4o-mini"
        AiProvider.OPENAI_COMPATIBLE -> "gpt-4o-mini"
        AiProvider.GROQ -> "openai/gpt-oss-120b"
        AiProvider.CLOUDFLARE_WORKERS_AI -> "@cf/zai-org/glm-4.7-flash"
        AiProvider.NVIDIA_NIM -> "nvidia/nemotron-3-ultra-550b-a55b"
        AiProvider.KILO_FREE -> "kilo-auto/free"
        AiProvider.OLLAMA -> "llama3.1"
        AiProvider.TINY_MODEL -> "Local TinyModel"
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_NEWS_ARTICLE_THEME = "news_article_theme"
        const val KEY_APP_THEME_PRESET = "app_theme_preset"
        const val KEY_CUSTOM_APP_THEME_ACCENT = "custom_app_theme_accent"
        const val KEY_CUSTOM_APP_THEME_SURFACE = "custom_app_theme_surface"
        const val KEY_THEME_RESET_DONE = "reading_theme_reset_v2"
        const val FORMAT_THEME_PREFIX = "format_theme_"
        const val BOOK_THEME_PREFIX = "book_theme_"

        fun formatThemeKey(format: BookFormat): String = FORMAT_THEME_PREFIX + format.name

        fun bookThemeKey(bookId: String): String = BOOK_THEME_PREFIX + bookId

        const val KEY_FONT_SIZE = "font_size"
        const val KEY_LINE_HEIGHT = "line_height"
        const val KEY_FONT_FAMILY = "font_family"
        const val KEY_VOLUME_KEYS = "volume_keys"
        const val KEY_TTS = "tts"
        const val KEY_TTS_RATE = "tts_rate"
        const val KEY_TTS_PITCH = "tts_pitch"
        const val KEY_TTS_SLEEP = "tts_sleep_minutes"
        const val KEY_TTS_LANGUAGE = "tts_language"
        const val KEY_DAILY_GOAL = "daily_page_goal"
        const val KEY_WEEKLY_GOAL = "weekly_page_goal"
        const val KEY_LIBRARY_LAYOUT = "library_layout"
        const val KEY_CUSTOM_FONT = "custom_font"
        const val KEY_HIGHLIGHT_COLOR = "highlight_color"
        const val KEY_APP_LANGUAGE = "app_language"
        const val KEY_AI_ENABLED = "ai_enabled"
        const val KEY_AI_PROVIDER = "ai_provider"
        const val KEY_AI_BASE_URL = "ai_base_url"
        const val KEY_AI_API_KEY = "ai_api_key"
        const val KEY_AI_MODEL = "ai_model"
        const val KEY_AI_LOCAL_MODEL = "ai_local_model"
        const val KEY_AI_LANGUAGE = "ai_language"
        const val KEY_AI_MAX_CONTEXT = "ai_max_context"
        const val KEY_AI_EXTERNAL_PROVIDER = "ai_external_provider"
        const val KEY_AI_EXTERNAL_NAME = "ai_external_name"
        const val KEY_AI_EXTERNAL_BASE_URL = "ai_external_base_url"
        const val KEY_AI_EXTERNAL_MODEL = "ai_external_model"
        const val KEY_AI_EXTERNAL_KEY = "ai_external_key"
        const val KEY_AI_SUMMARY_PROVIDER = "ai_summary_provider"
        const val KEY_DICTIONARY_ENABLED = "dictionary_lookup_enabled"
        const val KEY_DICTIONARY_LONG_PRESS = "dictionary_on_long_press"
        const val KEY_DICTIONARY_BASE_URL = "dictionary_base_url"
        const val KEY_DICTIONARY_ALT_LANGUAGE = "dictionary_alt_language"
        const val KEY_DICTIONARY_TARGET = "definition_target"
        const val KEY_VOCABULARY_AUTO_SAVE = "vocabulary_auto_save"
        const val KEY_VOCABULARY_SAVE_CONTEXT = "vocabulary_save_context"
        const val KEY_VOCABULARY_NEW_LIMIT = "vocabulary_new_limit"
        const val KEY_VOCABULARY_REVIEW_LIMIT = "vocabulary_review_limit"
        const val KEY_TRANSLATION_MODULE = "translation_module"
        const val KEY_TRANSLATION_SOURCE = "translation_source_language"
        const val KEY_TRANSLATION_TARGET = "translation_target_language"
        const val KEY_TRANSLATION_GEMINI_KEY = "translation_gemini_key"
        const val KEY_TRANSLATION_GEMINI_MODEL = "translation_gemini_model"
        const val KEY_TRANSLATION_GROQ_KEY = "translation_groq_key"
        const val KEY_TRANSLATION_GROQ_MODEL = "translation_groq_model"
        const val KEY_TRANSLATION_CLOUDFLARE_ACCOUNT = "translation_cloudflare_account"
        const val KEY_TRANSLATION_CLOUDFLARE_TOKEN = "translation_cloudflare_token"
        const val KEY_TRANSLATION_CLOUDFLARE_MODEL = "translation_cloudflare_model"
        const val KEY_SCIENTIFIC_OPENALEX_KEY = "scientific_openalex_api_key"
        const val KEY_SCIENTIFIC_EUROPEANA_KEY = "scientific_europeana_api_key"
        const val KEY_SCIENTIFIC_SEMANTIC_SCHOLAR_KEY = "scientific_semantic_scholar_api_key"
        const val KEY_SCIENTIFIC_CORE_KEY = "scientific_core_api_key"
        const val KEY_SCIENTIFIC_DPLA_KEY = "scientific_dpla_api_key"
        const val KEY_SCIENTIFIC_GOOGLE_BOOKS_KEY = "scientific_google_books_api_key"
        const val KEY_SCIENTIFIC_NASA_ADS_TOKEN = "scientific_nasa_ads_token"
        const val KEY_SCIENTIFIC_TROVE_KEY = "scientific_trove_api_key"
        const val KEY_SCIENTIFIC_SCOPUS_KEY = "scientific_scopus_api_key"
        const val KEY_SCIENTIFIC_LENS_TOKEN = "scientific_lens_api_token"
        const val KEY_SCIENTIFIC_WEB_SEARCH_KEY = "scientific_web_search_api_key"
        const val KEY_SCIENTIFIC_WEB_SEARCH_ENDPOINT = "scientific_web_search_endpoint"
        const val KEY_SCIENTIFIC_CRAWL4AI_ENDPOINT = "scientific_crawl4ai_endpoint"
        const val KEY_SCIENTIFIC_CRAWL4AI_TOKEN = "scientific_crawl4ai_token"
        const val KEY_SCIENTIFIC_CURATED_ONLY = "scientific_curated_only"
        const val KEY_ART_RIJKSMUSEUM_KEY = "art_rijksmuseum_api_key"
        const val KEY_ART_SMITHSONIAN_KEY = "art_smithsonian_api_key"
    }
}
