package com.citigen.reader.data.publicbooks

/**
 * One book identity with every catalog offer attached to it.
 *
 * The same title can be returned by Gutenberg, Standard Ebooks, Internet
 * Archive, Open Library and Goodreads at once. Grouping them keeps Find books
 * readable and makes "where can I get this?" a single answer instead of five
 * near-duplicate cards.
 */
data class CanonicalBook(
    val key: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val language: String?,
    val year: String?,
    val offers: List<PublicBookResult>,
) {
    /** First directly downloadable offer, already sorted to the best one. */
    val bestOffer: PublicBookResult get() = offers.firstOrNull { it.canDownload } ?: offers.first()

    val downloadCount: Int get() = offers.count { it.canDownload }
}

object CanonicalBooks {
    /** Source preference when several catalogs have the same book. */
    private fun sourceRank(source: PublicBookSource): Int = when (source) {
        PublicBookSource.GUTENBERG -> 0
        PublicBookSource.STANDARD_EBOOKS -> 1
        PublicBookSource.OPEN_LIBRARY -> 3
        PublicBookSource.DOAB -> 4
        PublicBookSource.OAPEN -> 5
        PublicBookSource.WIKISOURCE -> 6
        PublicBookSource.EUROPEANA -> 7
        PublicBookSource.DPLA -> 8
        PublicBookSource.MANYBOOKS -> 9
        PublicBookSource.GOODREADS -> 10
        PublicBookSource.ALL -> 11
    }

    private fun formatRank(result: PublicBookResult): Int = when (result.format) {
        PublicBookFormat.EPUB -> 0
        PublicBookFormat.PDF -> 1
        PublicBookFormat.TXT -> 2
        null -> 3
    }

    /**
     * Groups offers that share a normalised title and a compatible author.
     * Order is preserved: the first occurrence decides where the card sits.
     */
    fun group(results: List<PublicBookResult>): List<CanonicalBook> {
        data class Bucket(val offers: MutableList<PublicBookResult>)

        val buckets = mutableListOf<Bucket>()
        results.forEach { result ->
            val titleKey = BookTextMatch.titleKey(result.title)
            if (titleKey.isBlank()) return@forEach
            val existing = buckets.firstOrNull { bucket ->
                bucket.offers.any { known ->
                    BookTextMatch.titleKey(known.title) == titleKey &&
                        BookTextMatch.sameAuthor(known.author, result.author)
                }
            }
            if (existing != null) {
                existing.offers += result
            } else {
                buckets += Bucket(mutableListOf(result))
            }
        }

        return buckets.mapIndexed { index, bucket ->
            val offers = bucket.offers
                .distinctBy { it.downloadUrl ?: it.detailUrl ?: it.id }
                .sortedWith(
                    compareBy<PublicBookResult> { if (it.canDownload) 0 else 1 }
                        .thenBy { sourceRank(it.source) }
                        .thenBy { formatRank(it) },
                )
            val named = offers.firstOrNull {
                !it.author.equals("Unknown author", ignoreCase = true)
            }?.author
            val cleanTitle = offers.minByOrNull {
                it.title.replace(Regex("\\([^)]*\\)"), "").trim().length
            }?.title?.replace(Regex("\\([^)]*\\)"), "")?.trim()?.ifBlank { offers.first().title }
                ?: offers.first().title
            CanonicalBook(
                key = "canon-$index-${BookTextMatch.titleKey(cleanTitle)}",
                title = cleanTitle,
                author = named ?: "Unknown author",
                coverUrl = offers.firstNotNullOfOrNull { it.coverUrl },
                language = offers.firstNotNullOfOrNull { it.language },
                year = offers.firstNotNullOfOrNull { it.year },
                offers = offers,
            )
        }
    }
}
