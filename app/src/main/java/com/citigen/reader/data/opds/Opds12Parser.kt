package com.citigen.reader.data.opds

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

internal fun resolveCatalogUrl(baseUrl: String, href: String): String {
    val clean = href.trim()
    if (clean.isEmpty()) return ""
    if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
    return baseUrl.toHttpUrlOrNull()?.resolve(clean)?.toString() ?: clean
}

internal fun cleanCatalogText(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    return if ('<' in t || '&' in t) Jsoup.parse(t).text().trim()
    else t.replace(Regex("\\s+"), " ")
}

internal fun extractIsbn(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val norm = raw.trim()
    if (norm.startsWith("urn:isbn:", ignoreCase = true)) {
        val v = norm.substring(9).replace(Regex("[\\s-]"), "")
        return v.takeIf { it.length in 10..13 }?.uppercase()
    }
    val digits = norm.replace(Regex("[\\s-]"), "")
    return if (ISBN_RE.matches(digits)) digits.uppercase() else null
}

private val ISBN_RE = Regex("^(97[89]\\d{10}|\\d{9}[\\dXx])$")
private val BLOCK_TAGS = setOf("p", "br", "div", "li", "h1", "h2", "h3", "h4")
private val NAV_RELS = setOf(
    "subsection", "start",
    "http://opds-spec.org/sort/new",
    "http://opds-spec.org/sort/popular",
    "http://opds-spec.org/featured",
    "http://opds-spec.org/shelf",
)
private val BORROW_RELS = listOf("/borrow", "/buy", "/subscribe", "/sample")
private val DRM_TOKENS = listOf("adobe", "lcp", "drm", "acs")

object Opds12Parser {
    private class RawLink(
        val href: String, val rel: String, val type: String, val title: String?,
        val count: Int?, val facetGroup: String?, val activeFacet: Boolean, val hasDrm: Boolean,
    )

    fun parse(
        sourceId: String,
        xml: String,
        baseUrl: String,
        isFromCache: Boolean = false,
        isOffline: Boolean = false,
    ): CatalogFeed {
        val lead = xml.trimStart().take(300).lowercase()
        if (lead.startsWith("<!doctype html") || lead.startsWith("<html")) {
            throw CatalogHttpException(0, isHtmlErrorPage = true, message = "Expected OPDS 1.2 XML, got HTML.")
        }
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val p = factory.newPullParser().apply {
            runCatching { setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false) }
            setInput(StringReader(xml))
        }
        var title = ""
        var selfUrl = baseUrl
        var nextUrl: String? = null
        var prevUrl: String? = null
        var searchUrl: String? = null
        var totalItems: Int? = null
        val navLinks = mutableListOf<CatalogNavLink>()
        val facetMap = linkedMapOf<String, MutableList<CatalogNavLink>>()
        val entries = mutableListOf<CatalogEntry>()

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "title" -> if (title.isEmpty()) title = readText(p) else skip(p)
                    "totalResults" -> totalItems = readText(p).toIntOrNull()
                    "link" -> {
                        val raw = readLink(p)
                        val url = resolveCatalogUrl(baseUrl, raw.href)
                        val rels = raw.rel.lowercase().split(' ').filter { it.isNotBlank() }
                        when {
                            "self" in rels -> if (url.isNotBlank()) selfUrl = url
                            "next" in rels -> nextUrl = url.takeIf { it.isNotBlank() }
                            "previous" in rels || "prev" in rels -> prevUrl = url.takeIf { it.isNotBlank() }
                            "search" in rels -> if (searchUrl == null) searchUrl = url.takeIf { it.isNotBlank() }
                            raw.facetGroup != null || "http://opds-spec.org/facet" in rels -> {
                                if (url.isNotBlank()) {
                                    facetMap.getOrPut(raw.facetGroup ?: "Filters") { mutableListOf() }.add(
                                        CatalogNavLink(raw.title ?: url, url, raw.rel, raw.count, raw.activeFacet),
                                    )
                                }
                            }
                            "stylesheet" in rels || "icon" in rels || raw.type.startsWith("image/", true) -> Unit
                            url.isNotBlank() && url != selfUrl &&
                                (isCatalogMime(raw.type) || rels.any { it in NAV_RELS }) -> {
                                navLinks += CatalogNavLink(raw.title ?: "Browse", url, raw.rel, raw.count)
                            }
                        }
                    }
                    "entry" -> {
                        val (entry, nav) = parseEntry(p, sourceId, baseUrl)
                        if (entry != null) entries += entry
                        if (nav != null) navLinks += nav
                    }
                    "feed" -> Unit
                    else -> skip(p)
                }
            }
            event = p.next()
        }
        return CatalogFeed(
            sourceId = sourceId,
            title = title.ifBlank { sourceId },
            selfUrl = selfUrl,
            nextUrl = nextUrl,
            prevUrl = prevUrl,
            searchUrl = searchUrl,
            totalItems = totalItems,
            navigationLinks = navLinks,
            facets = facetMap.map { (k, v) -> CatalogFacet(k, v) },
            entries = entries,
            isFromCache = isFromCache,
            isOffline = isOffline,
            isOpds20 = false,
        )
    }

    private fun parseEntry(p: XmlPullParser, sourceId: String, baseUrl: String): Pair<CatalogEntry?, CatalogNavLink?> {
        var id = ""; var title = ""; var summary: String? = null
        var published: String? = null; var publisher: String? = null; var language: String? = null
        var isbn: String? = null; var series: String? = null; var seriesIndex: String? = null
        var coverUrl: String? = null; var coverIsThumb = true; var detailUrl: String? = null
        val authors = mutableListOf<String>(); val contribs = mutableListOf<String>()
        val subjects = mutableListOf<String>(); val acq = mutableListOf<AcquisitionLink>()
        var navCandidate: CatalogNavLink? = null

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && p.name == "entry") break
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "id" -> { val t = readText(p); id = t; if (isbn == null) isbn = extractIsbn(t) }
                "title" -> title = readText(p)
                "summary" -> { val t = readText(p); if (summary.isNullOrBlank()) summary = t.takeIf { it.isNotBlank() } }
                "content" -> {
                    val t = readText(p); val cur = summary
                    if (t.isNotBlank() && (cur.isNullOrBlank() || t.length > cur.length)) summary = t
                }
                "author" -> readAuthor(p)?.let { authors += it }
                "contributor" -> readAuthor(p)?.let { contribs += it }
                "issued", "published" -> readText(p).takeIf { it.isNotBlank() }?.let { published = it }
                "updated" -> { val t = readText(p); if (published.isNullOrBlank()) published = t.takeIf { it.isNotBlank() } }
                "publisher" -> publisher = readText(p).takeIf { it.isNotBlank() }
                "language" -> language = readText(p).takeIf { it.isNotBlank() }
                "identifier" -> { val t = readText(p); if (isbn == null) isbn = extractIsbn(t) }
                "series" -> {
                    val attrName = attr(p, "name"); val txt = readText(p)
                    if (series == null) series = (attrName ?: txt).takeIf { it.isNotBlank() }
                }
                "series_index" -> seriesIndex = readText(p).takeIf { it.isNotBlank() }
                "category" -> {
                    val label = attr(p, "label") ?: attr(p, "term")
                    if (!label.isNullOrBlank()) subjects += label.trim()
                    skip(p)
                }
                "link" -> {
                    val raw = readLink(p)
                    val url = resolveCatalogUrl(baseUrl, raw.href)
                    if (url.isBlank()) continue
                    val rel = raw.rel.lowercase()
                    when {
                        "opds-spec.org/image" in rel -> {
                            val isThumb = "thumbnail" in rel
                            if (coverUrl == null || (coverIsThumb && !isThumb)) {
                                coverUrl = url; coverIsThumb = isThumb
                            }
                        }
                        "opds-spec.org/acquisition" in rel && !isCatalogMime(raw.type) -> {
                            val borrow = raw.hasDrm || BORROW_RELS.any { it in rel } || raw.type.contains("text/html", true)
                            acq += AcquisitionLink(
                                url = url,
                                format = if (borrow) CatalogFormat.OTHER else CatalogFormat.fromMimeOrUrl(raw.type, url),
                                mimeType = raw.type.takeIf { it.isNotBlank() },
                                rel = raw.rel,
                                isBorrowOrWeb = borrow,
                                title = raw.title,
                            )
                        }
                        rel == "collection" -> if (series == null) series = raw.title?.takeIf { it.isNotBlank() }
                        rel == "alternate" && raw.type.contains("html", true) -> if (detailUrl == null) detailUrl = url
                        isCatalogMime(raw.type) && navCandidate == null ->
                            navCandidate = CatalogNavLink(raw.title ?: title.ifBlank { "Browse" }, url, raw.rel, raw.count)
                    }
                }
                else -> skip(p)
            }
        }
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return null to null
        if (acq.isEmpty() && navCandidate != null) {
            return null to navCandidate.copy(title = cleanTitle.ifBlank { navCandidate.title })
        }
        val hasDirect = acq.any { !it.isBorrowOrWeb }
        val entry = CatalogEntry(
            id = id.ifBlank { detailUrl ?: acq.firstOrNull()?.url ?: "$sourceId:$cleanTitle" },
            sourceId = sourceId,
            title = cleanTitle,
            authors = if (authors.isNotEmpty()) authors else contribs,
            summary = summary,
            coverUrl = coverUrl,
            language = language,
            published = published,
            publisher = publisher,
            series = series,
            seriesIndex = seriesIndex,
            isbn = isbn,
            subjects = subjects.distinct(),
            detailUrl = detailUrl,
            acquisitionLinks = acq.sortedBy { if (it.isBorrowOrWeb) 99 else it.format.rank },
            isBorrowOnly = !hasDirect && acq.any { it.isBorrowOrWeb },
        )
        return entry to null
    }

    private fun readAuthor(p: XmlPullParser): String? {
        var name: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.END_TAG && (p.name == "author" || p.name == "contributor")) break
            if (p.eventType == XmlPullParser.START_TAG) {
                if (p.name == "name") name = readText(p).takeIf { it.isNotBlank() } else skip(p)
            }
        }
        return name
    }

    private fun readLink(p: XmlPullParser): RawLink {
        val href = attr(p, "href").orEmpty()
        val rel = attr(p, "rel").orEmpty()
        val type = attr(p, "type").orEmpty()
        val title = attr(p, "title")?.takeIf { it.isNotBlank() }
        val count = attr(p, "count")?.toIntOrNull()
        val facetGroup = attr(p, "facetGroup")?.takeIf { it.isNotBlank() }
        val activeFacet = attr(p, "activeFacet").equals("true", true)
        var hasDrm = false
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> {
                    if (p.name == "indirectAcquisition") {
                        val t = attr(p, "type").orEmpty().lowercase()
                        if (DRM_TOKENS.any { it in t }) hasDrm = true
                    }
                    depth++
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return RawLink(href, rel, type, title, count, facetGroup, activeFacet, hasDrm)
    }

    private fun readText(p: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(p.text.orEmpty())
                XmlPullParser.START_TAG -> {
                    if (p.name in BLOCK_TAGS && sb.isNotEmpty()) sb.append(' ')
                    depth++
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return cleanCatalogText(sb.toString())
    }

    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
    }

    private fun attr(p: XmlPullParser, localName: String): String? {
        for (i in 0 until p.attributeCount) {
            if (p.getAttributeName(i) == localName) return p.getAttributeValue(i)
        }
        return null
    }

    private fun isCatalogMime(type: String): Boolean {
        val t = type.lowercase()
        return "opds-catalog" in t || "opds+json" in t || "atom+xml" in t
    }
}
