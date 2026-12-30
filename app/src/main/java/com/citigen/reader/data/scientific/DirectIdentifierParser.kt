package com.citigen.reader.data.scientific

import java.util.Locale

/** Scholarly identifier recognized directly from the search box for instant lookup. */
sealed interface DirectIdentifier {
    data class Doi(val value: String) : DirectIdentifier {
        val isUsgs: Boolean get() = value.startsWith("10.3133/", ignoreCase = true)
        val isElife: Boolean get() = value.startsWith("10.7554/elife.", ignoreCase = true)
    }
    data class ArxivId(val value: String) : DirectIdentifier
    data class PmcId(val value: String) : DirectIdentifier
    data class PmId(val value: String) : DirectIdentifier
    data class NctId(val value: String) : DirectIdentifier
    data class OstiId(val value: String) : DirectIdentifier
    data class GwEvent(val value: String) : DirectIdentifier
}

/** Parses whole-input identifiers or canonical paper URLs without Android dependencies. */
object DirectIdentifierParser {
    private val DOI_REGEX = Regex(
        """^(?:https?://(?:dx\.)?doi\.org/|doi:\s*|urn:doi:\s*)?(10\.\d{4,9}/[^\s"<>]+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val ARXIV_REGEX = Regex(
        """^(?:https?://(?:export\.)?arxiv\.org/(?:abs|pdf)/|arxiv:\s*)?(\d{4}\.\d{4,5}(?:v\d+)?|[a-z-]+(?:\.[a-z]{2})?/\d{7}(?:v\d+)?)(?:\.pdf)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val PMCID_REGEX = Regex(
        """^(?:https?://(?:europepmc\.org/article/PMC/|pmc\.ncbi\.nlm\.nih\.gov/articles/|www\.ncbi\.nlm\.nih\.gov/pmc/articles/)|pmcid:\s*)?(PMC\d{4,10})/?$""",
        RegexOption.IGNORE_CASE,
    )
    private val PMID_REGEX = Regex(
        """^(?:https?://pubmed\.ncbi\.nlm\.nih\.gov/|pmid:\s*)(\d{4,9})/?$""",
        RegexOption.IGNORE_CASE,
    )
    private val NCT_REGEX = Regex(
        """^(?:https?://clinicaltrials\.gov/study/)?(NCT\d{8})/?$""",
        RegexOption.IGNORE_CASE,
    )
    private val OSTI_REGEX = Regex(
        """^(?:https?://(?:www\.)?osti\.gov/(?:biblio|servlets/purl)/|osti:\s*)(\d{5,10})/?$""",
        RegexOption.IGNORE_CASE,
    )
    private val GW_REGEX = Regex(
        """^(GW\d{6}(?:_\d{6})?)$""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String): DirectIdentifier? {
        val input = raw.trim().trim('<', '>', '"', '\'').trim()
        if (input.isEmpty() || input.contains(' ')) return null

        DOI_REGEX.matchEntire(input)?.let { m ->
            val doi = trimTrailingPunctuation(m.groupValues[1]).lowercase(Locale.ROOT)
            if (doi.contains('/')) return DirectIdentifier.Doi(doi)
        }
        ARXIV_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.ArxivId(m.groupValues[1].lowercase(Locale.ROOT))
        }
        PMCID_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.PmcId(m.groupValues[1].uppercase(Locale.ROOT))
        }
        PMID_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.PmId(m.groupValues[1])
        }
        NCT_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.NctId(m.groupValues[1].uppercase(Locale.ROOT))
        }
        OSTI_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.OstiId(m.groupValues[1])
        }
        GW_REGEX.matchEntire(input)?.let { m ->
            return DirectIdentifier.GwEvent(m.groupValues[1].uppercase(Locale.ROOT))
        }
        return null
    }

    private fun trimTrailingPunctuation(value: String): String {
        var s = value
        while (s.isNotEmpty()) {
            val last = s.last()
            val shouldTrim = last in charArrayOf('.', ',', ';', ':', ']', '}') ||
                (last == ')' && s.count { it == ')' } > s.count { it == '(' })
            if (shouldTrim) s = s.dropLast(1) else break
        }
        return s
    }
}
