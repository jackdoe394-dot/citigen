package com.citigen.reader.data.scientific

import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class FastOpenLibraryDoc(
    val key: String,
    val title: String,
    val authors: List<String>,
    val firstPublishYear: String?,
    val coverUrl: String?,
    val isPublicEbook: Boolean,
    val landingUrl: String,
    val pdfUrl: String?,
)


/**
 * Fast, field-restricted fetchers shared by the Find books catalogs and the
 * Science screen.
 *
 * Some mobile carriers silently drop the TLS handshake to Internet Archive
 * infrastructure: the TCP connection succeeds, the ClientHello is sent, and no
 * byte ever comes back, so OkHttp reports "Read timed out" no matter how long
 * the timeout is. Plain port 80 to Open Library still answers, and Jina Reader
 * can fetch archive.org on the app's behalf. Both routes are used as fallbacks
 * so those catalogs keep working on networks that filter them.
 */
object FastBookCatalogQueries {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val solrSpecialChars = Regex("""["():\[\]*?\\]""")

    /** Hosts whose TLS handshake was dropped recently; go straight to a fallback. */
    private val blockedUntil = ConcurrentHashMap<String, Long>()
    private const val BLOCK_TTL_MS = 10 * 60 * 1000L
    private const val RELAY_PREFIX = "https://r.jina.ai/"

    /**
     * Small catalog queries over HTTP/1.1. Fields are restricted and responses
     * are tiny, so a short call timeout is enough; a stalled edge node then
     * fails fast instead of holding a health-check slot for 30 seconds.
     */
    private val fastClient: OkHttpClient by lazy {
        PublicBookHttp.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Jina Reader fetches the real page server-side, so it needs more room. */
    private val relayClient: OkHttpClient by lazy {
        PublicBookHttp.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun enc(value: String): String = URLEncoder.encode(value.trim(), "UTF-8")

    private fun sanitizeSolrTerm(raw: String): String =
        raw.replace(solrSpecialChars, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "history" }

    private fun hostOf(url: String): String {
        val afterScheme = url.substringAfter("://", "")
        return afterScheme.substringBefore('/').substringBefore(':')
    }

    private fun isMarkedBlocked(host: String): Boolean =
        blockedUntil[host]?.let { it > System.currentTimeMillis() } == true

    private suspend fun getCatalogJson(url: String): String {
        val host = hostOf(url)
        return when {
            // Open Library answers on plain port 80 on networks that drop its TLS.
            host.endsWith("openlibrary.org") -> fetchWithFallbacks(url, preferPlainHttp = false)
            else -> fetchDirect(fastClient, url)
        }
    }

    private suspend fun fetchWithFallbacks(url: String, preferPlainHttp: Boolean): String {
        val host = hostOf(url)
        if (isMarkedBlocked(host)) return fetchViaRelay(url)

        val candidates = buildList {
            if (preferPlainHttp) add(url.replaceFirst("https://", "http://"))
            add(url)
        }
        var lastError: IOException? = null
        for (candidate in candidates) {
            try {
                return fetchDirect(fastClient, candidate)
            } catch (e: IOException) {
                lastError = e
            }
        }

        // Remember the block so the next search does not pay the timeout again.
        blockedUntil[host] = System.currentTimeMillis() + BLOCK_TTL_MS
        return try {
            fetchViaRelay(url)
        } catch (e: IOException) {
            throw lastError ?: e
        }
    }

    /**
     * Fetches the JSON through Jina Reader. Its response is a short text header
     * followed by the raw page body, so everything before the first JSON token
     * is discarded.
     */
    private suspend fun fetchViaRelay(url: String): String {
        val raw = fetchDirect(relayClient, RELAY_PREFIX + url)
        val payload = raw.substringAfter("Markdown Content:", raw).trim()
        val start = payload.indexOfFirst { it == '{' || it == '[' }
        val end = payload.indexOfLast { it == '}' || it == ']' }
        if (start >= 0 && end > start) {
            return payload.substring(start, end + 1)
        }
        return if (start > 0) payload.substring(start) else payload
    }

    private suspend fun fetchDirect(client: OkHttpClient, url: String): String =
        withContext(Dispatchers.IO) {
            repeat(2) { attempt ->
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", PublicBookHttp.USER_AGENT)
                    .header("Accept", "application/json")
                    .header("Connection", "close")
                    .build()

                try {
                    client.newCall(request).await().use { response ->
                        val body = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            if (body.isBlank()) error("Catalog returned an empty response")
                            return@withContext body
                        }
                        val retryable = response.code == 429 || response.code in 500..599
                        if (!retryable || attempt == 1) {
                            error("Catalog request failed (${response.code})")
                        }
                        val waitMs = response.header("Retry-After")?.toLongOrNull()
                            ?.coerceIn(1, 4)?.times(1_000L)
                            ?: 800L
                        delay(waitMs)
                    }
                } catch (e: InterruptedIOException) {
                    // A timeout means this route is stalled; retrying the same
                    // host only burns another full read timeout.
                    throw e
                }
            }
            throw SocketTimeoutException("Read timed out")
        }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                } else {
                    continuation.resume(response)
                }
            }
        })
    }

    /**
     * Fast Open Library search with strictly restricted fields.
     * [fieldParam] is "q" (default), "title", "author", or "subject".
     */
    suspend fun fetchOpenLibrary(
        query: String,
        limit: Int = 10,
        fieldParam: String = "q",
    ): List<FastOpenLibraryDoc> {
        val clean = query.trim().ifBlank { "history" }
        val safeLimit = limit.coerceIn(1, 20)
        // Small/health probes hit the indexed title field instead of scanning every field.
        val effectiveField = if (fieldParam == "q" && safeLimit <= 2) "title" else fieldParam

        val url = "https://openlibrary.org/search.json" +
            "?$effectiveField=${enc(clean)}" +
            "&fields=key,title,author_name,first_publish_year,ia,ebook_access,cover_i" +
            "&limit=$safeLimit"

        val raw = getCatalogJson(url)
        if (raw.trimStart().startsWith("<")) {
            error("Open Library returned an HTML page instead of JSON.")
        }

        val docs = json.parseToJsonElement(raw).jsonObject["docs"]?.jsonArray ?: return emptyList()

        return docs.mapNotNull { el ->
            val obj = el.jsonObject
            val key = obj.str("key") ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            val authors = obj.strList("author_name")
            val year = obj.str("first_publish_year")
            val coverId = obj["cover_i"]?.let { (it as? JsonPrimitive)?.intOrNull }
            val isPublic = obj.str("ebook_access").equals("public", ignoreCase = true)

            FastOpenLibraryDoc(
                key = key,
                title = title,
                authors = authors,
                firstPublishYear = year,
                coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" },
                isPublicEbook = isPublic,
                landingUrl = if (key.startsWith("http")) key else "https://openlibrary.org$key",
                pdfUrl = null,
            )
        }
    }



    private fun JsonObject.str(key: String): String? = when (val el: JsonElement? = this[key]) {
        is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        is JsonArray -> el.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            ?.takeIf { it.isNotBlank() && it != "null" }
        else -> null
    }

    private fun JsonObject.strList(key: String): List<String> = when (val el: JsonElement? = this[key]) {
        is JsonPrimitive -> listOfNotNull(
            el.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" },
        )
        is JsonArray -> el.mapNotNull { item ->
            (item as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() && it != "null" }
        }
        else -> emptyList()
    }
}
