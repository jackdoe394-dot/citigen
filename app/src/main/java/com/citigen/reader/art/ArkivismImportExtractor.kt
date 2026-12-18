package com.citigen.reader.art

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** A confirmed-enough artwork preview ready for the import sheet. */
data class ImportedArtworkDraft(
    val imageUrl: String,
    val title: String,
    val artistAndMuseum: String,
    val sourceUrl: String,
)

/**
 * Turns a link shared from Arkivism (or a directly shared image) into an
 * artwork draft by reading its OpenGraph metadata.
 */
class ArkivismImportExtractor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    suspend fun extractFromSharedText(sharedText: String): Result<ImportedArtworkDraft> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = findUrl(sharedText)
                    ?: error("No valid URL found in shared text.")

                // 1. Direct image URL shared via long-press -> "Share image".
                if (isDirectImage(url)) {
                    return@runCatching ImportedArtworkDraft(
                        imageUrl = url,
                        title = "Untitled Artwork",
                        artistAndMuseum = "Public Domain (via Arkivism)",
                        sourceUrl = url,
                    )
                }

                // 2. Webpage URL -> parse its OpenGraph tags.
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android) Citigen")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()

                val html = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Failed to load page (${response.code})")
                    response.body?.string() ?: error("Empty response body")
                }

                val rawImage = extractMetaContent(html, "og:image")
                    ?: extractMetaContent(html, "og:image:url")
                    ?: extractMetaContent(html, "twitter:image")
                    ?: extractMetaContent(html, "twitter:image:src")
                    ?: error("No artwork image found on this page.")
                val image = resolveUrl(url, rawImage)

                val rawTitle = extractMetaContent(html, "og:title")
                    ?: extractMetaContent(html, "twitter:title")
                    ?: extractDocumentTitle(html)
                    ?: "Untitled Artwork"
                val title = rawTitle
                    .substringBefore(" - Arkivism")
                    .substringBefore(" | Arkivism")
                    .substringBefore(" — Arkivism")
                    .trim()
                    .ifBlank { "Untitled Artwork" }

                val description = (
                    extractMetaContent(html, "og:description")
                        ?: extractMetaContent(html, "twitter:description")
                    )
                    ?.take(160)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "CC0 Public Domain (via Arkivism)"

                ImportedArtworkDraft(
                    imageUrl = image,
                    title = title,
                    artistAndMuseum = description,
                    sourceUrl = url,
                )
            }
        }

    private fun findUrl(sharedText: String): String? =
        Regex("""https?://\S+""").find(sharedText)?.value
            ?.trimEnd('.', ',', ';', ':', ')', ']', '}', '>', '"', '\'')

    private fun isDirectImage(url: String): Boolean =
        url.matches(Regex(""".*\.(jpg|jpeg|png|webp|gif)(\?.*)?$""", RegexOption.IGNORE_CASE))

    /** Resolves protocol-relative and relative og:image values against the page URL. */
    private fun resolveUrl(pageUrl: String, maybeRelative: String): String {
        val value = maybeRelative.trim()
        return runCatching { URI(pageUrl).resolve(value).toString() }
            .getOrDefault(value)
    }

    private fun extractMetaContent(html: String, property: String): String? {
        // Handles both property="..." content="..." and content="..." property="...".
        val pattern1 = Regex(
            """<meta[^>]+(?:property|name)=["']$property["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        val pattern2 = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$property["']""",
            RegexOption.IGNORE_CASE,
        )
        val raw = pattern1.find(html)?.groupValues?.get(1)
            ?: pattern2.find(html)?.groupValues?.get(1)
            ?: return null
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
    }

    private fun extractDocumentTitle(html: String): String? =
        Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }
            ?.trim()
}
