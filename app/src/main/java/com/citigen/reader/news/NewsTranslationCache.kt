package com.citigen.reader.news

import android.util.LruCache

/**
 * Small in-memory cache for article translations.
 *
 * Switching between the article and the translation panel, or revisiting the
 * same article in one session, used to re-run the full translation. Entries are
 * keyed by article URL, languages and a hash of the body text.
 */
object NewsTranslationCache {
    private val cache = LruCache<String, String>(40)

    fun key(articleUrl: String, source: String, target: String, text: String): String =
        "$articleUrl|$source|$target|${text.hashCode()}"

    fun get(key: String): String? = cache.get(key)

    fun put(key: String, translation: String) {
        if (translation.isNotBlank()) cache.put(key, translation)
    }

    fun clear() = cache.evictAll()
}
