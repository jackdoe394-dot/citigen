package com.citigen.reader.data.discovery

import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.publicbooks.GutenbergCatalog
import com.citigen.reader.data.publicbooks.OpdsCatalog
import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.data.publicbooks.PublicBookQuery
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.publicbooks.PublicBookResult
import com.citigen.reader.data.publicbooks.PublicBookSource
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.zip.ZipFile

/** A catalog record, normalised across Open Library, Gutenberg and OPDS. */
data class CatalogWork(
    val source: String,
    val id: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val authorKeys: List<String> = emptyList(),
    val subjects: List<String> = emptyList(),
    val description: String? = null,
    val coverUrl: String? = null,
    val language: String? = null,
    val year: Int? = null,
    val catalogUrl: String? = null,
    val series: String? = null,
    val seriesIndex: String? = null,
    val downloadUrl: String? = null,
    val downloadFormat: String? = null,
    val downloadSource: String? = null,
)

/** The catalog identity of a library book, confirmed by title + author matching. */
data class ResolvedIdentity(
    val workKey: String?,
    val title: String,
    val authors: List<String>,
    val authorKeys: List<String> = emptyList(),
    val subjects: List<String> = emptyList(),
    val coverUrl: String? = null,
    val description: String? = null,
    val series: String? = null,
    val seriesIndex: String? = null,
)

data class OpenLibraryEdition(
    val key: String,
    val title: String?,
    val series: String?,
    val seriesIndex: String?,
    val language: String?,
)

/**
 * Read-only clients for the catalogs used by Discover.
 *
 * Every call is one plain HTTPS request with the catalog's documented API.
 * Nothing is scraped from search engines and every source failure is the
 * caller's to contain.
 */
class DiscoveryCatalogs(
    /** Shared with Find books; gives Discover two more independent catalogs. */
    private val publicBooks: PublicBookRepository? = null,
) {
    // -----------------------------------------------------------------------
    // Open Library
    // -----------------------------------------------------------------------

    /**
     * Finds the catalog record for a library book. An exact (normalised)
     * title match wins; the author is used to break ties.
     */
    suspend fun resolveIdentity(book: Book): ResolvedIdentity {
        val epub = if (book.format == BookFormat.EPUB) {
            runCatching { epubIdentity(File(book.filePath)) }.getOrNull()
        } else {
            null
        }
        val title = book.title.trim().ifBlank { epub?.title.orEmpty() }
        val author = book.author?.trim()?.takeIf { it.isNotBlank() }
            ?: epub?.authors?.firstOrNull()

        var work: CatalogWork? = null
        if (title.isNotBlank()) {
            // One search is enough: exact matches are filtered in memory, so a
            // slow catalog is not queried two or three times for one book.
            val results = searchWorks(
                listOf(title, author.orEmpty()).filter { it.isNotBlank() }.joinToString(" "),
                3,
            )
            work = results.firstOrNull { candidate ->
                DiscoveryText.titleKey(candidate.title) == DiscoveryText.titleKey(title) &&
                    (author == null || candidate.authors.any { DiscoveryText.sameAuthor(it, author) })
            } ?: results.firstOrNull { candidate ->
                DiscoveryText.titleKey(candidate.title) == DiscoveryText.titleKey(title)
            } ?: results.firstOrNull { candidate ->
                // A fuzzy hit is only trusted when the titles actually overlap;
                // otherwise the author search below is the safer signal.
                DiscoveryText.titlesOverlap(candidate.title, title)
            }
        }

        var subjects = (work?.subjects.orEmpty() + epub?.subjects.orEmpty())
            .distinctBy(DiscoveryText::topicKey)
        var description = work?.description
        // The extra work-details request is only needed when the search did
        // not already provide subjects.
        if (work != null && work.id.startsWith("/works/") && subjects.isEmpty()) {
            val details = runCatching { workDetails(work.id) }.getOrNull()
            if (details != null) {
                subjects = (subjects + details.subjects).distinctBy(DiscoveryText::topicKey)
                description = description ?: details.description
            }
        }
        val authorKeys = work?.authorKeys.orEmpty().ifEmpty {
            author?.takeIf { it.isNotBlank() }?.let { name ->
                runCatching { authorKeysFor(name) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        return ResolvedIdentity(
            workKey = work?.id,
            title = title,
            authors = work?.authors?.ifEmpty { listOfNotNull(author) } ?: listOfNotNull(author),
            authorKeys = authorKeys,
            subjects = subjects,
            coverUrl = work?.coverUrl,
            description = description,
            series = work?.series,
            seriesIndex = work?.seriesIndex,
        )
    }

    suspend fun searchWorks(text: String, limit: Int): List<CatalogWork> {
        // Same free-text q= shape that Find books already uses. The bulky
        // subject field is left out on purpose: it can make the response very
        // large and slow, and work details supplies subjects when needed.
        val url = "https://openlibrary.org/search.json?q=${encode(text)}" +
            "&limit=${limit.coerceIn(1, 10)}&fields=$SEARCH_FIELDS"
        val root = JSONObject(PublicBookHttp.get(url))
        return root.optJSONArray("docs").toObjects().mapNotNull(::openLibraryWork)
    }

    suspend fun authorWorks(
        authorKey: String,
        authorName: String,
        limit: Int,
    ): List<CatalogWork> {
        val key = authorKey.removePrefix("/authors/")
        if (key.isBlank()) return emptyList()
        val url = "https://openlibrary.org/authors/$key/works.json?limit=${limit.coerceIn(1, 50)}"
        val root = JSONObject(PublicBookHttp.get(url))
        return root.optJSONArray("entries").toObjects().mapNotNull { entry ->
            val workKey = entry.optString("key").takeIf { it.startsWith("/works/") }
                ?: return@mapNotNull null
            val title = entry.optString("title").trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            CatalogWork(
                source = "OPEN_LIBRARY",
                id = workKey,
                title = title,
                authors = listOf(authorName),
                authorKeys = listOf(key),
                subjects = strings(entry.optJSONArray("subjects")).take(30),
                coverUrl = coverUrl(entry.optJSONArray("covers")?.opt(0)),
                year = entry.optInt("first_publish_year").takeIf { it > 0 },
                catalogUrl = "https://openlibrary.org$workKey",
            )
        }
    }

    suspend fun subjectWorks(subject: String, limit: Int): List<CatalogWork> {
        val safe = subject.replace("\"", "")
        val url = "https://openlibrary.org/search.json?q=${encode("subject:\"$safe\"")}" +
            "&limit=${limit.coerceIn(1, 30)}&fields=$SEARCH_FIELDS"
        val root = JSONObject(PublicBookHttp.get(url))
        return root.optJSONArray("docs").toObjects().mapNotNull { doc ->
            // The queried subject is known to match even though it was not
            // requested back in the response.
            openLibraryWork(doc)?.let { work ->
                work.copy(
                    subjects = (work.subjects + subject)
                        .distinctBy(DiscoveryText::topicKey),
                )
            }
        }
    }

    suspend fun authorKeysFor(name: String): List<String> {
        val url = "https://openlibrary.org/search/authors.json?q=${encode(name)}&limit=3"
        val root = JSONObject(PublicBookHttp.get(url))
        return root.optJSONArray("docs").toObjects()
            .sortedByDescending { it.optInt("work_count") }
            .mapNotNull { it.optString("key").takeIf { key -> key.isNotBlank() } }
    }

    suspend fun workDetails(workKey: String): WorkDetails? = runCatching {
        val root = JSONObject(PublicBookHttp.get("https://openlibrary.org$workKey.json"))
        WorkDetails(
            subjects = strings(root.optJSONArray("subjects")),
            description = description(root.opt("description")),
        )
    }.getOrNull()

    suspend fun editions(workKey: String, limit: Int = 20): List<OpenLibraryEdition> =
        runCatching {
            val url = "https://openlibrary.org$workKey/editions.json?limit=${limit.coerceIn(1, 50)}"
            val root = JSONObject(PublicBookHttp.get(url))
            root.optJSONArray("entries").toObjects().mapNotNull { entry ->
                val key = entry.optString("key").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val ia = buildList {
                    entry.opt("ocaid")?.let { value ->
                        value.toString().takeIf { it.isNotBlank() && it != "null" }?.let(::add)
                    }
                    when (val direct = entry.opt("ia")) {
                        is JSONArray -> addAll(strings(direct))
                        null, JSONObject.NULL -> Unit
                        else -> direct.toString()
                            .takeIf { it.isNotBlank() && it != "null" }
                            ?.let(::add)
                    }
                }.distinct()
                val languages = entry.optJSONArray("languages").toObjects()
                    .mapNotNull { it.optString("key").substringAfterLast('/').takeIf { code -> code.isNotBlank() } }
                OpenLibraryEdition(
                    key = key,
                    title = entry.optString("title").takeIf { it.isNotBlank() },
                    series = strings(entry.optJSONArray("series")).firstOrNull(),
                    seriesIndex = entry.optString("series_position").takeIf {
                        it.isNotBlank() && it != "null"
                    },
                    language = languages.firstOrNull(),
                )
            }
        }.getOrDefault(emptyList())

    private fun openLibraryWork(doc: JSONObject): CatalogWork? {
        val key = doc.optString("key").takeIf { it.startsWith("/works/") }
            ?: return null
        val title = doc.optString("title").trim().takeIf { it.isNotBlank() }
            ?: return null
        val series = strings(doc.optJSONArray("series")).firstOrNull()
        val parsed = SeriesParser.parse(title, series, null)
        return CatalogWork(
            source = "OPEN_LIBRARY",
            id = key,
            title = title,
            authors = strings(doc.optJSONArray("author_name")),
            authorKeys = strings(doc.optJSONArray("author_key")),
            subjects = strings(doc.optJSONArray("subject")).take(30),
            coverUrl = coverUrl(doc.opt("cover_i")),
            language = strings(doc.optJSONArray("language")).firstOrNull(),
            year = doc.optInt("first_publish_year").takeIf { it > 0 },
            catalogUrl = "https://openlibrary.org$key",
            series = parsed.first,
            seriesIndex = parsed.second,
        )
    }

    // -----------------------------------------------------------------------
    // Project Gutenberg (its own OPDS catalog)
    // -----------------------------------------------------------------------

    suspend fun gutenbergSearch(query: String, limit: Int): List<CatalogWork> =
        GutenbergCatalog.search(query, limit).map { book ->
            val parsed = SeriesParser.parse(book.title)
            CatalogWork(
                source = "GUTENBERG",
                id = "gutenberg:${book.id}",
                title = book.title,
                authors = listOfNotNull(book.author?.let(DiscoveryText::normalizeAuthor)),
                subjects = book.subjects,
                coverUrl = book.coverUrl,
                language = book.language,
                year = book.year,
                catalogUrl = book.detailUrl,
                series = parsed.first,
                seriesIndex = parsed.second,
                downloadUrl = book.downloadUrl,
                downloadFormat = book.format.name,
                downloadSource = "GUTENBERG",
            )
        }

    // -----------------------------------------------------------------------
    // Google Books (metadata fallback when Open Library is slow)
    // -----------------------------------------------------------------------

    suspend fun googleBooksSearch(
        query: String,
        limit: Int,
        apiKey: String = "",
    ): List<CatalogWork> {
        // Without a key the shared quota is usually exhausted and answers 429.
        // Skipping the call keeps that out of the user's error list.
        if (apiKey.isBlank()) return emptyList()
        val url = "https://www.googleapis.com/books/v1/volumes" +
            "?q=${encode(query)}&maxResults=${limit.coerceIn(1, 20)}" +
            "&key=${encode(apiKey)}"
        val root = JSONObject(PublicBookHttp.get(url))
        val items = root.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val volume = item.optJSONObject("volumeInfo") ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = volume.optString("title").trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val parsed = SeriesParser.parse(title)
            CatalogWork(
                source = "GOOGLE_BOOKS",
                id = "googlebooks:$id",
                title = title,
                authors = strings(volume.optJSONArray("authors")),
                subjects = strings(volume.optJSONArray("categories")),
                description = volume.optString("description").takeIf { it.isNotBlank() },
                coverUrl = volume.optJSONObject("imageLinks")
                    ?.optString("thumbnail")
                    ?.replace("http://", "https://")
                    ?.takeIf { it.isNotBlank() },
                language = volume.optString("language").takeIf { it.isNotBlank() },
                year = volume.optString("publishedDate").take(4).toIntOrNull(),
                catalogUrl = volume.optString("infoLink").takeIf { it.isNotBlank() }
                    ?: item.optString("selfLink").takeIf { it.isNotBlank() },
                series = parsed.first,
                seriesIndex = parsed.second,
            )
        }
    }

    // -----------------------------------------------------------------------
    // Goodreads (metadata search; downloads are resolved from free catalogs)
    // -----------------------------------------------------------------------

    /**
     * Uses Goodreads' public autocomplete endpoint, which its robots.txt
     * allows for everyone. The full /search page is disallowed, so it is never
     * requested. Results are metadata only: no book files are hosted there.
     */
    suspend fun goodreadsSearch(query: String, limit: Int): List<CatalogWork> {
        val url = "https://www.goodreads.com/book/auto_complete" +
            "?format=json&q=${encode(query)}"
        val root = JSONArray(PublicBookHttp.get(url))
        return (0 until minOf(root.length(), limit.coerceIn(1, 20))).mapNotNull { position ->
            val item = root.optJSONObject(position) ?: return@mapNotNull null
            val id = item.optString("bookId").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = item.optString("title").trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = item.optJSONObject("author")
                ?.optString("name")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let(DiscoveryText::normalizeAuthor)
            val bookUrl = item.optString("bookUrl")
                .takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("http")) it else "https://www.goodreads.com$it" }
            CatalogWork(
                source = "GOODREADS",
                id = "goodreads:$id",
                title = title,
                authors = listOfNotNull(author),
                coverUrl = item.optString("imageUrl").takeIf { it.isNotBlank() },
                catalogUrl = bookUrl,
            )
        }
    }

    // -----------------------------------------------------------------------
    // OPDS (ManyBooks / Feedbooks), used as discovery metadata too
    // -----------------------------------------------------------------------

    suspend fun opdsSearch(
        rootUrl: String,
        query: String,
        limit: Int,
        sourceName: String,
    ): List<CatalogWork> {
        val rootXml = PublicBookHttp.get(rootUrl, OPDS_ACCEPT)
        var entries = OpdsCatalog.parse(rootXml, rootUrl)
        var usedSearch = false
        val searchHref = OpdsCatalog.searchUrl(rootXml, rootUrl, query)
        if (searchHref != null) {
            val searchXml = runCatching { PublicBookHttp.get(searchHref, OPDS_ACCEPT) }.getOrNull()
            if (searchXml != null) {
                val template = OpdsCatalog.openSearchTemplate(searchXml)
                if (template != null) {
                    val finalUrl = OpdsCatalog.fillTemplate(
                        OpdsCatalog.resolve(searchHref, template),
                        query,
                    )
                    val finalXml = runCatching { PublicBookHttp.get(finalUrl, OPDS_ACCEPT) }.getOrNull()
                    if (finalXml != null) {
                        val parsed = OpdsCatalog.parse(finalXml, finalUrl)
                        if (parsed.isNotEmpty()) {
                            entries = parsed
                            usedSearch = true
                        }
                    }
                } else {
                    val parsed = OpdsCatalog.parse(searchXml, searchHref)
                    if (parsed.isNotEmpty()) {
                        entries = parsed
                        usedSearch = true
                    }
                }
            }
        }
        val needle = query.lowercase()
        return entries
            // Navigation entries (shelves, authors) are not books.
            .filter { it.downloadUrl != null || it.detailUrl != null }
            // A server-side search already matched; filtering again drops hits
            // that matched on subjects rather than title/author.
            .filter { usedSearch || need(it.title, it.author, it.subjects, needle) }
            .take(limit)
            .map { entry ->
                CatalogWork(
                    source = sourceName,
                    id = entry.id,
                    title = entry.title,
                    authors = listOfNotNull(entry.author),
                    subjects = entry.subjects,
                    coverUrl = entry.coverUrl,
                    language = entry.language,
                    year = entry.year?.toIntOrNull(),
                    catalogUrl = entry.detailUrl,
                    downloadUrl = entry.downloadUrl,
                    downloadFormat = entry.format?.name,
                    downloadSource = entry.downloadUrl?.let { "OPDS" },
                )
            }
    }

    private fun need(
        title: String,
        author: String?,
        subjects: List<String>,
        needle: String,
    ): Boolean {
        if (needle.isBlank()) return true
        return listOf(title, author.orEmpty(), subjects.joinToString(" "))
            .any { it.lowercase().contains(needle) }
    }

    // -----------------------------------------------------------------------
    // Free catalog fallbacks (the Find books pipeline)
    // -----------------------------------------------------------------------

    suspend fun standardEbooksSearch(query: String, limit: Int): List<CatalogWork> =
        publicBooksSearch(query, PublicBookSource.STANDARD_EBOOKS, limit)


    private suspend fun publicBooksSearch(
        query: String,
        source: PublicBookSource,
        limit: Int,
    ): List<CatalogWork> {
        val repo = publicBooks ?: return emptyList()
        return repo.search(PublicBookQuery(text = query, source = source, limit = limit))
            .mapNotNull(::catalogWork)
    }

    private fun catalogWork(result: PublicBookResult): CatalogWork? {
        if (result.title.isBlank()) return null
        return CatalogWork(
            source = result.source.name,
            id = result.id,
            title = result.title,
            authors = listOf(result.author).filter {
                it.isNotBlank() && !it.equals("Unknown author", ignoreCase = true)
            },
            coverUrl = result.coverUrl,
            language = result.language,
            year = result.year?.toIntOrNull(),
            catalogUrl = result.detailUrl,
            downloadUrl = result.downloadUrl,
            downloadFormat = result.format?.name,
            downloadSource = result.source.name,
        )
    }

    // -----------------------------------------------------------------------
    // EPUB metadata
    // -----------------------------------------------------------------------

    data class EpubIdentity(
        val title: String,
        val authors: List<String>,
        val subjects: List<String>,
    )

    /** Reads dc:title, dc:creator and dc:subject from the EPUB package document. */
    fun epubIdentity(file: File): EpubIdentity? = runCatching {
        ZipFile(file).use { zip ->
            val opfEntry = zip.entries().asSequence().firstOrNull {
                !it.isDirectory && it.name.endsWith(".opf", ignoreCase = true)
            } ?: return@runCatching null
            val xml = zip.getInputStream(opfEntry).bufferedReader().use { it.readText() }
            val document = Jsoup.parse(xml, "", Parser.xmlParser())
            fun values(tag: String): List<String> =
                document.getElementsByTag(tag).map { it.text().trim() }
                    .filter { it.isNotBlank() }
            EpubIdentity(
                title = values("dc:title").firstOrNull().orEmpty(),
                authors = values("dc:creator"),
                subjects = values("dc:subject"),
            )
        }
    }.getOrNull()

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private fun coverUrl(value: Any?): String? {
        val id = when (value) {
            is Number -> value.toInt()
            null -> null
            else -> value.toString().toIntOrNull()
        } ?: return null
        if (id <= 0) return null
        return "https://covers.openlibrary.org/b/id/$id-M.jpg"
    }

    private fun description(value: Any?): String? = when (value) {
        null -> null
        is JSONObject -> value.optString("value").takeIf { it.isNotBlank() }
        is JSONArray -> value.toObjects().firstNotNullOfOrNull { description(it) }
        else -> value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    private fun strings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.opt(index)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        }
    }

    private fun JSONArray?.toObjects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    data class WorkDetails(val subjects: List<String>, val description: String?)

    companion object {
        private const val SEARCH_FIELDS =
            "key,title,author_name,author_key,first_publish_year,cover_i,language,ia"
        const val MANYBOOKS_OPDS = "https://manybooks.net/opds/index.php"
        val OPDS_ACCEPT = mapOf("Accept" to "application/atom+xml,application/xml;q=0.9,*/*;q=0.8")
    }
}
