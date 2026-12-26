package com.citigen.reader.news

import kotlinx.serialization.Serializable

/** Persistent fetch strategy shown in the Newspapers top bar. */
@Serializable
enum class NewsFetchMode(val label: String) {
    BALANCED("Balanced"),
    FAST("Fast fetch"),
    BETTER("Better fetch"),
}

@Serializable
enum class NewsRegion(val label: String) {
    ALL("All Regions"),
    ROMANIA("Romania"),
    UK("UK"),
    USA("USA"),
    INTERNATIONAL("International"),
    ASIA("Asia"),
    AFRICA("Africa"),
    AUSTRALIA("Australia"),
    SOUTH_AMERICA("South America"),
}

/** The engine that supplied a story. Stored so mixed caches can be ranked fairly. */
@Serializable
enum class NewsOrigin(val label: String) {
    RSS("Your feeds"),
    WEB_SUB("WebSub"),
    GDELT("GDELT"),
    CC_NEWS("CC-NEWS archive"),
    COMMON_CRAWL("Common Crawl"),
    LOCAL("Local"),
}

@Serializable
enum class NewsDiscoveryEngine(val label: String) {
    FEEDS("Your feeds"),
    GDELT("GDELT live search"),
    CC_NEWS("CC-NEWS archive"),
}

@Serializable
data class NewsTopicSpec(
    val id: String,
    val label: String,
    val isCustom: Boolean = false,
    val keywords: List<String> = emptyList(),
) {
    fun matchesArticle(article: NewsArticleItem): Boolean {
        if (id == BUILTIN_ALL_ID) return true
        if (article.topicId == id || article.topicLabel.equals(label, ignoreCase = true)) {
            return true
        }
        if (article.autoTopics.any { it.equals(label, ignoreCase = true) }) return true
        val terms = (keywords + label).filter { it.isNotBlank() }
        if (terms.isEmpty()) return false
        val haystack = "${article.title} ${article.summary}".lowercase(java.util.Locale.US)
        return terms.any { term -> containsNewsTerm(haystack, term) }
    }

    companion object {
        const val BUILTIN_ALL_ID = "topic_all"
        const val BUILTIN_DAILY_ID = "topic_daily_news"
        const val BUILTIN_POLITICS_ID = "topic_politics"
        const val BUILTIN_SCIENCE_ID = "topic_science"
        const val BUILTIN_CULTURE_ID = "topic_culture"
        const val BUILTIN_TECHNOLOGY_ID = "topic_technology"
        const val BUILTIN_BUSINESS_ID = "topic_business"
        const val BUILTIN_FINANCE_ID = "topic_finance"
        const val BUILTIN_HEALTH_ID = "topic_health"
        const val BUILTIN_SPORTS_ID = "topic_sports"
        const val BUILTIN_ENVIRONMENT_ID = "topic_environment"
        const val BUILTIN_EDUCATION_ID = "topic_education"
        const val BUILTIN_TRAVEL_ID = "topic_travel"
        const val BUILTIN_WORLD_ID = "topic_world"

        val allTopic = NewsTopicSpec(BUILTIN_ALL_ID, "All Topics", isCustom = false)
        val dailyNews = NewsTopicSpec(BUILTIN_DAILY_ID, "Daily News", isCustom = false)
        val politics = NewsTopicSpec(BUILTIN_POLITICS_ID, "Politics", isCustom = false)
        val science = NewsTopicSpec(BUILTIN_SCIENCE_ID, "Science", isCustom = false)
        val culture = NewsTopicSpec(BUILTIN_CULTURE_ID, "Culture", isCustom = false)
        val technology = NewsTopicSpec(BUILTIN_TECHNOLOGY_ID, "Technology", isCustom = false)
        val business = NewsTopicSpec(BUILTIN_BUSINESS_ID, "Business", isCustom = false)
        val finance = NewsTopicSpec(
            BUILTIN_FINANCE_ID,
            "Finance",
            isCustom = false,
            keywords = listOf("finance", "market", "markets", "stock", "stocks", "banking", "investor"),
        )
        val health = NewsTopicSpec(BUILTIN_HEALTH_ID, "Health", isCustom = false)
        val sports = NewsTopicSpec(BUILTIN_SPORTS_ID, "Sports", isCustom = false)
        val environment = NewsTopicSpec(BUILTIN_ENVIRONMENT_ID, "Environment", isCustom = false)
        val education = NewsTopicSpec(BUILTIN_EDUCATION_ID, "Education", isCustom = false)
        val travel = NewsTopicSpec(BUILTIN_TRAVEL_ID, "Travel", isCustom = false)
        val world = NewsTopicSpec(BUILTIN_WORLD_ID, "World", isCustom = false)

        /** Stable ids for classifier labels, used by both feed and search engines. */
        val classifiedTopics: List<NewsTopicSpec> = listOf(
            politics, science, culture, technology, business, finance, health,
            sports, environment, education, travel, world,
        )

        val defaultTopics: List<NewsTopicSpec> = listOf(
            allTopic,
            dailyNews,
        ) + classifiedTopics

        fun forLabel(label: String): NewsTopicSpec? =
            (classifiedTopics + dailyNews).firstOrNull { it.label.equals(label, ignoreCase = true) }
    }
}

@Serializable
enum class NewsSourceKind {
    FEED,
    SELECTOR,
}

@Serializable
enum class FeedFormat(val label: String) {
    RSS("RSS"),
    ATOM("Atom"),
    RDF("RDF / RSS 1.0"),
    JSON_FEED("JSON Feed"),
    SELECTOR("HTML selectors"),
}

/** CSS selectors used to scrape a site that has no machine-readable feed. */
@Serializable
data class NewsSelectors(
    val item: String = "",
    val title: String = "",
    val link: String = "",
    val summary: String = "",
    val date: String = "",
    val image: String = "",
    val author: String = "",
) {
    val isConfigured: Boolean
        get() = item.isNotBlank() && title.isNotBlank() && link.isNotBlank()
}

@Serializable
data class FeedProbeResult(
    val url: String,
    val format: FeedFormat,
    val details: String,
)

@Serializable
data class NewspaperFeed(
    val id: String,
    val name: String,
    val feedUrl: String,
    val region: NewsRegion = NewsRegion.ALL,
    val topicId: String = NewsTopicSpec.BUILTIN_DAILY_ID,
    val topicLabel: String = NewsTopicSpec.dailyNews.label,
    val siteUrl: String? = null,
    val isUserAdded: Boolean = false,
    val enabled: Boolean = true,
    /** Publisher scope from the global feed catalog, e.g. "U.S. News". */
    val scope: String = "",
    /** Feed language, e.g. English or Romanian. */
    val language: String = "",
    /** True when the publisher's stories are readable without a subscription. */
    val freeToRead: Boolean = false,
    val sourceKind: NewsSourceKind = NewsSourceKind.FEED,
    val selectors: NewsSelectors = NewsSelectors(),
    val etag: String? = null,
    val lastModified: String? = null,
    val lastFetchedAt: Long = 0L,
    val webSubHub: String? = null,
    /** Ground-News-style publisher context, e.g. "UK · Public". */
    val perspectiveTag: String = "",
    val consecutiveFailures: Int = 0,
    val lastSuccessMs: Long = 0L,
    val lastFailureMs: Long = 0L,
    val lastErrorCode: Int = 0,
)

@Serializable
data class NewsArticleItem(
    val id: String,
    val newspaperId: String,
    val newspaperName: String,
    val region: NewsRegion = NewsRegion.ALL,
    val topicId: String = NewsTopicSpec.BUILTIN_DAILY_ID,
    val topicLabel: String = NewsTopicSpec.dailyNews.label,
    val title: String,
    val summary: String = "",
    val articleUrl: String,
    val publishedLabel: String = "",
    val fetchedAtEpochMs: Long = System.currentTimeMillis(),
    val publishedAtEpochMs: Long = 0L,
    val imageUrl: String? = null,
    val author: String? = null,
    val autoTopics: List<String> = emptyList(),
    val origin: NewsOrigin = NewsOrigin.RSS,
    val duplicateCount: Int = 1,
    val perspectiveTag: String = "",
) {
    val topic: NewsTopicSpec
        get() = NewsTopicSpec.forLabel(topicLabel)
            ?: NewsTopicSpec(
                id = topicId,
                label = topicLabel,
                isCustom = topicId.startsWith("topic_custom_"),
            )
}

/**
 * Publisher context shown beside every headline. The curated labels are
 * descriptive, not political ratings: country, funding model and topic focus.
 * Unknown sources get a conservative label derived from their region/domain.
 */
object NewsSourcePerspective {
    private val curated = listOf(
        "bbc" to "UK · Public",
        "the guardian" to "UK · Center-left",
        "the new york times" to "US · Mainstream",
        "npr" to "US · Public",
        "pbs" to "US · Public",
        "arstechnica" to "US · Tech",
        "the verge" to "US · Tech",
        "cnbc" to "US · Markets",
        "reuters" to "Global · Wire",
        "associated press" to "US · Wire",
        "al jazeera" to "QA · Public",
        "dw" to "DE · Public",
        "france 24" to "FR · Public",
        "deutschlandfunk" to "DE · Public",
        "hotnews" to "RO · Independent",
        "digi24" to "RO · Independent",
        "romania-insider" to "RO · English",
        "antenna 3" to "RO · Mainstream",
        "național" to "RO · Mainstream",
        "nacional" to "RO · Mainstream",
        "curierul național" to "RO · Mainstream",
        "curierul national" to "RO · Mainstream",
        "the conversation" to "Global · Academic",
        "scientific american" to "US · Science",
        "national geographic" to "US · Science",
        "space.com" to "US · Science",
        "techcrunch" to "US · Tech",
        "wired" to "US · Tech",
        "engadget" to "US · Tech",
        "android authority" to "Global · Tech",
        "england" to "UK · Local",
    )

    fun infer(name: String, region: NewsRegion = NewsRegion.ALL, url: String = ""): String {
        val lowerName = name.lowercase(java.util.Locale.ROOT)
        curated.firstOrNull { (needle, _) -> lowerName.contains(needle) }?.let { return it.second }

        val host = runCatching { java.net.URL(url).host.lowercase(java.util.Locale.ROOT) }
            .getOrDefault(url.lowercase(java.util.Locale.ROOT).substringAfter("://").substringBefore('/'))
            .removePrefix("www.")
        when {
            host.endsWith(".gov") || host.endsWith(".gov.uk") || host.contains("loc.gov") ||
                host.contains("nasa.gov") -> return "Public · Government"
            host.endsWith(".edu") || host.contains("ac.uk") -> return "Academic"
            host.contains("openedition") || host.contains("plos") || host.contains("nature") ||
                host.contains("science.org") -> return "Global · Open access"
        }

        val byTopic = when {
            lowerName.contains("tech") || lowerName.contains("science") ||
                lowerName.contains("space") -> "Tech / Science"
            lowerName.contains("business") || lowerName.contains("finance") ||
                lowerName.contains("market") || lowerName.contains("money") -> "Business / Finance"
            lowerName.contains("sport") -> "Sports"
            else -> null
        }
        if (byTopic != null) return "${regionPrefix(region)} · $byTopic"
        return when (region) {
            NewsRegion.USA -> "US · General"
            NewsRegion.UK -> "UK · General"
            NewsRegion.ROMANIA -> "RO · General"
            NewsRegion.AUSTRALIA -> "AU · General"
            NewsRegion.ASIA -> "Asia · General"
            NewsRegion.AFRICA -> "Africa · General"
            NewsRegion.INTERNATIONAL -> "Global"
            NewsRegion.SOUTH_AMERICA -> "South America · General"
            NewsRegion.ALL -> "Independent"
        }
    }

    private fun regionPrefix(region: NewsRegion): String = when (region) {
        NewsRegion.USA -> "US"
        NewsRegion.UK -> "UK"
        NewsRegion.ROMANIA -> "RO"
        NewsRegion.AUSTRALIA -> "AU"
        NewsRegion.ASIA -> "Asia"
        NewsRegion.AFRICA -> "Africa"
        NewsRegion.INTERNATIONAL -> "Global"
        NewsRegion.SOUTH_AMERICA -> "South America"
        NewsRegion.ALL -> "Global"
    }
}

object DefaultNewspapers {
    val starterFeeds: List<NewspaperFeed> = FlipboardStyleNewspaperCatalog.feeds
}
