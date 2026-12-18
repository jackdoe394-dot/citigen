package com.citigen.reader.viewmodel

import android.app.Application
import android.content.ComponentName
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
import com.citigen.reader.audio.AudiobookChapter
import com.citigen.reader.audio.AudiobookItem
import com.citigen.reader.audio.AudiobookPlaybackService
import com.citigen.reader.audio.AudiobookProgressStore
import com.citigen.reader.audio.AudiobookRepository
import com.citigen.reader.audio.CitigenMediaOwner
import com.citigen.reader.audio.MediaOwner
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudiobookUiState(
    val query: String = "",
    val language: String? = null,
    val isSearching: Boolean = false,
    val curatedBooks: List<AudiobookItem> = emptyList(),
    val customSites: List<AudiobookItem> = emptyList(),
    val results: List<AudiobookItem> = emptyList(),
    val startingBookId: String? = null,
    val selectedBook: AudiobookItem? = null,
    val selectedChapters: List<AudiobookChapter> = emptyList(),
    val isLoadingChapters: Boolean = false,
    val downloadedKeys: Set<String> = emptySet(),
    val downloadingProgress: Map<String, Float> = emptyMap(),
    val activeBook: AudiobookItem? = null,
    val activeChapters: List<AudiobookChapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingMs: Long? = null,
    val sleepAtEndOfChapter: Boolean = false,
    val message: String? = null,
) {
    val currentChapter: AudiobookChapter?
        get() = activeChapters.getOrNull(currentChapterIndex)
}

class AudiobookViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val repository = AudiobookRepository(appContext)
    private val progressStore = AudiobookProgressStore(appContext)

    private val _uiState = MutableStateFlow(
        AudiobookUiState(
            curatedBooks = repository.curatedAudiobooks(),
            customSites = repository.customSourcesAsItems(),
            results = repository.customSourcesAsItems() + repository.curatedAudiobooks(),
        ),
    )
    val uiState: StateFlow<AudiobookUiState> = _uiState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var isBindingController = false
    private var bindAttemptCount = 0
    private var pendingPlaybackAction: (() -> Unit)? = null

    private var searchJob: Job? = null
    private var chapterLoadJob: Job? = null
    private var instantPlayJob: Job? = null
    private var progressTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()

    private var lastSavedTickMs = 0L

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)) return
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressTicker()
            } else {
                stopProgressTicker()
                persistCurrentProgress(force = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)) return
            _uiState.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = controller?.duration?.takeIf { d -> d > 0L } ?: it.durationMs,
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                persistCurrentProgress(force = true)
                sleepTimerJob?.cancel()
                sleepTimerJob = null
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        sleepTimerRemainingMs = null,
                        sleepAtEndOfChapter = false,
                    )
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)) return
            val player = controller ?: return
            val newIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            _uiState.update {
                it.copy(
                    currentChapterIndex = newIndex,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.takeIf { d -> d > 0L } ?: 0L,
                )
            }
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                _uiState.value.sleepAtEndOfChapter
            ) {
                player.pause()
                _uiState.update {
                    it.copy(
                        sleepAtEndOfChapter = false,
                        message = "Sleep timer paused playback at the end of the chapter.",
                    )
                }
            }
            persistCurrentProgress(force = true)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)) return
            Log.e("CitigenMedia", "Audiobook playback error", error)
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    startingBookId = null,
                    message = "Playback error: ${error.localizedMessage ?: "Unable to stream chapter"}",
                )
            }
        }
    }

    init {
        connectMediaController()
        viewModelScope.launch {
            CitigenMediaOwner.current.collect { owner ->
                if (owner != MediaOwner.AUDIOBOOK) {
                    // Another owner (radio) has the shared player. Save what we know from
                    // our own state (the controller position may already be replacing it).
                    persistCurrentProgress(force = true)
                    sleepTimerJob?.cancel()
                    sleepTimerJob = null
                    stopProgressTicker()
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            sleepTimerRemainingMs = null,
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
                    val ownsPlayer = CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)
                    _uiState.update { state ->
                        state.copy(
                            isPlaying = ownsPlayer && mediaController.isPlaying,
                            playbackSpeed = if (ownsPlayer) {
                                mediaController.playbackParameters.speed
                            } else {
                                state.playbackSpeed
                            },
                            positionMs = if (ownsPlayer) {
                                mediaController.currentPosition.coerceAtLeast(0L)
                            } else {
                                state.positionMs
                            },
                            durationMs = if (ownsPlayer) {
                                mediaController.duration.takeIf { d -> d > 0L } ?: 0L
                            } else {
                                state.durationMs
                            },
                        )
                    }
                    if (ownsPlayer && mediaController.isPlaying) startProgressTicker()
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
                                isBuffering = false,
                                startingBookId = null,
                                message = "Audio player unavailable. Restart the app and try again.",
                            )
                        }
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun setQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                query = query,
                results = if (query.isBlank()) (state.customSites + state.curatedBooks) else state.results,
            )
        }
    }

    fun addCustomWebsite(name: String, url: String) {
        if (url.isBlank()) return
        repository.customSourceStore.add(name, url)
        val updatedSites = repository.customSourcesAsItems()
        _uiState.update { state ->
            state.copy(
                customSites = updatedSites,
                results = if (state.query.isBlank()) (updatedSites + state.curatedBooks) else (updatedSites + state.results),
                message = "Added website: ${updatedSites.firstOrNull()?.title ?: url}",
            )
        }
    }

    fun removeCustomWebsite(bookId: String) {
        val rawId = bookId.removePrefix("custom_")
        repository.customSourceStore.remove(rawId)
        val updatedSites = repository.customSourcesAsItems()
        _uiState.update { state ->
            state.copy(
                customSites = updatedSites,
                results = state.results.filterNot { it.id == bookId },
            )
        }
    }

    fun playLocalFiles(title: String, tracks: List<Pair<String, String>>) {
        if (tracks.isEmpty()) return
        val (book, chapters) = repository.registerLocalAudiobook(
            title = title,
            author = "Local Device Audio",
            tracks = tracks,
        )
        _uiState.update { state ->
            state.copy(
                results = listOf(book) + state.results.filterNot { it.id == book.id },
                message = null,
            )
        }
        playOrResumeBook(book = book, chapters = chapters, startChapterIndex = 0)
    }

    fun setLanguage(language: String?) {
        _uiState.update { it.copy(language = language) }
        if (_uiState.value.query.isNotBlank()) {
            search()
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun search() {
        val trimmed = _uiState.value.query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(results = (it.customSites + it.curatedBooks), message = null) }
            return
        }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, message = null) }
            repository.search(
                query = trimmed,
                language = _uiState.value.language,
                limit = 24,
            ).fold(
                onSuccess = { items ->
                    _uiState.update { it.copy(isSearching = false, results = items) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            message = err.message ?: "Audiobook search failed.",
                        )
                    }
                },
            )
        }
    }

    /**
     * One-tap playback: resolves chapters for [book] and starts streaming immediately.
     */
    fun playBookImmediately(book: AudiobookItem) {
        if (_uiState.value.activeBook?.id == book.id && _uiState.value.activeChapters.isNotEmpty()) {
            togglePlayPause()
            return
        }
        instantPlayJob?.cancel()
        instantPlayJob = viewModelScope.launch {
            _uiState.update { it.copy(startingBookId = book.id, message = null) }
            repository.fetchChapters(book.id).fold(
                onSuccess = { chapters ->
                    _uiState.update { it.copy(startingBookId = null) }
                    if (chapters.isEmpty()) {
                        _uiState.update {
                            it.copy(message = "No playable audio tracks found for ${book.title}.")
                        }
                    } else {
                        playOrResumeBook(book = book, chapters = chapters)
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Log.e("CitigenMedia", "Chapter fetch failed for ${book.title}", err)
                    _uiState.update {
                        it.copy(
                            startingBookId = null,
                            message = err.message ?: "Could not start ${book.title}.",
                        )
                    }
                },
            )
        }
    }

    fun openBookDetails(book: AudiobookItem) {
        chapterLoadJob?.cancel()
        _uiState.update {
            it.copy(
                selectedBook = book,
                selectedChapters = emptyList(),
                isLoadingChapters = true,
            )
        }
        chapterLoadJob = viewModelScope.launch {
            repository.fetchChapters(book.id).fold(
                onSuccess = { chapters ->
                    val downloaded = chapters
                        .filter { repository.isChapterDownloaded(book.id, it.fileName) }
                        .map { chapterKey(book.id, it.fileName) }
                        .toSet()
                    _uiState.update { state ->
                        state.copy(
                            selectedChapters = chapters,
                            isLoadingChapters = false,
                            downloadedKeys = state.downloadedKeys + downloaded,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Log.e("CitigenMedia", "Chapter fetch failed for ${book.title}", err)
                    _uiState.update {
                        it.copy(
                            isLoadingChapters = false,
                            message = err.message ?: "Could not load chapters.",
                        )
                    }
                },
            )
        }
    }

    fun dismissBookDetails() {
        chapterLoadJob?.cancel()
        _uiState.update { it.copy(selectedBook = null, isLoadingChapters = false) }
    }

    fun playOrResumeBook(
        book: AudiobookItem,
        chapters: List<AudiobookChapter>,
        startChapterIndex: Int? = null,
    ) {
        val player = controller
        if (player == null) {
            pendingPlaybackAction = { playOrResumeBook(book, chapters, startChapterIndex) }
            connectMediaController()
            _uiState.update {
                it.copy(message = "Audio player is starting up. Playback will begin in a moment.")
            }
            return
        }
        if (chapters.isEmpty()) {
            _uiState.update { it.copy(message = "No playable chapters found for this book.") }
            return
        }

        val saved = progressStore.load(book.id)
        val targetIndex = (startChapterIndex ?: saved.chapterIndex)
            .coerceIn(0, chapters.lastIndex)
        val targetPosition = if (startChapterIndex != null) 0L else saved.positionMs

        val mediaItems = chapters.map { chapter ->
            val localFile = repository.localChapterFile(book.id, chapter.fileName)
            val uri = if (repository.isChapterDownloaded(book.id, chapter.fileName)) {
                Uri.fromFile(localFile)
            } else {
                Uri.parse(chapter.streamUrl)
            }
            MediaItem.Builder()
                .setMediaId("${book.id}:${chapter.index}")
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(chapter.title)
                        .setArtist(book.author)
                        .setAlbumTitle(book.title)
                        .setArtworkUri(Uri.parse(book.coverUrl))
                        .build(),
                )
                .build()
        }

        CitigenMediaOwner.claim(MediaOwner.AUDIOBOOK)
        // Restore the book's own speed (radio never uses it; radio resets to 1.0x itself).
        player.setPlaybackSpeed(saved.speed)
        player.setMediaItems(mediaItems, targetIndex, targetPosition)
        player.prepare()
        player.play()

        _uiState.update {
            it.copy(
                activeBook = book,
                activeChapters = chapters,
                currentChapterIndex = targetIndex,
                positionMs = targetPosition,
                playbackSpeed = saved.speed,
                selectedBook = null,
            )
        }
    }

    fun togglePlayPause() {
        val player = controller
        if (player == null) {
            pendingPlaybackAction = { togglePlayPause() }
            connectMediaController()
            return
        }
        if (!CitigenMediaOwner.isOwner(MediaOwner.AUDIOBOOK)) {
            // The shared player currently belongs to radio. Rebuild the audiobook queue
            // at the saved chapter instead of resuming the radio stream.
            val state = _uiState.value
            val book = state.activeBook
            if (book != null && state.activeChapters.isNotEmpty()) {
                playOrResumeBook(book, state.activeChapters, state.currentChapterIndex)
            }
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.play()
        }
    }

    fun skipBackward15s() {
        val player = controller ?: return
        val newPos = (player.currentPosition - 15_000L).coerceAtLeast(0L)
        player.seekTo(newPos)
        _uiState.update { it.copy(positionMs = newPos) }
        persistCurrentProgress(force = true)
    }

    fun skipForward30s() {
        val player = controller ?: return
        val maxPos = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val newPos = (player.currentPosition + 30_000L).coerceAtMost(maxPos)
        player.seekTo(newPos)
        _uiState.update { it.copy(positionMs = newPos) }
        persistCurrentProgress(force = true)
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
        persistCurrentProgress(force = true)
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val current = _uiState.value.playbackSpeed
        val nextIndex = (speeds.indexOfFirst { kotlin.math.abs(it - current) < 0.05f } + 1) % speeds.size
        val nextSpeed = speeds[nextIndex]
        controller?.setPlaybackSpeed(nextSpeed)
        _uiState.update { it.copy(playbackSpeed = nextSpeed) }
        persistCurrentProgress(force = true)
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _uiState.update { it.copy(sleepTimerRemainingMs = null, sleepAtEndOfChapter = false) }
            return
        }
        val totalMs = minutes * 60_000L
        _uiState.update { it.copy(sleepTimerRemainingMs = totalMs, sleepAtEndOfChapter = false) }
        sleepTimerJob = viewModelScope.launch {
            var remaining = totalMs
            while (isActive && remaining > 0L) {
                delay(1_000L)
                remaining -= 1_000L
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            if (isActive) {
                controller?.pause()
                _uiState.update {
                    it.copy(
                        sleepTimerRemainingMs = null,
                        message = "Sleep timer paused playback.",
                    )
                }
            }
        }
    }

    fun setSleepAtEndOfChapter() {
        sleepTimerJob?.cancel()
        _uiState.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepAtEndOfChapter = true,
                message = "Playback will pause at the end of this chapter.",
            )
        }
    }

    fun downloadChapter(bookId: String, chapter: AudiobookChapter) {
        val key = chapterKey(bookId, chapter.fileName)
        if (downloadJobs[key]?.isActive == true || repository.isChapterDownloaded(bookId, chapter.fileName)) {
            return
        }
        downloadJobs[key] = viewModelScope.launch {
            _uiState.update { it.copy(downloadingProgress = it.downloadingProgress + (key to 0f)) }
            repository.downloadChapter(bookId, chapter) { progress ->
                _uiState.update {
                    it.copy(downloadingProgress = it.downloadingProgress + (key to progress))
                }
            }.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            downloadedKeys = it.downloadedKeys + key,
                            downloadingProgress = it.downloadingProgress - key,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            downloadingProgress = it.downloadingProgress - key,
                            message = err.message ?: "Chapter download failed.",
                        )
                    }
                },
            )
            downloadJobs.remove(key)
        }
    }

    fun downloadAllChapters(bookId: String, chapters: List<AudiobookChapter>) {
        viewModelScope.launch {
            for (chapter in chapters) {
                if (!repository.isChapterDownloaded(bookId, chapter.fileName)) {
                    downloadChapter(bookId, chapter)
                }
            }
        }
    }

    fun chapterKey(bookId: String, fileName: String): String = "$bookId:$fileName"

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = viewModelScope.launch {
            while (isActive) {
                val player = controller
                if (player != null) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = player.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }
                    persistCurrentProgress(force = false)
                }
                delay(500L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = null
    }

    private fun persistCurrentProgress(force: Boolean) {
        val state = _uiState.value
        val book = state.activeBook ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastSavedTickMs < 3_000L) return
        lastSavedTickMs = now
        progressStore.save(
            bookId = book.id,
            chapterIndex = state.currentChapterIndex,
            positionMs = state.positionMs,
            speed = state.playbackSpeed,
        )
    }

    override fun onCleared() {
        persistCurrentProgress(force = true)
        stopProgressTicker()
        sleepTimerJob?.cancel()
        searchJob?.cancel()
        chapterLoadJob?.cancel()
        instantPlayJob?.cancel()
        downloadJobs.values.forEach { it.cancel() }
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
