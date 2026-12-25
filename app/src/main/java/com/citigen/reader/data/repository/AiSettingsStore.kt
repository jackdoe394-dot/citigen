package com.citigen.reader.data.repository

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AiSettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("citigen_ai_settings", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(readFromPrefs())
    val config: StateFlow<AiRoutingConfig> = _config.asStateFlow()

    fun currentConfig(): AiRoutingConfig = _config.value

    fun update(transform: (AiRoutingConfig) -> AiRoutingConfig) {
        // Strip a pasted second line and reject a whitespace model immediately,
        // while still allowing the field to be cleared for editing.
        val updated = transform(_config.value).cleanedForState()
        writeToPrefs(updated)
        _config.value = updated
    }

    private fun readFromPrefs(): AiRoutingConfig {
        val defaults = AiRoutingConfig()
        val preferredRaw = prefs.getString("preferred_engine", null)
        val preferred = preferredRaw?.let { name ->
            ActiveAiEngine.entries.firstOrNull { it.name == name && it != ActiveAiEngine.NONE }
        }

        fun loadSecret(key: String, default: String): String {
            val raw = prefs.getString(key, null) ?: return default
            if (raw.isEmpty()) return ""
            if (!SecretStore.isStoredSecurely(raw)) {
                val encrypted = SecretStore.encrypt(raw)
                if (encrypted.isNotEmpty()) {
                    prefs.edit { putString(key, encrypted) }
                }
                return raw
            }
            return SecretStore.decryptOrNull(raw) ?: ""
        }

        return AiRoutingConfig(
            geminiApiKey = loadSecret("gemini_key", defaults.geminiApiKey).trim(),
            geminiModel = sanitizeModel(
                prefs.getString("gemini_model", defaults.geminiModel).orEmpty(),
                defaults.geminiModel,
            ),
            openRouterApiKey = loadSecret("openrouter_key", defaults.openRouterApiKey).trim(),
            openRouterModel = sanitizeModel(
                prefs.getString("openrouter_model", defaults.openRouterModel).orEmpty(),
                defaults.openRouterModel,
            ),
            groqApiKey = loadSecret("groq_key", defaults.groqApiKey).trim(),
            groqModel = sanitizeModel(
                prefs.getString("groq_model", defaults.groqModel).orEmpty(),
                defaults.groqModel,
            ),
            cloudflareAccountId = prefs.getString("cf_account_id", defaults.cloudflareAccountId).orEmpty().trim(),
            cloudflareApiToken = loadSecret("cf_api_token", defaults.cloudflareApiToken).trim(),
            cloudflareModel = sanitizeModel(
                prefs.getString("cf_model", defaults.cloudflareModel).orEmpty(),
                defaults.cloudflareModel,
            ),
            nvidiaApiKey = loadSecret("nvidia_key", defaults.nvidiaApiKey).trim(),
            nvidiaModel = sanitizeModel(prefs.getString("nvidia_model", defaults.nvidiaModel).orEmpty(), defaults.nvidiaModel),
            kiloFallbackEnabled = prefs.getBoolean("kilo_fallback_enabled", defaults.kiloFallbackEnabled),
            tavilyApiKey = loadSecret("tavily_key", defaults.tavilyApiKey).trim(),
            preferredEngine = preferred,
        )
    }

    private fun writeToPrefs(c: AiRoutingConfig) {
        prefs.edit {
            putString("gemini_key", SecretStore.encrypt(c.geminiApiKey.trim()))
            putString("gemini_model", sanitizeModel(c.geminiModel, AiRoutingConfig().geminiModel))
            putString("openrouter_key", SecretStore.encrypt(c.openRouterApiKey.trim()))
            putString("openrouter_model", sanitizeModel(c.openRouterModel, AiRoutingConfig().openRouterModel))
            putString("groq_key", SecretStore.encrypt(c.groqApiKey.trim()))
            putString("groq_model", sanitizeModel(c.groqModel, AiRoutingConfig().groqModel))
            putString("cf_account_id", c.cloudflareAccountId.trim())
            putString("cf_api_token", SecretStore.encrypt(c.cloudflareApiToken.trim()))
            putString("cf_model", sanitizeModel(c.cloudflareModel, AiRoutingConfig().cloudflareModel))
            putString("nvidia_key", SecretStore.encrypt(c.nvidiaApiKey.trim()))
            putString("nvidia_model", sanitizeModel(c.nvidiaModel, AiRoutingConfig().nvidiaModel))
            putBoolean("kilo_fallback_enabled", c.kiloFallbackEnabled)
            putString("tavily_key", SecretStore.encrypt(c.tavilyApiKey.trim()))
            putString("preferred_engine", c.preferredEngine?.name)
        }
    }

    private fun AiRoutingConfig.cleanedForState(): AiRoutingConfig {
        val defaults = AiRoutingConfig()
        return copy(
            geminiModel = cleanedModel(geminiModel, defaults.geminiModel),
            openRouterModel = cleanedModel(openRouterModel, defaults.openRouterModel),
            groqModel = cleanedModel(groqModel, defaults.groqModel),
            cloudflareModel = cleanedModel(cloudflareModel, defaults.cloudflareModel),
            nvidiaModel = cleanedModel(nvidiaModel, defaults.nvidiaModel),
        )
    }

    /** Keeps the field editable when empty, but rejects pasted extra lines. */
    private fun cleanedModel(raw: String, fallback: String): String {
        if (raw.contains('\n') || raw.contains('\r')) return fallback
        val token = raw.trim()
        return when {
            token.isEmpty() -> ""
            token.contains(' ') || token.contains('\t') -> fallback
            else -> token
        }
    }

    /**
     * Model IDs are a single token with no whitespace. A stray paste from the
     * clipboard can append a newline and a second line, which used to produce
     * a valid-looking but broken model such as "llama-prompt-guard-2-22m\n...".
     * A multi-line value is treated as corrupted and reset to the default.
     */
    private fun sanitizeModel(raw: String, fallback: String): String {
        if (raw.contains('\n') || raw.contains('\r')) return fallback
        val token = raw.trim()
        return token.takeIf {
            it.isNotEmpty() && !it.contains(' ') && !it.contains('\t')
        } ?: fallback
    }
}
