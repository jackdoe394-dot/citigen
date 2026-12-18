package com.citigen.reader.data.scientific

import android.util.LruCache
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Enriches scientific articles that have a DOI but no direct PDF link
 * by querying the Unpaywall v2 API with an in-memory LRU cache.
 */
object UnpaywallEnricher {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private const val PER_DOI_TIMEOUT_MS = 6_000L
    private const val MAX_CONCURRENT_REQUESTS = 4

    private data class UnpaywallMatch(
        val pdfUrl: String?,
        val landingUrl: String?,
    )

    private data class CachedLookup(val match: UnpaywallMatch?)

    private val doiCache = LruCache<String, CachedLookup>(300)

    suspend fun enrich(
        articles: List<ScientificArticle>,
        mailto: String,
        maxLookups: Int = 12,
    ): List<ScientificArticle> = withContext(Dispatchers.IO) {
        if (articles.isEmpty() || mailto.isBlank()) return@withContext articles

        val candidateDois = articles
            .asSequence()
            .filter { it.pdfUrl.isNullOrBlank() }
            .mapNotNull { it.doi?.trim()?.takeIf { doi -> doi.contains('/') } }
            .distinct()
            .take(maxLookups)
            .toList()

        if (candidateDois.isEmpty()) return@withContext articles

        val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
        val lookupMap: Map<String, UnpaywallMatch> = coroutineScope {
            candidateDois.map { doi ->
                async {
                    semaphore.withPermit {
                        withTimeoutOrNull(PER_DOI_TIMEOUT_MS) {
                            fetchDoi(doi, mailto)
                        }?.let { doi to it }
                    }
                }
            }.awaitAll().filterNotNull().toMap()
        }

        if (lookupMap.isEmpty()) return@withContext articles

        articles.map { article ->
            val doi = article.doi?.trim()
            val match = doi?.let { lookupMap[it] } ?: return@map article
            article.copy(
                pdfUrl = article.pdfUrl?.takeIf { it.isNotBlank() } ?: match.pdfUrl,
                landingUrl = article.landingUrl?.takeIf { it.isNotBlank() } ?: match.landingUrl,
            )
        }
    }

    private suspend fun fetchDoi(doi: String, mailto: String): UnpaywallMatch? {
        val cleanDoi = doi
            .removePrefix("https://doi.org/")
            .removePrefix("http://doi.org/")
            .trim('/')
            .lowercase(Locale.ROOT)
        if (cleanDoi.isBlank()) return null

        doiCache.get(cleanDoi)?.let { return it.match }

        val encodedEmail = URLEncoder.encode(mailto.trim(), StandardCharsets.UTF_8.name())
        val url = "https://api.unpaywall.org/v2/$cleanDoi?email=$encodedEmail"

        val raw = runCatching {
            PublicBookHttp.get(
                url = url,
                headers = mapOf("Accept" to "application/json"),
            )
        }.getOrNull() ?: return null

        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return null

        val bestLocation = runCatching { root["best_oa_location"]?.jsonObject }.getOrNull()
        val allLocations = buildList {
            if (bestLocation != null) add(bestLocation)
            root["oa_locations"]?.jsonArray.orEmpty().forEach { element ->
                runCatching { element.jsonObject }.getOrNull()?.let { add(it) }
            }
        }

        val pdfUrl = allLocations.firstNotNullOfOrNull { loc ->
            loc.validUrl("url_for_pdf")
        }
        val landingUrl = bestLocation?.validUrl("url_for_landing_page")
            ?: allLocations.firstNotNullOfOrNull { loc -> loc.validUrl("url_for_landing_page") }

        val match = if (pdfUrl == null && landingUrl == null) {
            null
        } else {
            UnpaywallMatch(pdfUrl = pdfUrl, landingUrl = landingUrl)
        }
        doiCache.put(cleanDoi, CachedLookup(match))
        return match
    }

    private fun JsonObject.validUrl(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
}
