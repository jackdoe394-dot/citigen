package com.citigen.reader.data.discovery

import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookSubject
import com.citigen.reader.data.model.Recommendation
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min

data class SeedContext(
    val book: Book,
    val identity: ResolvedIdentity,
    val weight: Float,
)

data class TasteProfile(val subjects: Map<String, Float>)

/** What one Discover refresh produced, including why it may be empty. */
data class GenerationOutcome(
    val recommendations: List<Recommendation>,
    val sourceErrors: List<String> = emptyList(),
    val worksSeen: Int = 0,
)

/**
 * Turns a shelf into verified catalog candidates.
 *
 * AI is never asked for book titles: every candidate here comes from a real
 * catalog record. A later optional pass may only reorder these records.
 */
class RecommendationEngine(private val catalogs: DiscoveryCatalogs) {
    // -----------------------------------------------------------------------
    // Seeds and taste
    // -----------------------------------------------------------------------

    suspend fun buildSeeds(
        books: List<Book>,
        subjectsByBook: Map<String, List<BookSubject>>,
        maxSeeds: Int = 2,
        preferredBookId: String? = null,
        googleBooksApiKey: String = "",
        onError: (String) -> Unit = {},
    ): List<SeedContext> {
        if (books.isEmpty()) return emptyList()
        val sorted = books
            .sortedWith(
                compareByDescending<Book> { seedWeight(it) }
                    .thenByDescending { it.lastOpenedAt ?: it.addedAt },
            )
        // A book opened with "Find similar books" must be the seed even when
        // another shelf book would score higher.
        val preferred = preferredBookId?.let { id -> books.firstOrNull { it.id == id } }
        val ranked = (listOfNotNull(preferred) + sorted.filter { it.id != preferred?.id })
            .take(maxSeeds)
        return ranked.map { book ->
            val identity = try {
                catalogs.resolveIdentity(book)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                onError("Open Library (identity): ${error.message ?: "failed"}")
                ResolvedIdentity(
                    workKey = null,
                    title = book.title,
                    authors = listOfNotNull(book.author),
                )
            }
            val cached = subjectsByBook[book.id].orEmpty().map { it.subject }
            // FOLIO tags are curated genre/era/detail labels. They are added
            // after real catalog subjects so they enrich matching without
            // pushing aside actual metadata.
            val folio = FolioTags.tagsFor(book.title, book.author)
            val merged = identity.copy(
                subjects = (identity.subjects + cached + folio)
                    .distinctBy(DiscoveryText::topicKey),
            )
            // If Open Library had nothing, Google Books categories still give
            // the subject matcher something real to work with. The call is
            // skipped without a key because the shared quota returns 429.
            val withFallback = if (merged.subjects.isEmpty() && googleBooksApiKey.isNotBlank()) {
                val extra = try {
                    catalogs.googleBooksSearch(
                        listOf(book.title, book.author.orEmpty())
                            .filter { it.isNotBlank() }
                            .joinToString(" "),
                        3,
                        googleBooksApiKey,
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    emptyList()
                }
                merged.copy(
                    subjects = extra.flatMap { it.subjects }
                        .distinctBy(DiscoveryText::topicKey),
                )
            } else {
                merged
            }
            SeedContext(book, withFallback, seedWeight(book))
        }
    }

    /** Finished books count most; a shelf with no progress still contributes a little. */
    private fun seedWeight(book: Book): Float = when {
        book.progress >= 0.95f -> 3f
        book.progress >= 0.5f -> 2f
        book.lastOpenedAt != null -> 1.2f
        else -> 0.3f
    }

    fun tasteProfile(
        books: List<Book>,
        subjectsByBook: Map<String, List<BookSubject>>,
        seeds: List<SeedContext>,
        /** Highlights and notes per book; heavy annotation means real interest. */
        engagementByBook: Map<String, Int> = emptyMap(),
    ): TasteProfile {
        val weights = mutableMapOf<String, Float>()
        fun add(subject: String, amount: Float) {
            val key = DiscoveryText.topicKey(subject)
            if (key.isBlank() || DiscoveryText.isGeneric(key)) return
            weights[key] = (weights[key] ?: 0f) + amount
        }
        books.forEach { book ->
            val base = when {
                book.progress >= 0.95f -> 1.5f
                book.progress >= 0.5f -> 1f
                book.lastOpenedAt != null -> 0.6f
                else -> 0.25f
            }
            val boost = 1f + (engagementByBook[book.id] ?: 0).coerceAtMost(20) * 0.1f
            subjectsByBook[book.id].orEmpty().forEach { add(it.subject, base * it.weight * boost) }
        }
        seeds.forEach { seed ->
            seed.identity.subjects.forEach { add(it, 1.2f * seed.weight) }
        }
        val max = weights.values.maxOrNull()?.takeIf { it > 0f } ?: 1f
        return TasteProfile(weights.mapValues { it.value / max })
    }

    // -----------------------------------------------------------------------
    // Candidate generation
    // -----------------------------------------------------------------------

    suspend fun generate(
        books: List<Book>,
        subjectsByBook: Map<String, List<BookSubject>> = emptyMap(),
        maxSeeds: Int = 2,
        maxRecommendations: Int = 40,
        engagementByBook: Map<String, Int> = emptyMap(),
        preferredBookId: String? = null,
        googleBooksApiKey: String = "",
        onProgress: suspend (String) -> Unit = {},
        onSeedResolved: suspend (SeedContext) -> Unit = {},
    ): GenerationOutcome {
        if (books.isEmpty()) return GenerationOutcome(emptyList())
        onProgress("Reading your shelf…")
        val errors = java.util.Collections.synchronizedList(mutableListOf<String>())
        val seeds = buildSeeds(
            books,
            subjectsByBook,
            maxSeeds,
            preferredBookId,
            googleBooksApiKey,
        ) { errors += it }
        if (seeds.isEmpty()) {
            return GenerationOutcome(emptyList(), errors.toList().distinct())
        }
        seeds.forEach { onSeedResolved(it) }
        val taste = tasteProfile(books, subjectsByBook, seeds, engagementByBook)
        val ownedTitles = books.map { DiscoveryText.titleKey(it.title) }.toHashSet()
        val now = System.currentTimeMillis()

        val gathered = mutableListOf<CatalogWork>()
        val candidates = mutableListOf<Scored>()
        seeds.forEachIndexed { index, seed ->
            onProgress("Finding books like ${seed.book.title} (${index + 1}/${seeds.size})…")
            val works = gather(seed, errors, googleBooksApiKey)
            gathered += works
            val seedSubjects = seed.identity.subjects
                .filterNot(DiscoveryText::isGeneric)
                .map(DiscoveryText::topicKey)
                .distinct()
                .toSet()
            // Keyword similarity is computed over this seed's own candidate
            // pool, so its IDF reflects what the catalogs actually returned.
            val keywords = KeywordSimilarity.scores(
                seedDocument(seed),
                works.map(::workDocument),
            )

            works.forEachIndexed { workIndex, work ->
                if (work.title.isBlank()) return@forEachIndexed
                if (DiscoveryText.titleKey(work.title) in ownedTitles) return@forEachIndexed
                if (work.id == seed.identity.workKey) return@forEachIndexed
                if (seed.identity.series != null &&
                    work.series.equals(seed.identity.series, ignoreCase = true) &&
                    work.seriesIndex != null &&
                    work.seriesIndex == seed.identity.seriesIndex
                ) {
                    return@forEachIndexed
                }
                val scored = score(
                    work,
                    seed,
                    seedSubjects,
                    taste,
                    keywords.getOrElse(workIndex) { 0.0 },
                ) ?: return@forEachIndexed
                candidates += scored
            }
        }

        val freeByTitle = gathered
            .filter { it.downloadUrl != null }
            .groupBy { DiscoveryText.titleKey(it.title) }
        val withSeries = candidates + seriesCandidates(candidates, seeds)
        val deduped = dedupe(withSeries)
            .sortedByDescending { it.score }
            .take(maxRecommendations)

        return GenerationOutcome(
            recommendations = deduped.map { candidate ->
                candidate.toRecommendation(
                    freeOptions = freeByTitle[DiscoveryText.titleKey(candidate.work.title)].orEmpty(),
                    now = now,
                )
            },
            sourceErrors = errors.toList().distinct().take(8),
            worksSeen = gathered.size,
        )
    }

    /**
     * Runs one catalog call, recording a short reason instead of losing it.
     * Cancellation is always rethrown so leaving Discover stops the work.
     */
    private suspend fun <T> attempt(
        label: String,
        errors: MutableList<String>,
        block: suspend () -> T,
    ): T? = try {
        // One slow host must not stall the whole refresh for minutes.
        withTimeout(SOURCE_TIMEOUT_MS) { block() }
    } catch (timeout: TimeoutCancellationException) {
        errors += "$label: timed out"
        null
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        errors += "$label: ${error.message ?: "failed"}"
        null
    }

    private suspend fun gather(
        seed: SeedContext,
        errors: MutableList<String>,
        googleBooksApiKey: String,
    ): List<CatalogWork> = coroutineScope {
        val authorName = seed.identity.authors.firstOrNull()
            ?: seed.book.author.orEmpty()
        // Author-only queries return the author's other books. Searching the
        // exact title mostly returns the seed itself, which is then excluded.
        val query = authorName.ifBlank { seed.identity.title }
        val jobs = mutableListOf<Deferred<List<CatalogWork>>>()

        seed.identity.authorKeys.distinct().take(2).forEach { key ->
            jobs += async {
                attempt("Open Library (author)", errors) {
                    catalogs.authorWorks(key, authorName, 16)
                } ?: emptyList()
            }
        }
        seed.identity.subjects
            .filterNot(DiscoveryText::isGeneric)
            .distinctBy(DiscoveryText::topicKey)
            .take(3)
            .forEach { subject ->
                jobs += async {
                    attempt("Open Library (subject)", errors) {
                        catalogs.subjectWorks(subject, 10)
                    } ?: emptyList()
                }
            }
        if (query.isNotBlank()) {
            // Free-text Open Library search is a second, independent path to
            // the same catalog: it still works when the seed has no stored
            // author key or subject metadata.
            jobs += async {
                attempt("Open Library (search)", errors) {
                    catalogs.searchWorks(query, 12)
                } ?: emptyList()
            }
            jobs += async {
                attempt("Project Gutenberg", errors) {
                    catalogs.gutenbergSearch(query, 10)
                } ?: emptyList()
            }
            if (googleBooksApiKey.isNotBlank()) {
                jobs += async {
                    attempt("Google Books", errors) {
                        catalogs.googleBooksSearch(query, 10, googleBooksApiKey)
                    } ?: emptyList()
                }
            }
            jobs += async {
                attempt("Goodreads", errors) {
                    catalogs.goodreadsSearch(query, 10)
                } ?: emptyList()
            }
            jobs += async {
                attempt("Standard Ebooks", errors) {
                    catalogs.standardEbooksSearch(query, 8)
                } ?: emptyList()
            }
        }
        jobs.awaitAll().flatten()
    }

    // -----------------------------------------------------------------------
    // Text similarity
    // -----------------------------------------------------------------------

    /** Seed text for keyword matching; the title is repeated to weigh it more. */
    private fun seedDocument(seed: SeedContext): String = buildString {
        append(seed.identity.title).append(' ').append(seed.identity.title).append(' ')
        append(seed.book.title).append(' ')
        seed.identity.authors.forEach { append(it).append(' ') }
        seed.identity.subjects.forEach { append(it).append(' ') }
    }

    /** Candidate text: title twice, then author, subjects and any description. */
    private fun workDocument(work: CatalogWork): String = buildString {
        append(work.title).append(' ').append(work.title).append(' ')
        work.authors.forEach { append(it).append(' ') }
        work.subjects.forEach { append(it).append(' ') }
        work.description?.take(400)?.let { append(it) }
    }

    // -----------------------------------------------------------------------
    // Scoring
    // -----------------------------------------------------------------------

    private fun score(
        work: CatalogWork,
        seed: SeedContext,
        seedSubjects: Set<String>,
        taste: TasteProfile,
        keyword: Double,
    ): Scored? {
        val workSubjects = work.subjects
            .filterNot(DiscoveryText::isGeneric)
            .map(DiscoveryText::topicKey)
            .distinct()
        val shared = workSubjects.filter { it in seedSubjects }
        val overlap = if (seedSubjects.isEmpty()) {
            0f
        } else {
            shared.size.toFloat() / min(seedSubjects.size, 6).coerceAtLeast(1)
        }
        val authorMatch = work.authorKeys.any { key ->
            seed.identity.authorKeys.any { it.removePrefix("/authors/") == key.removePrefix("/authors/") }
        } || work.authors.any { author ->
            seed.identity.authors.any { seedAuthor -> DiscoveryText.sameAuthor(author, seedAuthor) }
        }
        val seriesMatch = seed.identity.series != null &&
            work.series.equals(seed.identity.series, ignoreCase = true)
        val tasteHits = workSubjects.filter { taste.subjects.containsKey(it) }
        val tasteScore = tasteHits
            .sumOf { (taste.subjects[it] ?: 0f).toDouble() }
            .toFloat()
            .coerceAtMost(4f)
        val keywordScore = keyword.toFloat().coerceIn(0f, 1f)

        // A shared topic, author or series is the strongest evidence. A high
        // keyword score alone can still surface a book that describes the
        // same subject in different words.
        if (!authorMatch && shared.isEmpty() && tasteHits.isEmpty() && !seriesMatch &&
            keywordScore < 0.20f
        ) {
            return null
        }

        var value = 0f
        if (authorMatch) value += 6f
        value += overlap.coerceIn(0f, 1f) * 4f
        value += tasteScore
        value += keywordScore * 3f
        if (seriesMatch) value += 4.5f
        // Other languages are deliberately kept: translations are valid
        // recommendations and are labelled with their language in the UI.
        if (work.downloadUrl != null) value += 0.3f
        value += seed.weight.coerceAtMost(3f) * 0.1f

        val kind = when {
            seriesMatch -> Recommendation.KIND_SERIES
            authorMatch -> Recommendation.KIND_AUTHOR
            else -> Recommendation.KIND_SUBJECT
        }
        val reasons = buildList {
            if (authorMatch) {
                add("Same author: ${work.authors.firstOrNull() ?: seed.identity.authors.firstOrNull().orEmpty()}")
            }
            if (seriesMatch) {
                add("Series: ${work.series}${work.seriesIndex?.let { " · Book $it" }.orEmpty()}")
            }
            if (shared.isNotEmpty()) {
                add("Shares: ${shared.take(3).joinToString(", ")}")
            } else if (tasteHits.isNotEmpty()) {
                add("Matches your shelf: ${tasteHits.take(3).joinToString(", ")}")
            } else if (keywordScore >= 0.25f) {
                add("Similar title and topics")
            }
        }.joinToString(" · ").takeIf { it.isNotBlank() }

        return Scored(work, seed, kind, value, reasons)
    }

    /**
     * Makes sure the next volume of a series the user has started is present,
     * even when the scoring pool only had the current book.
     */
    private fun seriesCandidates(candidates: List<Scored>, seeds: List<SeedContext>): List<Scored> {
        val extra = mutableListOf<Scored>()
        seeds.forEach { seed ->
            val series = seed.identity.series ?: return@forEach
            val current = seed.identity.seriesIndex?.toFloatOrNull()
            val next = candidates
                .filter { candidate ->
                    candidate.work.series.equals(series, ignoreCase = true) &&
                        candidate.work.seriesIndex != seed.identity.seriesIndex
                }
                .filter { candidate ->
                    val index = candidate.work.seriesIndex?.toFloatOrNull()
                    index == null || current == null || index > current
                }
                .minByOrNull { it.work.seriesIndex?.toFloatOrNull() ?: Float.MAX_VALUE }
                ?: return@forEach
            extra += next.copy(
                seed = seed,
                kind = Recommendation.KIND_SERIES,
                score = next.score + 4.5f,
                reasons = "Series: $series${next.work.seriesIndex?.let { " · Book $it" }.orEmpty()}",
            )
        }
        return extra
    }

    private fun dedupe(candidates: List<Scored>): List<Scored> {
        val byId = LinkedHashMap<String, Scored>()
        candidates.forEach { candidate ->
            val key = "id:${candidate.work.source}:${candidate.work.id}"
            val existing = byId[key]
            if (existing == null || candidate.score > existing.score) byId[key] = candidate
        }
        val byTitle = LinkedHashMap<String, Scored>()
        byId.values.forEach { candidate ->
            val author = candidate.work.authors.firstOrNull()
                ?.let { DiscoveryText.authorTokens(it).sorted().joinToString("") }
                .orEmpty()
            val key = DiscoveryText.titleKey(candidate.work.title) + "|" + author
            val existing = byTitle[key]
            if (existing == null || candidate.score > existing.score) byTitle[key] = candidate
        }
        return byTitle.values.toList()
    }

    private data class Scored(
        val work: CatalogWork,
        val seed: SeedContext,
        val kind: String,
        val score: Float,
        val reasons: String?,
    ) {
        fun toRecommendation(freeOptions: List<CatalogWork>, now: Long): Recommendation {
            // A free copy is only borrowed from a catalog record with the
            // same title and (when both are known) the same author.
            val usableFree = freeOptions.firstOrNull { free ->
                free.authors.isEmpty() || work.authors.isEmpty() ||
                    free.authors.any { known ->
                        work.authors.any { DiscoveryText.sameAuthor(it, known) }
                    }
            }
            val download = work.downloadUrl?.let {
                FreeCopy(it, work.downloadFormat ?: "EPUB", work.downloadSource ?: work.source)
            } ?: usableFree?.downloadUrl?.let {
                FreeCopy(it, usableFree.downloadFormat ?: "EPUB", usableFree.downloadSource ?: usableFree.source)
            }
            return Recommendation(
                id = stableId(work),
                seedBookId = seed.book.id,
                seedTitle = seed.book.title,
                kind = kind,
                title = work.title,
                author = work.authors.firstOrNull()?.let(DiscoveryText::normalizeAuthor),
                authorKey = work.authorKeys.firstOrNull()?.removePrefix("/authors/"),
                catalogSource = work.source.substringBefore(':').ifBlank { "CATALOG" },
                catalogId = work.id,
                catalogUrl = work.catalogUrl,
                coverUrl = work.coverUrl,
                description = work.description?.take(2_000),
                subjectsJson = JSONArray(work.subjects.take(20)).toString(),
                series = work.series,
                seriesIndex = work.seriesIndex,
                language = work.language,
                year = work.year,
                score = score,
                reasons = reasons,
                downloadUrl = download?.url,
                downloadFormat = download?.format,
                downloadSource = download?.source,
                createdAt = now,
                refreshedAt = now,
            )
        }
    }

    private data class FreeCopy(val url: String, val format: String, val source: String)
}

/** Short, stable primary key even when the catalog id is a long URL. */
/**
 * Metadata calls are bounded per source; downloads are not affected.
 * This is above OkHttp's 30 s read timeout so the client's own error wins,
 * exactly as it does in Find books.
 */
private const val SOURCE_TIMEOUT_MS = 40_000L

internal fun stableId(work: CatalogWork): String {
    val id = work.id.trim()
    val prefix = work.source.substringBefore(':').lowercase().ifBlank { "catalog" }
    val value = when {
        id.startsWith("http://") || id.startsWith("https://") -> "$prefix:${id.hashCode()}"
        id.lowercase().startsWith("$prefix:") -> id
        else -> "$prefix:$id"
    }
    return value.take(180)
}
