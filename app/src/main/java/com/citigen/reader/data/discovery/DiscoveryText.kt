package com.citigen.reader.data.discovery

/** Shared normalisation for catalog titles, authors and subjects. */
object DiscoveryText {
    /**
     * Subjects that describe the catalog record rather than the book's topic.
     * They would make every book look similar to every other book.
     */
    private val GENERIC = setOf(
        "fiction", "literature", "history", "classics", "classic literature",
        "english literature", "american literature", "juvenile fiction",
        "juvenile nonfiction", "general", "large type books", "in library",
        "protected daisy", "overdrive", "accessible book", "electronic books",
        "ebooks", "open library staff picks", "braille books", "reading level",
        "fiction general", "literary collections", "popular works",
    )

    fun topicKey(subject: String): String =
        subject.lowercase()
            .substringBefore("--")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun isGeneric(subject: String): Boolean {
        val key = topicKey(subject)
        return key.length < 3 || key in GENERIC
    }

    fun titleKey(title: String): String =
        title.lowercase()
            .substringBefore(':')
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** True when two titles share a meaningful word, so a fuzzy catalog hit is safe to use. */
    fun titlesOverlap(left: String, right: String): Boolean {
        val a = titleKey(left).split(' ').filter { it.length > 2 }.toSet()
        val b = titleKey(right).split(' ').filter { it.length > 2 }.toSet()
        if (a.isEmpty() || b.isEmpty()) return titleKey(left) == titleKey(right)
        return a.intersect(b).isNotEmpty()
    }

    fun authorTokens(name: String): List<String> =
        name.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(' ')
            .filter { it.length > 1 }

    /**
     * Matches names in any order ("Austen, Jane" vs "Jane Austen") without
     * treating two people who merely share a first name as the same author.
     */
    fun sameAuthor(left: String, right: String): Boolean {
        val a = authorTokens(left).toSet()
        val b = authorTokens(right).toSet()
        if (a.isEmpty() || b.isEmpty()) return false
        val common = a.intersect(b)
        return common.size >= 2 || (common.size == 1 && (a.size == 1 || b.size == 1))
    }

    fun normalizeAuthor(name: String): String {
        val value = name.trim()
        if (value.count { it == ',' } != 1) return value
        val last = value.substringBefore(',').trim()
        val first = value.substringAfter(',').trim()
        return if (last.isBlank() || first.isBlank()) value else "$first $last"
    }
}
