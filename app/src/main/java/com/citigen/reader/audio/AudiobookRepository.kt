package com.citigen.reader.audio

import android.content.Context
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

class AudiobookRepository(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val audioRootDir = File(context.filesDir, "audiobooks").apply { mkdirs() }
    val customSourceStore = CustomAudioSourceStore(context)
    private val localBooks = java.util.concurrent.ConcurrentHashMap<String, Pair<AudiobookItem, List<AudiobookChapter>>>()

    fun customSourcesAsItems(): List<AudiobookItem> =
        customSourceStore.loadAll().map { src ->
            AudiobookItem(
                id = "custom_${src.id}",
                title = src.name,
                author = "Custom Website / Feed",
                language = "Custom",
                year = null,
                coverUrl = "",
                detailUrl = src.url,
            )
        }

    fun registerLocalAudiobook(
        title: String,
        author: String,
        tracks: List<Pair<String, String>>,
    ): Pair<AudiobookItem, List<AudiobookChapter>> {
        val id = "local_${title.hashCode()}_${System.currentTimeMillis()}"
        val chapters = tracks.mapIndexed { idx, (trackTitle, uriString) ->
            AudiobookChapter(
                index = idx,
                title = trackTitle.substringBeforeLast('.').replace('_', ' ').ifBlank { "Track ${idx + 1}" },
                fileName = "local_track_$idx",
                streamUrl = uriString,
                durationSeconds = 0L,
                sizeBytes = 0L,
            )
        }
        val item = AudiobookItem(
            id = id,
            title = title.ifBlank { "Local Audiobook" },
            author = author.ifBlank { "Device Audio" },
            language = "Local",
            year = null,
            coverUrl = "",
            detailUrl = "",
        )
        localBooks[id] = item to chapters
        return item to chapters
    }

    fun bookDir(bookId: String): File =
        File(audioRootDir, bookId.replace(Regex("[^A-Za-z0-9._-]"), "_")).apply { mkdirs() }

    fun localChapterFile(bookId: String, fileName: String): File =
        File(bookDir(bookId), fileName)

    fun isChapterDownloaded(bookId: String, fileName: String): Boolean {
        val file = localChapterFile(bookId, fileName)
        return file.isFile && file.length() > 4_096L
    }

    /**
     * Verified public-domain LibriVox recordings hosted on Internet Archive.
     * Shown immediately on launch so users can tap any book to start listening.
     */
    fun curatedAudiobooks(): List<AudiobookItem> = listOf(
        AudiobookItem(
            id = "prideandprejudice_1005_librivox",
            title = "Pride and Prejudice",
            author = "Jane Austen (Read by Elizabeth Klett)",
            language = "English",
            year = "1813",
            coverUrl = "https://archive.org/services/img/prideandprejudice_1005_librivox",
            detailUrl = "https://archive.org/details/prideandprejudice_1005_librivox",
        ),
        AudiobookItem(
            id = "adventures_sherlockholmes_1007_librivox",
            title = "The Adventures of Sherlock Holmes",
            author = "Arthur Conan Doyle (Read by Mark F. Smith)",
            language = "English",
            year = "1892",
            coverUrl = "https://archive.org/services/img/adventures_sherlockholmes_1007_librivox",
            detailUrl = "https://archive.org/details/adventures_sherlockholmes_1007_librivox",
        ),
        AudiobookItem(
            id = "thetimemachineversion_7_2105_librivox",
            title = "The Time Machine",
            author = "H. G. Wells (Read by Cliff Stone)",
            language = "English",
            year = "1895",
            coverUrl = "https://archive.org/services/img/thetimemachineversion_7_2105_librivox",
            detailUrl = "https://archive.org/details/thetimemachineversion_7_2105_librivox",
        ),
        AudiobookItem(
            id = "meditations_0708_librivox",
            title = "Meditations",
            author = "Marcus Aurelius (Translated by George Long)",
            language = "English",
            year = "0180",
            coverUrl = "https://archive.org/services/img/meditations_0708_librivox",
            detailUrl = "https://archive.org/details/meditations_0708_librivox",
        ),
        AudiobookItem(
            id = "frankenstein_1107_librivox",
            title = "Frankenstein",
            author = "Mary Shelley (Read by Caden Vaughn Clegg)",
            language = "English",
            year = "1818",
            coverUrl = "https://archive.org/services/img/frankenstein_1107_librivox",
            detailUrl = "https://archive.org/details/frankenstein_1107_librivox",
        ),
        AudiobookItem(
            id = "art_of_war_librivox",
            title = "The Art of War",
            author = "Sun Tzu (Read by Moira Fogarty)",
            language = "English",
            year = "0500",
            coverUrl = "https://archive.org/services/img/art_of_war_librivox",
            detailUrl = "https://archive.org/details/art_of_war_librivox",
        ),
        AudiobookItem(
            id = "dracula_ks_1608_librivox",
            title = "Dracula",
            author = "Bram Stoker (Read by Kara Shallenberg)",
            language = "English",
            year = "1897",
            coverUrl = "https://archive.org/services/img/dracula_ks_1608_librivox",
            detailUrl = "https://archive.org/details/dracula_ks_1608_librivox",
        ),
        AudiobookItem(
            id = "alices_adventures_1003",
            title = "Alice's Adventures in Wonderland",
            author = "Lewis Carroll (Read by Kara Shallenberg)",
            language = "English",
            year = "1865",
            coverUrl = "https://archive.org/services/img/alices_adventures_1003",
            detailUrl = "https://archive.org/details/alices_adventures_1003",
        ),
    )

    private val fastAudioHttpClient = PublicBookHttp.client.newBuilder()
        .connectTimeout(7, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val relayAudioHttpClient = PublicBookHttp.client.newBuilder()
        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(18, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun fastGetJson(url: String): String {
        val directReq = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", PublicBookHttp.USER_AGENT)
            .header("Accept", "application/json")
            .build()
        val directError = try {
            fastAudioHttpClient.newCall(directReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) return body
                }
                java.io.IOException("HTTP ${resp.code}")
            }
        } catch (e: Exception) {
            e
        }

        val relayReq = okhttp3.Request.Builder()
            .url("https://r.jina.ai/$url")
            .header("User-Agent", PublicBookHttp.USER_AGENT)
            .header("Accept", "text/plain, application/json")
            .build()
        return try {
            relayAudioHttpClient.newCall(relayReq).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("Relay HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val payload = raw.substringAfter("Markdown Content:", raw).trim()
                val start = payload.indexOfFirst { it == '{' || it == '[' }
                val end = payload.indexOfLast { it == '}' || it == ']' }
                if (start >= 0 && end > start) {
                    payload.substring(start, end + 1)
                } else {
                    throw java.io.IOException("Relay returned non-JSON payload")
                }
            }
        } catch (e: Exception) {
            throw directError
        }
    }

    /**
     * Searches LibriVox (title + author) and Internet Archive in parallel with fast
     * timeouts and graceful fallback so slow endpoints never block or fail with Read timed out.
     */
    suspend fun search(
        query: String,
        language: String? = null,
        limit: Int = 24,
    ): Result<List<AudiobookItem>> = withContext(Dispatchers.IO) {
        val archiveUp = com.citigen.reader.network.NetworkBypass.isArchiveOrgReachable()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            if (!archiveUp) {
                val fallbackList = runCatching { searchPodcastAudiobooks("classic literature", limit) }
                    .getOrDefault(emptyList())
                if (fallbackList.isNotEmpty()) return@withContext Result.success(fallbackList)
            }
            return@withContext Result.success(curatedAudiobooks())
        }

        val needle = trimmed.lowercase(Locale.ROOT)
        val localMatches = curatedAudiobooks().filter {
            it.title.lowercase(Locale.ROOT).contains(needle) ||
                it.author.lowercase(Locale.ROOT).contains(needle)
        }

        coroutineScope {
            val lvTitleDeferred = async {
                if (!archiveUp) Result.success(emptyList())
                else runCatching { searchLibriVoxDirect(trimmed, byAuthor = false, language = language, limit = limit) }
            }
            val lvAuthorDeferred = async {
                if (!archiveUp) Result.success(emptyList())
                else runCatching { searchLibriVoxDirect(trimmed, byAuthor = true, language = language, limit = limit) }
            }
            val iaDeferred = async {
                if (!archiveUp) Result.success(emptyList())
                else runCatching { searchInternetArchive(trimmed, language = language, limit = limit) }
            }
            val lit2GoDeferred = async {
                runCatching { searchLit2Go(trimmed, language = language, limit = limit) }
            }
            val loyalDeferred = async {
                if (!archiveUp) Result.success(emptyList())
                else runCatching { searchLoyalBooks(trimmed, limit = limit) }
            }
            val storynoryDeferred = async {
                runCatching { searchStorynory(trimmed, language = language, limit = limit) }
            }
            val podcastDeferred = async {
                runCatching { searchPodcastAudiobooks(trimmed, limit = limit) }
            }

            val r1 = lvTitleDeferred.await()
            val r2 = lvAuthorDeferred.await()
            val r3 = iaDeferred.await()
            val r4 = lit2GoDeferred.await()
            val r5 = loyalDeferred.await()
            val r6 = storynoryDeferred.await()
            val r7 = podcastDeferred.await()

            val customMatches = customSourcesAsItems().filter {
                it.title.lowercase(Locale.ROOT).contains(needle) ||
                    it.detailUrl.lowercase(Locale.ROOT).contains(needle)
            }

            val usableLocalMatches = if (archiveUp) localMatches else emptyList()

            val merged = LinkedHashMap<String, AudiobookItem>()
            (
                customMatches +
                    usableLocalMatches +
                    r7.getOrDefault(emptyList()) +
                    r4.getOrDefault(emptyList()) +
                    r5.getOrDefault(emptyList()) +
                    r6.getOrDefault(emptyList()) +
                    r1.getOrDefault(emptyList()) +
                    r2.getOrDefault(emptyList()) +
                    r3.getOrDefault(emptyList())
                )
                .forEach { item -> merged.putIfAbsent(item.id, item) }

            if (merged.isNotEmpty()) {
                Result.success(merged.values.take(limit).toList())
            } else if (r1.isSuccess || r2.isSuccess || r3.isSuccess) {
                Result.success(emptyList())
            } else {
                // Only report a friendly message if every remote source failed AND nothing matched locally
                val err = r1.exceptionOrNull() ?: r3.exceptionOrNull()
                val msg = if (err is java.net.SocketTimeoutException || err?.message?.contains("timed out", ignoreCase = true) == true) {
                    "LibriVox / Internet Archive took too long to respond. Try a shorter title or author name."
                } else {
                    err?.message ?: "Audiobook search could not reach the catalog."
                }
                Result.failure(java.io.IOException(msg))
            }
        }
    }

    private fun searchLibriVoxDirect(
        query: String,
        byAuthor: Boolean,
        language: String?,
        limit: Int,
    ): List<AudiobookItem> {
        val safeQuery = query.replace("\u0022", "").trim()
        val param = if (byAuthor) "author=${encode(safeQuery)}" else "title=${encode(safeQuery)}"
        val url = "https://librivox.org/api/feed/audiobooks/" +
            "?$param&limit=${limit.coerceIn(1, 30)}&extended=1&format=json"

        val raw = fastGetJson(url)
        val books = json.parseToJsonElement(raw).jsonObject["books"]?.jsonArray
            ?: return emptyList()

        return books.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.firstText("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null

            val bookLang = obj.firstText("language")
            if (!languageMatches(bookLang, language)) return@mapNotNull null

            val iaUrl = obj.firstText("url_iarchive").orEmpty()
            val iaId = iaUrl.substringAfter("/details/", "")
                .substringBefore("/")
                .substringBefore("?")
                .trim()
                .takeIf { it.isNotBlank() }
                ?: return@mapNotNull null

            val authors = obj["authors"]?.jsonArray.orEmpty().mapNotNull { authorEl ->
                val aObj = runCatching { authorEl.jsonObject }.getOrNull() ?: return@mapNotNull null
                listOfNotNull(aObj.firstText("first_name"), aObj.firstText("last_name"))
                    .joinToString(" ")
                    .trim()
                    .takeIf { it.isNotBlank() }
            }.joinToString(", ").ifBlank { "LibriVox Reader" }

            AudiobookItem(
                id = iaId,
                title = title,
                author = authors,
                language = bookLang,
                year = obj.firstText("copyright_year")?.take(4),
                coverUrl = "https://archive.org/services/img/$iaId",
                detailUrl = "https://archive.org/details/$iaId",
            )
        }
    }

    private fun searchInternetArchive(
        query: String,
        language: String?,
        limit: Int,
    ): List<AudiobookItem> {
        val safeQ = query.replace("\u0022", "").trim()
        val langClause = language?.trim()?.takeIf { it.isNotBlank() }?.let { code ->
            val iaLang = when (code.lowercase(Locale.ROOT)) {
                "en" -> "(English OR eng)"
                "ro" -> "(Romanian OR rum OR ron)"
                "fr" -> "(French OR fre OR fra)"
                "de" -> "(German OR ger OR deu)"
                "es" -> "(Spanish OR spa)"
                else -> code
            }
            " AND language:$iaLang"
        }.orEmpty()

        // Query title/creator directly without heavy full-corpus downloads sort so Archive.org Solr answers fast
        val fullQuery = "(title:($safeQ) OR creator:($safeQ)) AND mediatype:audio AND " +
            "collection:(librivoxaudio OR audio_bookspoetry)$langClause"

        val url = "https://archive.org/advancedsearch.php" +
            "?q=${encode(fullQuery)}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator&fl%5B%5D=language&fl%5B%5D=year" +
            "&rows=${limit.coerceIn(1, 30)}&page=1&output=json"

        val raw = fastGetJson(url)
        val root = json.parseToJsonElement(raw).jsonObject
        val docs = root["response"]?.jsonObject?.get("docs")?.jsonArray
            ?: return emptyList()

        return docs.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.firstText("identifier") ?: return@mapNotNull null
            val title = obj.firstText("title") ?: return@mapNotNull null
            AudiobookItem(
                id = id,
                title = title,
                author = obj.firstText("creator") ?: "LibriVox / Internet Archive",
                language = obj.firstText("language"),
                year = obj.firstText("year")?.take(4),
                coverUrl = "https://archive.org/services/img/$id",
                detailUrl = "https://archive.org/details/$id",
            )
        }
    }

    /**
     * Fetches the ordered audio chapter list for an Internet Archive / LibriVox item.
     * Supports MP3 primarily, with M4B and OGG fallback if MP3 tracks are absent.
     */
    suspend fun fetchChapters(bookId: String): Result<List<AudiobookChapter>> =
        withContext(Dispatchers.IO) {
            localBooks[bookId]?.let { (_, chapters) ->
                return@withContext Result.success(chapters)
            }
            if (bookId.startsWith("custom_")) {
                return@withContext runCatching { fetchCustomSourceChapters(bookId) }
            }
            if (bookId.startsWith("lit2go_")) {
                return@withContext runCatching { fetchLit2GoChapters(bookId) }
            }
            if (bookId.startsWith("loyal_")) {
                return@withContext runCatching { fetchLoyalBooksChapters(bookId) }
            }
            if (bookId.startsWith("storynory_")) {
                return@withContext runCatching { fetchStorynoryChapters(bookId) }
            }
            if (bookId.startsWith("podcast_")) {
                return@withContext runCatching { fetchPodcastChapters(bookId) }
            }
            runCatching {
                val url = "https://archive.org/metadata/${encodePath(bookId)}"
                val raw = fastGetJson(url)
                val root = json.parseToJsonElement(raw).jsonObject
                val files = root["files"]?.jsonArray ?: return@runCatching emptyList()

                data class RawTrack(
                    val trackNum: Int,
                    val fileName: String,
                    val title: String,
                    val durationSec: Long,
                    val sizeBytes: Long,
                    val ext: String,
                    val isLowBitrate: Boolean,
                )

                val allTracks = files.mapNotNull { element ->
                    val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val name = obj.firstText("name") ?: return@mapNotNull null
                    val lower = name.lowercase(Locale.ROOT)
                    val ext = when {
                        lower.endsWith(".mp3") -> "mp3"
                        lower.endsWith(".m4b") -> "m4b"
                        lower.endsWith(".ogg") -> "ogg"
                        else -> return@mapNotNull null
                    }

                    val trackNum = obj.firstText("track")?.substringBefore("/")?.toIntOrNull()
                        ?: Int.MAX_VALUE
                    val chapterTitle = obj.firstText("title")
                        ?: name.substringBeforeLast(".").replace('_', ' ')
                    val lengthSec = obj.firstText("length")?.toDoubleOrNull()?.toLong() ?: 0L
                    val sizeBytes = obj.firstText("size")?.toLongOrNull() ?: 0L
                    RawTrack(
                        trackNum = trackNum,
                        fileName = name,
                        title = chapterTitle,
                        durationSec = lengthSec,
                        sizeBytes = sizeBytes,
                        ext = ext,
                        isLowBitrate = lower.endsWith("_64kb.mp3"),
                    )
                }

                val mp3s = allTracks.filter { it.ext == "mp3" }
                val chosenGroup = when {
                    mp3s.any { !it.isLowBitrate } -> mp3s.filterNot { it.isLowBitrate }
                    mp3s.isNotEmpty() -> mp3s
                    allTracks.any { it.ext == "m4b" } -> allTracks.filter { it.ext == "m4b" }
                    else -> allTracks
                }.sortedWith(compareBy({ it.trackNum }, { it.fileName }))

                chosenGroup.mapIndexed { idx, track ->
                    AudiobookChapter(
                        index = idx,
                        title = track.title,
                        fileName = track.fileName,
                        streamUrl = "https://archive.org/download/${encodePath(bookId)}/${encodePath(track.fileName)}",
                        durationSeconds = track.durationSec,
                        sizeBytes = track.sizeBytes,
                    )
                }
            }
        }

    suspend fun downloadChapter(
        bookId: String,
        chapter: AudiobookChapter,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = localChapterFile(bookId, chapter.fileName)
            if (isChapterDownloaded(bookId, chapter.fileName)) return@runCatching target

            val tempFile = File(target.parentFile, "${target.name}.part")
            if (tempFile.exists()) tempFile.delete()

            val downloaded = PublicBookHttp.download(
                url = chapter.streamUrl,
                target = tempFile,
                onProgress = onProgress,
            )
            if (downloaded.length() <= 4_096L) {
                downloaded.delete()
                error("Downloaded audio chapter was empty or invalid.")
            }
            if (target.exists()) target.delete()
            if (!downloaded.renameTo(target)) {
                downloaded.copyTo(target, overwrite = true)
                downloaded.delete()
            }
            target
        }
    }

    private fun languageMatches(actual: String?, wantedCode: String?): Boolean {
        if (wantedCode.isNullOrBlank()) return true
        val value = actual?.lowercase(Locale.ROOT)?.trim()?.takeIf { it.isNotBlank() } ?: return true
        val aliases = when (wantedCode.lowercase(Locale.ROOT)) {
            "en" -> setOf("en", "eng", "english")
            "ro" -> setOf("ro", "rum", "ron", "romanian")
            "fr" -> setOf("fr", "fre", "fra", "french")
            "de" -> setOf("de", "ger", "deu", "german")
            "es" -> setOf("es", "spa", "spanish")
            else -> setOf(wantedCode.lowercase(Locale.ROOT))
        }
        return value in aliases
    }

    private fun JsonObject.firstText(key: String): String? = when (val el: JsonElement? = this[key]) {
        is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() }
        is JsonArray -> el.firstNotNullOfOrNull {
            (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() }
        }
        else -> null
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun encodePath(value: String): String =
        encode(value).replace("+", "%20")

    // -------------------------------------------------------------------------
    // Lit2Go (etc.usf.edu/lit2go)
    // -------------------------------------------------------------------------
    private fun searchLit2Go(
        query: String,
        language: String?,
        limit: Int,
    ): List<AudiobookItem> {
        if (!language.isNullOrBlank() && language.lowercase(Locale.ROOT) != "en") return emptyList()
        val html = fastGetText("https://etc.usf.edu/lit2go/search/?q=${encode(query)}")
        val regex = Regex(
            """href=["'](https?://etc\.usf\.edu/lit2go/(\d+)/([^/"']+)/)["'][^>]*>([^<]+)<""",
            RegexOption.IGNORE_CASE,
        )
        val seen = LinkedHashMap<String, AudiobookItem>()
        for (m in regex.findAll(html)) {
            val detailUrl = m.groupValues[1]
            val numId = m.groupValues[2]
            val slug = m.groupValues[3]
            val title = stripTags(m.groupValues[4])
            if (title.length < 2 || title.equals("Read", ignoreCase = true)) continue
            val id = "lit2go_${numId}_$slug"
            seen.putIfAbsent(
                id,
                AudiobookItem(
                    id = id,
                    title = title,
                    author = "Lit2Go (USF Direct Audio)",
                    language = "English",
                    year = null,
                    coverUrl = "https://etc.usf.edu/lit2go/static/images/books/$numId.png",
                    detailUrl = detailUrl,
                ),
            )
            if (seen.size >= limit) break
        }
        return seen.values.toList()
    }

    private fun fetchLit2GoChapters(bookId: String): List<AudiobookChapter> {
        val parts = bookId.removePrefix("lit2go_").split("_", limit = 2)
        if (parts.size < 2) return emptyList()
        val bookUrl = "https://etc.usf.edu/lit2go/${parts[0]}/${parts[1]}/"
        val html = fastGetText(bookUrl)
        val chLinkRegex = Regex(
            """href=["'](https?://etc\.usf\.edu/lit2go/${Regex.escape(parts[0])}/${Regex.escape(parts[1])}/(\d+)/([^/"']+)/)["'][^>]*>([^<]+)<""",
            RegexOption.IGNORE_CASE,
        )
        val pages = LinkedHashMap<String, String>()
        for (m in chLinkRegex.findAll(html)) {
            val title = stripTags(m.groupValues[4])
            if (title.isNotBlank()) pages.putIfAbsent(m.groupValues[1], title)
        }
        val mp3Regex = Regex("""(https?://etc\.usf\.edu/lit2go/audio/mp3/[^"'\s<>]+\.mp3)""", RegexOption.IGNORE_CASE)
        val chapters = mutableListOf<AudiobookChapter>()
        for ((chUrl, chTitle) in pages.entries.take(40)) {
            val chHtml = runCatching { fastGetText(chUrl) }.getOrNull() ?: continue
            val mp3Url = mp3Regex.find(chHtml)?.groupValues?.get(1) ?: continue
            chapters += AudiobookChapter(
                index = chapters.size,
                title = chTitle,
                fileName = mp3Url.substringAfterLast('/'),
                streamUrl = mp3Url,
                durationSeconds = 0L,
                sizeBytes = 0L,
            )
        }
        return chapters
    }

    // -------------------------------------------------------------------------
    // Loyal Books (loyalbooks.com)
    // -------------------------------------------------------------------------
    private fun searchLoyalBooks(query: String, limit: Int): List<AudiobookItem> {
        val html = fastGetText("https://www.loyalbooks.com/search?q=${encode(query)}")
        val regex = Regex(
            """href=["'](/book/([^"'/#?]+))["'][^>]*>([^<]+)<""",
            RegexOption.IGNORE_CASE,
        )
        val seen = LinkedHashMap<String, AudiobookItem>()
        for (m in regex.findAll(html)) {
            val path = m.groupValues[1]
            val slug = m.groupValues[2]
            val title = stripTags(m.groupValues[3])
            if (title.length < 2) continue
            val id = "loyal_$slug"
            seen.putIfAbsent(
                id,
                AudiobookItem(
                    id = id,
                    title = title,
                    author = "Loyal Books",
                    language = null,
                    year = null,
                    coverUrl = "https://www.loyalbooks.com/image/detail/$slug.jpg",
                    detailUrl = "https://www.loyalbooks.com$path",
                ),
            )
            if (seen.size >= limit) break
        }
        return seen.values.toList()
    }

    private fun fetchLoyalBooksChapters(bookId: String): List<AudiobookChapter> {
        val slug = bookId.removePrefix("loyal_")
        val pageUrl = "https://www.loyalbooks.com/book/$slug"
        val html = fastGetText(pageUrl)
        return extractAudioLinksFromHtmlOrRss(html, pageUrl)
    }

    // -------------------------------------------------------------------------
    // Storynory (storynory.com / Libsyn RSS)
    // -------------------------------------------------------------------------
    private fun searchStorynory(
        query: String,
        language: String?,
        limit: Int,
    ): List<AudiobookItem> {
        if (!language.isNullOrBlank() && language.lowercase(Locale.ROOT) != "en") return emptyList()
        val feedXml = runCatching { fastGetText("https://www.storynory.com/feed/") }
            .getOrElse { fastGetText("https://feeds.feedburner.com/storynory") }
        val needle = query.lowercase(Locale.ROOT)
        val allEpisodes = parseRssAudioItems(feedXml, "https://www.storynory.com")
        val matched = allEpisodes.filter {
            it.title.lowercase(Locale.ROOT).contains(needle)
        }.take(limit)
        return matched.mapIndexed { idx, ch ->
            val encodedUrl = encode(ch.streamUrl)
            AudiobookItem(
                id = "storynory_${idx}_$encodedUrl",
                title = ch.title,
                author = "Storynory",
                language = "English",
                year = null,
                coverUrl = "https://www.storynory.com/wp-content/uploads/2017/09/storynory-logo.png",
                detailUrl = ch.streamUrl,
            )
        }
    }

    private fun fetchStorynoryChapters(bookId: String): List<AudiobookChapter> {
        val encodedUrl = bookId.removePrefix("storynory_").substringAfter("_", "")
        val streamUrl = java.net.URLDecoder.decode(encodedUrl, StandardCharsets.UTF_8.name())
        if (streamUrl.isBlank()) return emptyList()
        return listOf(
            AudiobookChapter(
                index = 0,
                title = streamUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.'),
                fileName = streamUrl.substringAfterLast('/').substringBefore('?'),
                streamUrl = streamUrl,
                durationSeconds = 0L,
                sizeBytes = 0L,
            ),
        )
    }

    // -------------------------------------------------------------------------
    // Custom User-Added Websites & Podcast RSS Feeds
    // -------------------------------------------------------------------------
    private fun fetchCustomSourceChapters(bookId: String): List<AudiobookChapter> {
        val rawId = bookId.removePrefix("custom_")
        val source = customSourceStore.loadAll().firstOrNull { it.id == rawId }
            ?: error("Custom website not found.")
        val body = fastGetText(source.url)
        return extractAudioLinksFromHtmlOrRss(body, source.url)
    }

    private fun extractAudioLinksFromHtmlOrRss(content: String, baseUrl: String): List<AudiobookChapter> {
        val trimmed = content.trimStart()
        if (trimmed.startsWith("<?xml") || trimmed.startsWith("<rss") || trimmed.startsWith("<feed")) {
            val rssChapters = parseRssAudioItems(content, baseUrl)
            if (rssChapters.isNotEmpty()) return rssChapters
        }

        // Check if HTML page links to an alternate RSS/podcast feed
        val altFeedRegex = Regex(
            """<link[^>]+type=["']application/(?:rss|atom)\+xml["'][^>]+href=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        altFeedRegex.find(content)?.groupValues?.get(1)?.let { feedHref ->
            val feedUrl = resolveRelativeUrl(baseUrl, feedHref)
            val feedXml = runCatching { fastGetText(feedUrl) }.getOrNull()
            if (!feedXml.isNullOrBlank()) {
                val rssChapters = parseRssAudioItems(feedXml, feedUrl)
                if (rssChapters.isNotEmpty()) return rssChapters
            }
        }

        // Extract direct <audio src="..."> or <a href="...mp3|m4b|ogg|m4a|opus"> links
        val mediaRegex = Regex(
            """(?:href|src)=["']([^"'\s<>]+\.(?:mp3|m4b|m4a|ogg|opus|wav)(?:\?[^"'\s<>]*)?)["'](?:[^>]*>([^<]*)<)?""",
            RegexOption.IGNORE_CASE,
        )
        val seenUrls = LinkedHashSet<String>()
        val chapters = mutableListOf<AudiobookChapter>()
        for (m in mediaRegex.findAll(content)) {
            val rawHref = m.groupValues[1]
            val fullUrl = resolveRelativeUrl(baseUrl, rawHref)
            if (!seenUrls.add(fullUrl)) continue
            val linkText = stripTags(m.groupValues[2])
            val fileName = fullUrl.substringAfterLast('/').substringBefore('?').ifBlank { "track_${chapters.size + 1}.mp3" }
            val title = linkText.takeIf { it.length >= 2 && !it.equals("MP3", true) && !it.equals("Download", true) }
                ?: fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ')
            chapters += AudiobookChapter(
                index = chapters.size,
                title = title,
                fileName = fileName,
                streamUrl = fullUrl,
                durationSeconds = 0L,
                sizeBytes = 0L,
            )
        }
        return chapters
    }

    private fun parseRssAudioItems(xml: String, baseUrl: String): List<AudiobookChapter> {
        val itemRegex = Regex("""<item[\s>].*?</item>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val titleRegex = Regex("""<title>(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val encRegex = Regex("""<enclosure[^>]+url=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val chapters = mutableListOf<AudiobookChapter>()
        for (itemMatch in itemRegex.findAll(xml)) {
            val block = itemMatch.value
            val encUrl = encRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
            val fullUrl = resolveRelativeUrl(baseUrl, encUrl)
            val rawTitle = titleRegex.find(block)?.groupValues?.get(1).orEmpty()
            val cleanTitle = stripTags(rawTitle).ifBlank {
                fullUrl.substringAfterLast('/').substringBefore('?').substringBeforeLast('.')
            }
            chapters += AudiobookChapter(
                index = chapters.size,
                title = cleanTitle,
                fileName = fullUrl.substringAfterLast('/').substringBefore('?').ifBlank { "episode_${chapters.size + 1}.mp3" },
                streamUrl = fullUrl,
                durationSeconds = 0L,
                sizeBytes = 0L,
            )
        }
        return chapters
    }

    private fun resolveRelativeUrl(baseUrl: String, href: String): String =
        runCatching { java.net.URL(java.net.URL(baseUrl), href).toString() }.getOrDefault(href)

    private fun stripTags(raw: String): String =
        raw.replace(Regex("""<[^>]+>"""), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\u0022")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun fastGetText(url: String): String {
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", PublicBookHttp.USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml,application/rss+xml,*/*;q=0.8")
            .build()
        fastAudioHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    private fun searchPodcastAudiobooks(query: String, limit: Int): List<AudiobookItem> {
        val searchTerm = "$query audiobook"
        val url = "https://itunes.apple.com/search?media=podcast&entity=podcast" +
            "&term=${encode(searchTerm)}&limit=${limit.coerceIn(1, 20)}"
        val raw = fastGetJson(url)
        val results = json.parseToJsonElement(raw).jsonObject["results"]?.jsonArray ?: return emptyList()
        return results.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val title = obj.firstText("collectionName") ?: return@mapNotNull null
            val feedUrl = obj.firstText("feedUrl")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val author = obj.firstText("artistName") ?: "Audiobook Podcast"
            val cover = (obj.firstText("artworkUrl600") ?: obj.firstText("artworkUrl100")).orEmpty()
            val releaseYear = obj.firstText("releaseDate")?.take(4)
            AudiobookItem(
                id = "podcast_${encode(feedUrl)}",
                title = title,
                author = author,
                language = "English",
                year = releaseYear,
                coverUrl = cover,
                detailUrl = feedUrl,
            )
        }
    }

    private fun fetchPodcastChapters(bookId: String): List<AudiobookChapter> {
        val encodedFeed = bookId.removePrefix("podcast_")
        val feedUrl = java.net.URLDecoder.decode(encodedFeed, StandardCharsets.UTF_8.name())
        val xml = fastGetText(feedUrl)
        val archiveUp = com.citigen.reader.network.NetworkBypass.isArchiveOrgReachable()
        val itemBlocks = xml.split(Regex("<item\\b", RegexOption.IGNORE_CASE)).drop(1)
        val titleRegex = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val encRegex = Regex("""<enclosure\b[^>]*\burl=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val chapters = mutableListOf<AudiobookChapter>()
        for (block in itemBlocks.take(80)) {
            val mp3Url = encRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
            if (!archiveUp && mp3Url.contains("archive.org", ignoreCase = true)) continue
            val rawTitle = titleRegex.find(block)?.groupValues?.get(1).orEmpty()
                .replace("<![CDATA[", "")
                .replace("]]>", "")
                .replace("&amp;", "&")
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "Episode ${chapters.size + 1}" }
            chapters += AudiobookChapter(
                index = chapters.size,
                title = rawTitle,
                fileName = mp3Url.substringAfterLast('/').substringBefore('?').ifBlank { "chapter_${chapters.size + 1}.mp3" },
                streamUrl = mp3Url,
                durationSeconds = 0L,
                sizeBytes = 0L,
            )
        }
        return chapters
    }
}
