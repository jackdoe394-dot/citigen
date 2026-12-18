package com.citigen.reader.data.opds

import java.text.Normalizer

object LibraryMatcher {
    private val COMBINING = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM = Regex("[^a-z0-9 ]+")
    private val SPACES = Regex("\\s+")

    fun match(entry: CatalogEntry, owned: List<OwnedBookSnapshot>): LibraryMatchState.Owned? {
        if (owned.isEmpty()) return null
        val entryUrls = buildSet {
            add(entry.id.trim())
            entry.detailUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            entry.acquisitionLinks.forEach { if (!it.isBorrowOrWeb) add(it.url.trim()) }
        }
        owned.firstOrNull { b ->
            val src = b.sourceUrl?.trim().orEmpty()
            src.isNotEmpty() && src in entryUrls
        }?.let { return LibraryMatchState.Owned(it.id, it.filePath) }

        val entryIsbn = extractIsbn(entry.isbn)
        if (entryIsbn != null) {
            owned.firstOrNull { b -> extractIsbn(b.isbn) == entryIsbn }
                ?.let { return LibraryMatchState.Owned(it.id, it.filePath) }
        }

        val normTitle = normalize(entry.title)
        if (normTitle.isEmpty()) return null
        val entryAuthors = entry.authors.map(::normalize).filter { it.isNotEmpty() }
        owned.firstOrNull { b ->
            if (normalize(b.title) != normTitle) return@firstOrNull false
            val bAuth = normalize(b.author.orEmpty())
            when {
                entryAuthors.isEmpty() && bAuth.isEmpty() -> normTitle.length >= 6
                entryAuthors.isEmpty() || bAuth.isEmpty() -> false
                else -> entryAuthors.any { ea ->
                    val last = ea.substringAfterLast(' ')
                    bAuth == ea || bAuth.contains(ea) || ea.contains(bAuth) || (last.length >= 4 && last in bAuth.split(' '))
                }
            }
        }?.let { return LibraryMatchState.Owned(it.id, it.filePath) }
        return null
    }

    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(COMBINING, "")
            .replace(NON_ALNUM, " ")
            .replace(SPACES, " ")
            .trim()
    }
}
