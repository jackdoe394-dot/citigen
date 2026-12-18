package com.citigen.reader.data.discovery

import com.citigen.reader.CitigenApp
import org.json.JSONObject

/**
 * Curated genre/era/detail tags from the FOLIO project (MIT).
 *
 * The bundled `folio_books.json` is a small, hand-tagged fiction catalog. Its
 * tags are used only as extra similarity signals for a seed book that is
 * already in the catalog: they never replace real catalog metadata, and no
 * book is downloaded from FOLIO.
 */
object FolioTags {
    private const val ASSET = "folio_books.json"
    private const val MAX_TAGS = 8

    @Volatile
    private var index: Index? = null

    fun tagsFor(title: String, author: String?): List<String> {
        val loaded = index ?: load() ?: return emptyList()
        return loaded.tagsFor(title, author)
    }

    private fun load(): Index? {
        index?.let { return it }
        synchronized(this) {
            index?.let { return it }
            val context = CitigenApp.instanceOrNull()?.applicationContext ?: return null
            val parsed = runCatching {
                val text = context.assets.open(ASSET).bufferedReader().use { it.readText() }
                Index.from(JSONObject(text))
            }.getOrNull() ?: return null
            index = parsed
            return parsed
        }
    }

    private class Index(
        /** Normalised title to its known authors. */
        private val authorsByTitle: Map<String, List<String>>,
        /** Tag to the exact titles tagged with it. */
        private val titlesByTag: Map<String, List<String>>,
    ) {
        fun tagsFor(title: String, author: String?): List<String> {
            val key = DiscoveryText.titleKey(title)
            if (key.isBlank()) return emptyList()
            val authors = authorsByTitle[key] ?: return emptyList()
            if (author != null && author.isNotBlank() &&
                authors.none { DiscoveryText.sameAuthor(it, author) }
            ) {
                return emptyList()
            }
            return titlesByTag.asSequence()
                .filter { (_, titles) -> titles.any { it == key } }
                .map { it.key }
                .take(MAX_TAGS)
                .toList()
        }

        companion object {
            fun from(root: JSONObject): Index {
                val books = root.optJSONObject("books") ?: JSONObject()
                val authors = mutableMapOf<String, MutableList<String>>()
                books.keys().forEach { title ->
                    val key = DiscoveryText.titleKey(title)
                    if (key.isBlank()) return@forEach
                    val author = books.optJSONObject(title)
                        ?.optString("author")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                    if (author != null) {
                        authors.getOrPut(key) { mutableListOf() }.add(author)
                    } else {
                        authors.getOrPut(key) { mutableListOf() }
                    }
                }
                val tags = mutableMapOf<String, MutableList<String>>()
                listOf("genre", "era", "detail").forEach { group ->
                    val values = root.optJSONObject(group) ?: return@forEach
                    values.keys().forEach { tag ->
                        val titles = values.optJSONArray(tag) ?: return@forEach
                        val keys = (0 until titles.length()).mapNotNull { position ->
                            titles.optString(position)
                                .takeIf { it.isNotBlank() }
                                ?.let(DiscoveryText::titleKey)
                                ?.takeIf { it.isNotBlank() }
                        }
                        if (keys.isNotEmpty()) {
                            tags.getOrPut(tag) { mutableListOf() }.addAll(keys)
                        }
                    }
                }
                return Index(authors, tags)
            }
        }
    }
}
