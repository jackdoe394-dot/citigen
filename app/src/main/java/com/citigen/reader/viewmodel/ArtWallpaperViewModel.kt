package com.citigen.reader.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.art.ArtAccentStyle
import com.citigen.reader.art.ArtImageCache
import com.citigen.reader.art.ArtPiece
import com.citigen.reader.art.ArtWallpaperController
import com.citigen.reader.art.ArtWallpaperStore
import com.citigen.reader.art.ImportedArkivismArtwork
import com.citigen.reader.art.ImportedArtworkDraft
import com.citigen.reader.art.cancelDailyArtWallpaper
import com.citigen.reader.art.enqueueNextArtPrefetch
import com.citigen.reader.art.scheduleDailyArtWallpaper
import com.citigen.reader.art.syncArkivismCollection
import com.citigen.reader.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ArtWallpaperViewModel(
    private val context: Context,
    val store: ArtWallpaperStore,
    val imageCache: ArtImageCache,
    private val controller: ArtWallpaperController,
    @Suppress("UNUSED_PARAMETER")
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    val currentArtwork: StateFlow<ArtPiece?> = store.currentArtPieceFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), null,
    )

    val artworks: StateFlow<List<ArtPiece>> = store.artworksFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )

    val favorites: StateFlow<List<ArtPiece>> = store.favoritesFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList(),
    )

    val isBusy = MutableStateFlow(false)
    val isLoadingCollection = MutableStateFlow(false)

    val dailyRotationEnabled: StateFlow<Boolean> = store.dailyRotationEnabledFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), true,
    )
    val wifiOnly: StateFlow<Boolean> = store.wifiOnlyFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), true,
    )
    val accentEnabled: StateFlow<Boolean> = store.accentEnabledFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), true,
    )
    val backgroundEnabled: StateFlow<Boolean> = store.backgroundEnabledFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), true,
    )
    val accentStyle: StateFlow<ArtAccentStyle> = store.accentStyleFlow.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), ArtAccentStyle.VIBRANT,
    )

    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

    init {
        viewModelScope.launch {
            favorites.collect { list -> _favoriteIds.value = list.map { it.id }.toSet() }
        }
        viewModelScope.launch {
            store.purgeLegacyMuseumArtworks()
        }
    }

    fun setDailyRotationEnabled(enabled: Boolean) = viewModelScope.launch {
        store.setDailyRotationEnabled(enabled)
        if (enabled) {
            scheduleDailyArtWallpaper(
                context = context,
                wifiOnly = wifiOnly.value,
                replaceExisting = true,
            )
            _messages.emit("6-hour Arkivism rotation enabled (silent)")
        } else {
            cancelDailyArtWallpaper(context)
            _messages.emit("Automatic Arkivism rotation disabled")
        }
    }

    fun setWifiOnly(enabled: Boolean) = viewModelScope.launch {
        store.setWifiOnly(enabled)
        if (dailyRotationEnabled.value) {
            scheduleDailyArtWallpaper(
                context = context,
                wifiOnly = enabled,
                replaceExisting = true,
            )
        }
    }

    fun setAccentEnabled(enabled: Boolean) = viewModelScope.launch {
        store.setAccentEnabled(enabled)
    }

    fun setBackgroundEnabled(enabled: Boolean) = viewModelScope.launch {
        store.setBackgroundEnabled(enabled)
    }

    fun setAccentStyle(style: ArtAccentStyle) = viewModelScope.launch {
        store.setAccentStyle(style)
    }

    fun applyNext() = runWallpaperAction("Showing the next Arkivism artwork") {
        controller.applyNextArtworkNow()
    }

    fun applyPrevious() = runWallpaperAction("Showing the previous Arkivism artwork") {
        controller.applyPreviousArtworkNow()
    }

    fun applyArtworkNow(piece: ArtPiece) = runWallpaperAction("Showing \"${piece.title}\"") {
        controller.applyArtworkNow(piece)
    }

    fun applyArtworkAsTheme(piece: ArtPiece) =
        runWallpaperAction("Applied \"${piece.title}\" to Home & Library") {
            store.setBackgroundEnabled(true)
            store.setAccentEnabled(true)
            controller.applyArtworkNow(piece)
        }

    fun syncArkivism(maxResults: Int = ArtWallpaperStore.MAX_ROTATION_COUNT) = viewModelScope.launch {
        if (isLoadingCollection.value) return@launch
        isLoadingCollection.value = true
        try {
            syncArkivismCollection(
                context = context,
                maxResults = maxResults,
                resetRotation = false,
            ).fold(
                onSuccess = { pieces ->
                    if (pieces.isEmpty()) {
                        _messages.emit("No Arkivism artworks loaded yet. Tap Explore Arkivism to import.")
                    } else {
                        _messages.emit("Synced ${pieces.size} Arkivism artworks (rotates every 6h)")
                    }
                },
                onFailure = { error ->
                    _messages.emit(error.message ?: "Could not refresh Arkivism artworks")
                },
            )
        } finally {
            isLoadingCollection.value = false
        }
    }

    fun shuffleRotation() = viewModelScope.launch {
        if (isBusy.value) return@launch
        isBusy.value = true
        try {
            val picked = store.shuffleArtworks()
            if (picked != null) {
                controller.applyArtworkNow(picked)
                _messages.emit("Shuffled rotation • Showing \"${picked.title}\"")
            } else {
                _messages.emit("Import or sync Arkivism artworks first")
            }
        } finally {
            isBusy.value = false
        }
    }

    fun importArtwork(draft: ImportedArtworkDraft) = viewModelScope.launch {
        if (isBusy.value) return@launch
        isBusy.value = true
        try {
            val piece = importedPiece(
                id = "arkivism-" + importIdFor(draft.imageUrl),
                title = draft.title,
                artist = draft.artistAndMuseum,
                imageUrl = draft.imageUrl,
                sourceUrl = draft.sourceUrl,
            )
            controller.applyArtworkNow(piece).fold(
                onSuccess = { finishImportedTheme(piece) },
                onFailure = {
                    _messages.emit(it.message ?: "Could not apply the imported artwork")
                },
            )
        } finally {
            isBusy.value = false
        }
    }

    fun importLocalArtwork(imported: ImportedArkivismArtwork) = viewModelScope.launch {
        if (isBusy.value) return@launch
        isBusy.value = true
        try {
            val piece = importedPiece(
                id = "arkivism-${imported.id}",
                title = imported.title,
                artist = imported.artist,
                imageUrl = imported.imageUrl.ifBlank { "file://${imported.localFilePath}" },
                sourceUrl = imported.sourcePageUrl,
            )
            val cached = imageCache.fileFor(piece.id)
            val copied = runCatching {
                withContext(Dispatchers.IO) {
                    val source = File(imported.localFilePath)
                    check(source.isFile) { "The imported artwork file is missing." }
                    source.copyTo(cached, overwrite = true)
                }
            }
            if (copied.isFailure) {
                cached.delete()
                _messages.emit(
                    copied.exceptionOrNull()?.message ?: "Could not read the imported artwork.",
                )
                return@launch
            }
            imageCache.evict(piece.id)
            controller.applyArtworkNow(piece).fold(
                onSuccess = { finishImportedTheme(piece) },
                onFailure = {
                    _messages.emit(it.message ?: "Could not apply the imported artwork")
                },
            )
        } finally {
            isBusy.value = false
        }
    }

    private suspend fun finishImportedTheme(piece: ArtPiece) {
        store.setBackgroundEnabled(true)
        store.setAccentEnabled(true)
        if (piece.id !in store.getFavoriteIds()) {
            controller.toggleFavoriteAndCache(piece)
        }
        _messages.emit("Applied \"${piece.title}\" to Home & Library")
    }

    private fun importedPiece(
        id: String,
        title: String,
        artist: String,
        imageUrl: String,
        sourceUrl: String,
    ) = ArtPiece(
        id = id,
        title = title.ifBlank { "Untitled Artwork" },
        artist = artist.takeIf { it.isNotBlank() && !it.startsWith("CC0 Public Domain") },
        source = "Arkivism",
        imageUrl = imageUrl,
        sourceUrl = sourceUrl,
        imageCredit = "Arkivism • Public Domain",
    )

    private fun importIdFor(imageUrl: String): String =
        java.util.UUID.nameUUIDFromBytes(imageUrl.toByteArray()).toString()

    fun toggleFavorite(piece: ArtPiece) = viewModelScope.launch {
        val saved = controller.toggleFavoriteAndCache(piece)
        _messages.emit(
            if (saved) "Saved \"${piece.title}\" to the gallery"
            else "Removed \"${piece.title}\" from the gallery",
        )
    }

    private fun runWallpaperAction(
        successMessage: String,
        action: suspend () -> Result<ArtPiece>,
    ) = viewModelScope.launch {
        if (isBusy.value) return@launch
        isBusy.value = true
        try {
            action().fold(
                onSuccess = { _messages.emit(successMessage) },
                onFailure = { _messages.emit(it.message ?: "Could not apply artwork") },
            )
        } finally {
            isBusy.value = false
        }
    }

    fun prefetchNext() = viewModelScope.launch {
        enqueueNextArtPrefetch(context, wifiOnly.value)
        _messages.emit("Next Arkivism artwork will be cached in the background")
    }
}
