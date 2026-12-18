package com.citigen.reader.data.publicbooks

import com.citigen.reader.data.scientific.FastBookCatalogQueries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Search adapter for legitimate public-domain and open-access catalogs:
 * Standard Ebooks, Open Library, Project Gutenberg,
 * DOAB, OAPEN Library, Wikisource, Europeana, DPLA, ManyBooks, and Goodreads.
 */
class PublicBookRepository {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(query: PublicBookQuery): List<PublicBookResult> =
        withContext(Dispatchers.IO) {
            val text = query.text.trim()
            if (text.isBlank()) return@withContext emptyList()

            val sources = when (query.source) {
                PublicBookSource.ALL -> buildList {
                    add(PublicBookSource.GUTENBERG)
                    add(PublicBookSource.WIKISOURCE)
                    add(PublicBookSource.STANDARD_EBOOKS)
                    add(PublicBookSource.DOAB)
                    add(PublicBookSource.OAPEN)
                        add(PublicBookSource.OPEN_LIBRARY)
                    add(PublicBookSource.EUROPEANA)
                    add(PublicBookSource.DPLA)
                    add(PublicBookSource.GOODREADS)
                }
                else -> listOf(query.source)
            }

            val outcomes = coroutineScope {
                sources.map { source ->
                    async(Dispatchers.IO) {
                        val perSource = if (query.source == PublicBookSource.ALL) {
                            (query.limit / 2).coerceIn(6, 12)
                        } else {
                            query.limit.coerceIn(1, 20)
                        }
                        source to runCatching {
                            when (source) {
                                PublicBookSource.STANDARD_EBOOKS -> searchStandardEbooks(text, perSource)
                                PublicBookSource.OPEN_LIBRARY -> searchOpenLibrary(text, perSource)
                                PublicBookSource.GUTENBERG -> searchGutenberg(text, perSource)
                                PublicBookSource.DOAB -> ExtraPublicBookAdapters.searchDoab(
                                    query = text,
                                    language = query.language,
                                    limit = perSource,
                                )
                                PublicBookSource.OAPEN -> ExtraPublicBookAdapters.searchOapen(
                                    query = text,
                                    language = query.language,
                                    limit = perSource,
                                )
                                PublicBookSource.WIKISOURCE -> ExtraPublicBookAdapters.searchWikisource(
                                    query = text,
                                    language = query.language,
                                    limit = perSource,
                                )
                                PublicBookSource.EUROPEANA -> searchEuropeana(
                                    text,
                                    perSource,
                                    query.europeanaKey,
                                )
                                PublicBookSource.DPLA -> searchDpla(text, perSource, query.dplaKey)
                                PublicBookSource.MANYBOOKS -> searchManyBooks(text, perSource)
                                PublicBookSource.GOODREADS -> searchGoodreads(text, perSource)
                                PublicBookSource.ALL -> emptyList()
                            }
                        }
                    }
                }.awaitAll()
            }

            val failures = outcomes.mapNotNull { (source, outcome) ->
                outcome.exceptionOrNull()?.let { error ->
                    noteCatalogFailure(source, error)
                    "${source.label}: ${error.message ?: error.javaClass.simpleName}"
                }
            }
            val found = outcomes.mapNotNull { it.second.getOrNull() }.flatten()
            val anySourceAnswered = outcomes.any { it.second.isSuccess }
            if (found.isEmpty() && !anySourceAnswered && failures.isNotEmpty()) {
                error(failures.joinToString("; "))
            }

            found
                .asSequence()
                .filter {
                    query.language == null ||
                        it.source == PublicBookSource.OPEN_LIBRARY ||
                        languageMatches(it.language, query.language)
                }
                .filter { query.format == null || it.format == query.format }
                .dedupe()
                .take(query.limit)
                .toList()
        }

    data class SourceHealth(
        val source: PublicBookSource,
        val ok: Boolean,
        val label: String,
        val detail: String,
        val millis: Long,
        val skipped: Boolean = false,
    )

    suspend fun healthCheck(
        europeanaKey: String,
        dplaKey: String,
    ): List<SourceHealth> = coroutineScope {
        val semaphore = Semaphore(2)
        PublicBookSource.entries
            .filter { it != PublicBookSource.ALL }
            .map { source ->
                async(Dispatchers.IO) {
                    if (source == PublicBookSource.DPLA && dplaKey.isBlank()) {
                        return@async SourceHealth(
                            source = source,
                            ok = false,
                            label = "Not configured",
                            detail = "Add a free DPLA key to test this catalog.",
                            millis = 0,
                            skipped = true,
                        )
                    }
                    semaphore.withPermit {
                        val started = System.currentTimeMillis()
                        val outcome = runCatching {
                            withTimeout(HEALTH_TIMEOUT_MS) {
                                search(
                                    PublicBookQuery(
                                        text = HEALTH_QUERY,
                                        source = source,
                                        limit = 1,
                                        europeanaKey = europeanaKey,
                                        dplaKey = dplaKey,
                                    ),
                                )
                            }
                        }
                        val elapsed = System.currentTimeMillis() - started
                        outcome.fold(
                            onSuccess = { results ->
                                SourceHealth(
                                    source = source,
                                    ok = true,
                                    label = if (elapsed > HEALTH_SLOW_MS) "Slow" else "OK",
                                    detail = if (results.isEmpty()) {
                                        "Answered, but no results for the test title."
                                    } else {
                                        "Answered with ${results.size} result(s)."
                                    },
                                    millis = elapsed,
                                )
                            },
                            onFailure = { error ->
                                val text = error.message ?: error.javaClass.simpleName
                                SourceHealth(
                                    source = source,
                                    ok = false,
                                    label = when {
                                        error is TimeoutCancellationException -> "Timed out"
                                        text.contains("403") -> "Blocked (403)"
                                        text.contains("429") -> "Rate limited (429)"
                                        text.contains("401") -> "Auth failed (401)"
                                        text.contains("404") -> "Not found (404)"
                                        else -> "Failed"
                                    },
                                    detail = text.take(300),
                                    millis = elapsed,
                                )
                            },
                        )
                    }
                }
            }
            .awaitAll()
            .sortedBy { it.source.ordinal }
    }

    private suspend fun searchStandardEbooks(
        text: String,
        limit: Int,
    ): List<PublicBookResult> = coroutineScope {
        val url = "$STANDARD_EBOOKS_BASE/ebooks?query=${encode(text)}"
        val document = Jsoup.parse(PublicBookHttp.get(url))
        val listings = document.select("li[typeof=schema:Book][about]")
            .mapNotNull { element -> parseStandardListing(element) }
            .take(limit.coerceAtMost(12))

        listings.map { listing ->
            async(Dispatchers.IO) { resolveStandardEbook(listing) }
        }.awaitAll().filterNotNull()
    }

    private fun parseStandardListing(element: org.jsoup.nodes.Element): StandardListing? {
        val path = element.attr("about").ifBlank {
            element.selectFirst("a[href^=/ebooks/]")?.attr("href").orEmpty()
        }.takeIf { it.isNotBlank() } ?: return null
        val title = element.selectFirst("[property=schema:name]")?.text().orEmpty()
            .takeIf { it.isNotBlank() } ?: return null
        val author = element.selectFirst("p.author [property=schema:name]")?.text().orEmpty()
            .ifBlank { element.selectFirst("p.author")?.text().orEmpty() }
            .ifBlank { "Unknown author" }
        val cover = element.selectFirst("img[property=schema:image]")?.attr("src")?.let { src ->
            if (src.startsWith("http")) src else STANDARD_EBOOKS_BASE + src
        }
        return StandardListing(title, author, cover, path)
    }

    private suspend fun resolveStandardEbook(listing: StandardListing): PublicBookResult? {
        val detailUrl = STANDARD_EBOOKS_BASE + listing.path
        val document = Jsoup.parse(PublicBookHttp.get(detailUrl))
        val epub = document.selectFirst("a.epub[href$=.epub]")
            ?: document.selectFirst("a[property=schema:contentUrl][href$=.epub]")
            ?: return null
        val href = epub.attr("href")
        val absoluteUrl = if (href.startsWith("http")) href else STANDARD_EBOOKS_BASE + href
        val downloadUrl = standardEbooksDownloadUrl(absoluteUrl)
        return PublicBookResult(
            id = "standardebooks:${listing.path}",
            source = PublicBookSource.STANDARD_EBOOKS,
            title = document.selectFirst("h1")?.text().orEmpty().ifBlank { listing.title },
            author = listing.author,
            language = "en",
            format = PublicBookFormat.EPUB,
            downloadUrl = downloadUrl,
            coverUrl = listing.coverUrl,
            detailUrl = detailUrl,
        )
    }

    private suspend fun searchOpenLibrary(text: String, limit: Int): List<PublicBookResult> {
        val safeLimit = limit.coerceIn(1, 12)
        return FastBookCatalogQueries.fetchOpenLibrary(
            query = text,
            limit = safeLimit,
        ).mapNotNull { doc ->
            when {
                doc.isPublicEbook && doc.pdfUrl != null -> PublicBookResult(
                    id = "openlibrary:${doc.key}",
                    source = PublicBookSource.OPEN_LIBRARY,
                    title = doc.title,
                    author = doc.authors.joinToString(", ").ifBlank { "Unknown author" },
                    year = doc.firstPublishYear,
                    format = PublicBookFormat.PDF,
                    downloadUrl = doc.pdfUrl,
                    coverUrl = doc.coverUrl,
                    detailUrl = doc.landingUrl,
                )
                else -> null
            }
        }
    }

    private suspend fun searchGutenberg(text: String, limit: Int): List<PublicBookResult> =
        GutenbergCatalog.search(text, limit).map { book ->
            PublicBookResult(
                id = "gutenberg:${book.id}",
                source = PublicBookSource.GUTENBERG,
                title = book.title,
                author = book.author?.let(::authorLabel) ?: "Unknown author",
                year = book.year?.toString(),
                language = book.language,
                format = book.format,
                downloadUrl = book.downloadUrl,
                coverUrl = book.coverUrl,
                detailUrl = book.detailUrl,
            )
        }

    private suspend fun searchManyBooks(
        text: String,
        limit: Int,
    ): List<PublicBookResult> {
        val url = "https://manybooks.net/search-book?search=${encode(text)}"
        val html = PublicBookHttp.get(
            url = url,
            headers = mapOf(
                "User-Agent" to PublicBookHttp.USER_AGENT,
                "Accept" to "text/html,application/xhtml+xml",
            ),
        )
        val doc = Jsoup.parse(html, "https://manybooks.net")
        val cards = doc.select("article.book, div.book-item, div.views-row, div.content")
            .filter { it.selectFirst("a[href*=/titles/]") != null }

        return cards.take(limit.coerceIn(1, 20)).mapNotNull { card ->
            val linkEl = card.selectFirst("a[href*=/titles/]") ?: return@mapNotNull null
            val detailUrl = linkEl.absUrl("href").takeIf { it.startsWith("http") }
                ?: return@mapNotNull null
            val title = card.selectFirst("h2, h3, .field--name-title, .book-title")?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: linkEl.text().trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = card.selectFirst(".field--name-field-author, .author, a[href*=/authors/]")
                ?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: "Unknown author"
            val coverUrl = card.selectFirst("img[src]")?.absUrl("src")
                ?.takeIf { it.startsWith("http") }
            val slug = detailUrl.substringAfterLast("/titles/").substringBefore("?").ifBlank {
                title.hashCode().toString()
            }

            PublicBookResult(
                id = "manybooks:$slug",
                source = PublicBookSource.MANYBOOKS,
                title = title,
                author = author,
                language = "en",
                format = null,
                downloadUrl = null,
                coverUrl = coverUrl,
                detailUrl = detailUrl,
            )
        }
    }

    private suspend fun searchGoodreads(text: String, limit: Int): List<PublicBookResult> {
        val url = "https://www.goodreads.com/book/auto_complete" +
            "?format=json&q=${encode(text)}"
        val root = JSONArray(PublicBookHttp.get(url))
        return (0 until minOf(root.length(), limit.coerceIn(1, 20))).mapNotNull { index ->
            val item = root.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("bookId").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = item.optString("title").trim().takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = item.optJSONObject("author")
                ?.optString("name")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let(::authorLabel)
                ?: "Unknown author"
            val link = item.optString("bookUrl")
                .takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("http")) it else "https://www.goodreads.com$it" }
            PublicBookResult(
                id = "goodreads:$id",
                source = PublicBookSource.GOODREADS,
                title = title,
                author = author,
                format = null,
                downloadUrl = null,
                coverUrl = item.optString("imageUrl").takeIf { it.isNotBlank() },
                detailUrl = link,
            )
        }
    }

    /**
     * Resolves a legal free copy in parallel across all direct-download catalogs.
     */
    suspend fun findDownload(result: PublicBookResult): PublicBookResult? {
        if (result.canDownload) return result
        val query = listOf(result.title, result.author)
            .filter { it.isNotBlank() && !it.equals("Unknown author", ignoreCase = true) }
            .joinToString(" ")
        if (query.isBlank()) return null

        val targetTitle = BookTextMatch.titleKey(result.title)
        return coroutineScope {
            val lookups = DOWNLOAD_SOURCES.map { source ->
                async(Dispatchers.IO) {
                    val matches = runCatching {
                        search(PublicBookQuery(text = query, source = source, limit = 6))
                    }.getOrDefault(emptyList())
                    matches.firstOrNull { candidate ->
                        candidate.canDownload &&
                            BookTextMatch.titleKey(candidate.title) == targetTitle &&
                            BookTextMatch.sameAuthor(candidate.author, result.author)
                    }
                }
            }
            val match = lookups.awaitAll().firstOrNull { it != null } ?: return@coroutineScope null
            result.copy(
                format = match.format,
                downloadUrl = match.downloadUrl,
                fileSize = match.fileSize,
            )
        }
    }

    private suspend fun searchEuropeana(
        text: String,
        limit: Int,
        key: String,
    ): List<PublicBookResult> {
        val apiKey = key.trim().ifBlank { EUROPEANA_DEMO_KEY }
        if (apiKey.isBlank()) return emptyList()
        val url = "https://api.europeana.eu/record/v2/search.json" +
            "?query=${encode(text)}&rows=${limit.coerceIn(1, 50)}&profile=rich&media=true" +
            "&qf=TYPE:TEXT"
        val root = JSONObject(PublicBookHttp.get(url, mapOf("X-Api-Key" to apiKey)))
        val items = root.optJSONArray("items") ?: return emptyList()
        return (0 until items.length().coerceAtMost(limit)).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val title = (textValue(item, "title") ?: textValue(item, "dcTitleLangAware"))
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val recordId = textValue(item, "id")?.takeIf { it.startsWith("/") }
            val shownAt = textValue(item, "edmIsShownAt")
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val shownBy = textValue(item, "edmIsShownBy")
            val detail = recordId?.let { "https://www.europeana.eu/en/item$it" } ?: shownAt
            PublicBookResult(
                id = "europeana:" + (textValue(item, "id") ?: title),
                source = PublicBookSource.EUROPEANA,
                title = title,
                author = (textValue(item, "dcCreator") ?: textValue(item, "dcCreatorLangAware"))
                    ?.split(";", ",", "|")?.map { it.trim() }
                    ?.filter { it.isNotBlank() }?.joinToString(", ")
                    .orEmpty().ifBlank { "Unknown author" },
                year = textValue(item, "year")?.take(4)?.takeIf { it.any(Char::isDigit) },
                language = textValue(item, "language"),
                format = inferFormat(shownBy),
                downloadUrl = shownBy?.takeIf { inferFormat(it) != null },
                coverUrl = textValue(item, "edmPreview"),
                detailUrl = detail,
            )
        }
    }

    private suspend fun searchDpla(
        text: String,
        limit: Int,
        key: String,
    ): List<PublicBookResult> {
        val apiKey = key.trim().takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "https://api.dp.la/v2/items?q=${encode(text)}" +
            "&page_size=${limit.coerceIn(1, 50)}&api_key=${encode(apiKey)}"
        val root = JSONObject(PublicBookHttp.get(url))
        val docs = root.optJSONArray("docs") ?: return emptyList()
        return (0 until docs.length().coerceAtMost(limit)).mapNotNull { index ->
            val item = docs.optJSONObject(index) ?: return@mapNotNull null
            val source = item.optJSONObject("sourceResource")
            val title = source?.let { textValue(it, "title") }?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val shownAt = item.optString("isShownAt").takeIf { it.startsWith("http") }
            val thumbnail = item.optString("object").takeIf { it.startsWith("http") }
            PublicBookResult(
                id = "dpla:" + (item.optString("id").ifBlank { title }),
                source = PublicBookSource.DPLA,
                title = title,
                author = source?.let { textValue(it, "creator") } ?: "Unknown author",
                year = source?.optJSONObject("date")?.optString("displayDate")?.take(4),
                language = source?.optJSONObject("language")?.optString("name")
                    ?.takeIf { it.isNotBlank() },
                format = inferFormat(shownAt),
                downloadUrl = shownAt?.takeIf { inferFormat(it) != null },
                coverUrl = thumbnail,
                detailUrl = shownAt ?: thumbnail,
            )
        }
    }

    private fun inferFormat(url: String?): PublicBookFormat? {
        val clean = url?.substringBefore('?')?.lowercase() ?: return null
        return when {
            clean.endsWith(".epub") -> PublicBookFormat.EPUB
            clean.endsWith(".pdf") -> PublicBookFormat.PDF
            clean.endsWith(".txt") -> PublicBookFormat.TXT
            else -> null
        }
    }

    private fun authorLabel(name: String): String {
        val value = name.trim()
        if (value.count { it == ',' } != 1) return value
        val last = value.substringBefore(',').trim()
        val first = value.substringAfter(',').trim()
        return if (last.isBlank() || first.isBlank()) value else "$first $last"
    }

    private fun textValue(obj: JSONObject, key: String): String? {
        val value = obj.opt(key) ?: return null
        return when (value) {
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { index ->
                value.opt(index)?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            }
            is JSONObject -> listOf("def", "en", "ro")
                .firstNotNullOfOrNull { language ->
                    value.optString(language).takeIf { it.isNotBlank() }
                }
            else -> value.toString().takeIf { it.isNotBlank() && it != "null" }
        }
    }

    private fun languageMatches(actual: String?, wanted: String?): Boolean {
        if (wanted == null) return true
        // Keep results whose catalog omitted language metadata instead of dropping them.
        val value = actual?.lowercase()?.trim()?.takeIf { it.isNotBlank() } ?: return true
        val aliases = when (wanted.lowercase()) {
            "en" -> setOf("en", "eng", "english")
            "ro" -> setOf("ro", "rum", "ron", "romanian")
            "fr" -> setOf("fr", "fre", "fra", "french")
            "de" -> setOf("de", "ger", "deu", "german")
            "es" -> setOf("es", "spa", "spanish")
            else -> setOf(wanted.lowercase())
        }
        return value in aliases
    }

    private fun noteCatalogFailure(source: PublicBookSource, error: Throwable) {
        val context = com.citigen.reader.CitigenApp.instanceOrNull()
            ?.applicationContext ?: return
        com.citigen.reader.CrashLogger.noteAiError(
            context,
            "Catalog search (${source.label})",
            error,
        )
    }

    private fun Sequence<PublicBookResult>.dedupe(): Sequence<PublicBookResult> {
        val urls = HashSet<String>()
        val titles = HashSet<String>()
        return filter { result ->
            val urlKey = (result.downloadUrl ?: result.detailUrl ?: result.id).lowercase()
            val titleKey = "${result.title.lowercase()}|${result.author.lowercase()}|" +
                (result.format?.name ?: "VIEW")
            urls.add(urlKey) && titles.add(titleKey)
        }
    }

    private fun textOf(value: JsonElement?): String? = when (value) {
        is JsonPrimitive -> value.content.takeIf { it.isNotBlank() }
        is JsonArray -> value.firstOrNull()?.let(::textOf)
        else -> null
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun encodePath(value: String): String =
        value.split("/").joinToString("/") { encode(it).replace("+", "%20") }

    private fun standardEbooksDownloadUrl(url: String): String {
        if (!url.startsWith(STANDARD_EBOOKS_BASE) || !url.contains("/downloads/")) return url
        if (url.contains("source=download")) return url
        return url + (if ('?' in url) "&source=download" else "?source=download")
    }

    private data class StandardListing(
        val title: String,
        val author: String,
        val coverUrl: String?,
        val path: String,
    )

    private companion object {
        const val STANDARD_EBOOKS_BASE = "https://standardebooks.org"
        /** Replace with your existing shared Europeana demo key if you use one. */
        const val EUROPEANA_DEMO_KEY = "api2demo"
        val DOWNLOAD_SOURCES = listOf(
            PublicBookSource.GUTENBERG,
            PublicBookSource.STANDARD_EBOOKS,
            PublicBookSource.DOAB,
            PublicBookSource.OAPEN,
            PublicBookSource.WIKISOURCE,
        )
        const val HEALTH_QUERY = "austen"
        const val HEALTH_TIMEOUT_MS = 45_000L
        const val HEALTH_SLOW_MS = 8_000L
    }
}
