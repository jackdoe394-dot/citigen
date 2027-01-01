package com.citigen.reader.radio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

data class RadioStation(
    val id: String,
    val name: String,
    val countryCode: String,
    val tags: List<String>,
    val faviconUrl: String?,
    val homepageUrl: String?,
    val bitrateKbps: Int,
    val streamUrls: List<String>,
)

class RadioRepository {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Volatile
    private var dynamicMirrors: List<String> = emptyList()
    private val searchCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<RadioStation>>>()

    private val radioBrowserMirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
    )

    /**
     * Curated fallback stations used if external directory APIs are unreachable.
     */
    fun curatedFallbackStations(): List<RadioStation> = listOf(
        RadioStation(
            id = "curated_somafm_groovesalad",
            name = "SomaFM: Groove Salad",
            countryCode = "US",
            tags = listOf("ambient", "downtempo", "chill"),
            faviconUrl = "https://somafm.com/img3/groovesalad-400.jpg",
            homepageUrl = "https://somafm.com/groovesalad/",
            bitrateKbps = 256,
            streamUrls = listOf(
                "https://somafm.com/groovesalad256.pls",
                "https://somafm.com/groovesalad130.pls",
            ),
        ),
        RadioStation(
            id = "curated_somafm_dronezone",
            name = "SomaFM: Drone Zone",
            countryCode = "US",
            tags = listOf("ambient", "space", "focus"),
            faviconUrl = "https://somafm.com/img3/dronezone-400.jpg",
            homepageUrl = "https://somafm.com/dronezone/",
            bitrateKbps = 256,
            streamUrls = listOf(
                "https://somafm.com/dronezone256.pls",
                "https://somafm.com/dronezone130.pls",
            ),
        ),
        RadioStation(
            id = "curated_fip",
            name = "FIP (Radio France)",
            countryCode = "FR",
            tags = listOf("eclectic", "jazz", "world"),
            faviconUrl = null,
            homepageUrl = "https://www.radiofrance.fr/fip",
            bitrateKbps = 192,
            streamUrls = listOf(
                "https://icecast.radiofrance.fr/fip-hifi.aac",
                "https://icecast.radiofrance.fr/fip-midfi.mp3",
            ),
        ),
        RadioStation(
            id = "curated_rrc",
            name = "Radio România Cultural",
            countryCode = "RO",
            tags = listOf("culture", "classical", "talk"),
            faviconUrl = null,
            homepageUrl = "https://www.radioromaniacultural.ro",
            bitrateKbps = 128,
            streamUrls = listOf(
                "https://stream4.srr.ro:8443/romania-cultural",
            ),
        ),
        RadioStation(
            id = "curated_rrm",
            name = "Radio România Muzical",
            countryCode = "RO",
            tags = listOf("classical", "jazz", "symphonic"),
            faviconUrl = null,
            homepageUrl = "https://www.romania-muzical.ro",
            bitrateKbps = 128,
            streamUrls = listOf(
                "https://stream4.srr.ro:8443/romania-muzical",
            ),
        ),
    ) + RadioQualityHelper.radioParadiseLosslessStations()

    /**
     * Searches Radio Browser across failover mirrors, filters broken mountpoints,
     * and groups duplicate station entries so each card holds backup stream URLs.
     */
    suspend fun searchStations(
        query: String = "",
        tag: String? = null,
        countryCode: String? = null,
        limit: Int = 30,
        language: String? = null,
        sortOrder: String = "clicktrend",
        offset: Int = 0,
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        runCatching {
            val allowedOrders = setOf("clicktrend", "clickcount", "votes", "bitrate", "name")
            val order = if (sortOrder in allowedOrders) sortOrder else "clicktrend"
            val reverse = order != "name"
            val safeOffset = offset.coerceAtLeast(0)
            val cacheKey = "${query.trim().lowercase(Locale.ROOT)}|${tag.orEmpty().trim().lowercase(Locale.ROOT)}|${countryCode.orEmpty().trim().uppercase(Locale.ROOT)}|${language.orEmpty().trim().lowercase(Locale.ROOT)}|$order|$safeOffset|$limit"
            val now = System.currentTimeMillis()
            searchCache[cacheKey]?.let { (ts, cached) ->
                if (now - ts < CACHE_TTL_MS) return@runCatching cached
            }
            val params = buildList {
                add("hidebroken=true")
                add("lastcheckok=1")
                add("order=$order")
                add("reverse=$reverse")
                add("limit=${(limit * 2).coerceIn(10, 80)}")
                if (safeOffset > 0) add("offset=$safeOffset")
                if (query.isNotBlank()) add("name=${encode(query.trim())}")
                if (!tag.isNullOrBlank()) add("tag=${encode(tag.trim().lowercase(Locale.ROOT))}")
                if (!countryCode.isNullOrBlank()) {
                    add("countrycode=${encode(countryCode.trim().uppercase(Locale.ROOT))}")
                }
                if (!language.isNullOrBlank()) {
                    add("language=${encode(language.trim().lowercase(Locale.ROOT))}")
                }
            }.joinToString("&")

            val rawJson = fetchWithMirrorFailover("/json/stations/search?$params")
            val array = json.parseToJsonElement(rawJson).jsonArray

            data class RawEntry(
                val uuid: String,
                val name: String,
                val country: String,
                val tags: List<String>,
                val favicon: String?,
                val homepage: String?,
                val bitrate: Int,
                val lastCheckOk: Boolean,
                val urls: List<String>,
            )

            val entries = array.mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val uuid = obj.text("stationuuid") ?: return@mapNotNull null
                val name = obj.text("name")?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val checkOk = (obj["lastcheckok"]?.jsonPrimitive?.intOrNull ?: 1) == 1
                val candidateUrls = listOfNotNull(
                    obj.text("url_resolved")?.trim(),
                    obj.text("url")?.trim(),
                ).filter { it.startsWith("http://") || it.startsWith("https://") }.distinct()

                if (candidateUrls.isEmpty()) return@mapNotNull null

                RawEntry(
                    uuid = uuid,
                    name = name,
                    country = obj.text("countrycode").orEmpty(),
                    tags = obj.text("tags").orEmpty()
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .take(4),
                    favicon = obj.text("favicon")?.takeIf { it.startsWith("https://") },
                    homepage = obj.text("homepage")?.takeIf { it.startsWith("http") },
                    bitrate = obj["bitrate"]?.jsonPrimitive?.intOrNull ?: 0,
                    lastCheckOk = checkOk,
                    urls = candidateUrls,
                )
            }

            entries
                .groupBy { "${it.name.lowercase(Locale.ROOT)}|${it.country.uppercase(Locale.ROOT)}" }
                .values
                .map { group ->
                    val sorted = group.sortedWith(
                        compareByDescending<RawEntry> { it.lastCheckOk }
                            .thenByDescending { it.bitrate },
                    )
                    val primary = sorted.first()
                    val mergedUrls = sorted
                        .flatMap { it.urls }
                        .distinct()
                        .sortedByDescending { it.startsWith("https://") }
                        .take(5)

                    RadioStation(
                        id = primary.uuid,
                        name = primary.name,
                        countryCode = primary.country,
                        tags = primary.tags,
                        faviconUrl = sorted.firstNotNullOfOrNull { it.favicon },
                        homepageUrl = sorted.firstNotNullOfOrNull { it.homepage },
                        bitrateKbps = primary.bitrate,
                        streamUrls = mergedUrls,
                    )
                }
                .take(limit)
                .also { list ->
                    if (list.isNotEmpty()) {
                        if (searchCache.size >= 24) searchCache.clear()
                        searchCache[cacheKey] = now to list
                    }
                }
        }
    }

    suspend fun recordStationClick(stationUuid: String) = withContext(Dispatchers.IO) {
        if (!UUID_REGEX.matches(stationUuid)) return@withContext
        runCatching { fetchWithMirrorFailover("/json/url/$stationUuid") }
    }

    /**
     * Fetches SomaFM's ad-free channels, each backed by multi-server .pls playlists.
     */
    suspend fun fetchSomaFmChannels(): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = PublicBookHttp.get(
                url = "https://api.somafm.com/channels.json",
                headers = mapOf(
                    "User-Agent" to PublicBookHttp.USER_AGENT,
                    "Accept" to "application/json",
                ),
            )
            val channels = json.parseToJsonElement(raw).jsonObject["channels"]?.jsonArray
                ?: return@runCatching curatedFallbackStations()

            val parsed = channels.mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val id = obj.text("id") ?: return@mapNotNull null
                val title = obj.text("title") ?: return@mapNotNull null
                val playlists = obj["playlists"]?.jsonArray.orEmpty()
                    .mapNotNull { runCatching { it.jsonObject.text("url") }.getOrNull() }
                    .filter { it.startsWith("http") }

                if (playlists.isEmpty()) return@mapNotNull null

                RadioStation(
                    id = "somafm_$id",
                    name = "SomaFM: $title",
                    countryCode = "US",
                    tags = obj.text("genre").orEmpty()
                        .split("|")
                        .map { it.trim() }
                        .filter { it.isNotBlank() },
                    faviconUrl = obj.text("largeimage") ?: obj.text("image"),
                    homepageUrl = "https://somafm.com/$id/",
                    bitrateKbps = 256,
                    streamUrls = playlists,
                )
            }
            parsed.ifEmpty { curatedFallbackStations() }
        }
    }

    /**
     * Imports user-selected .m3u, .m3u8, or .pls playlists from Android's document picker.
     */
    suspend fun importPlaylistFromUri(
        context: Context,
        uri: Uri,
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(context, uri)
                ?.substringBeforeLast('.')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "Custom Radio"

            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_PLAYLIST_BYTES) {
                        "Playlist file exceeds the 2 MB limit."
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: error("Could not read the selected playlist file.")

            val stations = parsePlaylistContent(raw, fallbackName = displayName)
            require(stations.isNotEmpty()) {
                "No playable http:// or https:// radio streams were found in this file."
            }
            stations
        }
    }

    /**
     * Imports either a single direct stream URL, a remote .m3u/.m3u8/.pls URL,
     * or raw pasted playlist text (one or more http/https URLs).
     */
    suspend fun importFromInput(
        rawInput: String,
        customName: String = "",
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawInput.trimStart('\uFEFF').trim()
            require(trimmed.isNotEmpty()) { "Paste a stream URL or playlist first." }
            val cleanName = customName.trim()

            val isMultiLine = trimmed.contains('\n') ||
                trimmed.startsWith("#EXTM3U", ignoreCase = true) ||
                trimmed.startsWith("#EXTINF", ignoreCase = true) ||
                trimmed.contains("[playlist]", ignoreCase = true) ||
                trimmed.startsWith("File1=", ignoreCase = true)

            if (isMultiLine) {
                val parsed = parsePlaylistContent(trimmed, fallbackName = cleanName.ifBlank { "Custom Radio" })
                require(parsed.isNotEmpty()) {
                    "No playable http:// or https:// radio streams were found in the pasted text."
                }
                return@runCatching parsed
            }

            require(isHttpUrl(trimmed)) { "URL must start with http:// or https://" }
            val fallbackName = cleanName.ifBlank { deriveStationName(trimmed) }
            val lowerPath = trimmed.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
            val looksLikeRemotePlaylist = lowerPath.endsWith(".pls") ||
                lowerPath.endsWith(".m3u") ||
                lowerPath.endsWith(".m3u8") ||
                lowerPath.endsWith(".txt") ||
                lowerPath.contains("raw.githubusercontent.com") ||
                lowerPath.contains("gist.githubusercontent.com")

            if (looksLikeRemotePlaylist) {
                val body = runCatching { PublicBookHttp.get(trimmed) }.getOrNull()
                if (!body.isNullOrBlank() && !isHlsManifest(body)) {
                    val parsed = parsePlaylistContent(body, fallbackName = fallbackName)
                    if (parsed.isNotEmpty()) {
                        return@runCatching if (parsed.size == 1 && cleanName.isNotBlank()) {
                            listOf(parsed.first().copy(name = cleanName))
                        } else {
                            parsed
                        }
                    }
                }
            }

            listOf(
                RadioStation(
                    id = customStationId(trimmed),
                    name = fallbackName,
                    countryCode = "",
                    tags = listOf("custom"),
                    faviconUrl = null,
                    homepageUrl = null,
                    bitrateKbps = 0,
                    streamUrls = listOf(trimmed),
                ),
            )
        }
    }

    private fun deriveStationName(url: String): String {
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        val lastSeg = uri?.path
            ?.trim('/')
            ?.substringAfterLast('/')
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.replace('-', ' ')
            ?.trim()
            ?.takeIf { it.length >= 3 && !it.equals("stream", ignoreCase = true) && !it.equals("live", ignoreCase = true) }
        val host = uri?.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
        return lastSeg?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: host ?: "Custom Radio"
    }

    /**
     * Parses both M3U/M3U8 (including #EXTINF tvg-logo/group-title tags) and PLS files
     * into RadioStation entries.
     */
    fun parsePlaylistContent(
        content: String,
        fallbackName: String = "Imported Station",
    ): List<RadioStation> {
        val trimmed = content.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) return emptyList()

        val looksLikePls = trimmed.contains("[playlist]", ignoreCase = true) ||
            trimmed.lineSequence().any { it.trimStart().startsWith("File1=", ignoreCase = true) }

        return if (looksLikePls) {
            parseLocalPls(trimmed, fallbackName)
        } else {
            parseLocalM3u(trimmed, fallbackName)
        }
    }

    /**
     * Expands .pls and plain/extended .m3u radio wrappers into direct stream URLs
     * while leaving true HLS (.m3u8 / #EXT-X-*) manifests intact for Media3's HlsMediaSource.
     */
    suspend fun resolvePlayableUrls(rawUrls: List<String>): List<String> = withContext(Dispatchers.IO) {
        val resolved = LinkedHashSet<String>()
        for (url in rawUrls) {
            val cleanPath = url.substringBefore('?').lowercase(Locale.ROOT)
            when {
                cleanPath.endsWith(".pls") -> {
                    val extracted = parseRemotePls(url)
                    if (extracted.isNotEmpty()) resolved.addAll(extracted) else resolved.add(url)
                }
                cleanPath.endsWith(".m3u") -> {
                    val extracted = parseRemoteM3u(url)
                    if (extracted.isNotEmpty()) resolved.addAll(extracted) else resolved.add(url)
                }
                else -> resolved.add(url)
            }
        }
        resolved.toList()
    }

    private suspend fun parseRemotePls(playlistUrl: String): List<String> {
        val body = runCatching { PublicBookHttp.get(playlistUrl) }.getOrNull() ?: return emptyList()
        return body.lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val match = PLS_FILE_REGEX.matchEntire(line) ?: return@mapNotNull null
                val index = match.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
                val url = match.groupValues[2].trim()
                if (isHttpUrl(url)) index to url else null
            }
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
            .toList()
    }

    private suspend fun parseRemoteM3u(playlistUrl: String): List<String> {
        val body = runCatching { PublicBookHttp.get(playlistUrl) }.getOrNull() ?: return emptyList()
        // Only treat as HLS if true HLS directives appear; standard radio .m3u files
        // commonly include #EXTM3U and #EXTINF:-1,Station Name before direct MP3/AAC URLs.
        if (isHlsManifest(body)) {
            return listOf(playlistUrl)
        }
        return body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && isHttpUrl(it) }
            .distinct()
            .toList()
    }

    private fun parseLocalPls(body: String, fallbackName: String): List<RadioStation> {
        val files = LinkedHashMap<Int, String>()
        val titles = HashMap<Int, String>()
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            PLS_FILE_REGEX.matchEntire(line)?.let { m ->
                val idx = m.groupValues[1].toIntOrNull() ?: return@let
                val url = m.groupValues[2].trim()
                if (isHttpUrl(url)) files[idx] = url
            }
            PLS_TITLE_REGEX.matchEntire(line)?.let { m ->
                val idx = m.groupValues[1].toIntOrNull() ?: return@let
                val title = m.groupValues[2].trim()
                if (title.isNotBlank()) titles[idx] = title
            }
        }
        if (files.isEmpty()) return emptyList()

        // If all File entries share the same station title (typical SomaFM/Shoutcast mirror PLS),
        // group them into a single station with mirror failover; otherwise create one station per entry.
        val distinctTitles = files.keys.mapNotNull { titles[it]?.lowercase(Locale.ROOT) }.distinct()
        if (files.size > 1 && distinctTitles.size <= 1) {
            val sortedUrls = files.entries.sortedBy { it.key }.map { it.value }.distinct()
            val stationName = files.keys.firstNotNullOfOrNull { titles[it] } ?: fallbackName
            return listOf(
                RadioStation(
                    id = customStationId(sortedUrls.first()),
                    name = stationName,
                    countryCode = "",
                    tags = listOf("imported", "pls"),
                    faviconUrl = null,
                    homepageUrl = null,
                    bitrateKbps = 0,
                    streamUrls = sortedUrls,
                ),
            )
        }

        return files.entries
            .sortedBy { it.key }
            .mapIndexed { pos, (idx, url) ->
                val name = titles[idx]?.takeIf { it.isNotBlank() }
                    ?: if (files.size == 1) fallbackName else "$fallbackName #${pos + 1}"
                RadioStation(
                    id = customStationId(url),
                    name = name,
                    countryCode = "",
                    tags = listOf("imported", "pls"),
                    faviconUrl = null,
                    homepageUrl = null,
                    bitrateKbps = 0,
                    streamUrls = listOf(url),
                )
            }
            .distinctBy { it.id }
            .take(MAX_IMPORTED_STATIONS)
    }

    private fun parseLocalM3u(body: String, fallbackName: String): List<RadioStation> {
        val result = ArrayList<RadioStation>()
        var pendingTitle: String? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null

        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val afterComma = line.substringAfter(',', "").trim()
                pendingTitle = afterComma.takeIf { it.isNotBlank() }
                pendingLogo = TVG_LOGO_REGEX.find(line)?.groupValues?.getOrNull(1)
                    ?.trim()
                    ?.takeIf { it.startsWith("https://") }
                pendingGroup = GROUP_TITLE_REGEX.find(line)?.groupValues?.getOrNull(1)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                continue
            }
            if (line.startsWith("#")) continue
            if (!isHttpUrl(line)) {
                pendingTitle = null
                pendingLogo = null
                pendingGroup = null
                continue
            }

            val name = pendingTitle ?: if (result.isEmpty()) {
                fallbackName
            } else {
                "$fallbackName #${result.size + 1}"
            }
            val tags = buildList {
                add("imported")
                pendingGroup?.let { add(it.lowercase(Locale.ROOT)) }
            }
            result += RadioStation(
                id = customStationId(line),
                name = name,
                countryCode = "",
                tags = tags,
                faviconUrl = pendingLogo,
                homepageUrl = null,
                bitrateKbps = 0,
                streamUrls = listOf(line),
            )
            pendingTitle = null
            pendingLogo = null
            pendingGroup = null
            if (result.size >= MAX_IMPORTED_STATIONS) break
        }
        return result.distinctBy { it.id }
    }

    private fun isHlsManifest(body: String): Boolean =
        body.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
            body.contains("#EXT-X-TARGETDURATION", ignoreCase = true) ||
            body.contains("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true)

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)

    private fun customStationId(url: String): String =
        "custom_" + UUID.nameUUIDFromBytes(url.toByteArray(Charsets.UTF_8)).toString()

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private suspend fun fetchWithMirrorFailover(pathAndQuery: String): String {
        var lastError: Throwable? = null
        for (base in (dynamicMirrors + radioBrowserMirrors).distinct()) {
            val attempt = runCatching {
                PublicBookHttp.get(
                    url = "$base$pathAndQuery",
                    headers = mapOf(
                        "User-Agent" to PublicBookHttp.USER_AGENT,
                        "Accept" to "application/json",
                    ),
                )
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
            lastError = attempt.exceptionOrNull()
        }
        val tried = (dynamicMirrors + radioBrowserMirrors).toSet()
        val discovered = discoverMirrors().filterNot { it in tried }
        if (discovered.isNotEmpty()) {
            dynamicMirrors = discovered
            for (base in discovered) {
                val attempt = runCatching {
                    PublicBookHttp.get(
                        url = "$base$pathAndQuery",
                        headers = mapOf(
                            "User-Agent" to PublicBookHttp.USER_AGENT,
                            "Accept" to "application/json",
                        ),
                    )
                }
                if (attempt.isSuccess) return attempt.getOrThrow()
                lastError = attempt.exceptionOrNull()
            }
        }
        throw IllegalStateException("All Radio Browser mirrors failed", lastError)
    }

    private suspend fun discoverMirrors(): List<String> {
        val raw = runCatching {
            PublicBookHttp.get(
                url = "https://all.api.radio-browser.info/json/servers",
                headers = mapOf(
                    "User-Agent" to PublicBookHttp.USER_AGENT,
                    "Accept" to "application/json",
                ),
            )
        }.getOrNull() ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray
                .mapNotNull { el -> runCatching { el.jsonObject.text("name")?.trim() }.getOrNull() }
                .filter { it.endsWith(".api.radio-browser.info") && !it.contains("/") && !it.contains(" ") }
                .map { "https://$it" }
                .distinct()
                .take(5)
        }.getOrDefault(emptyList())
    }

    private fun JsonObject.text(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private companion object {
        const val CACHE_TTL_MS = 10 * 60 * 1000L
        val UUID_REGEX = Regex("^[0-9a-fA-F-]{32,36}$")
        const val MAX_PLAYLIST_BYTES = 2 * 1024 * 1024
        const val MAX_IMPORTED_STATIONS = 200
        val PLS_FILE_REGEX = Regex("""^File(\d+)\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)
        val PLS_TITLE_REGEX = Regex("""^Title(\d+)\s*=\s*(.+)$""", RegexOption.IGNORE_CASE)
        val TVG_LOGO_REGEX = Regex("""tvg-logo="([^"]+)"""", RegexOption.IGNORE_CASE)
        val GROUP_TITLE_REGEX = Regex("""group-title="([^"]+)"""", RegexOption.IGNORE_CASE)
    }
}
