package com.citigen.reader.data.scientific

import java.text.Normalizer
import java.util.Locale

/**
 * Merges identical works across catalogs (DOI first, normalized title + year second),
 * applies post-merge PublicationWindow / PDF-only filters, and ranks via BM25 or recency.
 */
object ScientificArticleDeduper {
    private val sourcePriority: Map<ScientificSource, Int> = mapOf(
        ScientificSource.OPENALEX to 8,
        ScientificSource.OPENAIRE to 8,
        ScientificSource.CROSSREF to 7,
        ScientificSource.SEMANTIC_SCHOLAR to 7,
        ScientificSource.DOAJ to 7,
        ScientificSource.ELIFE to 7,
        ScientificSource.SCOPUS to 7,
        ScientificSource.LENS to 7,
        ScientificSource.CORE to 6,
        ScientificSource.EUROPE_PMC to 6,
        ScientificSource.HAL to 6,
        ScientificSource.OSTI to 6,
        ScientificSource.WORLD_BANK to 6,
        ScientificSource.PUBMED to 5,
        ScientificSource.ERIC to 5,
        ScientificSource.USGS to 5,
        ScientificSource.PSYARXIV to 5,
        ScientificSource.BIORXIV_MEDRXIV to 5,
        ScientificSource.NASA_ADS to 5,
        ScientificSource.ZENODO to 5,
        ScientificSource.ARXIV to 4,
        ScientificSource.DPLA to 4,
        ScientificSource.CLINICAL_TRIALS to 4,
        ScientificSource.FEDERAL_REGISTER to 4,
        ScientificSource.SMITHSONIAN to 4,
        ScientificSource.LIBRARY_OF_CONGRESS to 4,
        ScientificSource.TROVE to 4,
        ScientificSource.PUBCHEM to 3,
        ScientificSource.GBIF to 3,
        ScientificSource.CATALOGUE_OF_LIFE to 3,
        ScientificSource.SCHOLARPEDIA to 3,
        ScientificSource.CHRONICLING_AMERICA to 3,
        ScientificSource.GWOSC to 3,
        ScientificSource.OPEN_CONTEXT to 3,
        ScientificSource.TDAR to 3,
        ScientificSource.OPENEDITION to 2,
        ScientificSource.PLEIADES to 2,
        ScientificSource.PAPYRI to 2,
        ScientificSource.ORACC to 2,
        ScientificSource.CDLI to 2,
        ScientificSource.SEFARIA to 2,
        ScientificSource.CHINESE_TEXT to 2,
        ScientificSource.MET_MUSEUM to 2,
        ScientificSource.GUTENBERG to 2,
        ScientificSource.EUROPEANA to 1,
        ScientificSource.PRIMARY_SOURCES to 0,
        ScientificSource.WEB_SEARCH to 0,
    )

    internal fun priorityOf(source: ScientificSource): Int = sourcePriority[source] ?: 0

    fun dedupe(
        articles: List<ScientificArticle>,
        query: String = "",
        window: PublicationWindow = PublicationWindow.AnyTime,
        pdfOnly: Boolean = false,
        feedMode: FeedMode = FeedMode.BEST_MATCH,
    ): List<ScientificArticle> {
        val groups = LinkedHashMap<String, MutableList<ScientificArticle>>()
        for (article in articles) {
            val key = key(article) ?: continue
            groups.getOrPut(key) { mutableListOf() }.add(article)
        }
        var merged = groups.values.map(::merge)
        if (window.isActive) {
            merged = merged.filter { window.matchesYear(it.year) }
        }
        if (pdfOnly) {
            merged = merged.filter { !it.pdfUrl.isNullOrBlank() }
        }
        val relevanceScores = if (query.isNotBlank()) {
            Bm25ArticleScorer.scoreAll(merged, query)
        } else {
            emptyMap()
        }

        val comparator = when (feedMode) {
            FeedMode.MOST_CITED -> compareByDescending<ScientificArticle> {
                it.citationCount ?: -1
            }.thenByDescending {
                (relevanceScores[it.id] ?: 0.0) + score(it).toDouble()
            }.thenBy { it.title.lowercase(Locale.ROOT) }
            FeedMode.RECENT -> compareByDescending<ScientificArticle> {
                PublicationWindow.extractYear(it.year) ?: Int.MIN_VALUE
            }.thenByDescending {
                (relevanceScores[it.id] ?: 0.0) + score(it).toDouble()
            }.thenBy { it.title.lowercase(Locale.ROOT) }
            else -> compareByDescending<ScientificArticle> {
                (relevanceScores[it.id] ?: 0.0) + score(it).toDouble()
            }.thenBy { it.title.lowercase(Locale.ROOT) }
        }
        return merged.sortedWith(comparator)
    }

    private fun key(article: ScientificArticle): String? {
        normaliseDoi(article.doi)?.let { return "doi:$it" }
        val title = normaliseTitle(article.title)
        if (title.isNotBlank()) {
            val year = article.year?.trim().orEmpty()
            return if (year.length == 4) "title:$title|$year" else "title:$title"
        }
        return normaliseUrl(article.landingUrl ?: article.pdfUrl)?.let { "url:$it" }
    }

    private fun merge(group: List<ScientificArticle>): ScientificArticle {
        val primary = group.maxWith(compareBy<ScientificArticle>(::score).thenBy { it.title.length })
        val stableId = normaliseDoi(primary.doi)
            ?.let { "doi_" + it.replace(Regex("[^a-z0-9._-]"), "_") }
            ?: primary.id

        val mergedSources = buildList {
            addAll(primary.additionalSources)
            group.forEach { article ->
                if (article !== primary) {
                    add(article.source)
                    addAll(article.additionalSources)
                }
            }
        }.distinct().filter { it != primary.source && it != ScientificSource.ALL }

        return primary.copy(
            id = stableId.take(120),
            doi = primary.doi ?: group.firstNotNullOfOrNull { it.doi },
            pdfUrl = primary.pdfUrl ?: group.firstNotNullOfOrNull { it.pdfUrl },
            landingUrl = primary.landingUrl ?: group.firstNotNullOfOrNull { it.landingUrl },
            abstractText = (listOfNotNull(primary.abstractText) + group.mapNotNull { it.abstractText })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .maxByOrNull { it.length },
            year = primary.year ?: group.firstNotNullOfOrNull { it.year },
            authors = primary.authors.ifEmpty {
                group.firstNotNullOfOrNull { it.authors.takeIf { list -> list.isNotEmpty() } }.orEmpty()
            },
            journal = primary.journal ?: group.firstNotNullOfOrNull { it.journal },
            additionalSources = mergedSources,
            citationCount = group.mapNotNull { it.citationCount }.maxOrNull(),
        )
    }

    private fun score(article: ScientificArticle): Int =
        (if (article.pdfUrl.isNullOrBlank()) 0 else 6) +
            (if (article.doi.isNullOrBlank()) 0 else 4) +
            article.authors.size.coerceAtMost(4) +
            (if (article.abstractText.isNullOrBlank()) 0 else 1) +
            (if (article.journal.isNullOrBlank()) 0 else 1) +
            (sourcePriority[article.source] ?: 0)

    private fun normaliseDoi(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return trimmed
            .removePrefix("https://doi.org/")
            .removePrefix("http://doi.org/")
            .removePrefix("doi:")
            .removePrefix("urn:doi:")
            .trim('/')
            .lowercase(Locale.ROOT)
            .takeIf { it.contains('/') }
    }

    private fun normaliseTitle(value: String): String {
        val withoutMarks = Normalizer.normalize(value, Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}"), "")
        return withoutMarks.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("^(the|a|an)\\s+"), "")
            .replace(Regex("\\s+"), " ")
    }

    private fun normaliseUrl(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return trimmed
            .substringAfter("://", trimmed)
            .removePrefix("www.")
            .substringBefore('?')
            .substringBefore('#')
            .trimEnd('/')
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() }
    }
}
