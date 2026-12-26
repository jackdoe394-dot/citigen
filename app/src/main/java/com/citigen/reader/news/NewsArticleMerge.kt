package com.citigen.reader.news

/**
 * Cross-source merge for cached papers. It groups canonical URLs and lightly
 * edited syndicated headlines, keeps the richest copy and caps the cache.
 */
object NewsArticleMerge {
    fun merge(
        incoming: List<NewsArticleItem>,
        cached: List<NewsArticleItem>,
        maxResults: Int = 600,
    ): List<NewsArticleItem> {
        val candidates = (incoming + cached).take(2_000)
        if (candidates.isEmpty()) return emptyList()
        val parent = IntArray(candidates.size) { it }

        fun find(index: Int): Int {
            var root = index
            while (parent[root] != root) root = parent[root]
            var current = index
            while (parent[current] != current) {
                val next = parent[current]
                parent[current] = root
                current = next
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[maxOf(ra, rb)] = minOf(ra, rb)
        }

        val byUrl = HashMap<String, Int>()
        val byImage = HashMap<String, MutableList<Int>>()
        val byTitle = HashMap<String, MutableList<Int>>()
        val buckets = HashMap<String, MutableList<Int>>()
        candidates.forEachIndexed { index, article ->
            val urlKey = NewsUrlNormalizer.key(article.articleUrl)
            if (urlKey.isNotBlank()) {
                byUrl.putIfAbsent(urlKey, index)?.let { union(it, index) }
            }
            val ik = imageDedupeKey(article.imageUrl)
            if (ik.isNotBlank()) {
                val g = byImage.getOrPut(ik) { mutableListOf() }
                g.firstOrNull { canMergeByImage(candidates[it], article) }?.let { union(it, index) }
                g.add(index)
            }
            val titleKey = newsTitleKey(article.title)
            if (titleKey.isNotBlank()) {
                val exactTitles = byTitle.getOrPut(titleKey) { mutableListOf() }
                exactTitles.firstOrNull { canMergeByTitle(candidates[it], article) }
                    ?.let { union(it, index) }
                exactTitles.add(index)
                val toks = titleKey.split(' '); listOfNotNull(toks.firstOrNull(), toks.maxByOrNull { it.length }).distinct().forEach { t -> if (t.isNotBlank()) buckets.getOrPut(t) { mutableListOf() }.add(index) }
            }
        }

        buckets.values.forEach { indices ->
            if (indices.size > 100) return@forEach
            for (a in indices.indices) {
                for (b in a + 1 until indices.size) {
                    val first = candidates[indices[a]]
                    val second = candidates[indices[b]]
                    val firstTime = first.publishedAtEpochMs.takeIf { it > 0 }
                        ?: first.fetchedAtEpochMs
                    val secondTime = second.publishedAtEpochMs.takeIf { it > 0 }
                        ?: second.fetchedAtEpochMs
                    if (kotlin.math.abs(firstTime - secondTime) > 3 * 86_400_000L) continue
                    val same = first.newspaperId == second.newspaperId || NewsUrlNormalizer.host(first.articleUrl).let { h -> h.isNotBlank() && h.equals(NewsUrlNormalizer.host(second.articleUrl), true) }; if ((same && similar(first.title, second.title)) || (!same && kotlin.math.abs(firstTime - secondTime) <= 2 * 86_400_000L && similar(first.title, second.title))) union(indices[a], indices[b])
                }
            }
        }

        val groups = LinkedHashMap<Int, MutableList<NewsArticleItem>>()
        candidates.forEachIndexed { index, article ->
            groups.getOrPut(find(index)) { mutableListOf() }.add(article)
        }

        return groups.values.map { group ->
            val best = group.maxWith(
                compareBy<NewsArticleItem> { it.summary.length }
                    .thenBy { it.imageUrl != null }
                    .thenBy { !it.author.isNullOrBlank() }
                    .thenBy { it.publishedAtEpochMs > 0 }
                    .thenBy { it.autoTopics.size }
                    .thenBy { it.fetchedAtEpochMs }
            )
            best.copy(
                duplicateCount = group.size,
                autoTopics = (group.flatMap { it.autoTopics } + best.autoTopics)
                    .distinct()
                    .take(8),
                perspectiveTag = best.perspectiveTag.ifBlank {
                    group.firstNotNullOfOrNull { it.perspectiveTag.takeIf { tag -> tag.isNotBlank() } }
                        .orEmpty()
                },
            )
        }.let { ranked ->
            val allRanked = NewsFreshnessRanker.rankArticles(ranked)
            if (allRanked.size <= maxResults) return@let allRanked
            val perRegionFloor = (maxResults / NewsRegion.entries.size).coerceAtLeast(45)
            val protected = mutableListOf<NewsArticleItem>()
            val seenIds = HashSet<String>()
            NewsRegion.entries.filter { it != NewsRegion.ALL }.forEach { region ->
                allRanked.filter { it.region == region }.take(perRegionFloor).forEach { item ->
                    if (seenIds.add(item.id)) protected += item
                }
            }
            allRanked.forEach { item ->
                if (protected.size < maxResults && seenIds.add(item.id)) {
                    protected += item
                }
            }
            NewsFreshnessRanker.rankArticles(protected).take(maxResults)
        }
    }

    /** Exact headlines only merge when they are recent and plausibly the same story. */
    private fun canMergeByTitle(first: NewsArticleItem, second: NewsArticleItem): Boolean {
        val firstTime = first.publishedAtEpochMs.takeIf { it > 0 } ?: first.fetchedAtEpochMs
        val secondTime = second.publishedAtEpochMs.takeIf { it > 0 } ?: second.fetchedAtEpochMs
        if (kotlin.math.abs(firstTime - secondTime) > 3 * 86_400_000L) return false
        val sameSource = first.newspaperId == second.newspaperId ||
            NewsUrlNormalizer.host(first.articleUrl)
                .equals(NewsUrlNormalizer.host(second.articleUrl), ignoreCase = true)
        if (sameSource) return true
        val firstTokens = newsTokens("${first.title} ${first.summary}").toSet()
        val secondTokens = newsTokens("${second.title} ${second.summary}").toSet()
        if (firstTokens.isEmpty() || secondTokens.isEmpty()) return false
        val overlap = firstTokens.intersect(secondTokens).size.toFloat() /
            minOf(firstTokens.size, secondTokens.size)
        return overlap >= 0.55f
    }

    private fun imageDedupeKey(u: String?): String {
        val c = NewsUrlNormalizer.canonical(u).substringBefore('?').lowercase()
        return if (c.isBlank() || listOf("logo","default","placeholder","avatar","icon","favicon").any { c.contains(it) }) "" else c
    }
    private fun canMergeByImage(a: NewsArticleItem, b: NewsArticleItem): Boolean {
        val t1 = a.publishedAtEpochMs.takeIf { it > 0 } ?: a.fetchedAtEpochMs
        val t2 = b.publishedAtEpochMs.takeIf { it > 0 } ?: b.fetchedAtEpochMs
        if (kotlin.math.abs(t1 - t2) > 3 * 86_400_000L) return false
        val x = newsTokens("${a.title} ${a.summary}").toSet(); val y = newsTokens("${b.title} ${b.summary}").toSet()
        return x.isNotEmpty() && y.isNotEmpty() && x.intersect(y).size.toFloat() / minOf(x.size, y.size) >= 0.35f
    }
    private fun similar(first: String, second: String): Boolean {
        val a = newsTokens(first).toSet()
        val b = newsTokens(second).toSet()
        if (a.isEmpty() || b.isEmpty()) return false
        val jaccard = a.intersect(b).size.toFloat() / a.union(b).size
        val trigramsA = newsTrigrams(first)
        val trigramsB = newsTrigrams(second)
        val trigram = if (trigramsA.isEmpty() || trigramsB.isEmpty()) 0f else {
            trigramsA.intersect(trigramsB).size.toFloat() / trigramsA.union(trigramsB).size
        }
        return jaccard >= 0.8f || trigram >= 0.8f
    }
}
