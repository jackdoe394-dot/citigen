package com.citigen.reader.data.opds

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
private data class CatalogStoreState(
    val customCatalogs: List<CatalogSourceConfig> = emptyList(),
    val disabledIds: Set<String> = emptySet(),
    val preferredFormats: Map<String, CatalogFormat> = emptyMap(),
    val globalPreferredFormat: CatalogFormat = CatalogFormat.EPUB,
    val credentials: Map<String, CatalogAuthCredentials> = emptyMap(),
    val remoteCatalogs: List<CatalogSourceConfig> = emptyList(),
    val remoteSynced: Boolean = false,
)

class CatalogStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    private val _state = MutableStateFlow(load())
    private val _catalogs = MutableStateFlow(buildCatalogList(_state.value))
    val catalogs: StateFlow<List<CatalogSourceConfig>> = _catalogs.asStateFlow()

    val globalPreferredFormat: CatalogFormat
        get() = _state.value.globalPreferredFormat

    fun isEnabled(sourceId: String): Boolean = sourceId !in _state.value.disabledIds

    fun preferredFormatFor(sourceId: String): CatalogFormat =
        _state.value.preferredFormats[sourceId] ?: _state.value.globalPreferredFormat

    fun credentialsFor(sourceId: String): CatalogAuthCredentials? =
        _state.value.credentials[sourceId]?.takeIf { it.isConfigured() }

    fun catalogById(sourceId: String): CatalogSourceConfig? =
        _catalogs.value.firstOrNull { it.id == sourceId }

    fun setEnabled(sourceId: String, enabled: Boolean) = mutate { cur ->
        val next = if (enabled) cur.disabledIds - sourceId else cur.disabledIds + sourceId
        cur.copy(disabledIds = next)
    }

    fun setGlobalPreferredFormat(format: CatalogFormat) = mutate { cur ->
        cur.copy(globalPreferredFormat = format)
    }

    fun setPreferredFormat(sourceId: String, format: CatalogFormat?) = mutate { cur ->
        val map = cur.preferredFormats.toMutableMap()
        if (format == null) map.remove(sourceId) else map[sourceId] = format
        cur.copy(preferredFormats = map)
    }

    fun setCredentials(sourceId: String, credentials: CatalogAuthCredentials?) = mutate { cur ->
        val map = cur.credentials.toMutableMap()
        if (credentials == null || !credentials.isConfigured()) map.remove(sourceId)
        else map[sourceId] = credentials
        cur.copy(credentials = map)
    }

    fun addCustomCatalog(
        name: String,
        rootUrl: String,
        authType: CatalogAuthType = CatalogAuthType.NONE,
        credentials: CatalogAuthCredentials? = null,
        preferredFormat: CatalogFormat? = null,
    ): CatalogSourceConfig {
        val cleanUrl = rootUrl.trim()
        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val config = CatalogSourceConfig(
            id = id,
            name = name.trim().ifBlank { cleanUrl.substringAfter("://").substringBefore('/') },
            rootUrl = cleanUrl,
            kind = CatalogKind.OPDS_AUTO,
            description = "Custom OPDS catalog",
            authType = authType,
            requiresLogin = authType != CatalogAuthType.NONE,
            isCustom = true,
            preferredFormat = preferredFormat,
        )
        mutate { cur ->
            val creds = cur.credentials.toMutableMap()
            if (credentials != null && credentials.isConfigured()) creds[id] = credentials
            val fmts = cur.preferredFormats.toMutableMap()
            if (preferredFormat != null) fmts[id] = preferredFormat
            cur.copy(customCatalogs = cur.customCatalogs + config, credentials = creds, preferredFormats = fmts)
        }
        return config
    }

    fun removeCustomCatalog(sourceId: String) = mutate { cur ->
        cur.copy(
            customCatalogs = cur.customCatalogs.filterNot { it.id == sourceId },
            disabledIds = cur.disabledIds - sourceId,
            preferredFormats = cur.preferredFormats - sourceId,
            credentials = cur.credentials - sourceId,
        )
    }

    private fun mutate(transform: (CatalogStoreState) -> CatalogStoreState) {
        synchronized(lock) {
            val next = transform(_state.value)
            prefs.edit().putString(KEY_STATE, json.encodeToString(next)).apply()
            _state.value = next
            _catalogs.value = buildCatalogList(next)
        }
    }

    private fun load(): CatalogStoreState {
        val raw = prefs.getString(KEY_STATE, null) ?: return CatalogStoreState()
        return runCatching { json.decodeFromString<CatalogStoreState>(raw) }.getOrDefault(CatalogStoreState())
    }

    fun setRemoteCatalogs(catalogs: List<CatalogSourceConfig>) = mutate { cur ->
        cur.copy(remoteCatalogs = catalogs, remoteSynced = true)
    }

    private fun buildCatalogList(state: CatalogStoreState): List<CatalogSourceConfig> {
        val rIds = state.remoteCatalogs.map { it.id }.toSet()
        val defs = DefaultCatalogs.entries.filterNot { it.id in rIds || (state.remoteSynced && it.id == DefaultCatalogs.BOOK_WORKER_ID) }
        return (state.remoteCatalogs + defs + state.customCatalogs).map { cfg ->
            cfg.copy(preferredFormat = state.preferredFormats[cfg.id] ?: cfg.preferredFormat)
        }
    }

    companion object {
        private const val PREFS_NAME = "citigen_opds_catalogs"
        private const val KEY_STATE = "state_v1"
    }
}
