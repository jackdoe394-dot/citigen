package com.citigen.reader.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.citigen.reader.audio.AudiobookPlaybackService
import com.citigen.reader.audio.CitigenMediaOwner
import com.citigen.reader.audio.MediaOwner
import com.citigen.reader.audio.RadioAudioEffectsManager
import com.citigen.reader.radio.RadioQualityHelper
import com.citigen.reader.radio.RadioRepository
import com.citigen.reader.radio.RadioStation
import com.citigen.reader.radio.RadioStreamScraper
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class RadioUiState(
    val query: String = "",
    val selectedTag: String? = null,
    val countryCode: String? = null,
    val selectedLanguage: String? = null,
    val sortOrder: String = "clicktrend",
    val discoverTop: Boolean = false,
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val showFavoritesOnly: Boolean = false,
    val isSearching: Boolean = false,
    val stations: List<RadioStation> = emptyList(),
    val favoriteStations: List<RadioStation> = emptyList(),
    val activeStation: RadioStation? = null,
    val activeStreamIndex: Int = 0,
    val totalStreamsCount: Int = 0,
    val isPlaying: Boolean = false,
    val isConnecting: Boolean = false,
    val nowPlayingTrack: String? = null,
    val statusBanner: String? = null,
) {
    val favoriteIds: Set<String>
        get() = favoriteStations.mapTo(HashSet()) { it.id }

    val displayedStations: List<RadioStation>
        get() = if (showFavoritesOnly) favoriteStations else stations
}

class RadioViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val repository = RadioRepository()
    private val favPrefs = appContext.getSharedPreferences("radio_favorites", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        RadioUiState(favoriteStations = loadFavorites()),
    )
    val uiState: StateFlow<RadioUiState> = _uiState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var isBindingController = false
    private var bindAttemptCount = 0
    private var pendingPlaybackAction: (() -> Unit)? = null

    private var searchJob: Job? = null
    private var failoverJob: Job? = null

    private var resolvedUrls: List<String> = emptyList()
    private var currentUrlIndex = 0
    private var retryCycleCount = 0

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.RADIO)) return
            _uiState.update {
                it.copy(
                    isPlaying = isPlaying,
                    isConnecting = if (isPlaying) false else it.isConnecting,
                    statusBanner = if (isPlaying) null else it.statusBanner,
                )
            }
            if (isPlaying) {
                retryCycleCount = 0
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.RADIO)) return
            if (playbackState == Player.STATE_ENDED) {
                val nextIndex = currentUrlIndex + 1
                if (nextIndex < resolvedUrls.size) {
                    viewModelScope.launch { startStreamAt(nextIndex) }
                } else {
                    _uiState.update {
                        it.copy(isPlaying = false, isConnecting = false)
                    }
                }
                return
            }
            _uiState.update {
                it.copy(isConnecting = playbackState == Player.STATE_BUFFERING)
            }
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.RADIO)) return
            val stationName = _uiState.value.activeStation?.name
            val liveTitle = mediaMetadata.title?.toString()?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals(stationName, ignoreCase = true) }
            if (liveTitle != null) {
                _uiState.update { it.copy(nowPlayingTrack = liveTitle) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.RADIO)) return
            handleStreamFailure(error)
        }
    }

    init {
        connectMediaController()
        loadSomaFm()
        viewModelScope.launch {
            CitigenMediaOwner.current.collect { owner ->
                if (owner != MediaOwner.RADIO) {
                    // Another owner (audiobook) has the shared player; hide radio live state
                    // without touching the controller the new owner is driving.
                    failoverJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isConnecting = false,
                            nowPlayingTrack = null,
                        )
                    }
                }
            }
        }
    }

    private fun connectMediaController() {
        if (controller != null || isBindingController) return
        isBindingController = true
        controllerFuture?.let { MediaController.releaseFuture(it) }
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, AudiobookPlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                isBindingController = false
                val result = runCatching { future.get() }
                val mediaController = result.getOrNull()
                if (mediaController != null) {
                    bindAttemptCount = 0
                    controller = mediaController
                    mediaController.addListener(playerListener)
                    pendingPlaybackAction?.let { action ->
                        pendingPlaybackAction = null
                        action()
                    }
                } else {
                    val error = result.exceptionOrNull()
                    Log.e(
                        "CitigenMedia",
                        "MediaController bind failed (attempt ${bindAttemptCount + 1}/$MAX_BIND_ATTEMPTS)",
                        error,
                    )
                    if (bindAttemptCount < MAX_BIND_ATTEMPTS - 1) {
                        val backoffMs = BIND_RETRY_DELAYS_MS[bindAttemptCount]
                        bindAttemptCount++
                        viewModelScope.launch {
                            delay(backoffMs)
                            connectMediaController()
                        }
                    } else {
                        bindAttemptCount = 0
                        controllerFuture = null
                        pendingPlaybackAction = null
                        _uiState.update {
                            it.copy(
                                isConnecting = false,
                                statusBanner = "Audio player unavailable. Restart the app and try again.",
                            )
                        }
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun setTag(tag: String?) {
        _uiState.update { it.copy(selectedTag = tag, showFavoritesOnly = false) }
        search()
    }

    fun setCountry(countryCode: String?) {
        _uiState.update { it.copy(countryCode = countryCode, showFavoritesOnly = false) }
        search()
    }

    fun setLanguage(language: String?) {
        _uiState.update { it.copy(selectedLanguage = language, showFavoritesOnly = false) }
        search()
    }

    fun setSortOrder(order: String) {
        _uiState.update { it.copy(sortOrder = order, showFavoritesOnly = false) }
        val cur = _uiState.value
        if (cur.discoverTop || hasActiveSearchFilters(cur)) search()
    }

    fun setDiscoverTop(enabled: Boolean) {
        _uiState.update { it.copy(discoverTop = enabled, showFavoritesOnly = false) }
        if (enabled) search() else if (!hasActiveSearchFilters(_uiState.value)) loadSomaFm()
    }

    fun showCurated() {
        _uiState.update {
            it.copy(
                query = "",
                selectedTag = null,
                countryCode = null,
                selectedLanguage = null,
                discoverTop = false,
                showFavoritesOnly = false,
            )
        }
        loadSomaFm()
    }

    private fun hasActiveSearchFilters(s: RadioUiState): Boolean =
        s.query.isNotBlank() || s.selectedTag != null || s.countryCode != null || s.selectedLanguage != null

    fun loadMore() {
        val state = _uiState.value
        if (state.isSearching || state.isLoadingMore || !state.hasMore || state.showFavoritesOnly) return
        val pageSize = 30
        val offset = state.nextOffset
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true, statusBanner = null) }
            repository.searchStations(
                query = state.query,
                tag = state.selectedTag,
                countryCode = state.countryCode,
                language = state.selectedLanguage,
                sortOrder = state.sortOrder,
                offset = offset,
                limit = pageSize,
            ).fold(
                onSuccess = { list ->
                    _uiState.update { cur ->
                        val ids = cur.stations.mapTo(HashSet()) { it.id }
                        val keys = cur.stations.mapTo(HashSet()) {
                            it.name.lowercase(java.util.Locale.ROOT) + "|" + it.countryCode.uppercase(java.util.Locale.ROOT)
                        }
                        val added = list.filter { st ->
                            st.id !in ids &&
                                (st.name.lowercase(java.util.Locale.ROOT) + "|" + st.countryCode.uppercase(java.util.Locale.ROOT)) !in keys
                        }
                        cur.copy(
                            isLoadingMore = false,
                            stations = cur.stations + added,
                            nextOffset = offset + pageSize,
                            hasMore = added.isNotEmpty() && list.size >= pageSize / 2,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            statusBanner = err.message ?: "Failed to load more stations.",
                        )
                    }
                },
            )
        }
    }

    fun setShowFavoritesOnly(enabled: Boolean) {
        _uiState.update { it.copy(showFavoritesOnly = enabled) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun toggleFavorite(station: RadioStation) {
        val current = _uiState.value.favoriteStations
        val updated = if (current.any { it.id == station.id }) {
            current.filterNot { it.id == station.id }
        } else {
            listOf(station) + current
        }
        saveFavorites(updated)
        _uiState.update { it.copy(favoriteStations = updated) }
    }

    fun loadSomaFm() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearching = true,
                    showFavoritesOnly = false,
                    statusBanner = null,
                )
            }
            repository.fetchSomaFmChannels().fold(
                onSuccess = { list ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            stations = list + RadioQualityHelper.radioParadiseLosslessStations(),
                            discoverTop = false,
                            nextOffset = 0,
                            hasMore = false,
                            isLoadingMore = false,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    android.util.Log.w("RadioViewModel", "SomaFM fetch failed", err)
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            stations = repository.curatedFallbackStations(),
                            discoverTop = false,
                            nextOffset = 0,
                            hasMore = false,
                            isLoadingMore = false,
                            statusBanner = "Using built-in stations (${err.message ?: "directory unavailable"}).",
                        )
                    }
                },
            )
        }
    }

    fun search() {
        val state = _uiState.value
        // A pasted station webpage is scraped for stream links instead of searched.
        val typed = state.query.trim()
        if (typed.startsWith("http://") || typed.startsWith("https://")) {
            scrapeAndPlayUrl(typed)
            return
        }
        if (!state.discoverTop && !hasActiveSearchFilters(state)) {
            loadSomaFm()
            return
        }
        val pageSize = 30
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearching = true,
                    isLoadingMore = false,
                    nextOffset = 0,
                    hasMore = false,
                    showFavoritesOnly = false,
                    statusBanner = null,
                )
            }
            repository.searchStations(
                query = state.query,
                tag = state.selectedTag,
                countryCode = state.countryCode,
                language = state.selectedLanguage,
                sortOrder = state.sortOrder,
                offset = 0,
                limit = pageSize,
            ).fold(
                onSuccess = { list ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            stations = list,
                            nextOffset = pageSize,
                            hasMore = list.size >= (pageSize * 2 / 3),
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            hasMore = false,
                            statusBanner = err.message ?: "Radio directory search failed.",
                        )
                    }
                },
            )
        }
    }

    fun playStation(station: RadioStation) {
        viewModelScope.launch { repository.recordStationClick(station.id) }
        failoverJob?.cancel()
        retryCycleCount = 0
        currentUrlIndex = 0
        _uiState.update {
            it.copy(
                activeStation = station,
                isConnecting = true,
                isPlaying = false,
                nowPlayingTrack = null,
                statusBanner = "Resolving stream…",
            )
        }

        failoverJob = viewModelScope.launch {
            resolvedUrls = repository.resolvePlayableUrls(station.streamUrls)
            if (resolvedUrls.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        statusBanner = "No playable stream URLs found for ${station.name}.",
                    )
                }
                return@launch
            }
            startStreamAt(index = 0)
        }
    }

    private fun startStreamAt(index: Int) {
        val player = controller
        if (player == null) {
            pendingPlaybackAction = { startStreamAt(index) }
            connectMediaController()
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    statusBanner = "Audio player is starting up. Playback will begin in a moment.",
                )
            }
            return
        }
        val station = _uiState.value.activeStation ?: return
        val url = resolvedUrls.getOrNull(index) ?: return

        CitigenMediaOwner.claim(MediaOwner.RADIO)
        RadioAudioEffectsManager.applyStationNormalization(station.id)
        // Radio always plays at neutral speed; never inherit an audiobook's 1.5x/2.0x.
        player.setPlaybackSpeed(1.0f)
        currentUrlIndex = index
        _uiState.update {
            it.copy(
                activeStreamIndex = index,
                totalStreamsCount = resolvedUrls.size,
                isConnecting = true,
                statusBanner = if (index == 0 && retryCycleCount == 0) {
                    "Connecting to ${station.name}…"
                } else {
                    "Switching to backup stream (${index + 1}/${resolvedUrls.size})…"
                },
            )
        }

        val mediaItem = MediaItem.Builder()
            .setMediaId("radio:${station.id}:$index")
            .setUri(Uri.parse(url))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setArtist(station.tags.joinToString(" · "))
                    .setArtworkUri(station.faviconUrl?.let(Uri::parse))
                    .build(),
            )
            .build()

        player.setMediaItem(mediaItem)
        player.prepare()
        player.play()
    }

    private fun handleStreamFailure(error: PlaybackException) {
        if (resolvedUrls.isEmpty()) return
        val nextIndex = currentUrlIndex + 1

        failoverJob?.cancel()
        failoverJob = viewModelScope.launch {
            when {
                nextIndex < resolvedUrls.size -> {
                    startStreamAt(nextIndex)
                }
                retryCycleCount < 2 -> {
                    retryCycleCount++
                    val backoffMs = if (retryCycleCount == 1) 2_000L else 5_000L
                    _uiState.update {
                        it.copy(
                            isConnecting = true,
                            statusBanner = "Stream dropped. Reconnecting in ${backoffMs / 1000}s…",
                        )
                    }
                    delay(backoffMs)
                    startStreamAt(0)
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isConnecting = false,
                            statusBanner = "Station offline (${error.errorCodeName}). Try another station.",
                        )
                    }
                }
            }
        }
    }

    fun togglePlayPause() {
        val player = controller
        if (player == null) {
            pendingPlaybackAction = { togglePlayPause() }
            connectMediaController()
            return
        }
        if (!CitigenMediaOwner.isOwner(MediaOwner.RADIO)) {
            // The shared player currently belongs to an audiobook. Re-tune the last
            // station instead of blindly resuming someone else's media items.
            _uiState.value.activeStation?.let(::playStation)
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            val station = _uiState.value.activeStation
            if (player.playbackState == Player.STATE_IDLE && station != null) {
                playStation(station)
            } else {
                player.play()
            }
        }
    }

    fun stopPlayback() {
        failoverJob?.cancel()
        controller?.stop()
        controller?.clearMediaItems()
        // Audiobooks always play at neutral gain.
        RadioAudioEffectsManager.applyStationNormalization(null)
        _uiState.update {
            it.copy(
                activeStation = null,
                isPlaying = false,
                isConnecting = false,
                nowPlayingTrack = null,
                statusBanner = null,
            )
        }
        CitigenMediaOwner.release(MediaOwner.RADIO)
    }

    fun importPlaylist(uri: Uri) = viewModelScope.launch {
        repository.importPlaylistFromUri(appContext, uri).fold(
            onSuccess = { imported ->
                val mergedFavorites = (imported + _uiState.value.favoriteStations)
                    .distinctBy { it.id }
                saveFavorites(mergedFavorites)
                _uiState.update {
                    it.copy(
                        favoriteStations = mergedFavorites,
                        showFavoritesOnly = true,
                        statusBanner = "Imported ${imported.size} station${if (imported.size == 1) "" else "s"} into Favorites.",
                    )
                }
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(statusBanner = error.message ?: "Could not import playlist file.")
                }
            },
        )
    }

    fun importFromUrlOrText(rawInput: String, customName: String = "") = viewModelScope.launch {
        _uiState.update { it.copy(statusBanner = "Adding radio stream…") }
        repository.importFromInput(rawInput, customName).fold(
            onSuccess = { imported ->
                val mergedFavorites = (imported + _uiState.value.favoriteStations)
                    .distinctBy { it.id }
                saveFavorites(mergedFavorites)
                _uiState.update {
                    it.copy(
                        favoriteStations = mergedFavorites,
                        showFavoritesOnly = true,
                        statusBanner = if (imported.size == 1) {
                            "Added \"${imported.first().name}\" to Favorites."
                        } else {
                            "Added ${imported.size} stations to Favorites."
                        },
                    )
                }
                if (imported.size == 1) {
                    playStation(imported.first())
                }
            },
            onFailure = { error ->
                _uiState.update {
                    it.copy(statusBanner = error.message ?: "Could not add radio stream or playlist.")
                }
            },
        )
    }

    fun tryNextBackupStream() {
        if (resolvedUrls.size <= 1) return
        val next = (currentUrlIndex + 1) % resolvedUrls.size
        startStreamAt(next)
    }

    /** Rewinds 15 seconds into the rolling live back-buffer. */
    fun rewindLive15s() {
        val player = controller ?: return
        if (!player.isCurrentMediaItemSeekable) return
        val target = (player.currentPosition - 15_000L).coerceAtLeast(0L)
        player.seekTo(target)
    }

    /** Jumps back to the live edge after rewinding a live stream. */
    fun jumpToLiveEdge() {
        val player = controller ?: return
        if (player.isCurrentMediaItemLive) {
            player.seekToDefaultPosition()
        }
    }

    fun setStationNormalizationDb(gainDb: Float) {
        val stationId = _uiState.value.activeStation?.id ?: return
        RadioAudioEffectsManager.setStationGainDb(stationId, gainDb)
    }

    /** Scrapes a station webpage for stream links and tunes the first live one. */
    fun scrapeAndPlayUrl(webpageUrl: String) {
        if (webpageUrl.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, statusBanner = "Scanning webpage for audio streams…") }
            RadioStreamScraper.extractStationFromWebpage(webpageUrl, repository).fold(
                onSuccess = { station ->
                    _uiState.update { it.copy(isSearching = false, stations = listOf(station) + it.stations) }
                    playStation(station)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            statusBanner = err.message ?: "Could not extract a live stream from that URL.",
                        )
                    }
                },
            )
        }
    }

    private fun saveFavorites(stations: List<RadioStation>) {
        val arr = JSONArray()
        stations.forEach { st ->
            arr.put(
                JSONObject().apply {
                    put("id", st.id)
                    put("name", st.name)
                    put("countryCode", st.countryCode)
                    put("tags", JSONArray(st.tags))
                    put("faviconUrl", st.faviconUrl ?: "")
                    put("homepageUrl", st.homepageUrl ?: "")
                    put("bitrateKbps", st.bitrateKbps)
                    put("streamUrls", JSONArray(st.streamUrls))
                },
            )
        }
        favPrefs.edit().putString("saved_json", arr.toString()).apply()
    }

    private fun loadFavorites(): List<RadioStation> {
        val raw = favPrefs.getString("saved_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val tagsArr = obj.optJSONArray("tags") ?: JSONArray()
                val tags = (0 until tagsArr.length()).mapNotNull { t ->
                    tagsArr.optString(t).takeIf { it.isNotBlank() }
                }
                val urlsArr = obj.optJSONArray("streamUrls") ?: JSONArray()
                val urls = (0 until urlsArr.length()).mapNotNull { u ->
                    urlsArr.optString(u).takeIf { it.isNotBlank() }
                }
                if (urls.isEmpty()) return@mapNotNull null
                RadioStation(
                    id = id,
                    name = name,
                    countryCode = obj.optString("countryCode"),
                    tags = tags,
                    faviconUrl = obj.optString("faviconUrl").takeIf { it.isNotBlank() },
                    homepageUrl = obj.optString("homepageUrl").takeIf { it.isNotBlank() },
                    bitrateKbps = obj.optInt("bitrateKbps", 0),
                    streamUrls = urls,
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun onCleared() {
        searchJob?.cancel()
        failoverJob?.cancel()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onCleared()
    }

    private companion object {
        const val MAX_BIND_ATTEMPTS = 4
        val BIND_RETRY_DELAYS_MS = longArrayOf(500L, 1_500L, 3_000L)
    }
}
