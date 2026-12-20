package com.citigen.reader.data.opds

import kotlinx.serialization.Serializable

enum class CatalogKind { OPDS_AUTO, OPDS_12, OPDS_20, INTERNET_ARCHIVE, PUBLIC_BOOKS }

enum class CatalogAuthType { NONE, BASIC, BEARER }

enum class CatalogFormat(val mimeHint: String, val extension: String, val rank: Int) {
    EPUB("application/epub+zip", "epub", 0),
    PDF("application/pdf", "pdf", 1),
    DJVU("image/vnd.djvu", "djvu", 2),
    MOBI("application/x-mobipocket-ebook", "mobi", 3),
    TXT("text/plain", "txt", 4),
    OTHER("application/octet-stream", "bin", 5);

    companion object {
        fun fromMimeOrUrl(mime: String?, url: String?): CatalogFormat {
            val m = mime.orEmpty().lowercase()
            val u = url.orEmpty().substringBefore('?').substringBefore('#').lowercase()
            return when {
                "epub" in m || u.endsWith(".epub") -> EPUB
                "pdf" in m || u.endsWith(".pdf") -> PDF
                "djvu" in m || u.endsWith(".djvu") || u.endsWith(".djv") -> DJVU
                "mobipocket" in m || "x-mobi" in m || u.endsWith(".mobi") || u.endsWith(".azw3") -> MOBI
                "text/plain" in m || u.endsWith(".txt") -> TXT
                else -> OTHER
            }
        }
    }
}

@Serializable
data class CatalogAuthCredentials(
    val username: String = "",
    val password: String = "",
    val bearerToken: String = "",
) {
    fun isConfigured(): Boolean = username.isNotBlank() || bearerToken.isNotBlank()
}

@Serializable
data class CatalogSourceConfig(
    val id: String,
    val name: String,
    val rootUrl: String,
    val kind: CatalogKind = CatalogKind.OPDS_AUTO,
    val description: String = "",
    val authType: CatalogAuthType = CatalogAuthType.NONE,
    val requiresLogin: Boolean = false,
    val prelistedNotice: String? = null,
    val enabledByDefault: Boolean = true,
    val supportsSearch: Boolean = true,
    val searchUrlTemplate: String? = null,
    val isCustom: Boolean = false,
    val preferredFormat: CatalogFormat? = null,
    val publicBookSource: String? = null,
    val optionalOpdsUrl: String? = null,
)

object DefaultCatalogs {
    const val BOOK_WORKER_ID = "citigen_book_worker"
    const val GUTENBERG_ID = "gutenberg"
    const val OPEN_LIBRARY_ID = "open_library"
    const val STANDARD_EBOOKS_ID = "standard_ebooks"
    const val INTERNET_ARCHIVE_ID = "internet_archive"
    const val OAPEN_ID = "oapen"
    const val DOAB_ID = "doab"
    const val WIKISOURCE_ID = "wikisource"
    const val EUROPEANA_ID = "europeana"
    const val MANYBOOKS_ID = "manybooks"
    const val GOODREADS_ID = "goodreads"
    const val DPLA_ID = "dpla"

    val entries: List<CatalogSourceConfig> = listOf(
        CatalogSourceConfig(BOOK_WORKER_ID, "Book Worker", "https://citigen-books.jhonmer1.workers.dev/", CatalogKind.OPDS_20, "Cloudflare OPDS 2.0 book aggregator.", searchUrlTemplate = "https://citigen-books.jhonmer1.workers.dev/search?q={searchTerms}"),
        CatalogSourceConfig(GUTENBERG_ID, "Project Gutenberg", "https://www.gutenberg.org/ebooks/search.opds/", CatalogKind.OPDS_AUTO, "Public-domain classics (OPDS 1.2)."),
        CatalogSourceConfig(OPEN_LIBRARY_ID, "Open Library", "https://openlibrary.org/opds", CatalogKind.OPDS_20, "OPDS 2.0 catalog.", searchUrlTemplate = "https://openlibrary.org/opds/search?query={searchTerms}"),
        CatalogSourceConfig(STANDARD_EBOOKS_ID, "Standard Ebooks", "https://standardebooks.org", CatalogKind.PUBLIC_BOOKS, "Curated public-domain editions.", CatalogAuthType.BASIC, requiresLogin = false, prelistedNotice = "Optional: Patrons login in Settings", publicBookSource = "STANDARD_EBOOKS", optionalOpdsUrl = "https://standardebooks.org/feeds/opds"),
        CatalogSourceConfig(INTERNET_ARCHIVE_ID, "Internet Archive", "https://archive.org/advancedsearch.php", CatalogKind.INTERNET_ARCHIVE, "Isolated search + lazy metadata download."),
        CatalogSourceConfig(OAPEN_ID, "OAPEN", "https://library.oapen.org", CatalogKind.PUBLIC_BOOKS, "Open-access academic books (with OpenAlex fallback).", publicBookSource = "OAPEN"),
        CatalogSourceConfig(DOAB_ID, "DOAB", "https://directory.doabooks.org", CatalogKind.PUBLIC_BOOKS, "Directory of Open Access Books (with OpenAlex fallback).", publicBookSource = "DOAB"),
        CatalogSourceConfig(WIKISOURCE_ID, "Wikisource", "https://en.wikisource.org", CatalogKind.PUBLIC_BOOKS, "Free library with EPUB export.", publicBookSource = "WIKISOURCE"),
        CatalogSourceConfig(EUROPEANA_ID, "Europeana", "https://www.europeana.eu", CatalogKind.PUBLIC_BOOKS, "European cultural heritage.", CatalogAuthType.BEARER, requiresLogin = false, prelistedNotice = "Uses api2demo; optional key in Settings", publicBookSource = "EUROPEANA"),
        CatalogSourceConfig(MANYBOOKS_ID, "ManyBooks", "https://manybooks.net", CatalogKind.PUBLIC_BOOKS, "Free ebooks via ManyBooks.", publicBookSource = "MANYBOOKS"),
        CatalogSourceConfig(GOODREADS_ID, "Goodreads", "https://www.goodreads.com", CatalogKind.PUBLIC_BOOKS, "Metadata search; resolves free copies on tap.", publicBookSource = "GOODREADS"),
        CatalogSourceConfig(DPLA_ID, "DPLA", "https://api.dp.la", CatalogKind.PUBLIC_BOOKS, "Digital Public Library of America.", CatalogAuthType.BEARER, requiresLogin = true, prelistedNotice = "Add free DPLA API key in Settings", publicBookSource = "DPLA"),
    )
}

data class AcquisitionLink(
    val url: String,
    val format: CatalogFormat,
    val mimeType: String? = null,
    val rel: String = "",
    val isBorrowOrWeb: Boolean = false,
    val title: String? = null,
)

data class CatalogNavLink(
    val title: String,
    val url: String,
    val rel: String = "",
    val count: Int? = null,
    val active: Boolean = false,
)

data class CatalogFacet(val title: String, val links: List<CatalogNavLink>)

data class CatalogEntry(
    val id: String,
    val sourceId: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val summary: String? = null,
    val coverUrl: String? = null,
    val language: String? = null,
    val published: String? = null,
    val publisher: String? = null,
    val series: String? = null,
    val seriesIndex: String? = null,
    val isbn: String? = null,
    val subjects: List<String> = emptyList(),
    val detailUrl: String? = null,
    val acquisitionLinks: List<AcquisitionLink> = emptyList(),
    val isBorrowOnly: Boolean = false,
    val isLazyMetadata: Boolean = false,
    val externalItemId: String? = null,
) {
    fun preferredAcquisition(preferred: CatalogFormat? = null): AcquisitionLink? {
        val direct = acquisitionLinks.filterNot { it.isBorrowOrWeb }
        if (direct.isEmpty()) return null
        if (preferred != null) direct.firstOrNull { it.format == preferred }?.let { return it }
        return direct.minByOrNull { it.format.rank }
    }

    fun webFallbackUrl(): String? =
        detailUrl ?: acquisitionLinks.firstOrNull { it.isBorrowOrWeb }?.url
}

data class CatalogGroup(
    val title: String,
    val moreUrl: String? = null,
    val entries: List<CatalogEntry> = emptyList(),
    val links: List<CatalogNavLink> = emptyList(),
)

data class CatalogFeed(
    val sourceId: String,
    val title: String,
    val selfUrl: String,
    val nextUrl: String? = null,
    val prevUrl: String? = null,
    val searchUrl: String? = null,
    val totalItems: Int? = null,
    val groups: List<CatalogGroup> = emptyList(),
    val navigationLinks: List<CatalogNavLink> = emptyList(),
    val facets: List<CatalogFacet> = emptyList(),
    val entries: List<CatalogEntry> = emptyList(),
    val isFromCache: Boolean = false,
    val isOffline: Boolean = false,
    val isOpds20: Boolean = false,
)

sealed interface LibraryMatchState {
    data object NotOwned : LibraryMatchState
    data class Downloading(val progress: Float) : LibraryMatchState
    data class Owned(val bookId: String, val filePath: String) : LibraryMatchState
}

@Serializable
data class ProblemDetails(
    val type: String? = null,
    val title: String? = null,
    val status: Int? = null,
    val detail: String? = null,
)

class CatalogHttpException(
    val statusCode: Int,
    val problem: ProblemDetails? = null,
    val retryAfterSeconds: Long? = null,
    val isHtmlErrorPage: Boolean = false,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
