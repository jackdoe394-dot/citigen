package com.citigen.reader.news

/**
 * Removes exact, canonical-URL and near-duplicate syndicated stories.
 * Preserves the richest copy so summaries/images/authors are not lost.
 */
object NewsDuplicateDetector {
    private const val NEAR_DUPLICATE_THRESHOLD = 0.78

    fun dedupe(
        stories: List<DiscoveredNewsStory>,
        maxResults: Int = stories.size,
    ): List<DiscoveredNewsStory> {
        if (stories.size <= 1) return stories.take(maxResults)
        val capped = stories.take(1_200)
        val parent = IntArray(capped.size) { it }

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
        val byTitle = HashMap<String, Int>()
        val buckets = HashMap<String, MutableList<Int>>()

        capped.forEachIndexed { index, story ->
            val urlKey = NewsUrlNormalizer.key(story.url)
            if (urlKey.isNotBlank()) {
                val previous = byUrl.putIfAbsent(urlKey, index)
                if (previous != null) union(previous, index)
            }
            val titleKey = newsTitleKey(story.title)
            if (titleKey.isNotBlank()) {
                val previous = byTitle.putIfAbsent(titleKey, index)
                if (previous != null) union(previous, index)
                val toks = titleKey.split(' '); listOfNotNull(toks.firstOrNull(), toks.maxByOrNull { it.length }).distinct().forEach { t -> if (t.isNotBlank()) buckets.getOrPut(t) { mutableListOf() }.add(index) }
            }
        }

        // Only compare stories that share a first significant word. This keeps
        // dedupe linear in practice for the page sizes used by the app.
        buckets.values.forEach { indices ->
            if (indices.size > 120) return@forEach
            for (a in indices.indices) {
                for (b in a + 1 until indices.size) {
                    val first = capped[indices[a]]
                    val second = capped[indices[b]]
                    if (first.source.equals(second.source, ignoreCase = true) &&
                        first.publishedAt > 0 && second.publishedAt > 0 &&
                        kotlin.math.abs(first.publishedAt - second.publishedAt) > 86_400_000L
                    ) {
                        continue
                    }
                    if (areNearDuplicates(first.title, second.title)) {
                        union(indices[a], indices[b])
                    }
                }
            }
        }

        val groups = LinkedHashMap<Int, MutableList<DiscoveredNewsStory>>()
        capped.forEachIndexed { index, story ->
            groups.getOrPut(find(index)) { mutableListOf() }.add(story)
        }

        return groups.values.map { group ->
            val best = group.maxWith(compareBy<DiscoveredNewsStory> { it.summary.length }
                .thenBy { it.imageUrl != null }
                .thenBy { it.author != null }
                .thenBy { it.publishedAt }
                .thenBy { it.source.length })
            best.copy(
                id = best.id,
                duplicateCount = group.size,
                topics = group.flatMap { it.topics }.distinct().ifEmpty { listOf(best.topic) },
            )
        }.sortedByDescending { it.publishedAt }.take(maxResults)
    }

    private fun areNearDuplicates(first: String, second: String): Boolean {
        val aTokens = newsTokens(first).toSet()
        val bTokens = newsTokens(second).toSet()
        if (aTokens.isEmpty() || bTokens.isEmpty()) return false
        val intersection = aTokens.intersect(bTokens).size
        val unionSize = (aTokens + bTokens).size
        val jaccard = intersection.toFloat() / unionSize
        val aTrigrams = newsTrigrams(first)
        val bTrigrams = newsTrigrams(second)
        val trigram = if (aTrigrams.isEmpty() || bTrigrams.isEmpty()) 0f else {
            aTrigrams.intersect(bTrigrams).size.toFloat() /
                aTrigrams.union(bTrigrams).size
        }
        return jaccard >= NEAR_DUPLICATE_THRESHOLD ||
            trigram >= NEAR_DUPLICATE_THRESHOLD
    }
}
