package com.citigen.reader.news

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.Normalizer
import java.util.Locale

/** Shared whitespace matcher; avoid allocating one per article/paragraph. */
internal val NEWS_WHITESPACE = Regex("\\s+")

private val STOP_WORDS = setOf(
    "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "has",
    "have", "in", "into", "is", "it", "its", "new", "of", "on", "or", "that",
    "the", "their", "this", "to", "was", "were", "will", "with", "says",
)

/** Removes HTML, entity noise and GDELT's space-before-punctuation style. */
fun cleanNewsText(value: String?): String {
    if (value.isNullOrBlank()) return ""
    val decoded = if (value.contains('<')) {
        Jsoup.parse(value).text()
    } else {
        Parser.unescapeEntities(value, false).replace('\u00A0', ' ')
    }
    return decoded
        .replace(Regex("""\s+([,.;:!?])"""), "$1")
        .replace(Regex("""\(\s+"""), "(")
        .replace(Regex("""\s+\)"""), ")")
        .replace(NEWS_WHITESPACE, " ")
        .trim()
}

/** Lowercase lexical tokens, without boilerplate words. */
fun newsTokens(value: String?): List<String> {
    val folded = Normalizer.normalize(cleanNewsText(value), Normalizer.Form.NFD).replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").lowercase(Locale.ROOT)
    val words = Regex("""[\\p{L}\\p{Nd}]+""").findAll(folded)
        .map { it.value }
        .filter { it.length > 2 && it !in STOP_WORDS }
        .toList()
    return words
}

/** Stable comparison key for exact and near-duplicate headlines. */
fun newsTitleKey(value: String?): String {
    val clean = cleanNewsText(value).replace(Regex("""^(?:live|video|foto|breaking|update|exclusiv)\\s*[:|-]\\s*""", RegexOption.IGNORE_CASE), "").replace(Regex("""\\s+(?:\\||-|–|—)\\s+[^|–—-]{2,40}$"""), "")
    return newsTokens(clean.ifBlank { value }).take(14).joinToString(" ")
}

/** Character trigrams used to catch lightly edited syndicated headlines. */
fun newsTrigrams(value: String?): Set<String> {
    val normalized = newsTitleKey(value).replace(" ", "")
    if (normalized.length < 3) return setOf(normalized)
    return (0..normalized.length - 3).mapTo(mutableSetOf()) {
        normalized.substring(it, it + 3)
    }
}

fun absoluteNewsUrl(
    value: String?,
    scheme: String = "https",
    baseUrl: String? = null,
): String? {
    val raw = value?.trim().orEmpty()
    if (raw.isBlank()) return null
    val relative = raw.startsWith("/") || raw.startsWith("./") ||
        raw.startsWith("../") || raw.startsWith("?") || raw.startsWith("#")
    if (relative && !baseUrl.isNullOrBlank()) {
        runCatching {
            val resolved = java.net.URL(java.net.URL(baseUrl), raw).toString()
            if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) {
                return resolved
            }
        }
    }
    return when {
        raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
        raw.startsWith("//") -> "$scheme:$raw"
        raw.startsWith("/") -> null
        else -> "$scheme://$raw"
    }
}

/** Whole-term matching, so "ai" does not match "detail" or "chair". */
fun containsNewsTerm(haystackLower: String, term: String): Boolean {
    val clean = term.trim().lowercase(Locale.ROOT)
    if (clean.isBlank()) return false
    if (clean.contains(' ')) return haystackLower.contains(clean)
    val pattern = "(?<![a-z0-9])${Regex.escape(clean)}(?![a-z0-9])"
    return runCatching { Regex(pattern).containsMatchIn(haystackLower) }.getOrDefault(false)
}

fun parseFlexibleDate(value: String?): Long {
    if (value.isNullOrBlank()) return 0L
    val trimmed = value.trim()
    // RSS 2.0 pubDate is RFC 1123, e.g. "Fri, 27 Nov 2026 13:00:29 +0200".
    // Most feeds (including all Romanian ones) use it, so handle it first.
    runCatching {
        java.time.ZonedDateTime.parse(
            trimmed,
            java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
        ).toInstant().toEpochMilli()
    }.getOrNull()?.let { return it }
    val formats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "EEE, d MMM yyyy HH:mm:ss z",
        "yyyyMMdd'T'HHmmss'Z'",
        "yyyyMMddHHmmss'Z'",
        "yyyyMMddHHmmss",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ssX",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd",
    )
    for (format in formats) {
        val formatter = java.text.SimpleDateFormat(format, Locale.US).apply {
            // Lenient parsing invents dates for inputs such as 2026-99-99.
            isLenient = false
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val position = java.text.ParsePosition(0)
        val parsed = formatter.parse(trimmed, position)
        if (parsed != null && position.index == trimmed.length) return parsed.time
    }
    return runCatching { java.time.Instant.parse(trimmed).toEpochMilli() }.getOrDefault(0L)
}
