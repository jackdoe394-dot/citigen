package com.citigen.reader.news

data class FlipboardMagazineSection(
    val topic: NewsTopicSpec,
    val articles: List<NewsArticleItem>,
)

object FlipboardMagazineGrouper {
    val magazineTopics: List<NewsTopicSpec> = NewsTopicSpec.defaultTopics

    /**
     * Groups cached papers by topic. A story can belong to its feed topic and
     * to any locally classified topic, so the same paper can appear in more
     * than one magazine section. Region/filter "All" still returns every
     * cached story because no paper is omitted from the union of sections.
     */
    fun groupByTopic(
        articles: List<NewsArticleItem>,
        region: NewsRegion = NewsRegion.ALL,
        query: String = "",
        newspaperId: String? = null,
        hideEmptySections: Boolean = false,
        topics: List<NewsTopicSpec> = magazineTopics,
    ): List<FlipboardMagazineSection> {
        val trimmedQuery = query.trim()
        val filtered = articles.filter { item ->
            val matchesRegion = region == NewsRegion.ALL || item.region == region
            val matchesNewspaper = newspaperId == null || item.newspaperId == newspaperId
            val matchesQuery = trimmedQuery.isEmpty() ||
                item.title.contains(trimmedQuery, ignoreCase = true) ||
                item.summary.contains(trimmedQuery, ignoreCase = true) ||
                item.newspaperName.contains(trimmedQuery, ignoreCase = true)
            matchesRegion && matchesNewspaper && matchesQuery
        }
        val orderedTopics = (topics + magazineTopics)
            .distinctBy { it.id }
            .filter { it.id != NewsTopicSpec.BUILTIN_ALL_ID }
        return orderedTopics
            .map { topic ->
                FlipboardMagazineSection(
                    topic = topic,
                    articles = filtered.filter { topic.matchesArticle(it) },
                )
            }
            .filter { section -> !hideEmptySections || section.articles.isNotEmpty() }
    }
}
