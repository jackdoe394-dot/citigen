package com.citigen.reader.data.discovery

import com.citigen.reader.data.db.DiscoveryDao
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookSubject
import com.citigen.reader.data.model.Recommendation
import com.citigen.reader.data.publicbooks.PublicBookDownloader
import com.citigen.reader.data.publicbooks.PublicBookQuery
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.publicbooks.PublicBookResult
import com.citigen.reader.data.publicbooks.PublicBookSource
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.routingConfigFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Catalog suggestions for one book, plus any source that could not answer. */
data class SimilarBooksResult(
    val seedTitle: String,
    val recommendations: List<Recommendation>,
    val sourceErrors: List<String> = emptyList(),
    /** Catalog records the sources actually returned, before matching. */
    val worksSeen: Int = 0,
)

/**
 * Finds books similar to one library book and imports a chosen free copy.
 *
 * Results are returned to the AI screen directly; there is no separate
 * Discover destination and no recommendation cache. Subject metadata is
 * cached per book so the next search is cheaper.
 */
class DiscoveryRepository(
    private val dao: DiscoveryDao,
    private val catalogs: DiscoveryCatalogs,
    private val publicBooks: PublicBookRepository,
    private val downloader: PublicBookDownloader,
    private val settingsRepository: SettingsRepository,
) {
    private val engine = RecommendationEngine(catalogs)

    /**
     * Runs one search for [bookId]. The given book is always the seed, even
     * when another shelf book is more recently read.
     */
    suspend fun similarBooks(
        bookId: String,
        books: List<Book>,
        engagementByBook: Map<String, Int> = emptyMap(),
        onProgress: suspend (String) -> Unit = {},
    ): Result<SimilarBooksResult> = runCatching {
        val seed = books.firstOrNull { it.id == bookId }
            ?: error("This book is no longer in your library.")
        val subjectsByBook = dao.allSubjects().groupBy { it.bookId }
        val googleBooksApiKey = settingsRepository.settings.value.scientific.googleBooksApiKey
        val outcome = withContext(Dispatchers.IO) {
            engine.generate(
                books = books,
                subjectsByBook = subjectsByBook,
                maxSeeds = 1,
                maxRecommendations = 24,
                engagementByBook = engagementByBook,
                preferredBookId = bookId,
                googleBooksApiKey = googleBooksApiKey,
                onProgress = onProgress,
                onSeedResolved = { context -> cacheSubjects(context) },
            )
        }
        val ranked = if (canRankWithAi()) {
            rankWithAi(outcome.recommendations).orEmpty().ifEmpty { outcome.recommendations }
        } else {
            outcome.recommendations
        }
        val ready = ranked.mapIndexed { index, recommendation ->
            if (index < BULK_FREE_COPY_LIMIT && recommendation.downloadUrl == null) {
                runCatching { resolveFreeCopy(recommendation, thorough = false) }
                    .getOrNull() ?: recommendation
            } else {
                recommendation
            }
        }
        SimilarBooksResult(
            seedTitle = seed.title,
            recommendations = ready,
            sourceErrors = outcome.sourceErrors,
            worksSeen = outcome.worksSeen,
        )
    }

    suspend fun downloadRecommendation(
        recommendation: Recommendation,
        libraryRepository: LibraryRepository,
        onProgress: (Float) -> Unit,
    ): Result<Book> = runCatching {
        val ready = if (recommendation.downloadUrl == null) {
            resolveFreeCopy(recommendation, thorough = true)
                ?: error("No free copy was found in the public catalogs.")
        } else {
            recommendation
        }
        val url = ready.downloadUrl ?: error("No download link.")
        val extension = ready.downloadFormat?.lowercase() ?: "epub"
        val base = listOf(ready.title, ready.author.orEmpty())
            .filter { it.isNotBlank() && !it.equals("Unknown author", ignoreCase = true) }
            .joinToString(" - ")
            .replace(Regex("[^A-Za-z0-9 ._-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifBlank { "book" }
        downloader.downloadAndImport(
            downloadUrl = url,
            fileName = "$base.$extension",
            detailUrl = ready.catalogUrl,
            libraryRepository = libraryRepository,
            onProgress = onProgress,
        ).getOrThrow()
    }

    private suspend fun cacheSubjects(seed: SeedContext) {
        val subjects = seed.identity.subjects
            .filterNot(DiscoveryText::isGeneric)
            .distinctBy(DiscoveryText::topicKey)
            .take(20)
        if (subjects.isEmpty()) return
        dao.replaceSubjects(
            bookId = seed.book.id,
            subjects = subjects.map { subject ->
                BookSubject(
                    bookId = seed.book.id,
                    subject = subject,
                    normalized = DiscoveryText.topicKey(subject),
                    source = "CATALOG",
                    weight = seed.weight,
                )
            },
        )
    }

    // -----------------------------------------------------------------------
    // Free copies
    // -----------------------------------------------------------------------

    private suspend fun resolveFreeCopy(
        recommendation: Recommendation,
        thorough: Boolean,
    ): Recommendation? {
        var bestSeries = recommendation
        if (recommendation.catalogId.startsWith("/works/")) {
            val editions = runCatching { catalogs.editions(recommendation.catalogId) }
                .getOrDefault(emptyList())
            editions.firstOrNull { it.series != null }?.let { edition ->
                bestSeries = bestSeries.copy(
                    series = bestSeries.series ?: edition.series,
                    seriesIndex = bestSeries.seriesIndex ?: edition.seriesIndex,
                )
            }
        }

        val query = listOf(recommendation.title, recommendation.author.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val sources = if (thorough) {
            listOf(
                PublicBookSource.GUTENBERG,
                PublicBookSource.STANDARD_EBOOKS,
            )
        } else {
            listOf(PublicBookSource.GUTENBERG)
        }
        for (source in sources) {
            val results = runCatching {
                publicBooks.search(
                    PublicBookQuery(text = query, source = source, limit = 6),
                )
            }.getOrDefault(emptyList())
            val match = results.firstOrNull { candidate ->
                candidate.canDownload && matches(recommendation, candidate)
            } ?: continue
            return bestSeries.copy(
                downloadUrl = match.downloadUrl,
                downloadFormat = match.format?.name,
                downloadSource = source.name,
            )
        }
        return bestSeries.takeIf { it !== recommendation }
    }

    private fun matches(recommendation: Recommendation, candidate: PublicBookResult): Boolean {
        val sameTitle = DiscoveryText.titleKey(candidate.title) ==
            DiscoveryText.titleKey(recommendation.title)
        if (!sameTitle) return false
        val author = recommendation.author ?: return true
        if (candidate.author.equals("Unknown author", ignoreCase = true)) return true
        return DiscoveryText.sameAuthor(candidate.author, author)
    }

    // -----------------------------------------------------------------------
    // AI ranking
    // -----------------------------------------------------------------------

    private fun canRankWithAi(): Boolean {
        val settings = settingsRepository.settings.value
        return settings.ai.enabled &&
            AiProviderRouter.resolveChatEngine(
                routingConfigFrom(settings.ai, settings.translation),
            ) != ActiveAiEngine.NONE
    }

    /**
     * The model only sees verified candidates and may only reorder them.
     * Unknown indices are ignored, so it cannot add a book that is not real.
     */
    private suspend fun rankWithAi(candidates: List<Recommendation>): List<Recommendation>? {
        if (candidates.size < 4) return null
        val top = candidates.take(30)
        val taste = top
            .flatMap { subjectsOf(it) }
            .groupingBy { DiscoveryText.topicKey(it) }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(12)
            .joinToString(", ") { it.key }
        val seeds = top.mapNotNull { it.seedTitle }.distinct().take(3)
        val prompt = buildString {
            append("Seed books: ").append(seeds.joinToString("; ")).append('\n')
            if (taste.isNotBlank()) append("Topics already on the shelf: ").append(taste).append('\n')
            append("Candidates:\n")
            top.forEachIndexed { index, item ->
                append(index).append(". ").append(item.title.take(200))
                item.author?.let { append(" — ").append(it.take(100)) }
                item.series?.let { append(" [series ").append(it).append(']') }
                item.subjectsJson?.let {
                    append(" | ").append(subjectsOf(item).take(5).joinToString(", "))
                }
                item.reasons?.let { append(" | ").append(it) }
                append('\n')
            }
        }
        val system = "You rank book recommendations for one reader. " +
            "Only reorder the numbered candidates; never invent books. " +
            "Reply with JSON only: [{\"i\":0,\"why\":\"one short sentence\"}] best first, " +
            "at most 15 entries, each index once."
        val reply = AiProviderRouter.generateCompletion(
            config = routingConfigFrom(
                settingsRepository.settings.value.ai,
                settingsRepository.settings.value.translation,
            ),
            systemPrompt = system,
            userMessage = prompt,
        ).getOrNull() ?: return null
        val ranking = parseRanking(reply, top.size) ?: return null
        val ranked = ranking.mapNotNull { (index, why) ->
            top.getOrNull(index)?.copy(aiWhy = why)
        }
        val used = ranking.map { it.first }.toHashSet()
        return ranked + top.filterIndexed { index, _ -> index !in used } +
            candidates.drop(top.size)
    }

    private fun parseRanking(reply: String, size: Int): List<Pair<Int, String?>>? {
        val start = reply.indexOfFirst { it == '[' || it == '{' }
        if (start < 0) return null
        val text = reply.substring(start).trim()
        val arrayText = runCatching {
            if (text.startsWith("{")) {
                JSONObject(text.substring(0, text.lastIndexOf('}') + 1))
                    .optJSONArray("ranking")?.toString()
            } else {
                text.substring(0, text.lastIndexOf(']') + 1)
            }
        }.getOrNull() ?: return null
        val array = runCatching { JSONArray(arrayText) }.getOrNull() ?: return null
        val seen = mutableSetOf<Int>()
        val out = mutableListOf<Pair<Int, String?>>()
        for (index in 0 until array.length()) {
            val entry = array.opt(index)
            val candidate = when (entry) {
                is Number -> entry.toInt()
                is JSONObject -> entry.optInt("i", entry.optInt("index", -1))
                is String -> entry.toIntOrNull() ?: -1
                else -> -1
            }
            if (candidate !in 0 until size || !seen.add(candidate)) continue
            val why = (entry as? JSONObject)?.optString("why")?.takeIf { it.isNotBlank() }
            out += candidate to why
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun subjectsOf(recommendation: Recommendation): List<String> {
        val raw = recommendation.subjectsJson ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val BULK_FREE_COPY_LIMIT = 6
    }
}
