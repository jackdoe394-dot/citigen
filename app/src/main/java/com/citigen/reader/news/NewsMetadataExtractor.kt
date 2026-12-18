package com.citigen.reader.news

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup

data class NewsMetadata(
    val title: String = "",
    val description: String = "",
    val imageUrl: String? = null,
    val author: String? = null,
    val publishedAt: Long = 0L,
)

/** Extracts Open Graph, Twitter Card, JSON-LD and common article metadata. */
object NewsMetadataExtractor {
    fun parse(html: String): NewsMetadata {
        if (html.isBlank()) return NewsMetadata()
        val doc = Jsoup.parse(html)
        fun meta(vararg keys: String): String {
            keys.forEach { key ->
                val tag = doc.selectFirst("meta[property=$key], meta[name=$key], meta[itemprop=$key]")
                val value = tag?.attr("content")?.trim().orEmpty()
                if (value.isNotBlank()) return value
            }
            return ""
        }

        val title = cleanNewsText(
            meta("og:title", "twitter:title").ifBlank { doc.title() },
        )
        val description = cleanNewsText(
            meta("og:description", "twitter:description", "description"),
        )
        val image = absoluteNewsUrl(
            meta("og:image", "twitter:image", "twitter:image:src", "image")
                .ifBlank { doc.selectFirst("link[rel=image_src]")?.attr("href") },
        )
        val author = cleanNewsText(
            meta("article:author", "author")
                .ifBlank { doc.selectFirst("[rel=author]")?.text().orEmpty() },
        ).takeIf { it.isNotBlank() }
        val published = parseFlexibleDate(
            meta("article:published_time", "datePublished", "date", "pubdate", "lastmod"),
        )

        val jsonLd = doc.select("script[type=application/ld+json]").mapNotNull { script ->
            runCatching { NewsHttp.json.parseToJsonElement(script.data()) }.getOrNull()
        }
        val ldTitle = jsonLd.firstNotNullOfOrNull { firstString(it, "headline") }.orEmpty()
        val ldDescription = jsonLd.firstNotNullOfOrNull {
            firstString(it, "description", "abstract")
        }.orEmpty()
        val ldImage = jsonLd.firstNotNullOfOrNull { firstString(it, "image", "thumbnailUrl") }
        val ldAuthor = jsonLd.firstNotNullOfOrNull { firstString(it, "author", "creator") }
        val ldDate = jsonLd.firstNotNullOfOrNull {
            firstString(it, "datePublished", "dateCreated", "uploadDate")
        }

        return NewsMetadata(
            title = ldTitle.ifBlank { title },
            description = description.ifBlank { ldDescription },
            imageUrl = image ?: ldImage?.let { absoluteNewsUrl(it) },
            author = author ?: ldAuthor?.let { cleanNewsText(it).takeIf { v -> v.isNotBlank() } },
            publishedAt = published.takeIf { it > 0 } ?: parseFlexibleDate(ldDate),
        )
    }

    private fun firstString(element: JsonElement, vararg keys: String): String? {
        when (element) {
            is JsonArray -> element.forEach { nested ->
                firstString(nested, *keys)?.let { return it }
            }
            is JsonObject -> {
                keys.forEach { key ->
                    when (val value = element[key]) {
                        is JsonPrimitive -> value.content.takeIf { it.isNotBlank() }?.let { return it }
                        is JsonObject -> {
                            value["name"]?.let { name ->
                                if (name is JsonPrimitive && name.content.isNotBlank()) {
                                    return name.content
                                }
                            }
                            firstString(value, "name")?.let { return it }
                        }
                        is JsonArray -> firstString(value, "name")?.let { return it }
                        else -> Unit
                    }
                }
                element.values.forEach { nested ->
                    firstString(nested, *keys)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }
}
