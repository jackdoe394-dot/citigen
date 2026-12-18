package com.citigen.reader.news

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.Request
import java.util.Locale

@Serializable
data class GdeltArticleDto(
    val url: String = "",
    val url_mobile: String = "",
    val title: String = "",
    val seendate: String = "",
    val socialimage: String = "",
    val domain: String = "",
    val language: String = "",
    val sourcecountry: String = "",
)

@Serializable
data class GdeltResponseDto(val articles: List<GdeltArticleDto> = emptyList())

/** GDELT DOC 2.0 article search. No key, but globally rate-limited by GDELT. */
object GdeltNewsSearch {
    private val rateLimiter = Mutex()
    private var lastRequestAt = 0L
    private var backoffMs = 0L

    suspend fun search(query: NewsSearchQuery): NewsEngineResult = withContext(Dispatchers.IO) {
        val text = buildQuery(query)
        if (text.isBlank()) {
            return@withContext NewsEngineResult(NewsOrigin.GDELT, emptyList(), "Enter a search term", false)
        }
        var attempt = 0
        while (attempt < 4) {
            waitForTurn()
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("api.gdeltproject.org")
                .addPathSegments("api/v2/doc/doc")
                .addQueryParameter("query", text)
                .addQueryParameter("mode", "artlist")
                .addQueryParameter("format", "json")
                .addQueryParameter("maxrecords", query.limit.coerceIn(10, 250).toString())
                .addQueryParameter("timespan", normalizedTimespan(query.timespan))
                .addQueryParameter("sort", "datedesc")
                .build()
            val request = Request.Builder().url(url).header("User-Agent", NewsHttp.USER_AGENT).build()
            val response = try {
                NewsHttp.client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    response.code to body
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }

            val status = response?.first ?: 0
            val body = response?.second.orEmpty()
            val retryable = status == 0 || status == 429 ||
                body.startsWith("Please limit requests", ignoreCase = true)
            if (retryable) {
                backoffMs = (10_000L * (attempt + 1)).coerceAtMost(60_000L)
                attempt++
                continue
            }
            if (status !in 200..299 || !body.trimStart().startsWith("{")) {
                return@withContext NewsEngineResult(
                    NewsOrigin.GDELT,
                    emptyList(),
                    "GDELT did not return JSON",
                    false,
                )
            }
            backoffMs = 0L
            val dto = runCatching { NewsHttp.json.decodeFromString<GdeltResponseDto>(body) }.getOrNull()
                ?: return@withContext NewsEngineResult(
                    NewsOrigin.GDELT,
                    emptyList(),
                    "Could not read GDELT results",
                    false,
                )
            val stories = dto.articles.mapNotNull { article ->
                val articleUrl = absoluteNewsUrl(article.url.ifBlank { article.url_mobile }) ?: return@mapNotNull null
                val title = cleanNewsText(article.title).ifBlank {
                    articleUrl.substringAfterLast('/').replace('-', ' ')
                }
                if (title.isBlank()) return@mapNotNull null
                val classification = NewsTopicClassifier.classify(
                    title = title,
                    source = article.domain,
                )
                DiscoveredNewsStory(
                    id = "gdelt_${NewsUrlNormalizer.key(articleUrl)}",
                    url = articleUrl,
                    title = title,
                    imageUrl = absoluteNewsUrl(article.socialimage),
                    source = article.domain.ifBlank { NewsUrlNormalizer.host(articleUrl) },
                    sourceCountry = article.sourcecountry.takeIf { it.isNotBlank() },
                    language = article.language.takeIf { it.isNotBlank() },
                    publishedAt = parseFlexibleDate(article.seendate),
                    topic = classification.primary,
                    topics = classification.topics,
                    origin = NewsOrigin.GDELT,
                    searchQuery = text,
                    reliable = true,
                )
            }
            val deduped = NewsDuplicateDetector.dedupe(stories)
            return@withContext NewsEngineResult(
                NewsOrigin.GDELT,
                NewsFreshnessRanker.rank(deduped, query),
                if (deduped.isEmpty()) "No GDELT stories matched" else "",
            )
        }
        NewsEngineResult(
            NewsOrigin.GDELT,
            emptyList(),
            "GDELT is busy; try again shortly",
            false,
        )
    }

    private fun buildQuery(query: NewsSearchQuery): String {
        val parts = mutableListOf<String>()
        val text = query.text.trim()
        if (text.isNotBlank()) {
            // Pass GDELT operators straight through, but quote plain searches
            // so punctuation cannot break the query.
            parts += if (text.contains(':', ignoreCase = true) || text.contains('(')) {
                text
            } else {
                "\"$text\""
            }
        }
        query.domains.filter { it.isNotBlank() }.take(4).forEach {
            parts += "domain:${it.trim()}"
        }
        query.language.takeIf { it.isNotBlank() && it.length == 2 }?.let {
            parts += "sourcelang:${it.lowercase(Locale.ROOT)}"
        }
        query.topics.filter { term ->
            term.isNotBlank() && !term.equals("daily news", ignoreCase = true)
        }.take(4).forEach { topic ->
            parts += "\"${topic.trim()}\""
        }
        query.region.takeIf { it.uppercase(Locale.ROOT) in setOf("USA", "UK", "ROMANIA") }?.let { region ->
            parts += when (region.uppercase(Locale.ROOT)) {
                "USA" -> "sourcecountry:US"
                "UK" -> "sourcecountry:GB"
                else -> "sourcecountry:RO"
            }
        }
        if (parts.isEmpty()) parts += "\"top stories\""
        return parts.joinToString(" ")
    }

    private fun normalizedTimespan(value: String): String {
        val trimmed = value.trim().lowercase(Locale.ROOT)
        return when {
            trimmed.isBlank() -> "24h"
            trimmed.lastOrNull()?.isDigit() == true -> "${trimmed}h"
            else -> trimmed
        }
    }

    private suspend fun waitForTurn() = rateLimiter.withLock {
        val now = System.currentTimeMillis()
        val required = lastRequestAt + 5_000L + backoffMs
        if (now < required) delay(required - now)
        lastRequestAt = System.currentTimeMillis()
    }
}
