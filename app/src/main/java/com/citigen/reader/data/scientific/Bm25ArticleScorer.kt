package com.citigen.reader.data.scientific

import java.util.Locale
import kotlin.math.ln

/**
 * Ranks merged results by how well they match the query. A very small BM25
 * implementation is enough here: the corpus is the current result page, not a
 * persistent index.
 */
object Bm25ArticleScorer {

    private const val K1 = 1.5
    private const val B = 0.75
    private const val WEIGHT_TITLE = 3.0
    private const val WEIGHT_META = 1.5
    private const val WEIGHT_ABSTRACT = 1.0
    private const val EXACT_PHRASE_BONUS = 4.0

    private val STOP_WORDS = setOf(
        "a", "an", "and", "are", "as", "at", "be", "by", "for", "from",
        "in", "is", "it", "of", "on", "or", "that", "the", "to", "with",
    )

    private data class WeightedDoc(
        val termFreqs: Map<String, Double>,
        val length: Double,
        val normalizedTitle: String,
    )

    fun scoreAll(articles: List<ScientificArticle>, query: String): Map<String, Double> {
        val queryTerms = tokenize(query).distinct()
        if (articles.isEmpty() || queryTerms.isEmpty()) return emptyMap()

        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
        val docs = articles.associate { it.id to buildWeightedDoc(it) }
        val docCount = docs.size.toDouble()
        val avgDocLen = docs.values.map { it.length }.average().coerceAtLeast(1.0)

        val df = queryTerms.associateWith { term ->
            docs.values.count { (it.termFreqs[term] ?: 0.0) > 0.0 }
        }
        val rawScores = HashMap<String, Double>(articles.size)
        var maxRaw = 0.0

        for ((id, doc) in docs) {
            var score = 0.0
            for (term in queryTerms) {
                val tf = doc.termFreqs[term] ?: 0.0
                if (tf <= 0.0) continue
                val termDf = df[term] ?: 0
                val idf = ln(1.0 + (docCount - termDf + 0.5) / (termDf + 0.5))
                score += idf * (
                    (tf * (K1 + 1.0)) /
                        (tf + K1 * (1.0 - B + B * (doc.length / avgDocLen)))
                    )
            }
            if (normalizedQuery.length >= 4 && doc.normalizedTitle.contains(normalizedQuery)) {
                score += EXACT_PHRASE_BONUS
            }
            rawScores[id] = score
            if (score > maxRaw) maxRaw = score
        }

        if (maxRaw <= 0.0) return emptyMap()
        return rawScores.mapValues { (_, raw) -> (raw / maxRaw) * 20.0 }
    }

    private fun buildWeightedDoc(article: ScientificArticle): WeightedDoc {
        val freqs = HashMap<String, Double>()
        fun addTokens(text: String?, weight: Double) {
            if (text.isNullOrBlank()) return
            for (token in tokenize(text)) {
                freqs[token] = (freqs[token] ?: 0.0) + weight
            }
        }
        addTokens(article.title, WEIGHT_TITLE)
        addTokens(article.authors.joinToString(" "), WEIGHT_META)
        addTokens(article.journal, WEIGHT_META)
        addTokens(article.collection, WEIGHT_META)
        addTokens(article.abstractText, WEIGHT_ABSTRACT)

        return WeightedDoc(
            termFreqs = freqs,
            length = freqs.values.sum().coerceAtLeast(1.0),
            normalizedTitle = article.title.trim().lowercase(Locale.ROOT)
                .replace(Regex("\\s+"), " "),
        )
    }

    private fun tokenize(text: String): List<String> = text
        .lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{Nd}]+"))
        .filter { it.length >= 2 && it !in STOP_WORDS }
}
