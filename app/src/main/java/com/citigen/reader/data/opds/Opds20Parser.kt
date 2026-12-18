package com.citigen.reader.data.opds

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

object Opds20Parser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val BORROW_RELS = listOf("/borrow", "/buy", "/subscribe", "/sample")
    private val DRM_TOKENS = listOf("adobe", "lcp", "drm", "acs")

    fun parse(
        sourceId: String,
        rawJson: String,
        baseUrl: String,
        isFromCache: Boolean = false,
        isOffline: Boolean = false,
    ): CatalogFeed {
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: throw CatalogHttpException(
                0,
                isHtmlErrorPage = rawJson.trimStart().startsWith("<"),
                message = "Invalid OPDS 2.0 JSON feed.",
            )
        val meta = root["metadata"] as? JsonObject
        val title = localizedText(meta?.get("title")).orEmpty().ifBlank { sourceId }
        val totalItems = (meta?.get("numberOfItems") as? JsonPrimitive)?.intOrNull

        var selfUrl = baseUrl
        var nextUrl: String? = null
        var prevUrl: String? = null
        var searchUrl: String? = null
        (root["links"] as? JsonArray)?.forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val href = resolveCatalogUrl(baseUrl, str(obj["href"]).orEmpty())
            if (href.isBlank()) return@forEach
            val rs = rels(obj)
            when {
                "self" in rs -> selfUrl = href
                "next" in rs -> nextUrl = href
                "previous" in rs || "prev" in rs -> prevUrl = href
                "search" in rs -> if (searchUrl == null) searchUrl = href
            }
        }

        val navLinks = (root["navigation"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.let { o -> parseNavLink(o, baseUrl) }
        }.orEmpty()

        val facets = (root["facets"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val ft = localizedText((o["metadata"] as? JsonObject)?.get("title")) ?: return@mapNotNull null
            val links = (o["links"] as? JsonArray)?.mapNotNull { l ->
                (l as? JsonObject)?.let { parseNavLink(it, baseUrl) }
            }.orEmpty()
            if (links.isEmpty()) null else CatalogFacet(ft, links)
        }.orEmpty()

        val groups = (root["groups"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonObject)?.let { parseGroup(sourceId, it, baseUrl) }
        }.orEmpty()

        val entries = (root["publications"] as? JsonArray)?.mapNotNull { el ->
            (el as? JsonObject)?.let { parsePublication(sourceId, it, baseUrl) }
        }.orEmpty()

        return CatalogFeed(
            sourceId = sourceId,
            title = title,
            selfUrl = selfUrl,
            nextUrl = nextUrl,
            prevUrl = prevUrl,
            searchUrl = searchUrl,
            totalItems = totalItems,
            groups = groups,
            navigationLinks = navLinks,
            facets = facets,
            entries = entries,
            isFromCache = isFromCache,
            isOffline = isOffline,
            isOpds20 = true,
        )
    }

    private fun parseGroup(sourceId: String, obj: JsonObject, baseUrl: String): CatalogGroup {
        val meta = obj["metadata"] as? JsonObject
        val title = localizedText(meta?.get("title")).orEmpty().ifBlank { "Collection" }
        var moreUrl: String? = null
        (obj["links"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val rs = rels(o)
            if (moreUrl == null && ("self" in rs || "alternate" in rs)) {
                moreUrl = resolveCatalogUrl(baseUrl, str(o["href"]).orEmpty()).takeIf { it.isNotBlank() }
            }
        }
        val links = (obj["navigation"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.let { o -> parseNavLink(o, baseUrl) }
        }.orEmpty()
        val entries = (obj["publications"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.let { o -> parsePublication(sourceId, o, baseUrl) }
        }.orEmpty()
        return CatalogGroup(title, moreUrl, entries, links)
    }

    private fun parsePublication(sourceId: String, obj: JsonObject, baseUrl: String): CatalogEntry? {
        val meta = obj["metadata"] as? JsonObject ?: return null
        val title = localizedText(meta["title"])?.trim().orEmpty()
        if (title.isEmpty()) return null
        val identifier = str(meta["identifier"])
        val isbn = extractIsbn(identifier) ?: extractIsbn(str(meta["isbn"]))
        val authors = namesOf(meta["author"])
        val publisher = namesOf(meta["publisher"]).firstOrNull()
        val language = when (val l = meta["language"]) {
            is JsonPrimitive -> l.contentOrNull?.takeIf { it.isNotBlank() }
            is JsonArray -> l.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            else -> null
        }
        val published = str(meta["published"]) ?: str(meta["modified"])
        val summary = (localizedText(meta["description"]) ?: localizedText(meta["subtitle"]))
            ?.let(::cleanCatalogText)?.takeIf { it.isNotBlank() }
        val subjects = namesOf(meta["subject"])
        val seriesObj = ((meta["belongsTo"] as? JsonObject)?.get("series")).let {
            when (it) {
                is JsonObject -> it
                is JsonArray -> it.firstOrNull() as? JsonObject
                else -> null
            }
        }
        val series = localizedText(seriesObj?.get("name"))
        val seriesIndex = (seriesObj?.get("position") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        var coverUrl: String? = (obj["images"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?.firstNotNullOfOrNull { img ->
                resolveCatalogUrl(baseUrl, str(img["href"]).orEmpty()).takeIf { it.isNotBlank() }
            }
        var detailUrl: String? = null
        val acq = mutableListOf<AcquisitionLink>()
        (obj["links"] as? JsonArray)?.forEach { el ->
            val l = el as? JsonObject ?: return@forEach
            val href = resolveCatalogUrl(baseUrl, str(l["href"]).orEmpty())
            if (href.isBlank()) return@forEach
            val type = str(l["type"]).orEmpty()
            val lt = type.lowercase()
            val rs = rels(l)
            val relJoined = rs.joinToString(" ")
            when {
                rs.any { "opds-spec.org/image" in it } -> if (coverUrl == null) coverUrl = href
                rs.any { "opds-spec.org/acquisition" in it } &&
                    "opds+json" !in lt && "atom+xml" !in lt && "opds-catalog" !in lt -> {
                    val borrow = hasDrmIndirect(l) || BORROW_RELS.any { b -> rs.any { b in it } } || "text/html" in lt
                    acq += AcquisitionLink(
                        url = href,
                        format = if (borrow) CatalogFormat.OTHER else CatalogFormat.fromMimeOrUrl(type, href),
                        mimeType = type.takeIf { it.isNotBlank() },
                        rel = relJoined,
                        isBorrowOrWeb = borrow,
                        title = str(l["title"]),
                    )
                }
                "alternate" in rs && "text/html" in lt -> if (detailUrl == null) detailUrl = href
            }
        }
        val hasDirect = acq.any { !it.isBorrowOrWeb }
        return CatalogEntry(
            id = identifier?.takeIf { it.isNotBlank() } ?: detailUrl ?: acq.firstOrNull()?.url ?: "$sourceId:$title",
            sourceId = sourceId,
            title = title,
            authors = authors,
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
    }

    private fun parseNavLink(obj: JsonObject, baseUrl: String): CatalogNavLink? {
        val href = resolveCatalogUrl(baseUrl, str(obj["href"]).orEmpty())
        if (href.isBlank()) return null
        val count = ((obj["properties"] as? JsonObject)?.get("numberOfItems") as? JsonPrimitive)?.intOrNull
        return CatalogNavLink(
            title = str(obj["title"]) ?: href,
            url = href,
            rel = rels(obj).firstOrNull().orEmpty(),
            count = count,
        )
    }

    private fun hasDrmIndirect(link: JsonObject): Boolean {
        val list = ((link["properties"] as? JsonObject)?.get("indirectAcquisition") as? JsonArray) ?: return false
        return list.any { el ->
            val o = el as? JsonObject ?: return@any false
            val t = str(o["type"]).orEmpty().lowercase()
            DRM_TOKENS.any { it in t } || (o["child"] as? JsonArray)?.any { c ->
                val ct = str((c as? JsonObject)?.get("type")).orEmpty().lowercase()
                DRM_TOKENS.any { it in ct }
            } == true
        }
    }

    private fun rels(obj: JsonObject): List<String> = when (val r = obj["rel"]) {
        is JsonPrimitive -> r.contentOrNull?.lowercase()?.split(' ')?.filter { it.isNotBlank() }.orEmpty()
        is JsonArray -> r.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
        else -> emptyList()
    }

    private fun namesOf(el: JsonElement?): List<String> = when (el) {
        is JsonPrimitive -> listOfNotNull(el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() })
        is JsonObject -> listOfNotNull((localizedText(el["name"]) ?: str(el["code"]))?.trim()?.takeIf { it.isNotEmpty() })
        is JsonArray -> el.flatMap { namesOf(it) }
        else -> emptyList()
    }

    private fun localizedText(el: JsonElement?): String? = when (el) {
        is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        is JsonObject -> (str(el["en"]) ?: el.values.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull })
            ?.trim()?.takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun str(el: JsonElement?): String? = (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}

object OpdsFeedParser {
    fun parse(
        sourceId: String,
        bodyBytes: ByteArray,
        contentType: String?,
        baseUrl: String,
        isFromCache: Boolean = false,
        isOffline: Boolean = false,
    ): CatalogFeed {
        val text = bodyBytes.toString(Charsets.UTF_8)
        val trimmed = text.trimStart()
        val ct = contentType.orEmpty().lowercase()
        val isHtml = ("text/html" in ct && "xml" !in ct && "json" !in ct) ||
            trimmed.take(200).lowercase().let { it.startsWith("<!doctype html") || it.startsWith("<html") }
        if (isHtml) {
            throw CatalogHttpException(0, isHtmlErrorPage = true, message = "Expected OPDS feed, got an HTML page.")
        }
        val isJson = "opds+json" in ct || ("json" in ct && "xml" !in ct) || trimmed.startsWith("{")
        return if (isJson) Opds20Parser.parse(sourceId, text, baseUrl, isFromCache, isOffline)
        else Opds12Parser.parse(sourceId, text, baseUrl, isFromCache, isOffline)
    }
}
