package com.citigen.reader.data.scientific

/** Bounded in-memory LRU + TTL cache so toggling sort or PDF-only filters does not re-hit APIs. */
object ScientificSearchCache {
    private const val MAX_ENTRIES = 24
    private const val DEFAULT_TTL_MS = 10 * 60_000L

    private data class Entry(val savedAtMs: Long, val articles: List<ScientificArticle>)

    private val map = object : LinkedHashMap<String, Entry>(MAX_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: String, ttlMs: Long = DEFAULT_TTL_MS, nowMs: Long = System.currentTimeMillis()): List<ScientificArticle>? {
        val entry = map[key] ?: return null
        if (nowMs - entry.savedAtMs > ttlMs) {
            map.remove(key)
            return null
        }
        return entry.articles
    }

    @Synchronized
    fun put(key: String, articles: List<ScientificArticle>, nowMs: Long = System.currentTimeMillis()) {
        if (articles.isEmpty()) return
        map[key] = Entry(nowMs, articles)
    }

    @Synchronized
    fun clear() = map.clear()

    fun buildKey(
        query: String,
        preset: SubjectPreset,
        window: PublicationWindow,
        expandAll: Boolean,
        searchType: ScientificSearchType,
    ): String = listOf(
        query.trim().lowercase(),
        preset.name,
        window.label(),
        expandAll.toString(),
        searchType.name,
    ).joinToString("|")
}
