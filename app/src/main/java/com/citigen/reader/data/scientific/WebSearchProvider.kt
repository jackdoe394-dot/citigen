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
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()
        val normalizedHost = normalizeSite(siteHost)
        val bareDomain = normalizedHost?.substringBefore('/')?.lowercase(java.util.Locale.ROOT)?.takeIf { it.isNotBlank() }
        val finalQuery = if (!normalizedHost.isNullOrBlank() && normalizedHost.contains('/')) {
            "site:$normalizedHost $cleanQuery"
        } else cleanQuery
        executeSearch(finalQuery, listOfNotNull(bareDomain), limit)
    }

    suspend fun searchDomains(
        query: String,
        domains: Collection<String>,
        limit: Int,
    ): List<WebSearchHit> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()
        val cleanDomains = domains.mapNotNull(::normalizeSite)
            .map { it.substringBefore('/').lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotBlank() }.distinct().take(300)
        if (cleanDomains.isEmpty()) return@withContext emptyList()
        executeSearch(cleanQuery, cleanDomains, limit)
    }

    private fun executeSearch(finalQuery: String, includeDomains: List<String>, limit: Int): List<WebSearchHit> {
        val apiKey = apiKeyProvider().trim().removePrefix("Bearer ").trim()
        require(apiKey.isNotEmpty()) { "Tavily API key is not configured." }
        val clamped = limit.coerceIn(1, 20)
        val payload = JSONObject().apply {
            put("query", finalQuery)
            put("search_depth", "fast")
            put("topic", "general")
            put("max_results", clamped)
            put("include_answer", false)
            if (includeDomains.isNotEmpty()) {
                val arr = JSONArray()
                includeDomains.forEach(arr::put)
                put("include_domains", arr)
            }
        }.toString()
        val request = Request.Builder()
            .url("https://api.tavily.com/search")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .build()
        return fastWebSearchClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Tavily search failed (${response.code}): ${body.take(180)}")
            val results = JSONObject(body).optJSONArray("results") ?: return@use emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    val title = item.optString("title").trim()
                    val content = item.optString("content").trim()
                    if (url.startsWith("http") && title.isNotBlank()) {
                        add(WebSearchHit(title, url, content.take(400).takeIf { it.isNotBlank() }))
                    }
                }
            }.take(clamped)
        }
    }
}

object WebSearchBridge {
    private const val HARD_TIMEOUT_MS = 6_500L
    private const val MAX_CACHE_ENTRIES = 400

    @Volatile var provider: WebSearchProvider? = null
    @Volatile private var aiTavilyKeyProvider: () -> String = { "" }
    @Volatile private var scienceTavilyKey: String = ""

    private fun effectiveTavilyKey(): String = scienceTavilyKey.ifBlank { aiTavilyKeyProvider().trim() }
    private val tavilyProvider = TavilyWebSearchProvider { effectiveTavilyKey() }

    fun configureTavily(apiKeyProvider: () -> String) { aiTavilyKeyProvider = apiKeyProvider }

    fun configure(endpoint: String?, apiKey: String?) {
        val target = endpoint?.trim().orEmpty()
        val key = apiKey?.trim().orEmpty()
        scienceTavilyKey = if (
            key.startsWith("tvly-", ignoreCase = true) ||
            target.isBlank() ||
            target.contains("tavily", ignoreCase = true)
        ) key else ""
    }

    val isConfigured: Boolean
        get() = provider != null || tavilyProvider.isConfigured()

    fun activeProviderName(): String = when {
        provider != null -> provider!!.providerName
        tavilyProvider.isConfigured() -> tavilyProvider.providerName
        else -> "Not configured (Tavily key needed)"
    }

    private suspend fun executeSingle(query: String, siteHost: String?, limit: Int): List<WebSearchHit> {
        val custom = provider
        if (custom != null) {
            return withTimeoutOrNull(HARD_TIMEOUT_MS) { runCatching { custom.search(query, siteHost, limit) }.getOrNull() }.orEmpty()
        }
        if (!tavilyProvider.isConfigured()) return emptyList()
        return withTimeoutOrNull(HARD_TIMEOUT_MS) { runCatching { tavilyProvider.search(query, siteHost, limit) }.getOrNull() }.orEmpty()
    }

    private suspend fun executeDomains(query: String, domains: List<String>, limit: Int): List<WebSearchHit> {
        val custom = provider
        if (custom != null) {
            return withTimeoutOrNull(HARD_TIMEOUT_MS) { runCatching { custom.search(query, domains.firstOrNull(), limit) }.getOrNull() }.orEmpty()
        }
        if (!tavilyProvider.isConfigured()) return emptyList()
        return withTimeoutOrNull(HARD_TIMEOUT_MS) { runCatching { tavilyProvider.searchDomains(query, domains, limit) }.getOrNull() }.orEmpty()
    }

    suspend fun searchSite(siteHost: String, query: String, limit: Int = 10): List<ScientificArticle> {
        val webQuery = runCatching { BooleanQueryParser.toWebSearch(query) }.getOrDefault(query)
        return executeSingle(webQuery, siteHost, limit).map { hit ->
            ScientificArticle("web_${hit.url.hashCode()}", hit.title, abstractText = hit.snippet, source = ScientificSource.WEB_SEARCH, landingUrl = hit.url, journal = siteHost)
        }
    }

    suspend fun search(
        query: String,
        resources: Collection<ResearchResource>,
        limit: Int,
        @Suppress("UNUSED_PARAMETER") siteScoped: Boolean = true,
        onPartial: ((ResearchResource, List<ScientificArticle>) -> Unit)? = null,
    ): List<ScientificArticle> {
        if (!isConfigured) return emptyList()
        val hostEntries = resources.mapNotNull { r -> hostOf(r.url)?.let { it to r } }
            .filterNot { (h, _) -> h == "github.com" || h.endsWith(".github.com") }
            .distinctBy { it.first }
        if (hostEntries.isEmpty()) return emptyList()

        val webQuery = runCatching { BooleanQueryParser.toWebSearch(query) }.getOrDefault(query)
        val domains = hostEntries.map { it.first }
        val maxResults = if (domains.size == 1) limit.coerceIn(1, 20) else (limit * 3).coerceIn(1, 20)
        val cacheKey = webQuery.lowercase(java.util.Locale.ROOT) + "|" + domains.sorted().joinToString(",")
        val hits = cached(cacheKey) ?: runCatching {
            if (domains.size == 1) {
                executeSingle(webQuery, normalizeSite(hostEntries.first().second.url) ?: domains.first(), maxResults)
            } else {
                executeDomains(webQuery, domains, maxResults)
            }
        }.getOrDefault(emptyList()).also { remember(cacheKey, it) }

        val hostToRes = hostEntries.toMap()
        val found = mutableListOf<ScientificArticle>()
        val byRes = LinkedHashMap<String, Pair<ResearchResource, MutableList<ScientificArticle>>>()
        hits.forEach { hit ->
            val hitHost = hostOf(hit.url) ?: return@forEach
            val matched = hostToRes.entries.firstOrNull { (h, _) -> hitHost == h || hitHost.endsWith(".$h") }?.value ?: return@forEach
            articleFor(hit, matched.name)?.let { art ->
                found += art
                byRes.getOrPut(matched.id) { matched to mutableListOf() }.second.add(art)
            }
        }
        byRes.values.forEach { (r, list) -> onPartial?.invoke(r, list.toList()) }
        return found
    }

    private fun articleFor(hit: WebSearchHit, journal: String): ScientificArticle? {
        val title = hit.title.trim().takeIf { it.isNotBlank() } ?: return null
        val isPdf = hit.url.substringBefore("?").endsWith(".pdf", ignoreCase = true)
        return ScientificArticle("web_${hit.url.hashCode()}", title, abstractText = hit.snippet, source = ScientificSource.WEB_SEARCH, pdfUrl = hit.url.takeIf { isPdf }, landingUrl = hit.url, journal = journal, collection = journal)
    }

    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<WebSearchHit>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<WebSearchHit>>): Boolean = size > MAX_CACHE_ENTRIES
        },
    )
    private fun cached(key: String): List<WebSearchHit>? = cache[key]
    private fun remember(key: String, hits: List<WebSearchHit>) { if (hits.isNotEmpty()) cache[key] = hits }

    suspend fun searchFreeQuery(query: String, limit: Int = 4): List<ScientificArticle> =
        executeSingle(query, siteHost = null, limit = limit).map { hit ->
            ScientificArticle("web_${hit.url.hashCode()}", hit.title, abstractText = hit.snippet, source = ScientificSource.WEB_SEARCH, landingUrl = hit.url)
        }

    suspend fun testWebSearch(): Result<String> {
        val active = when {
            provider != null -> provider!!
            tavilyProvider.isConfigured() -> tavilyProvider
            else -> return Result.failure(IllegalStateException("Tavily API key is not configured. Add a Tavily key in Settings."))
        }
        val hits = withTimeoutOrNull(HARD_TIMEOUT_MS) { runCatching { active.search("open access history", null, 3) } }
            ?: return Result.failure(IllegalStateException("${active.providerName} timed out after ${HARD_TIMEOUT_MS / 1000}s"))
        return hits.map { if (it.isEmpty()) "${active.providerName} reachable (0 results)" else "${active.providerName} OK (${it.size} results)" }
    }

    fun hostOf(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http", ignoreCase = true)) trimmed else "https://$trimmed"
        return runCatching { java.net.URI(withScheme).host?.lowercase(java.util.Locale.ROOT)?.removePrefix("www.") }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }
}
