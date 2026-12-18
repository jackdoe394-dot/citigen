package com.citigen.reader.data.repository

import com.citigen.reader.data.model.DictionaryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Wiktionary-backed dictionary with a local cache and a saved-word list.
 *
 * The previous build used dictionaryapi.dev and only stored a flattened string.
 * It is still kept as a fallback for English when a Wiktionary edition is
 * unreachable, so existing lookup flows keep working on poor connections.
 */
class DictionaryRepository(
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository? = null,
) {
    private val client = WiktionaryClient()
    private val cache = object : LinkedHashMap<String, DefinitionOutcome>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DefinitionOutcome>?): Boolean = size > 64
    }

    suspend fun define(
        rawWord: String,
        bookLanguage: String? = null,
        targetLanguage: String? = null,
        forceRefresh: Boolean = false,
        baseUrlOverride: String? = null,
    ): DefinitionOutcome = withContext(Dispatchers.IO) {
        val word = DefinitionQuery.clean(rawWord)
        if (word.isEmpty()) return@withContext DefinitionOutcome.NotFound
        val settings = settingsRepository?.settings?.value
        val base = baseUrlOverride?.takeIf { it.isNotBlank() }
            ?: settings?.dictionary?.baseUrl?.takeIf { it.isNotBlank() }
            ?: DictionaryUrl.DEFAULT_BASE_URL
        val alt = settings?.dictionary?.altLanguage?.takeIf { it != "none" }
        val target = targetLanguage ?: alt ?: settings?.ai?.targetLanguage
        val languages = WiktionaryEditions.languagesFor(bookLanguage)
        val key = listOf(base, word, languages.joinToString(), target.orEmpty()).joinToString("|")

        if (!forceRefresh) {
            val cached = synchronized(cache) { cache[key] }
            if (cached != null) return@withContext cached
        }

        val outcome = client.define(base, word, languages, target)
        val final = if (outcome is DefinitionOutcome.NotFound && languages.contains("en")) {
            when (val fallback = legacyLookup(word)) {
                is DefinitionOutcome.Found -> fallback
                else -> outcome
            }
        } else {
            outcome
        }
        synchronized(cache) { cache[key] = final }
        final
    }

    suspend fun lookup(rawWord: String, bookId: String? = null): Result<DictionaryEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val word = DefinitionQuery.clean(rawWord)
                require(word.isNotBlank()) { "Enter a word to look up." }
                when (val outcome = define(word)) {
                    is DefinitionOutcome.Found -> save(
                        word = outcome.result.word,
                        definition = flatten(outcome.result),
                        phonetic = null,
                        bookId = bookId,
                    )
                    DefinitionOutcome.NotFound -> error("No definition was found for \"$word\".")
                    is DefinitionOutcome.Failed -> error("${outcome.message} (${outcome.host})")
                }
            }
        }

    suspend fun addManual(
        word: String,
        definition: String,
        bookId: String? = null,
    ): Result<DictionaryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            require(word.isNotBlank()) { "Enter a word." }
            require(definition.isNotBlank()) { "Enter a definition." }
            save(word.trim(), definition.trim(), null, bookId)
        }
    }

    suspend fun deleteEntry(entry: DictionaryEntry) = withContext(Dispatchers.IO) {
        libraryRepository.deleteDictionaryEntry(entry)
    }

    suspend fun invalidate(rawWord: String) = withContext(Dispatchers.IO) {
        synchronized(cache) { cache.keys.removeAll { it.contains("|$rawWord|") } }
    }

    fun flatten(result: DefinitionResult): String = buildString {
        result.senses.forEach { sense ->
            if (isNotEmpty()) append('\n')
            append(sense.partOfSpeech.replaceFirstChar { it.uppercase() }).append(": ")
            append(sense.definitions.joinToString(" • "))
        }
        if (result.translations.isNotEmpty()) {
            append("\nTranslations: ")
            append(result.translations.joinToString("; ") { group ->
                "${group.language}: ${group.terms.joinToString(", ")}"
            })
        }
    }

    private suspend fun save(
        word: String,
        definition: String,
        phonetic: String?,
        bookId: String?,
    ): DictionaryEntry {
        val existing = libraryRepository.dictionaryEntry(word)
        val entry = DictionaryEntry(
            id = existing?.id ?: 0,
            word = word,
            definition = definition,
            phonetic = phonetic ?: existing?.phonetic,
            bookId = bookId ?: existing?.bookId,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )
        libraryRepository.addDictionaryEntry(entry)
        return entry
    }

    private fun legacyLookup(word: String): DefinitionOutcome = runCatching {
        val request = URL(
            "https://api.dictionaryapi.dev/api/v2/entries/en/" + URLEncoder.encode(word, "UTF-8"),
        ).openConnection() as HttpURLConnection
        request.connectTimeout = 10_000
        request.readTimeout = 15_000
        try {
            if (request.responseCode != HttpURLConnection.HTTP_OK) return DefinitionOutcome.NotFound
            val body = request.inputStream.bufferedReader().use { it.readText() }
            val array = JSONArray(body)
            val first = array.optJSONObject(0) ?: return DefinitionOutcome.NotFound
            val senses = mutableListOf<DictionarySense>()
            val meanings = first.optJSONArray("meanings")
            if (meanings != null) {
                for (i in 0 until meanings.length()) {
                    val meaning = meanings.optJSONObject(i) ?: continue
                    val pos = meaning.optString("partOfSpeech").ifBlank { "entry" }
                    val defs = mutableListOf<String>()
                    val definitions = meaning.optJSONArray("definitions") ?: continue
                    for (j in 0 until definitions.length()) {
                        val def = definitions.optJSONObject(j)?.optString("definition").orEmpty()
                        if (def.isNotBlank()) defs += def
                        if (defs.size >= 4) break
                    }
                    if (defs.isNotEmpty()) senses += DictionarySense(pos, defs, "en")
                    if (senses.size >= 4) break
                }
            }
            if (senses.isEmpty()) DefinitionOutcome.NotFound
            else DefinitionOutcome.Found(
                DefinitionResult(
                    word = first.optString("word", word),
                    senses = senses,
                    translations = emptyList(),
                    entryUrl = DictionaryUrl.entryPage(DictionaryUrl.DEFAULT_BASE_URL, word),
                    baseUrl = DictionaryUrl.DEFAULT_BASE_URL,
                    sourceLanguage = "en",
                ),
            )
        } finally {
            request.disconnect()
        }
    }.getOrDefault(DefinitionOutcome.NotFound)
}
