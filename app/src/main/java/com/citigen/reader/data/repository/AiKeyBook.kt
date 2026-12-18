package com.citigen.reader.data.repository

/**
 * Pure bookkeeping for per-provider AI keys.
 *
 * The API-key field always shows the active provider's key, and every edit is
 * mirrored into a map by provider name. Switching provider saves the current
 * key first and restores the target provider's key, so no key is deleted.
 */
internal object AiKeyBook {
    fun store(keys: Map<String, String>, provider: String, key: String): Map<String, String> =
        keys + (provider to key)

    /**
     * Saves [currentKey] under [from], then returns the updated map and the key
     * to show for [to] (empty when that provider has none yet).
     */
    fun switch(
        keys: Map<String, String>,
        from: String,
        currentKey: String,
        to: String,
    ): Pair<Map<String, String>, String> {
        val saved = store(keys, from, currentKey)
        return saved to saved[to].orEmpty()
    }
}
