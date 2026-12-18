package com.citigen.reader.data.discovery

/**
 * Extracts a series name and position from catalog metadata or common title
 * patterns ("Discworld, Book 3", "The Expanse #2", "Foundation (Book 1)").
 *
 * Only a clear marker counts, so ordinary titles such as "1984" or
 * "Catch-22" are never mistaken for a series.
 */
object SeriesParser {
    private val parenthetical = Regex(
        """\(([^()]{2,80}?)[,;]?\s*(?:book|vol(?:ume)?\.?|#)\s*(\d+(?:\.\d+)?)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val bookOf = Regex(
        """^(.*?)\s*[,;:]?\s*(?:book|vol(?:ume)?\.?)\s+(\d+(?:\.\d+)?)(?:\s+of\s+.*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val hash = Regex("""^(.*?)[,;]?\s*#\s*(\d+)\s*$""")
    private val embeddedIndex = Regex(
        """^(.*?)\s*[;,:]?\s*(?:bk\.?|book|vol(?:ume)?\.?|#)\s*(\d+(?:\.\d+)?)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /** "Foundation (Book 1)": the series name is the title itself. */
    private val bareParenthetical = Regex(
        """\(\s*(?:book|vol(?:ume)?\.?|#)\s*(\d+(?:\.\d+)?)\s*\)""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(
        title: String,
        explicitSeries: String? = null,
        explicitIndex: String? = null,
    ): Pair<String?, String?> {
        val given = explicitSeries?.trim()?.takeIf { it.isNotBlank() && it.length <= 100 }
        val givenIndex = explicitIndex?.trim()?.takeIf { it.isNotBlank() }
        if (given != null) {
            if (givenIndex != null) return given to givenIndex
            // Open Library writes "Sisters ; bk. 2" in one field.
            val embedded = embeddedIndex.find(given)
            if (embedded != null) {
                val name = embedded.groupValues[1].trim().trim(';', ',', ':', ' ')
                if (name.length >= 2) return name to embedded.groupValues[2]
            }
            return given to null
        }

        bareParenthetical.find(title)?.let { match ->
            val name = title.substringBefore('(').trim().trim(',', '-', ':', ';', ' ')
            if (name.length in 2..80 && name.none(Char::isDigit)) {
                return name to match.groupValues[1]
            }
        }

        for (pattern in listOf(parenthetical, bookOf, hash)) {
            val match = pattern.find(title.trim()) ?: continue
            val name = match.groupValues[1]
                .trim()
                .trim(',', '-', ':', ';', ' ')
                .takeIf { it.length in 2..80 }
                ?: continue
            if (name.any(Char::isDigit)) continue
            return name to match.groupValues[2]
        }
        return null to null
    }
}
