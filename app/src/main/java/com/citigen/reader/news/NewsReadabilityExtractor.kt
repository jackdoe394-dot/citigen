package com.citigen.reader.news

import net.dankito.readability4j.extended.Readability4JExtended
import okhttp3.CookieJar
import okhttp3.Request
import org.json.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.select.Elements
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

object NewsReadabilityExtractor {
    data class Extraction(val text: String, val isFallback: Boolean = false)
    private data class Page(val html: String, val url: String)
    private data class Cand(val text: String, val score: Float, val structured: Boolean)

    private const val MOB_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val DESK_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val STRIP_Q = setOf("utm_source","utm_medium","utm_campaign","utm_term","utm_content","utm_id","fbclid","gclid","gbraid","wbraid","mc_cid","mc_eid","smid","smtyp","taid","guccounter","cmpid","ito")
    private val CONTAINERS = listOf("article","[itemprop=articleBody]","[data-testid=article-body]","[role=main]",".article-body",".article__body",".story-body",".post-content",".entry-content",".article-content",".content","main")
    private val JUNK = Regex("(?i)(paywall|piano|tp-modal|regwall|metered|meter-|subscribe|subscription|newsletter|cookie|consent|gdpr|cmp-|advert|ad-slot|ad-unit|outbrain|taboola|related-|recommended|recirc|share-bar|comments|breadcrumb|promo-|signup|login-wall|barrier)")
    private val BOILER = Regex("(?i)(please enable js|please enable javascript|disable any ad ?blocker|already a subscriber|subscribe to continue|subscribe now|sign up for our|create a free account|log in to (continue|read)|we value your privacy|accept all cookies|skip advertisement|continue reading the main story|^advertisement$|^supported by$)")

    private val client by lazy {
        NewsHttp.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(true).followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
    }

    fun fetchAndExtract(
        url: String,
        preferredSelectors: String = "",
        maxChars: Int = 60_000,
        maxBytes: Int = 4 * 1024 * 1024,
        onHtmlFetched: (String) -> Unit = {},
    ): Extraction? {
        val page = fetchHtml(cleanUrl(url), maxBytes) ?: return null
        runCatching { onHtmlFetched(page.html) }
        val primary = extract(page.html, page.url, preferredSelectors, maxChars)
        if (!primary.isFallback && primary.text.length >= 700) return primary
        val amp = runCatching {
            Jsoup.parse(page.html, page.url).selectFirst("link[rel=amphtml][href]")
                ?.absUrl("href")?.trim()?.takeIf { it.startsWith("http") }
        }.getOrNull()
        if (!amp.isNullOrBlank() && amp != page.url) {
            fetchHtml(amp, maxBytes)?.let { ap ->
                val ax = extract(ap.html, ap.url, preferredSelectors, maxChars)
                if ((primary.isFallback && !ax.isFallback && ax.text.length >= 250) || ax.text.length > primary.text.length + 150) return ax
            }
        }
        return primary
    }

    private fun fetchHtml(url: String, maxBytes: Int): Page? {
        val a = get(url, maxBytes, MOB_UA, null)
        if (a != null && a.html.length >= 500 && !isChallenge(a.html)) return a
        val b = get(url, maxBytes, DESK_UA, "https://www.google.com/")
        return if (b != null && b.html.length > (a?.html?.length ?: 0)) b else a ?: b
    }

    private fun get(url: String, maxBytes: Int, ua: String, ref: String?): Page? = try {
        val rb = Request.Builder().url(url).header("User-Agent", ua)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9,ro;q=0.8").header("DNT", "1")
        if (ref != null) rb.header("Referer", ref)
        client.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val b = r.body ?: return null
            val ct = b.contentType()?.toString()?.lowercase(Locale.ROOT).orEmpty()
            if (ct.isNotEmpty() && !ct.contains("html") && !ct.contains("xml") && !ct.contains("text/")) return null
            val cs = b.contentType()?.charset(StandardCharsets.UTF_8) ?: StandardCharsets.UTF_8
            val out = ByteArrayOutputStream(); val buf = ByteArray(16384)
            b.byteStream().use { inp ->
                while (out.size() < maxBytes) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, minOf(n, maxBytes - out.size()))
                }
            }
            val html = String(out.toByteArray(), cs)
            if (html.isBlank()) null else Page(html, r.request.url.toString())
        }
    } catch (c: CancellationException) { throw c } catch (_: Exception) { null }

    private fun cleanUrl(raw: String): String = runCatching {
        val u = URI(raw.trim()); val q = u.rawQuery ?: return raw
        val kept = q.split("&").filter { it.isNotBlank() && it.substringBefore('=').lowercase(Locale.ROOT) !in STRIP_Q }
        URI(u.scheme, u.rawAuthority, u.rawPath, kept.joinToString("&").ifBlank { null }, null).toASCIIString()
    }.getOrDefault(raw)

    private fun isChallenge(h: String) = h.length <= 25_000 && h.lowercase(Locale.ROOT).let {
        it.contains("cf-browser-verification") || it.contains("just a moment...") || it.contains("verify you are human")
    }

    fun extract(html: String, baseUri: String = "", preferredSelectors: String = "", maxChars: Int = 60_000): Extraction {
        val base = baseUri.ifBlank { "https://local.invalid/" }
        val raw = Jsoup.parse(html, base)
        val cands = mutableListOf<Cand>()
        fromJsonLd(raw)?.let { cands += Cand(it, cScore(it, 1.05f), true) }
        fromNextData(raw)?.let { cands += Cand(it, cScore(it, 0.98f), true) }
        val doc = raw.clone(); cleanDoc(doc)
        fromReadability(doc.outerHtml(), base)?.let { cands += Cand(it, cScore(it, 1.15f), true) }
        fromJsoup(doc, preferredSelectors)?.let { cands += Cand(it, cScore(it, 1.0f), false) }
        val win = cands.maxByOrNull { it.score }
        val text = win?.text?.take(maxChars).orEmpty()
        val paras = text.split("\n\n").count { it.length >= 40 }
        val ok = text.length >= 400 || (text.length >= 240 && paras >= 2)
        return Extraction(text, !ok || (win?.structured == false && text.length < 600))
    }

    private fun cleanDoc(doc: Document) {
        doc.select("script,style,noscript,nav,header,footer,aside,form,iframe,button,select,svg,canvas,dialog,[aria-hidden=true],[hidden],[role=navigation],[role=banner],[role=contentinfo],[role=complementary],[role=dialog]").remove()
        val drop = mutableListOf<Element>()
        doc.body()?.select("*")?.forEach { el ->
            if (el.tagName().lowercase(Locale.ROOT) in setOf("html","body","main","article")) return@forEach
            val a = "${el.id()} ${el.className()} ${el.attr("data-testid")} ${el.attr("data-component")}"
            if (a.isBlank() || !JUNK.containsMatchIn(a)) return@forEach
            val ps = el.select("p")
            if (ps.size >= 3 || ps.sumOf { it.text().length } >= 400) return@forEach
            drop += el
        }
        drop.forEach { if (it.parent() != null) it.remove() }
    }

    private fun fromReadability(html: String, base: String): String? = runCatching {
        val art = Readability4JExtended(base, html).parse()
        val blks = art.articleContent?.let { blocks(it) }.orEmpty()
        val t = if (blks.isNotEmpty()) blks.joinToString("\n\n")
        else cleanLines(art.textContent.orEmpty().split(Regex("\n+"))).joinToString("\n\n")
        t.takeIf { it.length >= 120 }
    }.getOrNull()

    private fun fromJsoup(doc: Document, pref: String): String? {
        val cands = mutableListOf<Element>()
        (listOf(pref) + CONTAINERS).forEach { sel ->
            if (sel.isNotBlank()) runCatching { doc.select(sel) }.getOrElse { Elements() }
                .forEach { el -> if (cands.none { it === el }) cands += el }
        }
        doc.body()?.let { b -> if (cands.none { it === b }) cands += b }
        val best = cands.mapNotNull { e -> elScore(e).takeIf { it > 0f }?.let { e to it } }
            .maxByOrNull { it.second }?.first ?: doc.body() ?: return null
        val blks = blocks(best)
        val body = if (blks.isNotEmpty()) blks.joinToString("\n\n") else best.text().replace(NEWS_WHITESPACE, " ").trim()
        return body.takeIf { it.length >= 80 && !isBoiler(it) }
    }

    private fun fromJsonLd(doc: Document): String? {
        val out = mutableListOf<String>()
        doc.select("script[type*=ld+json]").forEach { s ->
            val r = s.data().trim(); if (r.isNotBlank()) runCatching { walkLd(JSONTokener(r).nextValue(), out, 0) }
        }
        val best = out.maxByOrNull { it.length } ?: return null
        val u = Parser.unescapeEntities(best, false)
        val lines = if ('<' in u && '>' in u) {
            val f = Jsoup.parseBodyFragment(u); blocks(f.body()).ifEmpty { f.text().split(Regex("\n+")) }
        } else u.split(Regex("\r?\n+"))
        return cleanLines(lines).joinToString("\n\n").takeIf { it.length >= 250 }
    }

    private fun walkLd(n: Any?, out: MutableList<String>, d: Int) {
        if (n == null || d > 6) return
        when (n) {
            is JSONArray -> for (i in 0 until n.length()) walkLd(n.opt(i), out, d + 1)
            is JSONObject -> {
                n.optString("articleBody").trim().takeIf { it.length >= 180 }?.let { out += it }
                if (n.opt("@type")?.toString().orEmpty().contains("Article", true))
                    n.optString("text").trim().takeIf { it.length >= 250 }?.let { out += it }
                listOf("@graph","mainEntity","mainEntityOfPage","hasPart").forEach { if (n.has(it)) walkLd(n.opt(it), out, d + 1) }
            }
        }
    }

    private fun fromNextData(doc: Document): String? {
        val r = doc.selectFirst("script#__NEXT_DATA__")?.data()?.trim().orEmpty()
        if (r.length < 200) return null
        val ps = LinkedHashSet<String>(); val cnt = intArrayOf(0)
        runCatching { walkNext(JSONTokener(r).nextValue(), ps, 0, cnt) }
        return ps.takeIf { it.size >= 3 }?.joinToString("\n\n")?.takeIf { it.length >= 450 }
    }

    private fun walkNext(n: Any?, out: LinkedHashSet<String>, d: Int, cnt: IntArray) {
        if (n == null || d > 14 || cnt[0] > 4000) return; cnt[0]++
        when (n) {
            is JSONArray -> for (i in 0 until n.length()) walkNext(n.opt(i), out, d + 1, cnt)
            is JSONObject -> n.keys().forEach { k ->
                val v = n.opt(k)
                if (v is String && k.lowercase(Locale.ROOT) in setOf("articlebody","paragraph","text","body","markup","html")) {
                    val t = (if ('<' in v && '>' in v) Jsoup.parseBodyFragment(v).text() else Parser.unescapeEntities(v, false))
                        .replace(NEWS_WHITESPACE, " ").trim()
                    if (t.length in 45..4000 && t.count { it == ' ' } >= 6 && !t.startsWith("http") && !t.startsWith("{") && !t.contains("function(") && t.any { it in ".?!\"" } && !isBoiler(t)) out += t
                } else if (v is JSONObject || v is JSONArray) walkNext(v, out, d + 1, cnt)
            }
        }
    }

    private fun blocks(root: Element) = root.select("h2,h3,p,blockquote").mapNotNull { el ->
        val t = el.text().replace(NEWS_WHITESPACE, " ").trim()
        val min = if (el.tagName().equals("h2", true) || el.tagName().equals("h3", true)) 10 else 28
        t.takeIf { (it.length >= min || (it.length >= 14 && ' ' in it)) && !isBoiler(it) }
    }.distinct()

    private fun cleanLines(ls: List<String>) = ls.mapNotNull { l ->
        l.replace(NEWS_WHITESPACE, " ").trim().takeIf { (it.length >= 30 || (it.length >= 14 && ' ' in it)) && !isBoiler(it) }
    }.distinct()

    private fun isBoiler(t: String) = t.length < 240 && BOILER.containsMatchIn(t)
    private fun cScore(t: String, b: Float) = if (t.isBlank()) 0f else (t.length + t.split("\n\n").count { it.length >= 40 } * 90f) * b

    private fun elScore(el: Element): Float {
        val t = el.text().trim(); if (t.length < 100) return 0f
        val ps = el.select("p"); val pt = ps.joinToString(" ") { it.text() }
        if (pt.isBlank() && ps.isEmpty()) return 0f
        return (pt.length * 1.5f + ps.size.coerceAtMost(40) * 45f + (pt.length.toFloat() / t.length.coerceAtLeast(1)) * 120f - el.select("a").size * 18f).coerceAtLeast(0f)
    }
}
