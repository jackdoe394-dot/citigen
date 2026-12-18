package com.citigen.reader.news

import net.dankito.readability4j.Readability4J
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements

/**
 * Distraction-free article extraction with a conservative local fallback.
 *
 * Readability4J is the primary extractor, matching Read You's reader mode. If a
 * publisher's HTML is too unusual for it, CITIGEN falls back to a bounded Jsoup
 * scorer that respects feed-specific content selectors.
 */
object NewsReadabilityExtractor {
    data class Extraction(
        val text: String,
        val isFallback: Boolean = false,
    )

    private val extraContainers = listOf(
        "article",
        "[itemprop=articleBody]",
        "[role=main]",
        ".article-body",
        ".story-body",
        ".post-content",
        ".entry-content",
        ".article-content",
        ".content",
        "main",
    )

    fun extract(
        html: String,
        baseUri: String = "",
        preferredSelectors: String = "",
        maxChars: Int = 60_000,
    ): Extraction {
        extractWithReadability(html, baseUri, maxChars)?.let { return it }

        val document = Jsoup.parse(html, baseUri)
        document.select(
            "script, style, noscript, nav, header, footer, aside, form, iframe, " +
                "button, select, svg, [aria-hidden=true]",
        ).remove()

        val candidates = mutableListOf<Element>()
        (listOf(preferredSelectors) + extraContainers).forEach { selector ->
            if (selector.isBlank()) return@forEach
            runCatching { document.select(selector) }.getOrElse { Elements() }.forEach { element ->
                if (candidates.none { it === element }) candidates += element
            }
        }
        document.body().let { body ->
            if (candidates.none { it === body }) candidates += body
        }

        val best = candidates
            .mapNotNull { element -> score(element).takeIf { it > 0f }?.let { element to it } }
            .maxByOrNull { it.second }
            ?.first
            ?: document.body()

        val paragraphs = best.select("p").mapNotNull { element ->
            element.text()
                .replace(NEWS_WHITESPACE, " ")
                .trim()
                .takeIf { it.length >= 35 || (it.length >= 12 && it.contains(' ')) }
        }.distinct()

        val body = if (paragraphs.isNotEmpty()) {
            paragraphs.joinToString("\n\n")
        } else {
            best.text().replace(NEWS_WHITESPACE, " ").trim()
        }
        // Reaching this scorer means Readability4J did not produce a usable
        // article, so the result is a fallback even when it has paragraphs.
        return Extraction(body.take(maxChars), isFallback = true)
    }

    private fun extractWithReadability(
        html: String,
        baseUri: String,
        maxChars: Int,
    ): Extraction? = runCatching {
        val article = Readability4J(baseUri.ifBlank { "https://local.invalid/" }, html).parse()
        val paragraphs = article.articleContent?.select("p").orEmpty().mapNotNull { element ->
            element.text()
                .replace(NEWS_WHITESPACE, " ")
                .trim()
                .takeIf { it.length >= 35 || (it.length >= 12 && it.contains(' ')) }
        }.distinct()
        val candidate = if (paragraphs.isNotEmpty()) {
            paragraphs.joinToString("\n\n")
        } else {
            article.textContent.orEmpty().replace(NEWS_WHITESPACE, " ").trim()
        }
        candidate.takeIf { it.length >= 120 }?.let {
            Extraction(it.take(maxChars), isFallback = false)
        }
    }.getOrNull()

    private fun score(element: Element): Float {
        val text = element.text().trim()
        if (text.length < 100) return 0f
        val paragraphs = element.select("p")
        val paragraphText = paragraphs.joinToString(" ") { it.text() }
        if (paragraphText.isBlank() && paragraphs.isEmpty()) return 0f

        val density = paragraphText.length.toFloat() / text.length.toFloat().coerceAtLeast(1f)
        val score = paragraphText.length.toFloat() * 1.5f +
            paragraphs.size.coerceAtMost(40) * 45f +
            density * 120f

        // Penalise wide navigation shells that happen to contain a short story.
        val noisyLinks = element.select("a").size
        return (score - noisyLinks * 18f).coerceAtLeast(0f)
    }
}
