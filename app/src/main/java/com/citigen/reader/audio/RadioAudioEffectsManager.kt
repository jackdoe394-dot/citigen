package com.citigen.reader.audio

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EqualizerState(
    val enabled: Boolean = false,
    val stationGainDb: Float = 0f, // -12f .. +12f dB per-station normalization offset
    val bandCenterHz: List<Int> = emptyList(),
    val bandLevelsMb: List<Short> = emptyList(),
    val minLevelMb: Short = -1500,
    val maxLevelMb: Short = 1500,
)

object RadioAudioEffectsManager {
    private var prefs: SharedPreferences? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var equalizer: Equalizer? = null
    private var currentSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var activeStationId: String? = null

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences("radio_audio_fx", Context.MODE_PRIVATE)
        }
    }

    /**
     * Call inside AudiobookPlaybackService.onCreate() after building ExoPlayer.
     */
    fun attachToPlayer(player: ExoPlayer) {
        bindSession(player.audioSessionId)
        player.addListener(
            object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    bindSession(audioSessionId)
                }
            },
        )
    }

    @Synchronized
    fun bindSession(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return
        if (audioSessionId == currentSessionId && equalizer != null) return

        releaseEffects()
        currentSessionId = audioSessionId

        runCatching {
            loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                enabled = true
            }
        }

        runCatching {
            val eq = Equalizer(0, audioSessionId)
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val centers = (0 until bands).map { idx -> eq.getCenterFreq(idx.toShort()) / 1000 }
            val savedEnabled = prefs?.getBoolean("eq_enabled", false) ?: false
            val savedLevels = (0 until bands).map { idx ->
                (prefs?.getInt("eq_band_$idx", 0) ?: 0).toShort()
            }
            eq.enabled = savedEnabled
            savedLevels.forEachIndexed { idx, level ->
                runCatching { eq.setBandLevel(idx.toShort(), level) }
            }
            equalizer = eq
            _state.update {
                it.copy(
                    enabled = savedEnabled,
                    bandCenterHz = centers,
                    bandLevelsMb = savedLevels,
                    minLevelMb = range.getOrElse(0) { -1500 },
                    maxLevelMb = range.getOrElse(1) { 1500 },
                )
            }
        }

        activeStationId?.let { applyStationNormalization(it) }
    }

    /**
     * Loads and applies the saved loudness gain offset for [stationId] (0 dB when playing audiobooks).
     */
    fun applyStationNormalization(stationId: String?) {
        activeStationId = stationId
        val gainDb = if (stationId.isNullOrBlank()) {
            0f
        } else {
            prefs?.getFloat("gain_$stationId", 0f) ?: 0f
        }
        applyGainDb(gainDb)
    }

    fun setStationGainDb(stationId: String, gainDb: Float) {
        val clamped = gainDb.coerceIn(-12f, 12f)
        prefs?.edit()?.putFloat("gain_$stationId", clamped)?.apply()
        if (activeStationId == stationId) {
            applyGainDb(clamped)
        }
    }

    private fun applyGainDb(gainDb: Float) {
        val millibels = (gainDb * 100f).toInt()
        runCatching {
            loudnessEnhancer?.setTargetGain(millibels)
            loudnessEnhancer?.enabled = millibels != 0
        }
        _state.update { it.copy(stationGainDb = gainDb) }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean("eq_enabled", enabled)?.apply()
        runCatching { equalizer?.enabled = enabled }
        _state.update { it.copy(enabled = enabled) }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Short) {
        val eq = equalizer ?: return
        val clamped = levelMb.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
        prefs?.edit()?.putInt("eq_band_$bandIndex", clamped.toInt())?.apply()
        runCatching { eq.setBandLevel(bandIndex.toShort(), clamped) }
        _state.update { current ->
            val updated = current.bandLevelsMb.toMutableList()
            if (bandIndex in updated.indices) updated[bandIndex] = clamped
            current.copy(bandLevelsMb = updated)
        }
    }

    @Synchronized
    fun releaseEffects() {
        runCatching { loudnessEnhancer?.release() }
        runCatching { equalizer?.release() }
        loudnessEnhancer = null
        equalizer = null
        currentSessionId = C.AUDIO_SESSION_ID_UNSET
    }
}
