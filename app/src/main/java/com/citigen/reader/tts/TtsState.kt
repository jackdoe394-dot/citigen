package com.citigen.reader.tts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Shared playback state so the UI and the foreground service stay in sync. */
object TtsState {
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun setSpeaking(speaking: Boolean) {
        _isSpeaking.value = speaking
        if (!speaking) _isPaused.value = false
    }

    fun setPaused(paused: Boolean) {
        _isPaused.value = paused
    }

    fun setTitle(title: String) {
        _title.value = title
    }

    fun setProgress(progress: Float) {
        _progress.value = progress.coerceIn(0f, 1f)
    }

    fun setError(message: String?) {
        _error.value = message
    }

    fun clearError() {
        _error.value = null
    }

    fun clear() {
        _isSpeaking.value = false
        _isPaused.value = false
        _title.value = ""
        _progress.value = 0f
        _error.value = null
    }
}
