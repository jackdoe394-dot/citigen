package com.citigen.reader.data.opds

import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.publicbooks.PublicBookSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URLEncoder

sealed interface CatalogFeedResult {
    data class Loaded(val feed: CatalogFeed) : CatalogFeedResult
    data class Failed(val message: String, val statusCode: Int? = null, val needsLogin: Boolean = false) : CatalogFeedResult
}

data class OwnedBookSnapshot(
    val id: String, val title: String, val author: String? = null,
    val filePath: String, val isbn: String? = null, val sourceUrl: String? = null,
)

class CatalogRepository(
    val store: CatalogStore,
    val httpClient: CatalogHttpClient,
    val feedCache: OpdsFeedCache,
    publicBookRepository: PublicBookRepository? = null,
) {
    private val iaAdapter = InternetArchiveCatalogAdapter(httpClient)
    private val pbAdapter = publicBookRepository?.let { PublicBookCatalogAdapter(it) }

    suspend fun syncRemoteAddons(): Boolean = RemoteAddonSync.sync(httpClient, store)

    private fun keyFor(id: String): String =
        store.credentialsFor(id)?.let { it.bearerToken.ifBlank { it.username } }?.trim().orEmpty()

    private fun usesPatronOpds(cfg: CatalogSourceConfig): Boolean =
        cfg.id == DefaultCatalogs.STANDARD_EBOOKS_ID && store.credentialsFor(cfg.id)?.isConfigured() == true

    fun loadFeed(
        config: CatalogSourceConfig,
        url: String = config.rootUrl,
        isSearch: Boolean = false,
        forceRefresh: Boolean = false,
    ): Flow<CatalogFeedResult> = flow {
        val creds = store.credentialsFor(config.id)
        val hasAuth = creds?.isConfigured() == true
        val patronOpds = usesPatronOpds(config)
        if (config.kind == CatalogKind.PUBLIC_BOOKS && !patronOpds) {
            emit(runPublicBook(config, query = "")); return@flow
        }
        if (config.requiresLogin && !hasAuth && url == config.rootUrl) {
            emit(CatalogFeedResult.Failed(config.prelistedNotice ?: "Add login in Settings.", 401, true)); return@flow
        }
        if (config.kind == CatalogKind.INTERNET_ARCHIVE) {
            try {
                val f = if (url != config.rootUrl && "advancedsearch.php" in url) iaAdapter.searchFromUrl(url) else iaAdapter.search("")
                emit(CatalogFeedResult.Loaded(f))
            } catch (ce: CancellationException) { throw ce } catch (e: Exception) {
                emit(CatalogFeedResult.Failed(e.message ?: "Internet Archive failed.", (e as? CatalogHttpException)?.statusCode?.takeIf { it in 1..999 }))
            }
            return@flow
        }
        val targetUrl = if (patronOpds && url == config.rootUrl) config.optionalOpdsUrl ?: url else url
        val cacheable = feedCache.shouldCache(targetUrl, isSearch = isSearch, hasAuth = hasAuth)
        val cached = if (cacheable && !forceRefresh) feedCache.get(targetUrl) else null
        var emittedCache = false
        if (cached != null) {
            runCatching { OpdsFeedParser.parse(config.id, cached.body, cached.contentType, cached.finalUrl, isFromCache = true) }
                .getOrNull()?.let { emittedCache = true; emit(CatalogFeedResult.Loaded(it)) }
        }
        try {
            when (val res = httpClient.get(targetUrl, etag = cached?.etag, lastModified = cached?.lastModified, authType = config.authType, credentials = creds)) {
                is CatalogFetchResult.NotModified -> feedCache.touch(targetUrl, res.etag, res.lastModified)
                is CatalogFetchResult.Success -> {
                    val fresh = OpdsFeedParser.parse(config.id, res.bodyBytes, res.contentType, res.finalUrl)
                    if (cacheable) feedCache.put(targetUrl, res.finalUrl, res.contentType, res.etag, res.lastModified, res.bodyBytes)
                    emit(CatalogFeedResult.Loaded(fresh))
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val code = (e as? CatalogHttpException)?.statusCode?.takeIf { it in 1..999 }
            val authFail = code == 401 || code == 403
            if (cached != null && !authFail) {
                runCatching { OpdsFeedParser.parse(config.id, cached.body, cached.contentType, cached.finalUrl, isFromCache = true, isOffline = true) }
                    .getOrNull()?.let { emit(CatalogFeedResult.Loaded(it)); return@flow }
            }
            if (!emittedCache || authFail) {
                emit(CatalogFeedResult.Failed(e.message ?: "Failed to load catalog.", code, needsLogin = code == 401))
            }
        }
    }.flowOn(Dispatchers.IO)

    fun search(
        config: CatalogSourceConfig, query: String, discoveredSearchUrl: String? = null,
        language: String? = null, format: CatalogFormat? = null, page: Int = 1,
    ): Flow<CatalogFeedResult> = flow {
        val clean = query.trim()
        if (config.kind == CatalogKind.PUBLIC_BOOKS && !usesPatronOpds(config)) {
            emit(runPublicBook(config, clean, language, format)); return@flow
        }
        if (config.kind == CatalogKind.INTERNET_ARCHIVE) {
            try { emit(CatalogFeedResult.Loaded(iaAdapter.search(clean, language, format, page))) }
            catch (ce: CancellationException) { throw ce }
            catch (e: Exception) { emit(CatalogFeedResult.Failed(e.message ?: "IA search failed.", (e as? CatalogHttpException)?.statusCode?.takeIf { it in 1..999 })) }
            return@flow
        }
        val creds = store.credentialsFor(config.id)
        if (config.requiresLogin && creds?.isConfigured() != true) {
            emit(CatalogFeedResult.Failed(config.prelistedNotice ?: "Add login in Settings.", 401, true)); return@flow
        }
        val tmpl = try { resolveSearchTemplate(config, discoveredSearchUrl, creds) } catch (ce: CancellationException) { throw ce } catch (_: Exception) { null }
        if (tmpl.isNullOrBlank()) { emit(CatalogFeedResult.Failed("No search endpoint found.")); return@flow }
        loadFeed(config, fillSearchTemplate(tmpl, clean), isSearch = true, forceRefresh = true).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun resolveEntryForDownload(config: CatalogSourceConfig, entry: CatalogEntry): CatalogEntry {
        if (entry.id.startsWith("pb:")) return pbAdapter?.resolveDownload(entry) ?: entry.copy(isLazyMetadata = false)
        if (config.kind == CatalogKind.INTERNET_ARCHIVE || entry.isLazyMetadata) return iaAdapter.resolveDownloadLinks(entry)
        return entry
    }

    private suspend fun runPublicBook(config: CatalogSourceConfig, query: String, language: String? = null, format: CatalogFormat? = null): CatalogFeedResult {
        val adapter = pbAdapter ?: return CatalogFeedResult.Failed("Catalog adapter unavailable.")
        val src = config.publicBookSource?.let { n -> runCatching { PublicBookSource.valueOf(n) }.getOrNull() }
            ?: return CatalogFeedResult.Failed("Unknown source mapping for ${config.name}.")
        val dplaKey = keyFor(DefaultCatalogs.DPLA_ID)
        if (src == PublicBookSource.DPLA && dplaKey.isBlank()) {
            return CatalogFeedResult.Failed(config.prelistedNotice ?: "Add DPLA API key in Settings.", 401, true)
        }
        return try {
            CatalogFeedResult.Loaded(adapter.search(config.id, src, config.name, query, language, format, keyFor(DefaultCatalogs.EUROPEANA_ID), dplaKey))
        } catch (ce: CancellationException) { throw ce } catch (e: Exception) {
            CatalogFeedResult.Failed(e.message ?: "Failed to load ${config.name}.")
        }
    }

    private suspend fun resolveSearchTemplate(cfg: CatalogSourceConfig, discovered: String?, creds: CatalogAuthCredentials?): String? {
        var r = cfg.searchUrlTemplate ?: discovered ?: defaultSearchTemplate(cfg.id)
        if (r.isNullOrBlank()) r = feedCache.get(cfg.rootUrl)?.let { runCatching { OpdsFeedParser.parse(cfg.id, it.body, it.contentType, it.finalUrl, isFromCache = true).searchUrl }.getOrNull() }
        if (r.isNullOrBlank()) {
            val res = try { httpClient.get(cfg.rootUrl, authType = cfg.authType, credentials = creds) as? CatalogFetchResult.Success } catch (ce: CancellationException) { throw ce } catch (_: Exception) { null }
            if (res != null) {
                if (feedCache.shouldCache(cfg.rootUrl, isSearch = false, hasAuth = creds?.isConfigured() == true)) feedCache.put(cfg.rootUrl, res.finalUrl, res.contentType, res.etag, res.lastModified, res.bodyBytes)
                r = runCatching { OpdsFeedParser.parse(cfg.id, res.bodyBytes, res.contentType, res.finalUrl).searchUrl }.getOrNull()
            }
        }
        val cand = r?.takeIf { it.isNotBlank() } ?: return null
        if ("{searchTerms}" in cand) return cand
        val ok = httpClient.get(cand, accept = "application/opensearchdescription+xml, application/xml;q=0.9, */*;q=0.5", authType = cfg.authType, credentials = creds) as? CatalogFetchResult.Success ?: return null
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        runCatching { p.setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
        p.setInput(StringReader(ok.bodyText()))
        var bestScore = Int.MAX_VALUE; var best: String? = null; var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name.equals("Url", true)) {
                val t = p.getAttributeValue(null, "template").orEmpty().trim()
                val ty = p.getAttributeValue(null, "type").orEmpty().lowercase()
                if ("{searchTerms}" in t) {
                    val sc = when { "opds+json" in ty -> 0; "atom+xml" in ty -> 1; "opds-catalog" in ty -> 2; "xml" in ty -> 3; else -> 9 }
                    if (sc < bestScore) { bestScore = sc; best = if (t.startsWith("http://") || t.startsWith("https://")) t else resolveCatalogUrl(ok.finalUrl, t).replace("%7B", "{").replace("%7D", "}") }
                }
            }
            ev = p.next()
        }
        return best
    }

    private fun fillSearchTemplate(t: String, q: String): String =
        t.replace("{searchTerms}", URLEncoder.encode(q, "UTF-8"))
            .replace(Regex("\\{[^{}]*\\?\\}"), "")
            .replace(Regex("\\{[^{}]*\\}"), "")

    private fun defaultSearchTemplate(id: String): String? = when (id) {
        DefaultCatalogs.BOOK_WORKER_ID -> "https://citigen-books.jhonmer1.workers.dev/search?q={searchTerms}"
        DefaultCatalogs.GUTENBERG_ID -> "https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}"
        DefaultCatalogs.OPEN_LIBRARY_ID -> "https://openlibrary.org/opds/search?query={searchTerms}"
        else -> null
    }
}
