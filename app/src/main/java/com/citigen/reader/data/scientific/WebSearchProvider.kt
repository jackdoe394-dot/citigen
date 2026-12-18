package com.citigen.reader.data.scientific

import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.data.research.ResearchResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/** One web-search answer, already narrowed to a site by the bridge. */
data class WebSearchHit(
    val title: String,
    val url: String,
    val snippet: String? = null,
)

/**
 * The single plug-in point for web search.
 *
 * Most research databases have no public search API. Instead of sending the
 * reader to each website, the Science screen asks a web-search provider for
 * `site:<host> <query>` and turns the hits into normal result cards. Swap
 * [WebSearchBridge.provider] for any implementation - the rest of the app never
 * talks to a specific vendor.
 */
interface WebSearchProvider {
    /** Short provider name shown by Source health. */
    val providerName: String get() = "Web search"

    suspend fun search(
        query: String,
        siteHost: String?,
        limit: Int,
    ): List<WebSearchHit>
}

/**
 * Shared short-timeout client derived from [PublicBookHttp] (reusing its
 * IPv4-first DNS and connection pool) with a hard six-second total call
 * timeout, so a stalled search can never block a caller for 30 seconds.
 */
private val fastWebSearchClient: OkHttpClient by lazy {
    PublicBookHttp.client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

private fun normalizeSite(siteHost: String?): String? =
    siteHost?.trim()
        ?.removePrefix("https://")
        ?.removePrefix("http://")
        ?.trimEnd('/')
        ?.takeIf { it.isNotBlank() }

/**
 * Primary provider: Tavily Search API (https://tavily.com).
 *
 * Free tier: 1,000 searches/month, no credit card, structured JSON and native
 * domain filtering, typically answering in under 1.5 seconds.
 */
class TavilyWebSearchProvider(
    private val apiKeyProvider: () -> String,
) : WebSearchProvider {

    override val providerName: String = "Tavily"

    fun isConfigured(): Boolean = apiKeyProvider().trim().isNotBlank()

    override suspend fun search(
        query: String,
        siteHost: String?,
        limit: Int,
    ): List<WebSearchHit> = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim().removePrefix("Bearer ").trim()
        require(apiKey.isNotEmpty()) { "Tavily API key is not configured." }

        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()

        // A site host can include a path (e.g. loc.gov/collections/...). Tavily
        // filters by bare domain, so keep the full path in the query instead.
        val normalizedHost = normalizeSite(siteHost)
        val bareDomain = normalizedHost?.substringBefore('/')?.takeIf { it.isNotBlank() }
        val finalQuery = if (!normalizedHost.isNullOrBlank() && normalizedHost.contains('/')) {
            "site:$normalizedHost $cleanQuery"
        } else {
            cleanQuery
        }

        val payload = JSONObject().apply {
            put("query", finalQuery)
            put("search_depth", "fast") // one API credit, low latency
            put("topic", "general")
            put("max_results", limit.coerceIn(1, 20))
            put("include_answer", false)
            if (bareDomain != null) {
                put("include_domains", JSONArray().put(bareDomain))
            }
        }.toString()

        val request = Request.Builder()
            .url("https://api.tavily.com/search")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .build()

        fastWebSearchClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("Tavily search failed (${response.code}): ${body.take(180)}")
            }

            val results = JSONObject(body).optJSONArray("results") ?: return@use emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    val title = item.optString("title").trim()
                    val content = item.optString("content").trim()
                    if (url.startsWith("http") && title.isNotBlank()) {
                        add(
                            WebSearchHit(
                                title = title,
                                url = url,
                                snippet = content.take(400).takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
            }.take(limit)
        }
    }
}

/**
 * Keyless fallback: DuckDuckGo Lite (https://lite.duckduckgo.com/lite/).
 * It is a light static HTML endpoint, but mobile IPs are sometimes rate
 * limited, so every call is bounded by the six-second client timeout.
 */
class DuckDuckGoLiteWebSearchProvider : WebSearchProvider {

    override val providerName: String = "DuckDuckGo Lite"

    private val linkRegex = Regex(
        """<a[^>]*class=["'][^"']*result-link[^"']*["'][^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val altLinkRegex = Regex(
        """<a[^>]*href=["']([^"']+)["'][^>]*class=["'][^"']*result-link[^"']*["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val snippetRegex = Regex(
        """<td[^>]*class=["'][^"']*result-snippet[^"']*["'][^>]*>(.*?)</td>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    override suspend fun search(
        query: String,
        siteHost: String?,
        limit: Int,
    ): List<WebSearchHit> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()

        val normalizedHost = normalizeSite(siteHost)
        val fullQuery = if (!normalizedHost.isNullOrBlank()) {
            "site:$normalizedHost $cleanQuery"
        } else {
            cleanQuery
        }

        val formBody = FormBody.Builder()
            .add("q", fullQuery)
            .add("kl", "wt-wt")
            .build()

        val request = Request.Builder()
            .url("https://lite.duckduckgo.com/lite/")
            .post(formBody)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Referer", "https://lite.duckduckgo.com/")
            .build()

        fastWebSearchClient.newCall(request).execute().use { response ->
            val html = response.body?.string().orEmpty()
            if (response.code == 202 ||
                html.contains("anomaly.js", ignoreCase = true) ||
                html.contains("bots use DuckDuckGo", ignoreCase = true)
            ) {
                error(
                    "DuckDuckGo Lite rate-limited this IP (bot check). " +
                        "Add a free Tavily API key in Settings for reliable search.",
                )
            }
            if (!response.isSuccessful) {
                error("DuckDuckGo Lite failed (${response.code}).")
            }
            parseLiteHtml(html, limit)
        }
    }

    /**
     * Parses each result link together with its immediately following snippet
     * block so skipped ads never misalign later titles and snippets.
     */
    private fun parseLiteHtml(html: String, limit: Int): List<WebSearchHit> {
        val matches = (linkRegex.findAll(html).toList() + altLinkRegex.findAll(html).toList())
            .distinctBy { it.range.first }
            .sortedBy { it.range.first }

        if (matches.isEmpty()) return emptyList()

        val hits = ArrayList<WebSearchHit>(limit)
        for (i in matches.indices) {
            if (hits.size >= limit) break
            val match = matches[i]
            val rawHref = decodeHtmlEntities(match.groupValues[1].trim())
            val resolvedUrl = unwrapDuckDuckGoUrl(rawHref) ?: continue

            // Skip DuckDuckGo sponsored/ad redirect links.
            if (resolvedUrl.contains("duckduckgo.com/y.js", ignoreCase = true) ||
                resolvedUrl.contains("ad_domain=", ignoreCase = true)
            ) {
                continue
            }

            val title = stripHtml(match.groupValues[2])
            if (title.isBlank()) continue

            val blockStart = match.range.last + 1
            val blockEnd = if (i + 1 < matches.size) matches[i + 1].range.first else html.length
            val blockSlice = html.substring(blockStart, blockEnd.coerceAtMost(blockStart + 2_000))
            val snippet = snippetRegex.find(blockSlice)
                ?.groupValues?.get(1)
                ?.let(::stripHtml)
                ?.takeIf { it.isNotBlank() }

            hits += WebSearchHit(
                title = title,
                url = resolvedUrl,
                snippet = snippet?.take(400),
            )
        }
        return hits
    }

    private fun unwrapDuckDuckGoUrl(rawHref: String): String? {
        if (rawHref.isBlank()) return null
        val normalized = when {
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "https://duckduckgo.com$rawHref"
            else -> rawHref
        }

        // Unwrap //duckduckgo.com/l/?uddg=<encoded-target-url>
        val uddgMatch = Regex("""[?&]uddg=([^&]+)""").find(normalized)
        val target = if (uddgMatch != null) {
            runCatching { URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8") }
                .getOrDefault(normalized)
        } else {
            normalized
        }

        return target.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun stripHtml(raw: String): String =
        decodeHtmlEntities(raw.replace(Regex("<[^>]+>"), " "))
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun decodeHtmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
}

/**
 * Vendor-neutral JSON bridge. It posts `{"q": ..., "site": ..., "limit": ...}`
 * to the configured endpoint and accepts the response shapes used by the
 * common search APIs, so Serper, Tavily, Brave or a self-hosted bridge all
 * work without code changes.
 */
class JsonWebSearchProvider(
    private val endpoint: String,
    private val apiKey: String,
) : WebSearchProvider {

    override val providerName: String = "Custom web bridge"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    override suspend fun search(
        query: String,
        siteHost: String?,
        limit: Int,
    ): List<WebSearchHit> = withContext(Dispatchers.IO) {
        val headers = buildMap {
            put("Accept", "application/json")
            if (apiKey.isNotBlank()) {
                put("Authorization", "Bearer $apiKey")
                put("X-API-Key", apiKey)
            }
        }
        val raw = if (endpoint.lowercase().let {
                it.contains("format=json") || it.contains("searx")
            }
        ) {
            executeSearxngGet(query, siteHost, headers)
        } else {
            try {
                executeJsonPost(query, siteHost, limit, headers)
            } catch (error: Throwable) {
                if (error.message?.contains("405") == true) {
                    executeSearxngGet(query, siteHost, headers)
                } else {
                    throw error
                }
            }
        }
        parseHits(raw).take(limit)
    }

    private suspend fun executeJsonPost(
        query: String,
        siteHost: String?,
        limit: Int,
        headers: Map<String, String>,
    ): String {
        val body = buildString {
            append("{\"q\":\"").append(escape(query)).append('"')
            if (!siteHost.isNullOrBlank()) {
                append(",\"site\":\"").append(escape(siteHost)).append('"')
            }
            append(",\"limit\":").append(limit).append('}')
        }
        return PublicBookHttp.postJson(endpoint, body, headers)
    }

    private suspend fun executeSearxngGet(
        query: String,
        siteHost: String?,
        headers: Map<String, String>,
    ): String {
        val scoped = if (!siteHost.isNullOrBlank()) "site:$siteHost $query" else query
        val encoded = java.net.URLEncoder.encode(scoped, "UTF-8")
        val trimmed = endpoint.trimEnd('/')
        val withPath = if (trimmed.contains("?") ||
            trimmed.endsWith("/search", ignoreCase = true)
        ) {
            trimmed
        } else {
            "$trimmed/search"
        }
        val sep = if (withPath.contains("?")) "&" else "?"
        val fmt = if (withPath.contains("format=json", ignoreCase = true)) "" else "&format=json"
        return PublicBookHttp.get("$withPath${sep}q=$encoded$fmt", headers)
    }

    private fun parseHits(raw: String): List<WebSearchHit> {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val arrays = collectResultArrays(root)
        val hits = mutableListOf<WebSearchHit>()
        arrays.forEach { array ->
            array.forEach { element ->
                val obj = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
                val url = obj.string("url")
                    ?: obj.string("link")
                    ?: obj.string("href")
                    ?: return@forEach
                val title = obj.string("title")
                    ?: obj.string("name")
                    ?: url
                val snippet = obj.string("snippet")
                    ?: obj.string("description")
                    ?: obj.string("content")
                    ?: obj.string("text")
                hits += WebSearchHit(
                    title = title.trim().ifBlank { url },
                    url = url,
                    snippet = snippet?.trim()?.takeIf { it.isNotBlank() },
                )
            }
        }
        return hits.distinctBy { it.url }
    }

    /** Finds result arrays in the shapes used by Serper, Tavily, Brave and generic bridges. */
    private fun collectResultArrays(element: kotlinx.serialization.json.JsonElement): List<JsonArray> {
        val arrays = mutableListOf<JsonArray>()
        when (element) {
            is JsonArray -> arrays += element
            is JsonObject -> {
                element["web"]?.let { web ->
                    runCatching { web.jsonObject["results"]?.jsonArray }.getOrNull()
                        ?.let(arrays::add)
                }
                listOf("results", "organic", "items", "data", "hits").forEach { key ->
                    runCatching { element[key]?.jsonArray }.getOrNull()?.let(arrays::add)
                }
                runCatching { element["data"]?.jsonObject }
                    .getOrNull()
                    ?.let { nested -> arrays += collectResultArrays(nested) }
            }
            else -> Unit
        }
        return arrays
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\t", "\\t")
}

/**
 * Holds the active provider and converts web hits into ordinary
 * [ScientificArticle] rows. Every call is capped at [HARD_TIMEOUT_MS] so no
 * caller or Source-health check can hang for the old 30-second ceiling.
 */
object WebSearchBridge {
    private const val HARD_TIMEOUT_MS = 6_500L

    /** Replace this with any [WebSearchProvider]; the keyless fallback remains. */
    @Volatile
    var provider: WebSearchProvider? = null

    @Volatile
    private var tavilyKeyProvider: () -> String = { "" }

    private val tavilyProvider = TavilyWebSearchProvider { tavilyKeyProvider() }
    val defaultFallbackProvider: WebSearchProvider = DuckDuckGoLiteWebSearchProvider()

    /** Call once at app startup to enable Tavily with the key saved in AI settings. */
    fun configureTavily(apiKeyProvider: () -> String) {
        tavilyKeyProvider = apiKeyProvider
    }

    /**
     * Installs the generic JSON provider when an endpoint is configured. A
     * blank endpoint keeps any code-injected provider, otherwise the keyless
     * DuckDuckGo Lite fallback is used.
     */
    fun configure(endpoint: String?, apiKey: String?) {
        val target = endpoint?.trim().orEmpty()
        val key = apiKey?.trim().orEmpty()
        if (target.isBlank()) {
            provider = if (provider == null || provider is JsonWebSearchProvider) {
                defaultFallbackProvider
            } else {
                provider
            }
            return
        }
        if (target.contains("tavily", ignoreCase = true)) {
            // A Tavily endpoint is just the hosted API; feed its key into the
            // native provider so include_domains works properly.
            tavilyKeyProvider = { key }
            if (provider is JsonWebSearchProvider) provider = null
            return
        }
        provider = JsonWebSearchProvider(target, key)
    }

    /** The keyless fallback is always available, so web search is always on. */
    val isConfigured: Boolean
        get() = provider != null || tavilyProvider.isConfigured()

    fun activeProviderName(): String = when {
        provider != null && provider !is DuckDuckGoLiteWebSearchProvider ->
            provider!!.providerName
        tavilyProvider.isConfigured() -> tavilyProvider.providerName
        else -> defaultFallbackProvider.providerName
    }

    private suspend fun executeWithCascade(
        query: String,
        siteHost: String?,
        limit: Int,
    ): List<WebSearchHit> {
        val custom = provider
        // A configured custom bridge or Tavily key is tried first. The keyless
        // DuckDuckGo fallback is tried last so it is not queried twice.
        if (custom != null && custom !is DuckDuckGoLiteWebSearchProvider) {
            val hits = withTimeoutOrNull(HARD_TIMEOUT_MS) {
                runCatching { custom.search(query, siteHost, limit) }.getOrNull()
            }
            if (!hits.isNullOrEmpty()) return hits
        }

        if (tavilyProvider.isConfigured()) {
            val tavilyHits = withTimeoutOrNull(HARD_TIMEOUT_MS) {
                runCatching { tavilyProvider.search(query, siteHost, limit) }.getOrNull()
            }
            if (!tavilyHits.isNullOrEmpty()) return tavilyHits
        }

        return withTimeoutOrNull(HARD_TIMEOUT_MS) {
            runCatching { defaultFallbackProvider.search(query, siteHost, limit) }.getOrNull()
        }.orEmpty()
    }

    /**
     * Searches one website through the active web-search provider. Used as the
     * fallback for databases whose own search endpoint is blocked, retired or
     * answers with a bot-check page instead of JSON.
     */
    suspend fun searchSite(
        siteHost: String,
        query: String,
        limit: Int = 10,
    ): List<ScientificArticle> {
        val webQuery = runCatching { BooleanQueryParser.toWebSearch(query) }.getOrDefault(query)
        val hits = executeWithCascade(webQuery, siteHost, limit)
        return hits.map { hit ->
            ScientificArticle(
                id = "web_${hit.url.hashCode()}",
                title = hit.title,
                abstractText = hit.snippet,
                source = ScientificSource.WEB_SEARCH,
                landingUrl = hit.url,
                journal = siteHost,
            )
        }
    }

    suspend fun search(
        query: String,
        resources: Collection<ResearchResource>,
        limit: Int,
        siteScoped: Boolean = true,
        onPartial: ((ResearchResource, List<ScientificArticle>) -> Unit)? = null,
    ): List<ScientificArticle> {
        val webQuery = BooleanQueryParser.toWebSearch(query)
        if (!siteScoped && resources.size > MAX_FALLBACK_SITE_QUERIES) {
            return searchFallbackBatch(webQuery, resources, limit, onPartial)
        }
        val found = java.util.Collections.synchronizedList(mutableListOf<ScientificArticle>())
        val semaphore = Semaphore(3)
        coroutineScope {
            resources.map { resource ->
                async {
                    semaphore.withPermit {
                        val host = hostOf(resource.url) ?: return@withPermit
                        val cacheKey = query.lowercase() + "|" + host
                        val hits = cached(cacheKey) ?: runCatching {
                            executeWithCascade(webQuery, host, limit)
                        }.getOrDefault(emptyList()).also { remember(cacheKey, it) }
                        val articles = hits.mapNotNull { hit ->
                            articleFor(hit, resource.name)
                        }
                        found += articles
                        onPartial?.invoke(resource, articles)
                    }
                }
            }.awaitAll()
        }
        return found.toList()
    }

    /**
     * With many websites, one broader query is cheaper and faster than one
     * request per site. Each hit is attributed to the matching directory entry
     * by host when possible.
     */
    private suspend fun searchFallbackBatch(
        query: String,
        resources: Collection<ResearchResource>,
        limit: Int,
        onPartial: ((ResearchResource, List<ScientificArticle>) -> Unit)?,
    ): List<ScientificArticle> {
        val hostEntries = resources.mapNotNull { resource ->
            hostOf(resource.url)?.let { host -> host to resource }
        }.distinctBy { it.first }
        if (hostEntries.isEmpty()) return emptyList()

        val hostToResource = hostEntries.toMap()
        val found = java.util.Collections.synchronizedList(mutableListOf<ScientificArticle>())
        val semaphore = Semaphore(3)
        val batches = hostEntries.map { it.first }.chunked(6).take(6)
        coroutineScope {
            batches.map { batchHosts ->
                async {
                    semaphore.withPermit {
                        val siteClause = batchHosts.joinToString(" OR ") { "site:$it" }
                        val scopedQuery = "($query) ($siteClause)"
                        val cacheKey = scopedQuery.lowercase() + "|batch"
                        val hits = cached(cacheKey) ?: runCatching {
                            executeWithCascade(scopedQuery, siteHost = null, limit = (limit * 2).coerceAtMost(12))
                        }.getOrDefault(emptyList()).also { remember(cacheKey, it) }

                        hits.forEach { hit ->
                            val hitHost = hostOf(hit.url) ?: return@forEach
                            val matched = hostToResource.entries.firstOrNull { (host, _) ->
                                hitHost == host || hitHost.endsWith(".$host")
                            }?.value ?: return@forEach
                            articleFor(hit, matched.name)?.let { article ->
                                found += article
                                onPartial?.invoke(matched, listOf(article))
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        return found.toList()
    }

    private fun articleFor(hit: WebSearchHit, journal: String): ScientificArticle? {
        val title = hit.title.trim().takeIf { it.isNotBlank() } ?: return null
        val isDirectPdf = hit.url.substringBefore("?")
            .endsWith(".pdf", ignoreCase = true)
        return ScientificArticle(
            id = "web_" + hit.url.hashCode(),
            title = title,
            abstractText = hit.snippet,
            source = ScientificSource.WEB_SEARCH,
            pdfUrl = hit.url.takeIf { isDirectPdf },
            landingUrl = hit.url,
            journal = journal,
            collection = journal,
        )
    }

    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<WebSearchHit>>(32, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, List<WebSearchHit>>,
            ): Boolean = size > MAX_CACHE_ENTRIES
        },
    )

    private fun cached(key: String): List<WebSearchHit>? = cache[key]

    private fun remember(key: String, hits: List<WebSearchHit>) {
        if (hits.isNotEmpty()) cache[key] = hits
    }

    /** One free-text web query with no site scoping, returned as article rows. */
    suspend fun searchFreeQuery(query: String, limit: Int = 4): List<ScientificArticle> {
        return executeWithCascade(query, siteHost = null, limit = limit).map { hit ->
            ScientificArticle(
                id = "web_${hit.url.hashCode()}",
                title = hit.title,
                abstractText = hit.snippet,
                source = ScientificSource.WEB_SEARCH,
                landingUrl = hit.url,
            )
        }
    }

    /**
     * Pings the active provider for Source health. Always finishes within the
     * six-second client ceiling and names the provider that answered.
     */
    suspend fun testWebSearch(): Result<String> {
        val startMs = System.currentTimeMillis()
        val active = when {
            provider != null && provider !is DuckDuckGoLiteWebSearchProvider -> provider!!
            tavilyProvider.isConfigured() -> tavilyProvider
            else -> defaultFallbackProvider
        }
        val hits = withTimeoutOrNull(HARD_TIMEOUT_MS) {
            runCatching { active.search("history", siteHost = null, limit = 1) }.getOrNull()
        }
        val elapsed = System.currentTimeMillis() - startMs
        return if (hits == null) {
            Result.failure(
                IllegalStateException(
                    "${active.providerName} timed out after 6s. " +
                        "Add a free Tavily API key in Settings for reliable search.",
                ),
            )
        } else if (hits.isEmpty()) {
            Result.failure(IllegalStateException("${active.providerName} returned 0 results."))
        } else {
            Result.success("${active.providerName} connected ($elapsed ms)")
        }
    }

    fun hostOf(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return runCatching { java.net.URI(withScheme).host?.removePrefix("www.") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private const val MAX_CACHE_ENTRIES = 400
    private const val MAX_FALLBACK_SITE_QUERIES = 4
}
