package com.citigen.reader.data.publicbooks

/**
 * Public-domain and openly licensed catalog sources.
 *
 * Only catalogs with explicit public-domain or open-licence metadata are
 * queried. Downloads come directly from the catalog's own host, with no
 * mirror discovery and no third-party shadow-library endpoints.
 */
enum class PublicBookSource(val label: String) {
    ALL("All sources"),
    STANDARD_EBOOKS("Standard Ebooks"),
    OPEN_LIBRARY("Open Library"),
    GUTENBERG("Project Gutenberg"),
    DOAB("DOAB"),
    OAPEN("OAPEN Library"),
    WIKISOURCE("Wikisource"),
    EUROPEANA("Europeana"),
    DPLA("DPLA"),
    MANYBOOKS("ManyBooks"),
    /** Metadata search only; downloads are resolved from the free catalogs. */
    GOODREADS("Goodreads"),
}

enum class PublicBookFormat(val extension: String, val label: String) {
    EPUB("epub", "EPUB"),
    PDF("pdf", "PDF"),
    TXT("txt", "TXT"),
}

data class PublicBookQuery(
    val text: String,
    val source: PublicBookSource = PublicBookSource.ALL,
    val language: String? = null,
    val format: PublicBookFormat? = null,
    val limit: Int = 24,
    /** Optional Europeana key; the shared demo key is used when blank. */
    val europeanaKey: String = "",
    /** DPLA needs a personal API key, so the source is skipped when blank. */
    val dplaKey: String = "",
)

data class PublicBookResult(
    val id: String,
    val source: PublicBookSource,
    val title: String,
    val author: String,
    val year: String? = null,
    val language: String? = null,
    /** Set only when a file can be downloaded directly. Viewer-only entries leave it null. */
    val format: PublicBookFormat? = null,
    /** Direct file URL, or null when the entry only opens in a browser. */
    val downloadUrl: String? = null,
    val coverUrl: String? = null,
    val detailUrl: String? = null,
    val fileSize: Long? = null,
) {
    val canDownload: Boolean get() = downloadUrl != null && format != null
}
