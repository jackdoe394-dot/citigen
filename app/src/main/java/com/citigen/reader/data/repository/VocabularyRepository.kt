package com.citigen.reader.data.repository

import com.citigen.reader.data.db.VocabularyDao
import com.citigen.reader.data.model.VocabularyOccurrence
import com.citigen.reader.data.model.VocabularyReview
import com.citigen.reader.data.model.VocabularyStats
import com.citigen.reader.data.model.VocabularyWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.pow

enum class Recall { AGAIN, HARD, GOOD, EASY }

/** Word collection, spaced review, and portable import/export. */
class VocabularyRepository(private val dao: VocabularyDao) {
    val words: Flow<List<VocabularyWord>> = dao.observeWords()
    val occurrences: Flow<List<VocabularyOccurrence>> = dao.observeOccurrences()
    val reviews: Flow<List<VocabularyReview>> = dao.observeReviews()

    val stats: Flow<VocabularyStats> = combine(words, reviews) { wordList, reviewList ->
        val startOfDay = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        VocabularyStats(
            total = wordList.size,
            newWords = wordList.count { it.repetitions == 0 },
            learning = wordList.count { it.repetitions > 0 && it.streak < 6 },
            learned = wordList.count { it.streak >= 6 },
            due = wordList.count { it.dueAt <= System.currentTimeMillis() },
            reviewsToday = reviewList.count { it.reviewedAt >= startOfDay },
        )
    }

    /** True when this word is already in the vocabulary (any language when none is given). */
    suspend fun isSaved(rawWord: String, language: String? = null): Boolean = withContext(Dispatchers.IO) {
        val normalized = normalizeWord(rawWord, language) ?: return@withContext false
        if (language != null && dao.findWord(normalized, vocabularyLanguage(language)) != null) {
            return@withContext true
        }
        dao.allWordsSnapshot().any { word ->
            word.normalized == normalized || word.word.equals(rawWord.trim(), ignoreCase = true)
        }
    }

    suspend fun collect(
        rawWord: String,
        definition: String?,
        language: String?,
        translationLanguage: String?,
        bookId: String?,
        bookTitle: String?,
        locator: String?,
        sentence: String?,
        now: Long = System.currentTimeMillis(),
        existingOnly: Boolean = false,
    ): VocabularyWord? = withContext(Dispatchers.IO) {
        val word = normalizeWord(rawWord, language) ?: return@withContext null
        val lang = vocabularyLanguage(language)
        var existing = dao.findWord(word, lang)
        if (existing == null && existingOnly) return@withContext null
        if (existing == null) {
            val id = dao.upsertWord(
                VocabularyWord(
                    word = word,
                    normalized = word,
                    language = lang,
                    definition = definition?.take(24_000)?.trim()?.takeIf { it.isNotBlank() },
                    translationLanguage = translationLanguage,
                    contextSentence = sentence?.take(4_000),
                    bookId = bookId,
                    locator = locator,
                    addedAt = now,
                    dueAt = now,
                    searchText = searchText(word, definition, null, sentence),
                ),
            )
            existing = dao.word(id)
        } else {
            val enriched = enrich(existing, definition, translationLanguage)
            val saved = enriched.copy(
                contextSentence = enriched.contextSentence ?: sentence?.take(4_000),
                searchText = searchText(enriched.word, enriched.definition, enriched.notes, sentence),
            )
            dao.upsertWord(saved)
            existing = saved
        }

        val target = existing ?: return@withContext null
        val occurrenceKey = "$bookId|${locator.orEmpty()}|${sentence.orEmpty().take(120)}"
        val occurrence = dao.occurrence(target.id, occurrenceKey)
        if (occurrence == null) {
            dao.upsertOccurrence(
                VocabularyOccurrence(
                    wordId = target.id,
                    bookId = bookId.orEmpty(),
                    bookTitle = bookTitle.orEmpty(),
                    locationKey = locator.orEmpty(),
                    locator = locator,
                    sentence = sentence?.take(4_000),
                    lastSeenAt = now,
                    occurrenceKey = occurrenceKey,
                ),
            )
        } else {
            dao.recordEncounter(occurrence.id, now, sentence?.take(4_000))
        }
        target
    }

    suspend fun review(wordId: Long, rating: Recall, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            val word = dao.word(wordId) ?: return@withContext false
            if (word.dueAt > now) return@withContext false
            val nextStreak = when (rating) {
                Recall.AGAIN -> 0
                Recall.HARD -> word.streak.coerceAtMost(14)
                Recall.GOOD -> (word.streak.coerceAtMost(13) + 1)
                Recall.EASY -> (word.streak.coerceAtMost(12) + 2)
            }
            val interval = when (rating) {
                Recall.AGAIN -> 5
                Recall.HARD -> maxOf(10, intervalFor(nextStreak) / 2)
                else -> intervalFor(nextStreak)
            }
            val due = now + interval * 60_000L
            dao.upsertWord(
                word.copy(
                    dueAt = due,
                    reviewedAt = now,
                    streak = nextStreak,
                    intervalMinutes = interval,
                    repetitions = word.repetitions + 1,
                ),
            )
            dao.upsertReview(
                VocabularyReview(
                    wordId = word.id,
                    rating = rating.name,
                    reviewedAt = now,
                    intervalMinutes = interval,
                    dueAt = due,
                    firstReview = word.repetitions == 0,
                ),
            )
            true
        }

    suspend fun setNotes(wordId: Long, notes: String) = withContext(Dispatchers.IO) {
        dao.word(wordId)?.let { word ->
            val next = word.copy(notes = notes.take(12_000))
            dao.upsertWord(next.copy(searchText = searchText(next.word, next.definition, next.notes, null)))
        }
    }

    suspend fun setDefinition(wordId: Long, definition: String) = withContext(Dispatchers.IO) {
        dao.word(wordId)?.let { word ->
            val next = word.copy(definition = definition.take(24_000), definitionEdited = true)
            dao.upsertWord(next.copy(searchText = searchText(next.word, next.definition, next.notes, null)))
        }
    }

    suspend fun editSentence(occurrenceId: Long, sentence: String) = withContext(Dispatchers.IO) {
        dao.editSentence(occurrenceId, sentence.take(4_000))
    }

    suspend fun remove(wordId: Long) = withContext(Dispatchers.IO) {
        dao.word(wordId)?.let { word -> dao.deleteWordCascade(word) }
    }

    suspend fun exportCsv(): String = withContext(Dispatchers.IO) {
        val wordList = dao.allWordsSnapshot()
        val occurrenceList = dao.allOccurrencesSnapshot()
        buildString {
            append("#separator:comma\n#html:false\n#columns:word,definition,sentence,book,language\n")
            wordList.forEach { word ->
                val occurrence = occurrenceList.firstOrNull { it.wordId == word.id }
                listOf(
                    word.word,
                    word.definition.orEmpty(),
                    occurrence?.sentence.orEmpty(),
                    occurrence?.bookTitle.orEmpty(),
                    word.language,
                ).joinToString(",") { csv(it) }.let { append(it).append("\r\n") }
            }
        }
    }

    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val wordList = dao.allWordsSnapshot()
        val occurrenceList = dao.allOccurrencesSnapshot()
        val reviewList = dao.allReviewsSnapshot()
        JSONObject().apply {
            put("version", 1)
            put(
                "words",
                JSONArray().also { array ->
                    wordList.forEach { word ->
                        array.put(
                            JSONObject().apply {
                                put("word", word.word)
                                put("normalized", word.normalized)
                                put("language", word.language)
                                putNullable("definition", word.definition)
                                putNullable("translationLanguage", word.translationLanguage)
                                put("notes", word.notes)
                                put("addedAt", word.addedAt)
                                put("dueAt", word.dueAt)
                                putNullable("reviewedAt", word.reviewedAt)
                                put("streak", word.streak)
                                put("intervalMinutes", word.intervalMinutes)
                                put("repetitions", word.repetitions)
                                put("definitionEdited", word.definitionEdited)
                                put(
                                    "occurrences",
                                    JSONArray().also { occArray ->
                                        occurrenceList.filter { it.wordId == word.id }.forEach { occ ->
                                            occArray.put(
                                                JSONObject().apply {
                                                    put("bookId", occ.bookId)
                                                    put("bookTitle", occ.bookTitle)
                                                    put("locationKey", occ.locationKey)
                                                    putNullable("locator", occ.locator)
                                                    putNullable("sentence", occ.sentence)
                                                    put("lastSeenAt", occ.lastSeenAt)
                                                    put("encounters", occ.encounters)
                                                    put("occurrenceKey", occ.occurrenceKey)
                                                },
                                            )
                                        }
                                    },
                                )
                                put(
                                    "reviews",
                                    JSONArray().also { reviewArray ->
                                        reviewList.filter { it.wordId == word.id }.forEach { review ->
                                            reviewArray.put(
                                                JSONObject().apply {
                                                    put("rating", review.rating)
                                                    put("reviewedAt", review.reviewedAt)
                                                    put("intervalMinutes", review.intervalMinutes)
                                                    put("dueAt", review.dueAt)
                                                    put("firstReview", review.firstReview)
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }.toString(2)
    }

    suspend fun importJson(text: String): Int = withContext(Dispatchers.IO) {
        val root = JSONObject(text)
        val array = root.optJSONArray("words") ?: return@withContext 0
        var imported = 0
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val raw = item.optString("word")
            val lang = item.optString("language", "en")
            val normalized = normalizeWord(raw, lang) ?: continue
            val word = VocabularyWord(
                word = normalized,
                normalized = normalized,
                language = vocabularyLanguage(lang),
                definition = item.optString("definition").take(24_000).takeIf { it.isNotBlank() },
                translationLanguage = item.optString("translationLanguage").takeIf { it.isNotBlank() },
                notes = item.optString("notes").take(12_000),
                addedAt = item.optLong("addedAt", System.currentTimeMillis()),
                dueAt = item.optLong("dueAt", System.currentTimeMillis()),
                reviewedAt = item.optLong("reviewedAt", 0).takeIf { it > 0 },
                streak = item.optInt("streak").coerceIn(0, 14),
                intervalMinutes = item.optInt("intervalMinutes").coerceIn(0, 2_764_800),
                repetitions = item.optInt("repetitions").coerceAtLeast(0),
                definitionEdited = item.optBoolean("definitionEdited"),
            ).let { it.copy(searchText = searchText(it.word, it.definition, it.notes, null)) }
            val id = dao.upsertWord(word)
            item.optJSONArray("occurrences").orEmpty().forEach { occ ->
                dao.upsertOccurrence(
                    VocabularyOccurrence(
                        wordId = id,
                        bookId = occ.optString("bookId"),
                        bookTitle = occ.optString("bookTitle").take(4_000),
                        locationKey = occ.optString("locationKey").take(32_000),
                        locator = occ.optString("locator").take(32_000).takeIf { it.isNotBlank() },
                        sentence = occ.optString("sentence").take(4_000).takeIf { it.isNotBlank() },
                        lastSeenAt = occ.optLong("lastSeenAt", System.currentTimeMillis()),
                        encounters = occ.optInt("encounters", 1).coerceAtLeast(1),
                        occurrenceKey = occ.optString("occurrenceKey").take(128)
                            .ifBlank { "${occ.optString("bookId")}|${occ.optString("locationKey")}" },
                    ),
                )
            }
            item.optJSONArray("reviews").orEmpty().forEach { review ->
                dao.upsertReview(
                    VocabularyReview(
                        wordId = id,
                        rating = review.optString("rating").ifBlank { "GOOD" },
                        reviewedAt = review.optLong("reviewedAt", System.currentTimeMillis()),
                        intervalMinutes = review.optInt("intervalMinutes").coerceAtLeast(0),
                        dueAt = review.optLong("dueAt", System.currentTimeMillis()),
                        firstReview = review.optBoolean("firstReview"),
                    ),
                )
            }
            imported++
        }
        imported
    }

    companion object {
        const val MAX_WORD_LENGTH = 120

        fun vocabularyLanguage(tag: String?): String =
            runCatching { Locale.forLanguageTag(tag.orEmpty()).stripExtensions().toLanguageTag() }
                .getOrDefault(tag.orEmpty()).lowercase(Locale.ROOT)

        fun normalizeWord(text: String, language: String?): String? {
            val raw = text.trim()
            if (raw.isEmpty() || raw.length > MAX_WORD_LENGTH) return null
            val cleaned = raw.replace('’', '\'').replace(Regex("\\s+"), " ")
            if (!cleaned.any { it.isLetterOrDigit() }) return null
            val locale = runCatching { Locale.forLanguageTag(vocabularyLanguage(language)) }
                .getOrDefault(Locale.ROOT)
            return cleaned.lowercase(locale)
        }

        fun sentenceAround(before: String, word: String, after: String, language: String?): String {
            val iterator = BreakIterator.getSentenceInstance(
                runCatching { Locale.forLanguageTag(vocabularyLanguage(language)) }.getOrDefault(Locale.ROOT),
            )
            val text = "${before.takeLast(1000)}$word${after.take(1000)}"
            iterator.setText(text)
            val anchor = before.length.coerceIn(0, text.length)
            val start = iterator.preceding(anchor).takeIf { it != BreakIterator.DONE } ?: 0
            val end = iterator.following(anchor).takeIf { it != BreakIterator.DONE } ?: text.length
            return text.substring(start, end).trim().take(4_000)
        }

        fun intervalFor(streak: Int): Int = when (streak) {
            1 -> 30
            2 -> 12 * 60
            3 -> 24 * 60
            4 -> 2 * 24 * 60
            5 -> 4 * 24 * 60
            6 -> 7 * 24 * 60
            7 -> 15 * 24 * 60
            else -> (30 * 24 * 60 * 2.0.pow((streak - 8).coerceIn(0, 6))).toInt()
        }

        private fun searchText(word: String, definition: String?, notes: String?, sentence: String?): String =
            listOf(word, definition.orEmpty(), notes.orEmpty(), sentence.orEmpty())
                .joinToString("\n").lowercase(Locale.ROOT)

        private fun enrich(
            existing: VocabularyWord,
            definition: String?,
            translationLanguage: String?,
        ): VocabularyWord {
            if (existing.definitionEdited || definition.isNullOrBlank()) return existing
            if (existing.translationLanguage != null && existing.translationLanguage != translationLanguage &&
                existing.definition != null
            ) {
                return existing.copy(translationLanguage = translationLanguage, definition = definition.take(24_000))
            }
            val lines = (existing.definition.orEmpty().lineSequence() + definition.lineSequence())
                .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(50).joinToString("\n")
            return existing.copy(
                definition = lines.take(24_000),
                translationLanguage = translationLanguage ?: existing.translationLanguage,
            )
        }

        private fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""

        private fun JSONObject.putNullable(key: String, value: Any?) {
            if (value == null) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONArray?.orEmpty(): List<JSONObject> = this?.let { array ->
            (0 until array.length()).mapNotNull { index -> runCatching { array.getJSONObject(index) }.getOrNull() }
        }.orEmpty()
    }
}
