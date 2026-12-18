package com.citigen.reader.data.opds

import com.citigen.reader.data.publicbooks.PublicBookFormat
import com.citigen.reader.data.publicbooks.PublicBookQuery
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.publicbooks.PublicBookResult
import com.citigen.reader.data.publicbooks.PublicBookSource
import java.util.concurrent.ConcurrentHashMap

class PublicBookCatalogAdapter(
    private val publicBookRepository: PublicBookRepository,
) {
    private val cachedResults = ConcurrentHashMap<String, PublicBookResult>()

    suspend fun search(
        sourceId: String,
        source: PublicBookSource,
        sourceTitle: String,
        query: String,
        language: String? = null,
        format: CatalogFormat? = null,
        europeanaKey: String = "",
        dplaKey: String = "",
        limit: Int = 24,
    ): CatalogFeed {
        val text = query.trim().ifEmpty { defaultBrowseQuery(source) }
        val pbFormat = when (format) {
            CatalogFormat.EPUB -> PublicBookFormat.EPUB
            CatalogFormat.PDF -> PublicBookFormat.PDF
            CatalogFormat.TXT -> PublicBookFormat.TXT
            else -> null
        }
        val raw = publicBookRepository.search(
            PublicBookQuery(
                text = text,
                source = source,
                language = language,
                format = pbFormat,
                limit = limit,
                europeanaKey = europeanaKey,
                dplaKey = dplaKey,
            ),
        )
        val entries = raw.map { toCatalogEntry(sourceId, it) }
        return CatalogFeed(
            sourceId = sourceId,
            title = sourceTitle,
            selfUrl = "citigen://publicbooks/$sourceId",
            totalItems = entries.size,
            entries = entries,
        )
    }

    suspend fun resolveDownload(entry: CatalogEntry): CatalogEntry {
        val raw = cachedResults[entry.id] ?: return entry.copy(isLazyMetadata = false)
        val matched = publicBookRepository.findDownload(raw)
        val dlUrl = matched?.downloadUrl?.takeIf { it.isNotBlank() && matched.canDownload }
        if (matched == null || dlUrl == null) {
            val detail = entry.detailUrl
            return entry.copy(
                isLazyMetadata = false,
                isBorrowOnly = detail != null,
                acquisitionLinks = if (detail != null) listOf(webLink(detail)) else emptyList(),
            )
        }
        val fmt = toCatalogFormat(matched.format)
        return entry.copy(
            isLazyMetadata = false,
            isBorrowOnly = false,
            detailUrl = entry.detailUrl ?: matched.detailUrl,
            acquisitionLinks = listOf(
                AcquisitionLink(
                    url = dlUrl,
                    format = fmt,
                    mimeType = fmt.mimeHint,
                    rel = "http://opds-spec.org/acquisition/open-access",
                    isBorrowOrWeb = false,
                    title = matched.source.label,
                ),
            ),
        )
    }

    private fun toCatalogEntry(sourceId: String, r: PublicBookResult): CatalogEntry {
        val entryId = "pb:${r.source.name}:${r.id}"
        cachedResults[entryId] = r
        val isMetaOnly = r.source == PublicBookSource.GOODREADS
        val directUrl = r.downloadUrl?.takeIf { it.isNotBlank() && r.format != null }
        val detail = r.detailUrl?.takeIf { it.isNotBlank() }
        val links = when {
            directUrl != null -> {
                val fmt = toCatalogFormat(r.format)
                listOf(AcquisitionLink(directUrl, fmt, fmt.mimeHint, "http://opds-spec.org/acquisition/open-access", false, r.source.label))
            }
            detail != null && !isMetaOnly -> listOf(webLink(detail))
            else -> emptyList()
        }
        return CatalogEntry(
            id = entryId,
            sourceId = sourceId,
            title = r.title,
            authors = r.author.takeIf { it.isNotBlank() }?.let { listOf(it) } ?: emptyList(),
            coverUrl = r.coverUrl?.takeIf { it.isNotBlank() },
            language = r.language,
            published = r.year,
            detailUrl = detail,
            acquisitionLinks = links,
            isBorrowOnly = !isMetaOnly && directUrl == null && detail != null,
            isLazyMetadata = isMetaOnly && directUrl == null,
            externalItemId = r.id,
        )
    }

    private fun toCatalogFormat(fmt: PublicBookFormat?): CatalogFormat = when (fmt) {
        PublicBookFormat.EPUB -> CatalogFormat.EPUB
        PublicBookFormat.PDF -> CatalogFormat.PDF
        PublicBookFormat.TXT -> CatalogFormat.TXT
        null -> CatalogFormat.OTHER
    }

    private fun webLink(url: String) = AcquisitionLink(
        url = url,
        format = CatalogFormat.OTHER,
        rel = "http://opds-spec.org/acquisition/borrow",
        isBorrowOrWeb = true,
        title = "Open on Web",
    )

    private fun defaultBrowseQuery(source: PublicBookSource): String = when (source) {
        PublicBookSource.STANDARD_EBOOKS,
        PublicBookSource.MANYBOOKS,
        PublicBookSource.GOODREADS,
        PublicBookSource.GUTENBERG,
        -> "austen"
        else -> "history"
    }
}
