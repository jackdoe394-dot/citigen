package com.citigen.reader.data.publicbooks

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLEncoder

/** One acquisition entry from an OPDS 1.x Atom feed. */
data class OpdsEntry(
    val id: String,
    val title: String,
    val author: String?,
    val summary: String?,
    val coverUrl: String?,
    val detailUrl: String?,
    val downloadUrl: String?,
    val format: PublicBookFormat?,
    val subjects: List<String>,
    val language: String?,
    val year: String?,
)

/**
 * Minimal OPDS 1.x reader. It only understands Atom acquisition feeds:
 * entries, authors, categories, covers and acquisition links. No HTML is
 * scraped, so the catalogs keep control over what they publish.
 */
object OpdsCatalog {
    fun parse(xml: String, baseUrl: String): List<OpdsEntry> {
        val document = Jsoup.parse(xml, baseUrl, Parser.xmlParser())
        return document.select("entry").mapNotNull { entry ->
            runCatching { parseEntry(entry, baseUrl) }.getOrNull()
        }
    }

    private fun parseEntry(entry: Element, baseUrl: String): OpdsEntry? {
        val title = entry.getElementsByTag("title").firstOrNull()?.text()?.trim()
            .orEmpty()
        if (title.isBlank()) return null

        val links = entry.select("link")
        val acquisition = links.mapNotNull { link ->
            val href = link.attr("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val type = link.attr("type").lowercase()
            val rel = link.attr("rel").lowercase()
            val format = formatFor(type, href) ?: return@mapNotNull null
            val isAcquisition = rel.contains("acquisition") ||
                rel.contains("open-access") ||
                type.startsWith("application/epub") ||
                type == "application/pdf" ||
                type.startsWith("text/plain")
            if (!isAcquisition) return@mapNotNull null
            Triple(format, resolve(baseUrl, href), type)
        }
        val best = acquisition.sortedBy { priority(it.first) }.firstOrNull()

        val cover = links.firstNotNullOfOrNull { link ->
            val rel = link.attr("rel").lowercase()
            val type = link.attr("type").lowercase()
            if (rel.contains("image") || type.startsWith("image/")) {
                link.attr("href").takeIf { it.isNotBlank() }?.let { resolve(baseUrl, it) }
            } else {
                null
            }
        }
        val alternate = links.firstOrNull { link ->
            val rel = link.attr("rel").lowercase()
            val type = link.attr("type").lowercase()
            rel == "alternate" && type.contains("html")
        }?.attr("href")?.takeIf { it.isNotBlank() }?.let { resolve(baseUrl, it) }

        val author = entry.getElementsByTag("author").firstOrNull()
            ?.getElementsByTag("name")?.firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        val summary = entry.getElementsByTag("summary").firstOrNull()?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: entry.getElementsByTag("content").firstOrNull()?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
        val subjects = entry.select("category[term]").mapNotNull { category ->
            category.attr("term").trim().takeIf { it.isNotBlank() }
        }
        val language = entry.getElementsByTag("dc:language").firstOrNull()?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
        val year = (
            entry.getElementsByTag("dc:issued").firstOrNull()
                ?: entry.getElementsByTag("dcterms:issued").firstOrNull()
            )?.text()?.take(4)?.takeIf { it.any(Char::isDigit) }
        val id = entry.getElementsByTag("id").firstOrNull()?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: best?.second
            ?: alternate
            ?: title

        return OpdsEntry(
            id = id,
            title = title,
            author = author,
            summary = summary,
            coverUrl = cover,
            detailUrl = alternate,
            downloadUrl = best?.second,
            format = best?.first,
            subjects = subjects,
            language = language,
            year = year,
        )
    }

    /** Search link advertised by a feed, with the query substituted when possible. */
    fun searchUrl(xml: String, baseUrl: String, query: String): String? {
        val document = Jsoup.parse(xml, baseUrl, Parser.xmlParser())
        val link = document.select("link").firstOrNull { element ->
            element.attr("rel").equals("search", ignoreCase = true)
        } ?: return null
        val href = link.attr("href").takeIf { it.isNotBlank() } ?: return null
        val type = link.attr("type").lowercase()
        // An OpenSearch description must be fetched for its Url template.
        if (type.contains("opensearchdescription")) return resolve(baseUrl, href)
        return fillTemplate(resolve(baseUrl, href), query)
    }

    /** Extracts the first URL template from an OpenSearch description document. */
    fun openSearchTemplate(descriptionXml: String): String? = runCatching {
        Jsoup.parse(descriptionXml, "", Parser.xmlParser())
            .select("Url")
            .firstNotNullOfOrNull { it.attr("template").takeIf { value -> value.isNotBlank() } }
    }.getOrNull()

    fun fillTemplate(template: String, query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return if (template.contains("{searchTerms}")) {
            template.replace("{searchTerms}", encoded)
        } else if (template.contains('?')) {
            "$template&q=$encoded"
        } else {
            "$template?q=$encoded"
        }
    }

    private fun formatFor(type: String, href: String): PublicBookFormat? {
        val value = "$type $href".lowercase()
        return when {
            value.contains("epub") -> PublicBookFormat.EPUB
            value.contains("pdf") -> PublicBookFormat.PDF
            value.contains("text/plain") || value.endsWith(".txt") -> PublicBookFormat.TXT
            else -> null
        }
    }

    private fun priority(format: PublicBookFormat): Int = when (format) {
        PublicBookFormat.EPUB -> 0
        PublicBookFormat.PDF -> 1
        PublicBookFormat.TXT -> 2
    }

    fun resolve(baseUrl: String, href: String): String {
        if (href.startsWith("http://") || href.startsWith("https://")) return href
        // Search templates contain braces, which java.net.URI rejects.
        if (!href.contains('{') && !href.contains('}')) {
            runCatching { URI(baseUrl).resolve(href).toString() }.getOrNull()?.let { return it }
        }
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return href
        val root = "${base.scheme}://${base.authority}"
        return when {
            href.startsWith("/") -> "$root$href"
            href.startsWith("?") -> baseUrl.substringBefore('?') + href
            else -> baseUrl.substringBeforeLast('/') + "/" + href
        }
    }
}
