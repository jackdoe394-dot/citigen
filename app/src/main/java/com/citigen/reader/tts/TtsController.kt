package com.citigen.reader.tts

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.StateFlow

/**
 * Thin UI-side client for the foreground TTS service.
 *
 * Playback lives in [TtsPlaybackService] so it continues while the screen is
 * locked or the reader activity is closed.
 */
class TtsController(context: Context) {
    private val appContext = context.applicationContext

    val isSpeaking: StateFlow<Boolean> = TtsState.isSpeaking
    val isPaused: StateFlow<Boolean> = TtsState.isPaused
    val title: StateFlow<String> = TtsState.title
    val progress: StateFlow<Float> = TtsState.progress
    val error: StateFlow<String?> = TtsState.error

    fun speak(
        text: String,
        title: String = "",
        rate: Float = 1f,
        pitch: Float = 1f,
        languageTag: String = "en",
        sleepMinutes: Int = 0,
    ) {
        if (text.isBlank()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            TtsState.setError("Notification permission is required for read aloud.")
            return
        }
        TtsPlaybackService.start(appContext, text, title, rate, pitch, languageTag, sleepMinutes)
    }

    fun stop() = TtsPlaybackService.stop(appContext)

    fun pause() = TtsPlaybackService.sendAction(appContext, TtsPlaybackService.ACTION_PAUSE)

    fun resume() = TtsPlaybackService.sendAction(appContext, TtsPlaybackService.ACTION_RESUME)

    fun togglePause() {
        if (isPaused.value) resume() else pause()
    }

    fun dismissError() = TtsState.clearError()
}
