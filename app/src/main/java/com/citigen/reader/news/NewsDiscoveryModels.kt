package com.citigen.reader.news

/**
 * Source-independent story used by the discovery engines. The existing RSS
 * story model is converted into this shape, then all sources share the same
 * dedupe, classification, ranking and paper-building pipeline.
 */
data class DiscoveredNewsStory(
    val id: String,
    val url: String,
    val title: String,
    val summary: String = "",
    val imageUrl: String? = null,
    val author: String? = null,
    val source: String = "",
    val sourceCountry: String? = null,
    val language: String? = null,
    val publishedAt: Long = 0L,
    val discoveredAt: Long = System.currentTimeMillis(),
    val topic: String = "World",
    val topics: List<String> = emptyList(),
    val origin: NewsOrigin = NewsOrigin.RSS,
    val feedName: String? = null,
    val rawTopic: String? = null,
    val rawRegion: String? = null,
    val searchQuery: String? = null,
    val reliable: Boolean = false,
    var score: Float = 0f,
    var duplicateCount: Int = 1,
)

data class NewsSearchQuery(
    val text: String = "",
    val topics: List<String> = emptyList(),
    val region: String = "",
    val language: String = "",
    val domains: List<String> = emptyList(),
    val timespan: String = "24h",
    val limit: Int = 50,
)

data class NewsEngineResult(
    val origin: NewsOrigin,
    val stories: List<DiscoveredNewsStory>,
    val message: String = "",
    val ok: Boolean = true,
)
