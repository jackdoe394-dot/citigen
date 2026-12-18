package com.citigen.reader.news

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/**
 * Loads the bundled Global & Romania RSS catalog and normalizes feed URLs so
 * one publisher feed is never listed twice.
 */
object GlobalNewsFeedCatalog {
    const val ASSET_NAME = "global_romania_news_feeds.json"

    /** Lowercase, trimmed, protocol and leading-www agnostic, without trailing slash. */
    fun normalizeRssUrl(url: String): String = url.trim().lowercase()
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')

    fun load(context: Context): List<NewspaperFeed> {
        val raw = runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("feeds") ?: return emptyList()
            (0 until arr.length()).mapNotNull { index ->
                val obj = arr.optJSONObject(index) ?: return@mapNotNull null
                val rssUrl = obj.optString("rss_url").trim()
                if (rssUrl.isBlank()) return@mapNotNull null
                val publication = obj.optString("publication").trim().ifBlank { "News" }
                val scope = obj.optString("scope").trim()
                NewspaperFeed(
                    id = "global-" + UUID.nameUUIDFromBytes(
                        normalizeRssUrl(rssUrl).toByteArray(Charsets.UTF_8),
                    ).toString(),
                    name = if (scope.isBlank()) publication else "$publication · $scope",
                    feedUrl = rssUrl,
                    region = regionFor(obj.optString("region")),
                    topicId = NewsTopicSpec.BUILTIN_DAILY_ID,
                    topicLabel = NewsTopicSpec.dailyNews.label,
                    siteUrl = obj.optString("html_url").takeIf { it.isNotBlank() },
                    scope = scope,
                    language = obj.optString("language"),
                    freeToRead = obj.optBoolean("free_to_read", true),
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Concatenates feed groups in priority order (saved, starter, global) and
     * keeps only the first feed for each normalized RSS URL.
     */
    fun mergeUnique(vararg groups: List<NewspaperFeed>): List<NewspaperFeed> {
        val seen = mutableSetOf<String>()
        val merged = mutableListOf<NewspaperFeed>()
        groups.forEach { group ->
            group.forEach { feed ->
                val key = normalizeRssUrl(feed.feedUrl).ifBlank { "id:${feed.id}" }
                if (seen.add(key)) merged += feed
            }
        }
        return merged
    }

    private fun regionFor(raw: String): NewsRegion = when (raw.trim().lowercase()) {
        "usa", "us", "united states" -> NewsRegion.USA
        "uk", "united kingdom" -> NewsRegion.UK
        "romania", "românia" -> NewsRegion.ROMANIA
        "australia" -> NewsRegion.AUSTRALIA
        "asia" -> NewsRegion.ASIA
        "africa" -> NewsRegion.AFRICA
        "international", "global", "world" -> NewsRegion.INTERNATIONAL
        "south america", "latin america", "latam" -> NewsRegion.SOUTH_AMERICA
        else -> NewsRegion.ALL
    }
}
