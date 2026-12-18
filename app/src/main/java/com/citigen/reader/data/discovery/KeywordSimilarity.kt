package com.citigen.reader.data.discovery

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Lightweight TF-IDF cosine similarity, adapted from the hybrid keyword
 * scoring used by the Book-Recommendations project (MIT).
 *
 * No embedding model is bundled: on a phone, term weighting over the
 * candidate pool is cheap and still rewards titles, authors and subjects
 * that share meaningful words instead of generic ones.
 */
internal object KeywordSimilarity {
    private val STOP_WORDS = setOf(
        "the", "and", "of", "to", "in", "a", "an", "for", "on", "with", "by",
        "from", "at", "is", "it", "this", "that", "as", "be", "or", "his",
        "her", "their", "was", "were", "are", "not", "but", "book", "books",
        "novel", "fiction", "series", "volume", "edition", "story", "stories",
    )

    fun tokens(text: String): List<String> = text.lowercase()
        .split(NON_WORD)
        .filter { it.length >= 3 && it !in STOP_WORDS }

    /** One similarity per document, in the same order as [documents]. */
    fun scores(seed: String, documents: List<String>): List<Double> {
        if (documents.isEmpty()) return emptyList()
        val tokenized = documents.map(::tokens)
        val documentFrequency = HashMap<String, Int>()
        tokenized.forEach { tokens ->
            tokens.toSet().forEach { token ->
                documentFrequency[token] = (documentFrequency[token] ?: 0) + 1
            }
        }
        val count = tokenized.size.toDouble()
        fun vector(tokens: List<String>): Map<String, Double> {
            val termFrequency = tokens.groupingBy { it }.eachCount()
            return termFrequency.mapValues { (token, frequency) ->
                val tf = 1.0 + ln(frequency.toDouble())
                val df = documentFrequency[token] ?: 0
                val idf = ln((count + 1.0) / (df + 1.0)) + 1.0
                tf * idf
            }
        }

        val seedVector = vector(tokens(seed))
        val seedNorm = sqrt(seedVector.values.sumOf { it * it })
        if (seedNorm == 0.0) return List(documents.size) { 0.0 }
        return tokenized.map { tokens ->
            val docVector = vector(tokens)
            val norm = sqrt(docVector.values.sumOf { it * it })
            if (norm == 0.0) {
                0.0
            } else {
                seedVector.entries.sumOf { (token, weight) ->
                    weight * (docVector[token] ?: 0.0)
                } / (seedNorm * norm)
            }
        }
    }

    private val NON_WORD = Regex("[^a-z0-9]+")
}
