package com.citigen.reader.data.scientific

import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.File

data class ExtractedWebArticle(
    val title: String,
    val sourceUrl: String,
    val markdown: String,
    val wordCount: Int,
    val renderedViaCrawl4Ai: Boolean = false,
)

object WebArticleExtractor {

    private const val MIN_JSOUP_WORDS = 80

    suspend fun extract(
        url: String,
        fallbackTitle: String,
        crawl4aiEndpoint: String? = null,
        crawl4aiApiToken: String? = null,
    ): Result<ExtractedWebArticle> = withContext(Dispatchers.IO) {
        val jsoupResult = runCatching { extractWithJsoup(url, fallbackTitle) }
        val jsoupArticle = jsoupResult.getOrNull()

        val hasEnoughText = jsoupArticle != null && jsoupArticle.wordCount >= MIN_JSOUP_WORDS
        val endpoint = crawl4aiEndpoint?.trim().orEmpty()

        if (hasEnoughText || endpoint.isBlank()) {
            return@withContext jsoupResult.withFriendlyError()
        }

        val crawlResult = runCatching {
            extractWithCrawl4Ai(
                url = url,
                fallbackTitle = jsoupArticle?.title ?: fallbackTitle,
                endpoint = endpoint,
                apiToken = crawl4aiApiToken?.trim().orEmpty(),
            )
        }

        crawlResult.getOrNull()?.takeIf { it.wordCount > (jsoupArticle?.wordCount ?: 0) }
            ?.let { Result.success(it) }
            ?: jsoupResult.withFriendlyError()
    }

    /**
     * Raw HTTP errors from [PublicBookHttp] ("Catalog request failed (403)")
     * are meaningless for a web article. Name the status and the way out.
     */
    private fun Result<ExtractedWebArticle>.withFriendlyError(): Result<ExtractedWebArticle> =
        fold(
            onSuccess = { this },
            onFailure = { Result.failure(friendlyError(it)) },
        )

    private fun friendlyError(error: Throwable): Throwable {
        val code = Regex("\\((\\d{3})\\)").find(error.message.orEmpty())
            ?.groupValues?.get(1)
        val hint = when {
            code == "401" || code == "403" ->
                "This site refused access (HTTP $code). Use the Web button to read it in the browser view."
            code == "404" || code == "410" ->
                "This page no longer exists (HTTP $code)."
            code == "429" ->
                "This site is rate limiting requests (429). Wait a moment and try again."
            code != null && code.startsWith("5") ->
                "This site had a server error (HTTP $code). Try again later."
            else -> null
        }
        return if (hint != null) IllegalStateException(hint, error) else error
    }

    private suspend fun extractWithJsoup(url: String, fallbackTitle: String): ExtractedWebArticle {
        val html = PublicBookHttp.get(
            url = url,
            headers = mapOf("User-Agent" to "Mozilla/5.0 (Android 14; Mobile) Citigen/1.0"),
        )
        val doc = Jsoup.parse(html, url)
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.title().takeIf { it.isNotBlank() }
            ?: fallbackTitle

        doc.select(
            "script, style, nav, footer, header, aside, iframe, noscript, form, " +
                ".cookie, .cookie-banner, .ads, .sidebar, .menu, .breadcrumb, [role=navigation]",
        ).remove()

        val main: Element = doc.selectFirst(
            "article, main, [role=main], #mw-content-text, #content, .content, .article-body",
        ) ?: doc.body() ?: error("No readable text found on this page.")

        val md = buildString {
            main.select("h1, h2, h3, h4, p, li, blockquote, pre").forEach { el ->
                val text = el.text().trim()
                if (text.length > 2) {
                    when (el.tagName()) {
                        "h1" -> append("# $text\n\n")
                        "h2" -> append("## $text\n\n")
                        "h3", "h4" -> append("### $text\n\n")
                        "li" -> append("• $text\n")
                        "blockquote" -> append("> $text\n\n")
                        "pre" -> append("```\n$text\n```\n\n")
                        else -> append("$text\n\n")
                    }
                }
            }
        }.trim().ifBlank { doc.body().text().take(12_000) }

        return ExtractedWebArticle(
            title = title,
            sourceUrl = url,
            markdown = md,
            wordCount = countWords(md),
            renderedViaCrawl4Ai = false,
        )
    }

    private suspend fun extractWithCrawl4Ai(
        url: String,
        fallbackTitle: String,
        endpoint: String,
        apiToken: String,
    ): ExtractedWebArticle {
        val trimmed = endpoint.trimEnd('/')
        val targetUrl = if (trimmed.endsWith("/crawl", ignoreCase = true) ||
            trimmed.endsWith("/md", ignoreCase = true)
        ) {
            trimmed
        } else {
            "$trimmed/crawl"
        }

        val payload = JSONObject().apply {
            if (targetUrl.endsWith("/md", ignoreCase = true)) {
                put("url", url)
                put("f", "fit")
            } else {
                put("urls", JSONArray().put(url))
                put("priority", 8)
            }
        }.toString()

        val headers = buildMap {
            put("Accept", "application/json")
            if (apiToken.isNotBlank()) put("Authorization", "Bearer $apiToken")
        }

        val raw = PublicBookHttp.postJson(targetUrl, payload, headers)
        val root = JSONObject(raw)

        val markdown = if (root.has("results")) {
            val first = root.optJSONArray("results")?.optJSONObject(0)
                ?: error("Crawl4AI returned no results")
            extractMarkdownField(first)
        } else {
            extractMarkdownField(root)
        }.trim()

        if (markdown.isBlank()) error("Crawl4AI returned empty Markdown")

        val extractedTitle = root.optJSONArray("results")?.optJSONObject(0)
            ?.optJSONObject("metadata")?.optString("title")
            ?.takeIf { it.isNotBlank() }
            ?: fallbackTitle

        return ExtractedWebArticle(
            title = extractedTitle,
            sourceUrl = url,
            markdown = markdown,
            wordCount = countWords(markdown),
            renderedViaCrawl4Ai = true,
        )
    }

    private fun extractMarkdownField(obj: JSONObject): String {
        val mdNode = obj.opt("markdown")
        return when (mdNode) {
            is JSONObject -> mdNode.optString("fit_markdown")
                .ifBlank { mdNode.optString("raw_markdown") }
            is String -> mdNode
            else -> obj.optString("markdown_v2")
        }
    }

    private fun countWords(text: String): Int =
        text.split(Regex("\\s+")).count { it.isNotBlank() }

    fun saveMarkdown(dir: File, articleId: String, extracted: ExtractedWebArticle): File {
        if (!dir.exists()) dir.mkdirs()
        val safeName = articleId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        val file = File(dir, "$safeName.md")
        file.writeText(
            "# ${extracted.title}\n\nSource: ${extracted.sourceUrl}\n\n${extracted.markdown}",
        )
        return file
    }
}
