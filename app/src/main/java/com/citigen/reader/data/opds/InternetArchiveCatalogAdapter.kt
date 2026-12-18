package com.citigen.reader.data.opds

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder

class InternetArchiveCatalogAdapter(
    private val httpClient: CatalogHttpClient,
    private val sourceId: String = DefaultCatalogs.INTERNET_ARCHIVE_ID,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(
        query: String,
        language: String? = null,
        format: CatalogFormat? = null,
        page: Int = 1,
        rows: Int = DEFAULT_ROWS,
        publicDomainOnly: Boolean = false,
    ): CatalogFeed {
        val safePage = page.coerceAtLeast(1)
        val safeRows = rows.coerceIn(5, 50)
        val url = buildSearchUrl(query, language, format, safePage, safeRows, publicDomainOnly)
        val res = httpClient.get(url, accept = "application/json")
        val ok = res as? CatalogFetchResult.Success
            ?: throw CatalogHttpException(304, message = "Unexpected 304 without cached response.")
        return parseSearchResponse(ok.bodyText(), url, safePage, safeRows)
    }

    suspend fun searchFromUrl(url: String): CatalogFeed {
        val page = Regex("[?&]page=(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val rows = Regex("[?&]rows=(\\d+)").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: DEFAULT_ROWS
        val res = httpClient.get(url, accept = "application/json")
        val ok = res as? CatalogFetchResult.Success
            ?: throw CatalogHttpException(304, message = "Unexpected 304 without cached response.")
        return parseSearchResponse(ok.bodyText(), url, page, rows)
    }

    fun parseSearchResponse(
        rawJson: String,
        selfUrl: String,
        requestedPage: Int,
        rows: Int,
        isFromCache: Boolean = false,
        isOffline: Boolean = false,
    ): CatalogFeed {
        val trimmed = rawJson.trimStart()
        if (!trimmed.startsWith("{")) {
            throw CatalogHttpException(
                0,
                isHtmlErrorPage = trimmed.startsWith("<"),
                message = "Internet Archive returned a non-JSON page.",
            )
        }
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: throw CatalogHttpException(0, message = "Failed to parse Internet Archive response.")
        val response = root["response"] as? JsonObject
            ?: throw CatalogHttpException(0, message = "Missing 'response' block from Internet Archive.")
        val numFound = (response["numFound"] as? JsonPrimitive)?.intOrNull ?: 0
        val docs = response["docs"] as? JsonArray ?: JsonArray(emptyList())

        val entries = docs.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            val id = firstStr(d["identifier"]) ?: return@mapNotNull null
            val title = firstStr(d["title"]) ?: id
            val authors = strList(d["creator"])
            val collections = strList(d["collection"]).map { it.lowercase() }
            val restricted = firstStr(d["access-restricted-item"]).equals("true", true) ||
                "printdisabled" in collections || "inlibrary" in collections
            val detailUrl = "https://archive.org/details/${encodeSegment(id)}"
            CatalogEntry(
                id = "ia:$id",
                sourceId = sourceId,
                title = title,
                authors = authors,
                summary = firstStr(d["description"])?.let(::cleanCatalogText)?.take(600),
                coverUrl = "https://archive.org/services/img/${encodeSegment(id)}",
                language = firstStr(d["language"]),
                published = firstStr(d["year"]) ?: firstStr(d["date"]),
                publisher = firstStr(d["publisher"]),
                subjects = strList(d["subject"]).take(8),
                detailUrl = detailUrl,
                acquisitionLinks = if (restricted) listOf(borrowLink(detailUrl)) else emptyList(),
                isBorrowOnly = restricted,
                isLazyMetadata = !restricted,
                externalItemId = id,
            )
        }
        val cappedTotal = minOf(numFound, MAX_RESULTS)
        val nextUrl = if (requestedPage * rows < cappedTotal) replacePage(selfUrl, requestedPage + 1) else null
        val prevUrl = if (requestedPage > 1) replacePage(selfUrl, requestedPage - 1) else null
        return CatalogFeed(
            sourceId = sourceId,
            title = "Internet Archive",
            selfUrl = selfUrl,
            nextUrl = nextUrl,
            prevUrl = prevUrl,
            totalItems = numFound,
            entries = entries,
            isFromCache = isFromCache,
            isOffline = isOffline,
        )
    }

    suspend fun resolveDownloadLinks(entry: CatalogEntry): CatalogEntry {
        val id = entry.externalItemId ?: entry.id.removePrefix("ia:")
        val detailUrl = entry.detailUrl ?: "https://archive.org/details/${encodeSegment(id)}"
        if (entry.isBorrowOnly) {
            return entry.copy(isLazyMetadata = false, acquisitionLinks = listOf(borrowLink(detailUrl)))
        }
        val url = "https://archive.org/metadata/${encodeSegment(id)}"
        val res = httpClient.get(url, accept = "application/json")
        val ok = res as? CatalogFetchResult.Success
            ?: throw CatalogHttpException(304, message = "Unexpected 304 from metadata endpoint.")
        val root = runCatching { json.parseToJsonElement(ok.bodyText()) as? JsonObject }.getOrNull()
            ?: return entry.copy(isLazyMetadata = false, isBorrowOnly = true, acquisitionLinks = listOf(borrowLink(detailUrl)))
        val meta = root["metadata"] as? JsonObject
        if (firstStr(meta?.get("access-restricted-item")).equals("true", true)) {
            return entry.copy(isLazyMetadata = false, isBorrowOnly = true, acquisitionLinks = listOf(borrowLink(detailUrl)))
        }
        val files = root["files"] as? JsonArray ?: JsonArray(emptyList())
        val bestByFormat = linkedMapOf<CatalogFormat, Pair<Int, AcquisitionLink>>()
        files.forEach { el ->
            val f = el as? JsonObject ?: return@forEach
            if (firstStr(f["private"]).equals("true", true)) return@forEach
            val name = firstStr(f["name"]) ?: return@forEach
            val lower = name.lowercase()
            if (SKIP_SUFFIXES.any { lower.endsWith(it) } || SKIP_TOKENS.any { it in lower }) return@forEach
            val fmt = CatalogFormat.fromMimeOrUrl(firstStr(f["format"]), name)
            if (fmt == CatalogFormat.OTHER) return@forEach
            val score = fileQualityScore(lower, fmt)
            val link = AcquisitionLink(
                url = "https://archive.org/download/${encodeSegment(id)}/${encodePath(name)}",
                format = fmt,
                mimeType = fmt.mimeHint,
                rel = "http://opds-spec.org/acquisition/open-access",
                isBorrowOrWeb = false,
                title = name.substringAfterLast('/'),
            )
            val prev = bestByFormat[fmt]
            if (prev == null || score < prev.first) bestByFormat[fmt] = score to link
        }
        val links = bestByFormat.values.map { it.second }.sortedBy { it.format.rank }
        return if (links.isEmpty()) {
            entry.copy(isLazyMetadata = false, isBorrowOnly = true, acquisitionLinks = listOf(borrowLink(detailUrl)))
        } else {
            entry.copy(isLazyMetadata = false, isBorrowOnly = false, acquisitionLinks = links)
        }
    }

    private fun buildSearchUrl(
        query: String, language: String?, format: CatalogFormat?, page: Int, rows: Int, publicDomainOnly: Boolean,
    ): String {
        val clean = query.replace(LUCENE_SPECIAL, " ").trim().replace(Regex("\\s+"), " ")
        val clauses = mutableListOf("mediatype:(texts)")
        if (clean.isNotEmpty()) {
            val terms = clean.split(' ').filter { it.isNotBlank() }.take(8).joinToString(" AND ")
            clauses += "(title:($terms) OR creator:($terms) OR subject:($terms))"
        }
        if (publicDomainOnly || clean.isEmpty()) clauses += "-access-restricted-item:true"
        if (!language.isNullOrBlank()) {
            val lang = language.replace(Regex("[^a-zA-Z0-9_-]"), "")
            if (lang.isNotEmpty()) clauses += "language:($lang)"
        }
        val fmtToken = when (format) {
            CatalogFormat.EPUB -> "EPUB"
            CatalogFormat.PDF -> "PDF"
            CatalogFormat.DJVU -> "DjVu"
            CatalogFormat.MOBI -> "MOBI"
            CatalogFormat.TXT -> "Text"
            else -> null
        }
        if (fmtToken != null) clauses += "format:($fmtToken)"
        val fields = listOf(
            "identifier", "title", "creator", "year", "date", "publisher",
            "language", "description", "subject", "access-restricted-item", "collection",
        ).joinToString("&") { "fl[]=$it" }
        val sortPart = if (clean.isEmpty()) "&sort[]=downloads+desc" else ""
        return "https://archive.org/advancedsearch.php?q=${enc(clauses.joinToString(" AND "))}" +
            "&$fields$sortPart&rows=$rows&page=$page&output=json"
    }

    private fun fileQualityScore(lower: String, fmt: CatalogFormat): Int = when {
        fmt == CatalogFormat.PDF && "_text.pdf" in lower -> 2
        fmt == CatalogFormat.PDF && "_bw.pdf" in lower -> 3
        fmt == CatalogFormat.TXT && "_djvu.txt" in lower -> 2
        else -> 1
    }

    private fun borrowLink(detailUrl: String) = AcquisitionLink(
        url = detailUrl,
        format = CatalogFormat.OTHER,
        rel = "http://opds-spec.org/acquisition/borrow",
        isBorrowOrWeb = true,
        title = "Borrow / View on Web",
    )

    private fun replacePage(url: String, page: Int): String =
        if (Regex("[?&]page=\\d+").containsMatchIn(url)) url.replace(Regex("([?&]page=)\\d+"), "$1$page")
        else "$url&page=$page"

    private fun firstStr(el: JsonElement?): String? = when (el) {
        is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        is JsonArray -> el.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        else -> null
    }

    private fun strList(el: JsonElement?): List<String> = when (el) {
        is JsonPrimitive -> listOfNotNull(el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() })
        is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
        else -> emptyList()
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
    private fun encodeSegment(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
    private fun encodePath(path: String): String = path.split('/').joinToString("/") { encodeSegment(it) }

    companion object {
        const val DEFAULT_ROWS = 25
        private const val MAX_RESULTS = 10_000
        private val LUCENE_SPECIAL = Regex("[+\\-&|!(){}\\[\\]^\"~*?:\\\\/]")
        private val SKIP_SUFFIXES = listOf("_meta.xml", "_files.xml", "_reviews.xml", "_archive.torrent", "_djvu.xml", "_scandata.xml", "_jp2.zip")
        private val SKIP_TOKENS = listOf("_encrypted", "lcp", "acs")
    }
}
