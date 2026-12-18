package com.citigen.reader.news

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.Request

@Serializable
data class CcNewsRowDto(
    val title: String = "",
    val description: String = "",
    val text: String = "",
    val url: String = "",
    val domain: String = "",
    val date: String = "",
    val image_url: String? = null,
)

@Serializable
data class CcNewsSearchDto(
    val rows: List<CcNewsRowHolderDto> = emptyList(),
    val num_rows_total: Int = 0,
    val partial: Boolean = false,
)

@Serializable
data class CcNewsRowHolderDto(val row: CcNewsRowDto = CcNewsRowDto())

/**
 * CC-NEWS archive search through a public indexed derivative of Common
 * Crawl's CC-NEWS WARC corpus. Raw CC-NEWS has no URL/full-text index and a
 * single WARC is about 1 GB, so the app queries the index rather than
 * downloading the corpus.
 */
object CommonCrawlNewsSearch {
    private const val DATASET = "vblagoje/cc_news"
    private const val CONFIG = "plain_text"

    suspend fun search(query: NewsSearchQuery): NewsEngineResult = withContext(Dispatchers.IO) {
        val text = query.text.trim()
        if (text.length < 3) {
            return@withContext NewsEngineResult(
                NewsOrigin.CC_NEWS,
                emptyList(),
                "CC-NEWS archive search needs at least 3 characters",
                false,
            )
        }
        val topicTerms = query.topics.filter { term ->
            term.isNotBlank() && !term.equals("daily news", ignoreCase = true)
        }.take(3)
        val searchText = (listOf(text) + topicTerms).distinct().joinToString(" ")
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("datasets-server.huggingface.co")
            .addPathSegment("search")
            .addQueryParameter("dataset", DATASET)
            .addQueryParameter("config", CONFIG)
            .addQueryParameter("split", "train")
            .addQueryParameter("query", searchText)
            .addQueryParameter("offset", "0")
            .addQueryParameter("length", query.limit.coerceIn(10, 100).toString())
            .build()
        val request = Request.Builder().url(url).header("User-Agent", NewsHttp.USER_AGENT).build()
        var response: Pair<Int, String>? = null
        repeat(2) { attempt ->
            response = try {
                NewsHttp.client.newCall(request).execute().use { call ->
                    call.code to call.body?.string().orEmpty()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            if ((response?.first ?: 0) in 200..299) return@repeat
            if (attempt == 0) delay(500L)
        }
        val status = response?.first ?: 0
        val body = response?.second.orEmpty()
        if (status !in 200..299 || !body.trimStart().startsWith("{")) {
            return@withContext NewsEngineResult(
                NewsOrigin.CC_NEWS,
                emptyList(),
                "CC-NEWS archive index is unavailable right now",
                false,
            )
        }
        val dto = runCatching { NewsHttp.json.decodeFromString<CcNewsSearchDto>(body) }.getOrNull()
            ?: return@withContext NewsEngineResult(
                NewsOrigin.CC_NEWS,
                emptyList(),
                "Could not read CC-NEWS results",
                false,
            )
        val stories = dto.rows.mapNotNull { holder ->
            val row = holder.row
            val articleUrl = absoluteNewsUrl(row.url) ?: return@mapNotNull null
            val title = cleanNewsText(row.title).ifBlank {
                cleanNewsText(row.text).lineSequence().firstOrNull().orEmpty().take(160)
            }
            if (title.isBlank()) return@mapNotNull null
            val classification = NewsTopicClassifier.classify(
                title = title,
                summary = row.description.ifBlank { row.text.take(260) },
                source = row.domain,
            )
            DiscoveredNewsStory(
                id = "ccnews_${NewsUrlNormalizer.key(articleUrl)}",
                url = articleUrl,
                title = title,
                summary = cleanNewsText(row.description.ifBlank { row.text }).take(260),
                imageUrl = absoluteNewsUrl(row.image_url),
                source = row.domain.ifBlank { NewsUrlNormalizer.host(articleUrl) },
                publishedAt = parseFlexibleDate(row.date),
                topic = classification.primary,
                topics = classification.topics,
                origin = NewsOrigin.CC_NEWS,
                searchQuery = searchText,
                reliable = true,
            )
        }
        val deduped = NewsDuplicateDetector.dedupe(stories)
        val message = when {
            deduped.isNotEmpty() && dto.partial -> "Showing matches from the first indexed shard"
            deduped.isEmpty() -> "No CC-NEWS stories matched (archive coverage is historical)"
            else -> ""
        }
        NewsEngineResult(
            NewsOrigin.CC_NEWS,
            NewsFreshnessRanker.rank(deduped, query),
            message,
        )
    }
}
