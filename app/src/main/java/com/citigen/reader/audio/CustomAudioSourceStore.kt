package com.citigen.reader.audio

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CustomAudioSource(
    val id: String,
    val name: String,
    val url: String,
)

class CustomAudioSourceStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("custom_audio_sources_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun loadAll(): List<CustomAudioSource> {
        val raw = prefs.getString(KEY_SOURCES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<CustomAudioSource>>(raw) }
            .getOrDefault(emptyList())
    }

    fun add(name: String, rawUrl: String): CustomAudioSource {
        val normalizedUrl = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl.trim()
        } else {
            "https://${rawUrl.trim()}"
        }
        val cleanName = name.trim().ifBlank {
            normalizedUrl.substringAfter("://").substringBefore("/").removePrefix("www.")
        }
        val item = CustomAudioSource(
            id = "custom_${System.currentTimeMillis()}",
            name = cleanName,
            url = normalizedUrl,
        )
        val updated = listOf(item) + loadAll().filterNot { it.url.equals(normalizedUrl, ignoreCase = true) }
        prefs.edit().putString(KEY_SOURCES, json.encodeToString(updated)).apply()
        return item
    }

    fun remove(id: String) {
        val updated = loadAll().filterNot { it.id == id }
        prefs.edit().putString(KEY_SOURCES, json.encodeToString(updated)).apply()
    }

    private companion object {
        const val KEY_SOURCES = "sources_json"
    }
}
