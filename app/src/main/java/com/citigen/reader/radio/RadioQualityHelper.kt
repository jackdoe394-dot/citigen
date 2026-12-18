package com.citigen.reader.radio

import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

object RadioQualityHelper {
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Lossless FLAC + 320 kbps AAC fallback presets from Radio Paradise.
     *
     * HTTPS is used for every URL: the app's network security config blocks
     * cleartext traffic, and Radio Paradise serves the same mounts over TLS.
     */
    fun radioParadiseLosslessStations(): List<RadioStation> = listOf(
        RadioStation(
            id = "rp_main_flac",
            name = "Radio Paradise: Main Mix (FLAC)",
            countryCode = "US",
            tags = listOf("eclectic", "rock", "indie", "flac"),
            faviconUrl = "https://radioparadise.com/apple-touch-icon.png",
            homepageUrl = "https://radioparadise.com",
            bitrateKbps = 1440,
            streamUrls = listOf(
                "https://stream.radioparadise.com/flacm",
                "https://stream.radioparadise.com/aac-320",
            ),
        ),
        RadioStation(
            id = "rp_mellow_flac",
            name = "Radio Paradise: Mellow Mix (FLAC)",
            countryCode = "US",
            tags = listOf("mellow", "acoustic", "chill", "flac"),
            faviconUrl = "https://radioparadise.com/apple-touch-icon.png",
            homepageUrl = "https://radioparadise.com",
            bitrateKbps = 1440,
            streamUrls = listOf(
                "https://stream.radioparadise.com/mellow-flacm",
                "https://stream.radioparadise.com/mellow-320",
            ),
        ),
        RadioStation(
            id = "rp_rock_flac",
            name = "Radio Paradise: Rock Mix (FLAC)",
            countryCode = "US",
            tags = listOf("rock", "classic rock", "alternative", "flac"),
            faviconUrl = "https://radioparadise.com/apple-touch-icon.png",
            homepageUrl = "https://radioparadise.com",
            bitrateKbps = 1440,
            streamUrls = listOf(
                "https://stream.radioparadise.com/rock-flacm",
                "https://stream.radioparadise.com/rock-320",
            ),
        ),
        RadioStation(
            id = "rp_world_flac",
            name = "Radio Paradise: World / Etc (FLAC)",
            countryCode = "US",
            tags = listOf("world", "electronica", "eclectic", "flac"),
            faviconUrl = "https://radioparadise.com/apple-touch-icon.png",
            homepageUrl = "https://radioparadise.com",
            bitrateKbps = 1440,
            streamUrls = listOf(
                "https://stream.radioparadise.com/world-etc-flacm",
                "https://stream.radioparadise.com/world-etc-320",
            ),
        ),
    )

    /**
     * Scores a stream URL so FLAC, AAC/HE-AAC, and HLS (.m3u8) rank above low-bitrate MP3s.
     */
    fun codecScore(url: String, bitrateKbps: Int = 0): Int {
        val lower = url.substringBefore('?').lowercase(Locale.ROOT)
        val formatScore = when {
            lower.contains("flac") -> 500
            lower.endsWith(".m3u8") -> 400
            lower.contains("aac") || lower.endsWith(".m4a") -> 300
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> 250
            lower.endsWith(".mp3") -> 150
            else -> 100
        }
        val httpsBonus = if (url.startsWith("https://", ignoreCase = true)) 40 else 0
        return formatScore + httpsBonus + bitrateKbps.coerceIn(0, 320)
    }

    fun rankStreams(urls: List<String>, bitrateKbps: Int = 0): List<String> =
        urls.distinct().sortedByDescending { codecScore(it, bitrateKbps) }

    /**
     * Runs a fast 2.5-second byte-range probe to verify that a stream URL responds
     * with an audio/playlist MIME type instead of a dead 404/503 or HTML error page.
     */
    suspend fun isStreamAlive(url: String): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(2_500L) {
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", PublicBookHttp.USER_AGENT)
                    .header("Range", "bytes=0-512")
                    .header("Icy-MetaData", "1")
                    .build()

                probeClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) return@use false
                    val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    // Reject HTML/text error pages while accepting audio/*, ogg, mpegurl, or raw Icecast streams
                    !contentType.contains("text/html") && !contentType.contains("application/json")
                }
            }.getOrDefault(false)
        } ?: false
    }
}
