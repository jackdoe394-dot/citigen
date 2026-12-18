package com.citigen.reader.news

import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/** Ranks merged stories with recency, source quality and data completeness. */
object NewsFreshnessRanker {
    private val AUTHORITATIVE_SOURCES = setOf(
        "bbc.com", "bbc.co.uk", "reuters.com", "apnews.com", "npr.org", "nytimes.com",
        "washingtonpost.com", "theguardian.com", "ft.com", "wsj.com", "cnn.com",
        "aljazeera.com", "dw.com", "france24.com", "nature.com", "science.org",
        "techcrunch.com", "theverge.com", "arstechnica.com", "espn.com",
        // Romanian outlets are authoritative for the Romania region; without
        // them local papers were permanently out-ranked by global feeds.
        "digi24.ro", "hotnews.ro", "romania-insider.com", "antena3.ro",
        "libertatea.ro", "jurnalul.ro", "cotidianul.ro", "mediafax.ro",
        "stiripesurse.ro", "observatornews.ro", "realitatea.net", "zf.ro",
        "nineoclock.ro", "curierulnational.ro", "thediplomat.ro", "adevarul.ro",
        "gandul.ro", "profit.ro",
    )

    fun rank(
        stories: List<DiscoveredNewsStory>,
        query: NewsSearchQuery,
        now: Long = System.currentTimeMillis(),
    ): List<DiscoveredNewsStory> {
        val queryWords = newsTokens(query.text).toSet()
        return stories.map { story ->
            val ageHours = if (story.publishedAt > 0) {
                max(0L, now - story.publishedAt) / 3_600_000f
            } else {
                72f
            }
            val freshness = 12f / (12f + ageHours)
            val host = NewsUrlNormalizer.host(story.url)
            val authority = if (host in AUTHORITATIVE_SOURCES) 1f else 0f
            val completeness =
                (if (story.summary.isNotBlank()) 0.5f else 0f) +
                    (if (story.imageUrl != null) 0.25f else 0f) +
                    (if (!story.author.isNullOrBlank()) 0.15f else 0f) +
                    (if (story.publishedAt > 0) 0.5f else 0f)
            val storyWords = newsTokens("${story.title} ${story.summary}").toSet()
            val relevance = if (queryWords.isEmpty()) 0f else {
                (storyWords.intersect(queryWords).size.toFloat() / queryWords.size)
            }
            val topicMatch = if (query.topics.isEmpty()) 0f else {
                if (story.topics.any {
                        it.equals(query.topics.first(), ignoreCase = true)
                    }) 0.4f else 0f
            }
            val syndication = ln(1f + story.duplicateCount.toFloat()) * 0.2f
            story.score = freshness * 5f + authority + completeness + relevance * 2f +
                topicMatch + syndication
            story
        }.sortedWith(
            compareByDescending<DiscoveredNewsStory> { it.score }
                .thenByDescending { it.publishedAt }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    /** Applies the same recency/quality score to the app's cached article model. */
    fun rankArticles(
        articles: List<NewsArticleItem>,
        now: Long = System.currentTimeMillis(),
    ): List<NewsArticleItem> {
        if (articles.size <= 1) return articles
        val stories = articles.map { article ->
            DiscoveredNewsStory(
                id = article.id,
                url = article.articleUrl,
                title = article.title,
                summary = article.summary,
                imageUrl = article.imageUrl,
                author = article.author,
                source = article.newspaperName,
                publishedAt = article.publishedAtEpochMs,
                discoveredAt = article.fetchedAtEpochMs,
                topic = article.topicLabel,
                topics = article.autoTopics.ifEmpty { listOf(article.topicLabel) },
                origin = article.origin,
                feedName = article.newspaperName,
                duplicateCount = article.duplicateCount,
            )
        }
        val scores = rank(stories, NewsSearchQuery(), now).associateWith { it.score }
        // Keying by the generated story instance avoids duplicate article IDs
        // collapsing distinct scores into one map entry.
        return articles.zip(stories).sortedWith(
            compareByDescending<Pair<NewsArticleItem, DiscoveredNewsStory>> {
                scores[it.second] ?: 0f
            }
                .thenByDescending { it.first.publishedAtEpochMs }
                .thenByDescending { it.first.fetchedAtEpochMs }
                .thenBy { it.first.title.lowercase(Locale.ROOT) }
        ).map { it.first }
    }
}
