package com.citigen.reader.data.scientific

import java.util.Locale

enum class CitationStyle(val label: String) {
    APA("APA 7"),
    MLA("MLA 9"),
    BIBTEX("BibTeX"),
    RIS("RIS"),
}

object CitationFormatter {

    fun format(article: ScientificArticle, style: CitationStyle): String = when (style) {
        CitationStyle.APA -> formatApa(article)
        CitationStyle.MLA -> formatMla(article)
        CitationStyle.BIBTEX -> formatBibTex(article)
        CitationStyle.RIS -> toRis(article)
    }

    fun formatApa(article: ScientificArticle): String = buildString {
        val authors = formatApaAuthors(article.authors)
        val year = article.year?.trim()?.takeIf { it.isNotBlank() } ?: "n.d."
        val title = article.title.trim().removeSuffix(".")
        val container = article.journal?.trim()?.takeIf { it.isNotBlank() }
            ?: article.collection?.trim()?.takeIf { it.isNotBlank() }
            ?: article.source.displayName

        if (authors.isNotEmpty()) {
            append(authors).append(" (").append(year).append("). ")
                .append(title).append(". ")
        } else {
            append(title).append(". (").append(year).append("). ")
        }

        append(container).append(".")
        (doiUrl(article.doi) ?: article.landingUrl ?: article.pdfUrl)
            ?.takeIf { it.isNotBlank() }
            ?.let { append(" ").append(it) }
    }

    fun formatMla(article: ScientificArticle): String = buildString {
        val authors = formatMlaAuthors(article.authors)
        val title = article.title.trim().removeSuffix(".")
        val container = article.journal?.trim()?.takeIf { it.isNotBlank() }
            ?: article.collection?.trim()?.takeIf { it.isNotBlank() }
            ?: article.source.displayName
        val year = article.year?.trim()?.takeIf { it.isNotBlank() }
        val link = doiUrl(article.doi) ?: article.landingUrl ?: article.pdfUrl

        if (authors.isNotEmpty()) {
            append(authors)
            if (!authors.endsWith(".")) append(".")
            append(" ")
        }
        append("\"").append(title).append(".\" ").append(container)
        if (year != null) append(", ").append(year)
        if (!link.isNullOrBlank()) append(", ").append(link)
        append(".")
    }

    fun formatBibTex(article: ScientificArticle): String {
        val entryType = if (!article.journal.isNullOrBlank() ||
            !article.doi.isNullOrBlank()
        ) {
            "article"
        } else {
            "misc"
        }
        val key = buildBibTexKey(article)
        val fields = linkedMapOf<String, String>()

        if (article.authors.isNotEmpty()) {
            fields["author"] = article.authors.joinToString(" and ") {
                escapeBibTex(it.trim())
            }
        }
        fields["title"] = "{${escapeBibTex(article.title.trim())}}"
        article.year?.trim()?.takeIf { it.isNotBlank() }?.let { fields["year"] = it }
        (article.journal ?: article.collection)?.trim()?.takeIf { it.isNotBlank() }?.let {
            fields[if (entryType == "article") "journal" else "howpublished"] =
                escapeBibTex(it)
        }
        normaliseDoi(article.doi)?.let { fields["doi"] = it }
        (article.landingUrl ?: article.pdfUrl)?.takeIf { it.isNotBlank() }?.let {
            fields["url"] = it
        }
        fields["note"] = "Source: ${escapeBibTex(article.source.displayName)}"

        return buildString {
            append("@").append(entryType).append("{").append(key).append(",\n")
            fields.entries.forEachIndexed { idx, (k, v) ->
                append("  ").append(k).append(" = {").append(v).append("}")
                if (idx < fields.size - 1) append(",")
                append("\n")
            }
            append("}")
        }
    }

    private data class ParsedName(val first: String, val last: String)

    private fun parseName(raw: String): ParsedName {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        return if (clean.contains(",")) {
            val parts = clean.split(",", limit = 2)
            ParsedName(parts.getOrNull(1)?.trim().orEmpty(), parts[0].trim())
        } else {
            val parts = clean.split(" ")
            if (parts.size == 1) {
                ParsedName("", parts[0])
            } else {
                ParsedName(parts.dropLast(1).joinToString(" "), parts.last())
            }
        }
    }

    private fun initialsOf(first: String): String = first.split(Regex("[\\s-]+"))
        .filter { it.isNotBlank() }
        .joinToString(" ") { "${it.first().uppercaseChar()}." }

    private fun formatApaAuthors(authors: List<String>): String {
        val list = authors.mapNotNull {
            val p = parseName(it)
            if (p.last.isBlank()) {
                null
            } else {
                initialsOf(p.first).let { init ->
                    if (init.isNotEmpty()) "${p.last}, $init" else p.last
                }
            }
        }
        return when (list.size) {
            0 -> ""
            1 -> list[0]
            2 -> "${list[0]}, & ${list[1]}"
            in 3..20 -> list.dropLast(1).joinToString(", ") + ", & ${list.last()}"
            else -> list.take(19).joinToString(", ") + ", ... ${list.last()}"
        }
    }

    private fun formatMlaAuthors(authors: List<String>): String {
        val parsed = authors.map(::parseName).filter { it.last.isNotBlank() }
        if (parsed.isEmpty()) return ""
        val first = parsed[0].let {
            if (it.first.isNotEmpty()) "${it.last}, ${it.first}" else it.last
        }
        return when (parsed.size) {
            1 -> first
            2 -> "$first, and ${parsed[1].let {
                if (it.first.isNotEmpty()) "${it.first} ${it.last}" else it.last
            }}"
            else -> "$first, et al."
        }
    }

    private fun buildBibTexKey(article: ScientificArticle): String {
        val last = article.authors.firstOrNull()
            ?.let { parseName(it).last }
            ?.lowercase(Locale.ROOT)
            ?.replace(Regex("[^a-z0-9]"), "")
            ?.takeIf { it.isNotBlank() }
            ?: article.source.name.lowercase(Locale.ROOT)
        val year = article.year?.filter { it.isDigit() }?.take(4).orEmpty().ifBlank { "nd" }
        val word = article.title.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+"))
            .firstOrNull {
                it.length >= 4 &&
                    it !in setOf("this", "that", "with", "from", "into", "over")
            } ?: "work"
        return "$last$year$word"
    }

    private fun normaliseDoi(raw: String?): String? = raw?.trim()
        ?.removePrefix("https://doi.org/")
        ?.removePrefix("http://doi.org/")
        ?.removePrefix("doi:")
        ?.trim()
        ?.takeIf { it.startsWith("10.") }

    private fun doiUrl(raw: String?): String? =
        normaliseDoi(raw)?.let { "https://doi.org/$it" }

    private fun escapeBibTex(v: String): String = v
        .replace("\\", "\\\\")
        .replace("{", "\\{")
        .replace("}", "\\}")
        .replace("&", "\\&")
        .replace("%", "\\%")
        .replace("_", "\\_")

    /** Short APA string used by the article card's "Copy APA" action. */
    fun toApa(article: ScientificArticle): String = buildString {
        val authors = when {
            article.authors.isEmpty() -> article.journal ?: article.source.name
            article.authors.size == 1 -> article.authors.first()
            article.authors.size <= 3 -> article.authors.joinToString(", ")
            else -> "${article.authors.first()} et al."
        }
        append(authors)
        append(" (").append(article.year?.takeIf { it.isNotBlank() } ?: "n.d.").append("). ")
        append(article.title.trim().removeSuffix(".")).append(". ")
        article.journal?.takeIf { it.isNotBlank() }?.let { append(it).append(". ") }
        when {
            !article.doi.isNullOrBlank() -> append("https://doi.org/${article.doi}")
            !article.landingUrl.isNullOrBlank() -> append(article.landingUrl)
        }
    }.trim()

    /** Compact BibTeX entry used by the article card's "BibTeX" action. */
    fun toBibTeX(article: ScientificArticle): String {
        val firstAuthor = article.authors.firstOrNull()
            ?.substringAfterLast(" ")
            ?.replace(Regex("[^A-Za-z]"), "")
            ?.lowercase()
            ?.ifBlank { "ref" }
            ?: "ref"
        val year = article.year?.take(4)?.takeIf { it.all(Char::isDigit) } ?: "nd"
        val key = "${firstAuthor}${year}_${article.id.hashCode().toUInt()}"

        return buildString {
            appendLine("@article{$key,")
            appendLine("  title = {${article.title.replace("{", "").replace("}", "")}},")
            if (article.authors.isNotEmpty()) {
                appendLine("  author = {${article.authors.joinToString(" and ")}},")
            }
            article.year?.takeIf { it.isNotBlank() }?.let { appendLine("  year = {$it},") }
            article.journal?.takeIf { it.isNotBlank() }?.let { appendLine("  journal = {$it},") }
            article.doi?.takeIf { it.isNotBlank() }?.let { appendLine("  doi = {$it},") }
            article.landingUrl?.takeIf { it.isNotBlank() }?.let { appendLine("  url = {$it},") }
            append("}")
        }
    }

    /** Standard RIS record for importing directly into Zotero, Mendeley, or EndNote. */
    fun toRis(article: ScientificArticle): String = buildString {
        appendLine("TY  - JOUR")
        appendLine("TI  - ${article.title.replace("\r", " ").replace("\n", " ").trim()}")
        article.authors.filter { it.isNotBlank() }.forEach { appendLine("AU  - ${it.trim()}") }
        article.year?.trim()?.takeIf { it.isNotBlank() }?.let { appendLine("PY  - ${it.take(4)}") }
        article.journal?.trim()?.takeIf { it.isNotBlank() }?.let { appendLine("JO  - $it") }
        article.doi?.trim()?.takeIf { it.isNotBlank() }?.let { appendLine("DO  - $it") }
        (article.pdfUrl ?: article.landingUrl)?.trim()?.takeIf { it.isNotBlank() }?.let {
            appendLine("UR  - $it")
        }
        article.abstractText?.trim()?.takeIf { it.isNotBlank() }?.let {
            appendLine("AB  - ${it.replace(Regex("\\s+"), " ")}")
        }
        appendLine("DB  - ${article.source.displayName}")
        append("ER  - ")
    }
}
