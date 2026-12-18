package com.citigen.reader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.citigen.reader.ui.AppStrings
import java.util.Locale

/**
 * Foreground service that keeps text-to-speech playing while the screen is
 * locked or the reader activity is closed.
 *
 * Handles Android Audio Focus (so Radio/Audiobooks pause cleanly when read-aloud
 * begins), headphone-unplug pausing, main-thread listener synchronization,
 * rate/pitch/locale controls, and a sleep timer.
 */
class TtsPlaybackService : Service() {

    private var engine: TextToSpeech? = null
    private var engineReady = false
    private var chunks: List<String> = emptyList()
    private var chunkIndex = 0
    private var playing = false
    private var paused = false
    private var mediaSession: MediaSession? = null
    private var generation = 0L
    private var title = ""
    private var sleepMinutes = 0

    private var pendingRate = 1f
    private var pendingPitch = 1f
    private var pendingLanguageTag = "en"

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var noisyReceiverRegistered = false

    private val handler = Handler(Looper.getMainLooper())
    private val sleepRunnable = Runnable {
        TtsState.setError("Sleep timer ended playback")
        stopPlayback()
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playing && !paused) {
                pause()
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> handler.post { stopPlayback() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> handler.post { pause() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            createChannel()
            mediaSession = try {
                MediaSession(this, "CITIGEN TTS").apply {
                    @Suppress("DEPRECATION")
                    setFlags(
                        MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                            MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
                    )
                    setCallback(object : MediaSession.Callback() {
                        override fun onPlay() {
                            handler.post { resume() }
                        }

                        override fun onPause() {
                            handler.post { pause() }
                        }

                        override fun onStop() {
                            handler.post { stopPlayback() }
                        }
                    })
                    isActive = true
                }
            } catch (t: Throwable) {
                TtsState.setError("Could not create media controls: ${t.message ?: t.javaClass.simpleName}")
                null
            }
            engine = try {
                TextToSpeech(applicationContext) { status ->
                    handler.post {
                        if (status == TextToSpeech.SUCCESS) {
                            engineReady = true
                            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) = Unit

                                override fun onDone(utteranceId: String?) {
                                    handler.post {
                                        if (!playing || paused || utteranceId != utteranceId(chunkIndex)) return@post
                                        chunkIndex++
                                        if (chunkIndex >= chunks.size) {
                                            TtsState.setProgress(1f)
                                            stopPlayback()
                                        } else {
                                            speakCurrent()
                                        }
                                    }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(utteranceId: String?) {
                                    handler.post {
                                        if (!playing || paused || utteranceId != utteranceId(chunkIndex)) return@post
                                        TtsState.setError("Speech engine could not read this text")
                                        stopPlayback()
                                    }
                                }

                                override fun onError(utteranceId: String?, errorCode: Int) {
                                    handler.post {
                                        if (!playing || paused || utteranceId != utteranceId(chunkIndex)) return@post
                                        TtsState.setError("Speech engine could not read this text ($errorCode)")
                                        stopPlayback()
                                    }
                                }
                            })
                            applyVoiceSettings(
                                rate = pendingRate,
                                pitch = pendingPitch,
                                languageTag = pendingLanguageTag,
                            )
                            if (playing && !paused) speakCurrent()
                        } else {
                            TtsState.setError("No speech engine is available on this device")
                            stopPlayback()
                        }
                    }
                }
            } catch (t: Throwable) {
                TtsState.setError("Could not start the speech engine: ${t.message ?: t.javaClass.simpleName}")
                null
            }
        } catch (t: Throwable) {
            TtsState.setError("Could not start read aloud: ${t.message ?: t.javaClass.simpleName}")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                pendingRate = intent.getFloatExtra(EXTRA_RATE, 1f).coerceIn(0.5f, 2f)
                pendingPitch = intent.getFloatExtra(EXTRA_PITCH, 1f).coerceIn(0.5f, 2f)
                pendingLanguageTag = intent.getStringExtra(EXTRA_LANGUAGE).orEmpty().ifBlank { "en" }
                sleepMinutes = intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0).coerceIn(0, 120)
                generation++
                chunks = chunk(text)
                chunkIndex = 0
                playing = text.isNotBlank()
                paused = false
                // Always enter foreground state before any early stop on Android O+.
                showNotification()
                if (!playing) {
                    stopPlayback()
                    return START_NOT_STICKY
                }
                requestAudioFocus()
                registerNoisyReceiver()
                TtsState.setError(null)
                TtsState.setTitle(title)
                TtsState.setSpeaking(true)
                TtsState.setPaused(false)
                TtsState.setProgress(0f)
                mediaSession?.isActive = true
                mediaSession?.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .build(),
                )
                applyVoiceSettings(pendingRate, pendingPitch, pendingLanguageTag)
                if (engineReady) speakCurrent()
                scheduleSleep()
            }
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val am = audioManager ?: return true
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioFocusRequest = req
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        hasAudioFocus = granted
        return granted
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        val am = audioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am?.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am?.abandonAudioFocus(audioFocusChangeListener)
        }
        hasAudioFocus = false
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun applyVoiceSettings(rate: Float, pitch: Float, languageTag: String) {
        engine?.setSpeechRate(rate)
        engine?.setPitch(pitch)

        val requested = languageTag.trim().lowercase(Locale.ROOT)
        val normalizedTag = when {
            requested.isBlank() -> "en"
            requested.startsWith("ro") || requested == "rum" || requested == "ron" -> "ro"
            else -> requested.replace('_', '-')
        }
        val locale = Locale.forLanguageTag(normalizedTag)
        val targetLang = locale.language.ifBlank { "en" }

        // Pick a concrete offline voice when exposed so OEM engines do not silently
        // fall back to English for Romanian or other languages.
        val voices = runCatching { engine?.voices?.toList().orEmpty() }
            .getOrNull()
            .orEmpty()
        val preferred = voices
            .filter { it.locale.language.equals(targetLang, ignoreCase = true) }
            .let { candidates ->
                val exactTag = when (targetLang.lowercase(Locale.ROOT)) {
                    "ro" -> "ro-RO"
                    "en" -> "en-US"
                    else -> normalizedTag
                }
                candidates.firstOrNull {
                    it.locale.toLanguageTag().equals(exactTag, ignoreCase = true) &&
                        !it.isNetworkConnectionRequired
                }
                    ?: candidates.firstOrNull { it.locale.toLanguageTag().equals(exactTag, ignoreCase = true) }
                    ?: candidates.firstOrNull { !it.isNetworkConnectionRequired }
                    ?: candidates.firstOrNull()
            }

        val applied = when {
            preferred != null -> runCatching { engine?.setVoice(preferred) == TextToSpeech.SUCCESS }.getOrDefault(false)
            else -> {
                val res = engine?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        if (!applied && targetLang.equals("ro", ignoreCase = true)) {
            TtsState.setError(
                "Romanian voice is not installed. Install it in system text-to-speech settings.",
            )
        }
    }

    private fun chunk(text: String): List<String> {
        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceIn(1000, MAX_CHUNK)
        val sentences = text.split(Regex("(?<=[.!?…])\\s+|\\n+")).filter { it.isNotBlank() }
        val result = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotBlank()) {
                result += current.toString()
                current.clear()
            }
        }
        for (sentence in sentences) {
            var rest = sentence
            while (rest.length > maxLen) {
                flush()
                val cut = rest.lastIndexOf(' ', maxLen).takeIf { it > maxLen / 2 } ?: maxLen
                result += rest.substring(0, cut)
                rest = rest.substring(cut).trimStart()
            }
            if (current.isEmpty()) {
                current.append(rest)
            } else if (current.length + rest.length + 1 <= maxLen) {
                current.append(' ').append(rest)
            } else {
                flush()
                current.append(rest)
            }
        }
        flush()
        return result.ifEmpty { listOf(text.take(maxLen)) }
    }

    private fun utteranceId(index: Int) = "rl_${generation}_$index"

    private fun speakCurrent() {
        if (!playing || paused || !engineReady) return
        if (chunkIndex >= chunks.size) {
            stopPlayback()
            return
        }
        engine?.speak(
            chunks[chunkIndex],
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId(chunkIndex),
        )
        TtsState.setProgress((chunkIndex + 1).toFloat() / chunks.size.coerceAtLeast(1))
        updatePlaybackState(PlaybackState.STATE_PLAYING)
        showNotification()
    }

    private fun scheduleSleep() {
        handler.removeCallbacks(sleepRunnable)
        if (sleepMinutes > 0 && playing && !paused) {
            handler.postDelayed(sleepRunnable, sleepMinutes * 60_000L)
        }
    }

    private fun pause() {
        if (!playing || paused) return
        paused = true
        handler.removeCallbacks(sleepRunnable)
        engine?.stop()
        abandonAudioFocus()
        TtsState.setPaused(true)
        updatePlaybackState(PlaybackState.STATE_PAUSED)
        showNotification()
    }

    private fun resume() {
        if (!playing || !paused) return
        paused = false
        requestAudioFocus()
        TtsState.setPaused(false)
        speakCurrent()
        scheduleSleep()
    }

    private fun stopPlayback() {
        handler.removeCallbacks(sleepRunnable)
        playing = false
        paused = false
        chunks = emptyList()
        engine?.stop()
        abandonAudioFocus()
        unregisterNoisyReceiver()
        TtsState.setSpeaking(false)
        TtsState.setPaused(false)
        TtsState.setProgress(0f)
        TtsState.setTitle("")
        updatePlaybackState(PlaybackState.STATE_STOPPED)
        mediaSession?.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updatePlaybackState(state: Int) {
        mediaSession?.setPlaybackState(
            PlaybackState.Builder()
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, pendingRate)
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP,
                )
                .build(),
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                AppStrings.tr(this, "Read aloud"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Background text-to-speech playback" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showNotification() {
        try {
            val openApp = packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
                PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val displayTitle = title.ifBlank { AppStrings.tr(this, "Reading aloud") }
            val status = when {
                paused -> AppStrings.tr(this, "Paused")
                chunks.isNotEmpty() -> AppStrings.tr(this, "Part ${chunkIndex + 1} of ${chunks.size}")
                else -> AppStrings.tr(this, "Preparing…")
            }
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(displayTitle)
                .setContentText(status)
                .setProgress(100, (TtsState.progress.value * 100).toInt(), false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(openApp)
                .addAction(
                    android.R.drawable.ic_media_pause,
                    if (paused) AppStrings.tr(this, "Resume") else AppStrings.tr(this, "Pause"),
                    actionPendingIntent(if (paused) ACTION_RESUME else ACTION_PAUSE, 1),
                )
                .addAction(
                    android.R.drawable.ic_media_previous,
                    AppStrings.tr(this, "Stop"),
                    actionPendingIntent(ACTION_STOP, 2),
                )
                .build()
            mediaSession?.sessionToken?.let { token ->
                notification.extras.putParcelable(Notification.EXTRA_MEDIA_SESSION, token)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            TtsState.setError("Could not show read-aloud notification: ${t.message ?: t.javaClass.simpleName}")
            stopPlayback()
        }
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, TtsPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        abandonAudioFocus()
        unregisterNoisyReceiver()
        chunks = emptyList()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        engine?.setOnUtteranceProgressListener(null)
        engine?.stop()
        engine?.shutdown()
        engine = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.citigen.reader.tts.START"
        const val ACTION_STOP = "com.citigen.reader.tts.STOP"
        const val ACTION_PAUSE = "com.citigen.reader.tts.PAUSE"
        const val ACTION_RESUME = "com.citigen.reader.tts.RESUME"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TITLE = "title"
        const val EXTRA_RATE = "rate"
        const val EXTRA_PITCH = "pitch"
        const val EXTRA_LANGUAGE = "language"
        const val EXTRA_SLEEP_MINUTES = "sleepMinutes"
        private const val NOTIFICATION_ID = 1234
        private const val CHANNEL_ID = "tts_playback"
        private const val MAX_CHUNK = 3600

        fun start(
            context: Context,
            text: String,
            title: String,
            rate: Float = 1f,
            pitch: Float = 1f,
            languageTag: String = "en",
            sleepMinutes: Int = 0,
        ) {
            val intent = Intent(context, TtsPlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_RATE, rate)
                putExtra(EXTRA_PITCH, pitch)
                putExtra(EXTRA_LANGUAGE, languageTag)
                putExtra(EXTRA_SLEEP_MINUTES, sleepMinutes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, TtsPlaybackService::class.java).setAction(ACTION_STOP))
            }.onFailure {
                runCatching { context.stopService(Intent(context, TtsPlaybackService::class.java)) }
            }
        }

        fun sendAction(context: Context, action: String) {
            runCatching {
                context.startService(Intent(context, TtsPlaybackService::class.java).setAction(action))
            }
        }
    }
}
