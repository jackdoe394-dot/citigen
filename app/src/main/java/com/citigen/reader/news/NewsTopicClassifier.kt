package com.citigen.reader.news

import java.util.Locale

data class NewsClassification(
    val primary: String,
    val topics: List<String>,
)

/**
 * Lightweight local topic classifier. It runs without an API key or model and
 * is intentionally transparent: custom topics are matched by their own words.
 */
object NewsTopicClassifier {
    private val KEYWORDS = linkedMapOf(
        "Technology" to listOf(
            "technology", "tech", "ai", "artificial intelligence", "software", "hardware",
            "phone", "smartphone", "chip", "semiconductor", "google", "apple", "microsoft",
            "meta", "android", "ios", "startup", "cyber", "security", "data", "robot",
        ),
        "Business" to listOf(
            "business", "economy", "market", "markets", "company", "companies",
            "trade", "oil price",
        ),
        "Finance" to listOf(
            "finance", "financial", "stock", "stocks", "bank", "banking", "profit",
            "revenue", "inflation", "investor", "investors", "crypto", "bitcoin",
            "nasdaq", "dow jones", "bond", "bonds",
        ),
        "Science" to listOf(
            "science", "scientist", "research", "study", "space", "nasa", "mars",
            "physics", "quantum", "astronomy", "planet", "telescope", "discovery",
        ),
        "Health" to listOf(
            "health", "medical", "medicine", "doctor", "hospital", "disease", "vaccine",
            "virus", "cancer", "mental health", "drug", "clinical", "wellness",
        ),
        "Sports" to listOf(
            "sport", "sports", "football", "soccer", "basketball", "baseball", "tennis",
            "cricket", "olympic", "championship", "league", "match", "tournament", "cup",
        ),
        "Politics" to listOf(
            "politics", "political", "government", "president", "minister", "parliament",
            "congress", "senate", "election", "vote", "policy", "law", "court", "diplomat",
        ),
        "Environment" to listOf(
            "climate", "environment", "weather", "storm", "flood", "wildfire", "earthquake",
            "pollution", "carbon", "emissions", "ocean", "forest", "wildlife", "renewable",
        ),
        "Culture" to listOf(
            "culture", "art", "music", "film", "movie", "book", "museum", "fashion",
            "concert", "festival", "celebrity", "theatre", "award", "gallery",
        ),
        "Education" to listOf(
            "education", "school", "university", "college", "student", "teacher", "exam",
            "campus", "learning", "research grant",
        ),
        "Travel" to listOf(
            "travel", "tourism", "airport", "airline", "flight", "hotel", "city guide",
            "visa", "passenger", "railway", "train",
        ),
    )

    fun classify(
        title: String,
        summary: String = "",
        source: String = "",
        customTopics: List<String> = emptyList(),
    ): NewsClassification {
        val haystack = "$title $summary $source".lowercase(Locale.ROOT)
        val matched = mutableListOf<String>()

        customTopics.forEach { topic ->
            val clean = topic.trim().lowercase(Locale.ROOT)
            val words = clean.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() && it.length >= 2 }
            if (clean.isNotBlank() && (
                    haystack.contains(clean) || words.any { containsNewsTerm(haystack, it) }
                )
            ) {
                matched += topic
            }
        }

        KEYWORDS.forEach { (topic, words) ->
            val score = words.sumOf { keyword ->
                when {
                    containsNewsTerm(haystack, keyword) -> if (keyword.contains(' ')) 3 else 2
                    else -> 0
                }
            }
            if (score >= 2) matched += topic
        }

        if (matched.isEmpty()) {
            val titleWords = newsTokens(title)
            if (titleWords.any { it in setOf("world", "global", "international", "country") }) {
                matched += "World"
            }
        }
        val topics = matched.distinct().take(4).ifEmpty { listOf("World") }
        return NewsClassification(topics.first(), topics)
    }
}
