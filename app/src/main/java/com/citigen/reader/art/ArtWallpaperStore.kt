package com.citigen.reader.art

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val Context.artWallpaperDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "art_wallpaper_prefs",
)

class ArtWallpaperStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val ARTWORKS_JSON = stringPreferencesKey("artworks_json")
        val LAST_SHOWN_INDEX = intPreferencesKey("last_shown_index")
        val CURRENT_ARTWORK_ID = stringPreferencesKey("current_artwork_id")
        val LAST_ROTATED_AT_MS = longPreferencesKey("last_rotated_at_ms")
        val FAVORITES_JSON = stringPreferencesKey("favorites_json")
        val DAILY_ENABLED = booleanPreferencesKey("daily_rotation_enabled")
        val LOCK_SCREEN = booleanPreferencesKey("daily_rotation_lock_screen")
        val WIFI_ONLY = booleanPreferencesKey("daily_rotation_wifi_only")
        val ACCENT_ENABLED = booleanPreferencesKey("use_artwork_colors")
        val ACCENT_STYLE = stringPreferencesKey("artwork_accent_style")
        val BACKGROUND_ENABLED = booleanPreferencesKey("show_artwork_background")
    }

    val currentArtPieceFlow: Flow<ArtPiece?> = context.artWallpaperDataStore.data
        .map { prefs ->
            val list = decodeList(prefs[Keys.ARTWORKS_JSON])
            if (list.isEmpty()) return@map null
            val selected = prefs[Keys.CURRENT_ARTWORK_ID]?.let { id ->
                list.firstOrNull { it.id == id }
            }
            val index = prefs[Keys.LAST_SHOWN_INDEX] ?: 0
            selected ?: if (index in list.indices) list[index] else list.firstOrNull()
        }
        .distinctUntilChanged()

    /** Saved Arkivism rotation collection (capped at 20 artworks). */
    val artworksFlow: Flow<List<ArtPiece>> = context.artWallpaperDataStore.data
        .map { prefs -> decodeList(prefs[Keys.ARTWORKS_JSON]) }
        .distinctUntilChanged()

    val favoritesFlow: Flow<List<ArtPiece>> = context.artWallpaperDataStore.data
        .map { prefs -> decodeList(prefs[Keys.FAVORITES_JSON]) }
        .distinctUntilChanged()

    val dailyRotationEnabledFlow: Flow<Boolean> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.DAILY_ENABLED] != false }
        .distinctUntilChanged()

    val lockScreenFlow: Flow<Boolean> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.LOCK_SCREEN] == true }
        .distinctUntilChanged()

    val wifiOnlyFlow: Flow<Boolean> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.WIFI_ONLY] != false }
        .distinctUntilChanged()

    val accentEnabledFlow: Flow<Boolean> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.ACCENT_ENABLED] != false }
        .distinctUntilChanged()

    val backgroundEnabledFlow: Flow<Boolean> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.BACKGROUND_ENABLED] != false }
        .distinctUntilChanged()

    val accentStyleFlow: Flow<ArtAccentStyle> = context.artWallpaperDataStore.data
        .map { prefs -> ArtAccentStyle.from(prefs[Keys.ACCENT_STYLE]) }
        .distinctUntilChanged()

    val lastRotatedAtMsFlow: Flow<Long> = context.artWallpaperDataStore.data
        .map { prefs -> prefs[Keys.LAST_ROTATED_AT_MS] ?: 0L }
        .distinctUntilChanged()

    suspend fun getArtworks(): List<ArtPiece> =
        decodeList(context.artWallpaperDataStore.data.first()[Keys.ARTWORKS_JSON])

    suspend fun getFavoriteIds(): Set<String> = getFavorites().map { it.id }.toSet()

    suspend fun getFavorites(): List<ArtPiece> =
        decodeList(context.artWallpaperDataStore.data.first()[Keys.FAVORITES_JSON])

    suspend fun shouldRotateNow(intervalMs: Long = ROTATION_INTERVAL_MS): Boolean {
        val last = context.artWallpaperDataStore.data.first()[Keys.LAST_ROTATED_AT_MS] ?: 0L
        return last <= 0L || (System.currentTimeMillis() - last) >= intervalMs
    }

    suspend fun saveArtworks(artworks: List<ArtPiece>, resetIndex: Boolean = false) {
        val capped = artworks.distinctBy { it.id }.take(MAX_ROTATION_COUNT)
        val encoded = json.encodeToString(capped)
        context.artWallpaperDataStore.edit { prefs ->
            prefs[Keys.ARTWORKS_JSON] = encoded
            if (resetIndex || capped.isEmpty()) {
                prefs[Keys.LAST_SHOWN_INDEX] = 0
                if (capped.isNotEmpty()) {
                    prefs[Keys.CURRENT_ARTWORK_ID] = capped.first().id
                } else {
                    prefs.remove(Keys.CURRENT_ARTWORK_ID)
                }
            } else {
                val activeId = prefs[Keys.CURRENT_ARTWORK_ID]
                val activeIdx = capped.indexOfFirst { it.id == activeId }
                if (activeIdx >= 0) {
                    prefs[Keys.LAST_SHOWN_INDEX] = activeIdx
                } else {
                    prefs[Keys.LAST_SHOWN_INDEX] = 0
                    prefs[Keys.CURRENT_ARTWORK_ID] = capped.first().id
                }
            }
        }
    }

    /** Removes any legacy external-museum items left over from earlier versions. */
    suspend fun purgeLegacyMuseumArtworks() {
        context.artWallpaperDataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.ARTWORKS_JSON])
            val arkivismOnly = current.filter { it.isArkivismPiece() }.take(MAX_ROTATION_COUNT)
            if (arkivismOnly.size != current.size) {
                prefs[Keys.ARTWORKS_JSON] = json.encodeToString(arkivismOnly)
                val activeId = prefs[Keys.CURRENT_ARTWORK_ID]
                val idx = arkivismOnly.indexOfFirst { it.id == activeId }
                if (idx >= 0) {
                    prefs[Keys.LAST_SHOWN_INDEX] = idx
                } else if (arkivismOnly.isNotEmpty()) {
                    prefs[Keys.LAST_SHOWN_INDEX] = 0
                    prefs[Keys.CURRENT_ARTWORK_ID] = arkivismOnly.first().id
                } else {
                    prefs[Keys.LAST_SHOWN_INDEX] = -1
                    prefs.remove(Keys.CURRENT_ARTWORK_ID)
                }
            }
        }
    }

    /** Advances the rotation by one artwork and stamps the 6-hour rotation clock. */
    suspend fun pickNextArtwork(): ArtPiece? {
        var picked: ArtPiece? = null
        context.artWallpaperDataStore.edit { prefs ->
            val list = decodeList(prefs[Keys.ARTWORKS_JSON])
            if (list.isEmpty()) return@edit
            val currentIdx = resolveActiveIndex(prefs, list)
            val next = (currentIdx + 1).mod(list.size)
            prefs[Keys.LAST_SHOWN_INDEX] = next
            prefs[Keys.CURRENT_ARTWORK_ID] = list[next].id
            prefs[Keys.LAST_ROTATED_AT_MS] = System.currentTimeMillis()
            picked = list[next]
        }
        return picked
    }

    /** Makes [piece] the active artwork for Home & Library, keeping the list capped at 20. */
    suspend fun setCurrentArtwork(piece: ArtPiece) {
        context.artWallpaperDataStore.edit { prefs ->
            val list = decodeList(prefs[Keys.ARTWORKS_JSON]).toMutableList()
            val existingIdx = list.indexOfFirst { it.id == piece.id }
            val finalIdx = if (existingIdx >= 0) {
                list[existingIdx] = piece
                existingIdx
            } else {
                list.add(0, piece)
                if (list.size > MAX_ROTATION_COUNT) {
                    list.subList(MAX_ROTATION_COUNT, list.size).clear()
                }
                0
            }
            prefs[Keys.ARTWORKS_JSON] = json.encodeToString(list)
            prefs[Keys.LAST_SHOWN_INDEX] = finalIdx
            prefs[Keys.CURRENT_ARTWORK_ID] = piece.id
            prefs[Keys.LAST_ROTATED_AT_MS] = System.currentTimeMillis()
        }
    }

    suspend fun shuffleArtworks(): ArtPiece? {
        var picked: ArtPiece? = null
        context.artWallpaperDataStore.edit { prefs ->
            val list = decodeList(prefs[Keys.ARTWORKS_JSON])
            if (list.size <= 1) {
                picked = list.firstOrNull()
                return@edit
            }
            val shuffled = list.shuffled()
            prefs[Keys.ARTWORKS_JSON] = json.encodeToString(shuffled)
            prefs[Keys.LAST_SHOWN_INDEX] = 0
            prefs[Keys.CURRENT_ARTWORK_ID] = shuffled.first().id
            prefs[Keys.LAST_ROTATED_AT_MS] = System.currentTimeMillis()
            picked = shuffled.first()
        }
        return picked
    }

    suspend fun skipToNextArtwork(): ArtPiece? = pickNextArtwork()

    suspend fun goToPreviousArtwork(): ArtPiece? {
        var picked: ArtPiece? = null
        context.artWallpaperDataStore.edit { prefs ->
            val list = decodeList(prefs[Keys.ARTWORKS_JSON])
            if (list.isEmpty()) return@edit
            val currentIdx = resolveActiveIndex(prefs, list)
            val previous = (currentIdx - 1).mod(list.size)
            prefs[Keys.LAST_SHOWN_INDEX] = previous
            prefs[Keys.CURRENT_ARTWORK_ID] = list[previous].id
            prefs[Keys.LAST_ROTATED_AT_MS] = System.currentTimeMillis()
            picked = list[previous]
        }
        return picked
    }

    suspend fun peekNextArtwork(): ArtPiece? {
        val prefs = context.artWallpaperDataStore.data.first()
        val list = decodeList(prefs[Keys.ARTWORKS_JSON])
        if (list.isEmpty()) return null
        val currentIdx = resolveActiveIndex(prefs, list)
        return list[(currentIdx + 1).mod(list.size)]
    }

    suspend fun peekPreviousArtwork(): ArtPiece? {
        val prefs = context.artWallpaperDataStore.data.first()
        val list = decodeList(prefs[Keys.ARTWORKS_JSON])
        if (list.isEmpty()) return null
        val currentIdx = resolveActiveIndex(prefs, list)
        return list[(currentIdx - 1).mod(list.size)]
    }

    /** Adds [piece] to favourites or removes it, returning true when it is now saved. */
    suspend fun toggleFavorite(piece: ArtPiece): Boolean {
        var saved = false
        context.artWallpaperDataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.FAVORITES_JSON]).toMutableList()
            val existing = current.indexOfFirst { it.id == piece.id }
            if (existing >= 0) {
                current.removeAt(existing)
            } else {
                current.removeAll { it.id == piece.id }
                current.add(0, piece)
                saved = true
            }
            prefs[Keys.FAVORITES_JSON] = json.encodeToString(current)
        }
        return saved
    }

    suspend fun setDailyRotationEnabled(enabled: Boolean) = context.artWallpaperDataStore.edit {
        it[Keys.DAILY_ENABLED] = enabled
    }

    suspend fun setLockScreen(enabled: Boolean) = context.artWallpaperDataStore.edit {
        it[Keys.LOCK_SCREEN] = enabled
    }

    suspend fun setWifiOnly(enabled: Boolean) = context.artWallpaperDataStore.edit {
        it[Keys.WIFI_ONLY] = enabled
    }

    suspend fun setAccentEnabled(enabled: Boolean) = context.artWallpaperDataStore.edit {
        it[Keys.ACCENT_ENABLED] = enabled
    }

    suspend fun setAccentStyle(style: ArtAccentStyle) = context.artWallpaperDataStore.edit {
        it[Keys.ACCENT_STYLE] = style.key
    }

    suspend fun setBackgroundEnabled(enabled: Boolean) = context.artWallpaperDataStore.edit {
        it[Keys.BACKGROUND_ENABLED] = enabled
    }

    private fun resolveActiveIndex(prefs: Preferences, list: List<ArtPiece>): Int {
        val activeId = prefs[Keys.CURRENT_ARTWORK_ID]
        val byId = if (activeId != null) list.indexOfFirst { it.id == activeId } else -1
        if (byId >= 0) return byId
        val saved = prefs[Keys.LAST_SHOWN_INDEX] ?: -1
        return if (saved in list.indices) saved else -1
    }

    private fun decodeList(raw: String?): List<ArtPiece> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ArtPiece>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        const val MAX_ROTATION_COUNT = 20
        const val ROTATION_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}

internal fun ArtPiece.isArkivismPiece(): Boolean =
    id.startsWith("arkivism-", ignoreCase = true) ||
        source.equals("Arkivism", ignoreCase = true) ||
        sourceUrl?.contains("arkivism", ignoreCase = true) == true

/** Kept for source compatibility with callers that import the model from this file. */
typealias ArtPieceModel = ArtPiece
