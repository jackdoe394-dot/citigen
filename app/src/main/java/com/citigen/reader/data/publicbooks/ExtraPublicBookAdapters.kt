package com.citigen.reader.data.publicbooks

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object ExtraPublicBookAdapters {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private const val MAILTO = "citigen@citigen.app"

    suspend fun searchDoab(
        query: String,
        language: String? = null,
        limit: Int = 15,
    ): List<PublicBookResult> = searchDspace7OrOpenAlex(
        baseUrl = "https://directory.doabooks.org",
        source = PublicBookSource.DOAB,
        idPrefix = "doab",
        query = query,
        language = language,
        limit = limit,
    )

    suspend fun searchOapen(
        query: String,
        language: String? = null,
        limit: Int = 15,
    ): List<PublicBookResult> = searchDspace7OrOpenAlex(
        baseUrl = "https://library.oapen.org",
        source = PublicBookSource.OAPEN,
        idPrefix = "oapen",
        query = query,
        language = language,
        limit = limit,
    )

    suspend fun searchWikisource(
        query: String,
        language: String? = null,
        limit: Int = 15,
    ): List<PublicBookResult> {
        val lang = language?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.length == 2 } ?: "en"
        val url = "https://$lang.wikisource.org/w/api.php" +
            "?action=query&list=search&srsearch=${encode(query.trim())}" +
            "&srnamespace=0&srlimit=${limit.coerceIn(1, 20)}&format=json"

        val raw = PublicBookHttp.get(
            url = url,
            headers = mapOf(
                "User-Agent" to PublicBookHttp.USER_AGENT,
                "Accept" to "application/json",
            ),
        )
        val root = json.parseToJsonElement(raw).jsonObject
        val results = root["query"]?.jsonObject?.get("search")?.jsonArray ?: return emptyList()

        return results.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val pageId = obj.text("pageid") ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val encodedPage = encode(title.replace(' ', '_'))
            val epubUrl = "https://ws-export.wmcloud.org/?lang=$lang&page=$encodedPage&format=epub"
            val detailUrl = "https://$lang.wikisource.org/wiki/$encodedPage"

            PublicBookResult(
                id = "ws_${lang}_$pageId",
                title = title,
                author = "Wikisource ($lang)",
                source = PublicBookSource.WIKISOURCE,
                format = PublicBookFormat.EPUB,
                language = lang,
                year = null,
                coverUrl = null,
                downloadUrl = epubUrl,
                detailUrl = detailUrl,
            )
        }
    }

    private suspend fun searchDspace7OrOpenAlex(
        baseUrl: String,
        source: PublicBookSource,
        idPrefix: String,
        query: String,
        language: String?,
        limit: Int,
    ): List<PublicBookResult> {
        val direct = runCatching {
            searchDspace7Discover(baseUrl, source, idPrefix, query, language, limit)
        }.getOrNull()
        if (!direct.isNullOrEmpty()) return direct

        // Fallback when Cloudflare WAF blocks mobile requests to directory.doabooks.org / library.oapen.org
        return searchOpenAlexBooks(
            source = source,
            idPrefix = idPrefix,
            query = query,
            language = language,
            limit = limit,
        )
    }

    private suspend fun searchDspace7Discover(
        baseUrl: String,
        source: PublicBookSource,
        idPrefix: String,
        query: String,
        language: String?,
        limit: Int,
    ): List<PublicBookResult> {
        val url = "$baseUrl/server/api/discover/search/objects" +
            "?query=${encode(query.trim())}&size=${limit.coerceIn(1, 20)}"
        val headers = mapOf(
            "User-Agent" to PublicBookHttp.USER_AGENT,
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "$baseUrl/",
        )
        val raw = PublicBookHttp.get(url, headers)
        val root = json.parseToJsonElement(raw).jsonObject
        val objects = root["_embedded"]?.jsonObject
            ?.get("searchResult")?.jsonObject
            ?.get("_embedded")?.jsonObject
            ?.get("objects")?.jsonArray
            ?: return emptyList()

        return objects.mapNotNull { entry ->
            val indexable = runCatching {
                entry.jsonObject["_embedded"]?.jsonObject?.get("indexableObject")?.jsonObject
            }.getOrNull() ?: return@mapNotNull null

            val uuid = indexable.text("uuid") ?: indexable.text("id") ?: return@mapNotNull null
            val metadataObj = runCatching { indexable["metadata"]?.jsonObject }.getOrNull()

            fun metaFirst(key: String): String? =
                metadataObj?.get(key)?.jsonArray?.firstOrNull()
                    ?.runCatching { jsonObject.text("value") }?.getOrNull()
                    ?.trim()?.takeIf { it.isNotBlank() }

            fun metaAll(key: String): List<String> =
                metadataObj?.get(key)?.jsonArray.orEmpty()
                    .mapNotNull { runCatching { it.jsonObject.text("value") }.getOrNull()?.trim() }
                    .filter { it.isNotBlank() }

            val title = indexable.text("name")?.trim()?.takeIf { it.isNotBlank() }
                ?: metaFirst("dc.title")
                ?: return@mapNotNull null
            val authors = (metaAll("dc.contributor.author") + metaAll("dc.contributor.editor"))
                .distinct()
                .joinToString(", ")
                .ifBlank { metaFirst("publisher.name") ?: source.label }
            val bookLang = metaFirst("dc.language")?.take(2)?.lowercase(Locale.ROOT)
            if (!language.isNullOrBlank() && bookLang != null && !bookLang.equals(language, true)) {
                return@mapNotNull null
            }

            val handle = indexable.text("handle")
            val detailUrl = handle?.let { "$baseUrl/handle/$it" }
                ?: metaFirst("dc.identifier.uri")
            val directFile = metaFirst("dc.identifier.uri")
                ?.takeIf { it.endsWith(".pdf", true) || it.endsWith(".epub", true) }

            PublicBookResult(
                id = "${idPrefix}_$uuid",
                title = title,
                author = authors,
                source = source,
                format = when {
                    directFile?.endsWith(".epub", true) == true -> PublicBookFormat.EPUB
                    directFile?.endsWith(".pdf", true) == true -> PublicBookFormat.PDF
                    else -> null
                },
                language = bookLang,
                year = metaFirst("dc.date.issued")?.take(4),
                coverUrl = null,
                downloadUrl = directFile,
                detailUrl = detailUrl,
            )
        }
    }

    private suspend fun searchOpenAlexBooks(
        source: PublicBookSource,
        idPrefix: String,
        query: String,
        language: String?,
        limit: Int,
    ): List<PublicBookResult> {
        val filters = buildList {
            add("type:book")
            add("is_oa:true")
            language?.trim()?.takeIf { it.length == 2 }?.let { add("language:${it.lowercase(Locale.ROOT)}") }
        }.joinToString(",")

        val url = "https://api.openalex.org/works" +
            "?search=${encode(query.trim())}" +
            "&filter=${encode(filters)}" +
            "&per-page=${limit.coerceIn(1, 20)}" +
            "&mailto=${encode(MAILTO)}"

        val raw = PublicBookHttp.get(
            url = url,
            headers = mapOf(
                "User-Agent" to PublicBookHttp.USER_AGENT,
                "Accept" to "application/json",
            ),
        )
        val results = json.parseToJsonElement(raw).jsonObject["results"]?.jsonArray
            ?: return emptyList()

        return results.mapNotNull { item ->
            val obj = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val oaId = obj.text("id")?.substringAfterLast("/") ?: return@mapNotNull null
            val title = obj.text("title")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null

            val authors = obj["authorships"]?.jsonArray.orEmpty()
                .mapNotNull { runCatching { it.jsonObject["author"]?.jsonObject?.text("display_name") }.getOrNull() }
                .filter { it.isNotBlank() }
                .joinToString(", ")
                .ifBlank { source.label }

            val location = listOfNotNull(
                runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull(),
                runCatching { obj["primary_location"]?.jsonObject }.getOrNull(),
            ).firstOrNull { it.text("pdf_url")?.isNotBlank() == true }
                ?: runCatching { obj["best_oa_location"]?.jsonObject }.getOrNull()

            val pdfUrl = location?.text("pdf_url")?.takeIf { it.startsWith("http") }
            val landingUrl = location?.text("landing_page_url")
                ?: runCatching { obj["open_access"]?.jsonObject?.text("oa_url") }.getOrNull()

            PublicBookResult(
                id = "${idPrefix}_oa_$oaId",
                title = title,
                author = authors,
                source = source,
                format = if (pdfUrl != null) PublicBookFormat.PDF else null,
                language = obj.text("language")?.take(2)?.lowercase(Locale.ROOT),
                year = obj.text("publication_year"),
                coverUrl = null,
                downloadUrl = pdfUrl,
                detailUrl = landingUrl ?: pdfUrl,
            )
        }
    }

    private fun JsonObject.text(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}
