package com.citigen.reader.radio

import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URI

object RadioStreamScraper {
    private val streamRegex = Regex(
        """https?://[^\s"'<>\\)]+?\.(?:m3u8|pls|m3u|aac|aacp|mp3|ogg|opus|flac)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE,
    )

    private val icecastMountRegex = Regex(
        """https?://[^\s"'<>\\)]+?(?::\d{2,5}/[A-Za-z0-9._-]+|/stream(?:/\d*)?|/live(?:\.[a-z0-9]+)?)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Scrapes a station website URL for embedded audio streams, unwraps any .pls/.m3u
     * playlists, checks which URLs respond, and builds a playable [RadioStation].
     */
    suspend fun extractStationFromWebpage(
        pageUrl: String,
        repository: RadioRepository = RadioRepository(),
    ): Result<RadioStation> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = if (pageUrl.startsWith("http://") || pageUrl.startsWith("https://")) {
                pageUrl.trim()
            } else {
                "https://${pageUrl.trim()}"
            }

            val html = PublicBookHttp.get(
                url = normalizedUrl,
                headers = mapOf(
                    "User-Agent" to PublicBookHttp.USER_AGENT,
                    "Accept" to "text/html,application/xhtml+xml",
                ),
            )
            val doc = Jsoup.parse(html, normalizedUrl)
            val stationTitle = doc.selectFirst("meta[property=og:site_name]")?.attr("content")
                ?.takeIf { it.isNotBlank() }
                ?: doc.title().substringBefore("|").substringBefore("-").trim()
                    .ifBlank { URI(normalizedUrl).host ?: "Custom Station" }

            val favicon = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
                ?.takeIf { it.startsWith("https://") }
                ?: doc.selectFirst("link[rel*=icon]")?.absUrl("href")
                    ?.takeIf { it.startsWith("https://") }

            val rawCandidates = LinkedHashSet<String>()

            // 1. HTML5 <audio> and <source> elements
            doc.select("audio[src], audio > source[src], video[src], source[src]").forEach { el ->
                el.absUrl("src").takeIf { it.startsWith("http") }?.let(rawCandidates::add)
            }

            // 2. Anchor links pointing to playlists or direct audio files
            doc.select("a[href]").forEach { el ->
                val href = el.absUrl("href")
                if (streamRegex.containsMatchIn(href)) {
                    rawCandidates.add(href)
                }
            }

            // 3. Inline JavaScript stream variables & Icecast mountpoints
            streamRegex.findAll(html).forEach { rawCandidates.add(it.value) }
            icecastMountRegex.findAll(html).forEach { rawCandidates.add(it.value) }

            require(rawCandidates.isNotEmpty()) {
                "No audio stream links were found on that webpage."
            }

            val unwrapped = repository.resolvePlayableUrls(rawCandidates.toList())
            val ranked = RadioQualityHelper.rankStreams(unwrapped).take(8)

            // Probe candidates in parallel and prefer verified live endpoints
            val verified = coroutineScope {
                ranked.map { candidate ->
                    async { candidate to RadioQualityHelper.isStreamAlive(candidate) }
                }.awaitAll()
            }.filter { it.second }.map { it.first }

            val finalStreams = verified.ifEmpty { ranked }
            require(finalStreams.isNotEmpty()) {
                "Found stream links on the page, but none are currently reachable."
            }

            RadioStation(
                id = "scraped_${normalizedUrl.hashCode()}",
                name = stationTitle,
                countryCode = "",
                tags = listOf("custom", "web"),
                faviconUrl = favicon,
                homepageUrl = normalizedUrl,
                bitrateKbps = 0,
                streamUrls = finalStreams,
            )
        }
    }
}
