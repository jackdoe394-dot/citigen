package com.citigen.reader.data.publicbooks

/**
 * Tolerant title/author matching shared by catalog dedupe and the canonical
 * book grouping. It deliberately errs on the side of keeping two entries
 * apart rather than merging different books.
 */
object BookTextMatch {
    fun titleKey(title: String): String = title.lowercase()
        .substringBefore(':')
        .replace(Regex("\\([^)]*\\)"), " ")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun authorTokens(name: String): Set<String> = name.lowercase()
        .replace(Regex("[^a-z0-9 ]"), " ")
        .split(' ')
        .filter { it.length > 1 }
        .toSet()

    fun sameAuthor(left: String, right: String): Boolean {
        if (left.equals("Unknown author", ignoreCase = true) ||
            right.equals("Unknown author", ignoreCase = true)
        ) {
            return true
        }
        val a = authorTokens(left)
        val b = authorTokens(right)
        if (a.isEmpty() || b.isEmpty()) return true
        val common = a.intersect(b)
        return common.size >= 2 || (common.size == 1 && (a.size == 1 || b.size == 1))
    }
}
