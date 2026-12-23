package com.citigen.reader.news

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.URLEncoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class OpmlBundleSource(
    val id: String,
    val label: String,
    val owner: String,
    val repo: String,
    val defaultRegion: NewsRegion,
    val defaultLanguage: String,
    val summary: String,
    val includeReleases: Boolean = false,
)

data class RemoteOpmlBundle(
    val id: String,
    val title: String,
    val groupLabel: String,
    val downloadUrl: String,
    val sourceId: String,
    val defaultRegion: NewsRegion,
    val defaultLanguage: String,
)

data class OpmlFeedEntry(
    val title: String,
    val feedUrl: String,
    val siteUrl: String? = null,
    val category: String = "",
    val description: String = "",
    val suggestedRegion: NewsRegion = NewsRegion.INTERNATIONAL,
    val suggestedLanguage: String = "",
) {
    val normalizedUrl: String get() = GlobalNewsFeedCatalog.normalizeRssUrl(feedUrl)
    val host: String get() = runCatching { Uri.parse(feedUrl).host?.removePrefix("www.").orEmpty() }.getOrDefault("")

    fun toNewspaperFeed(fallbackScope: String = ""): NewspaperFeed {
        val url = feedUrl.trim()
        val norm = GlobalNewsFeedCatalog.normalizeRssUrl(url)
        return NewspaperFeed(
            id = "opml-" + UUID.nameUUIDFromBytes(norm.toByteArray(Charsets.UTF_8)).toString(),
            name = title.trim().ifBlank { host.ifBlank { "RSS Feed" } },
            feedUrl = url,
            region = suggestedRegion,
            topicId = NewsTopicSpec.BUILTIN_DAILY_ID,
            topicLabel = NewsTopicSpec.dailyNews.label,
            siteUrl = siteUrl?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) },
            scope = category.trim().ifBlank { fallbackScope.trim() }.take(40),
            language = suggestedLanguage,
            freeToRead = true,
        )
    }
}

object OpmlFeedImporter {
    private const val MAX_OPML_BYTES = 2 * 1024 * 1024
    private const val MAX_ENTRIES = 500
    private const val CACHE_TTL_MS = 30 * 60 * 1000L

    private val ENC_RX = Regex("""encoding=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val AMP_RX = Regex("&(?!(?:amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)")
    private val RO_RX = Regex("""\b(romania|românia|romanian|bucharest|bucuresti|bucurești|cluj|iasi|iași|timisoara|timișoara|ro)\b""", RegexOption.IGNORE_CASE)
    private val UK_RX = Regex("""\b(uk|united kingdom|britain|british)\b""", RegexOption.IGNORE_CASE)
    private val US_RX = Regex("""\b(us|usa|united states|american)\b""", RegexOption.IGNORE_CASE)
    private val bundleCache = ConcurrentHashMap<String, Pair<Long, List<RemoteOpmlBundle>>>()

    val curatedSources: List<OpmlBundleSource> = listOf(
        OpmlBundleSource("ro-opml", "Romania", "ajdelaguila", "opml-news-feeds", NewsRegion.ROMANIA, "", "Romanian free-first, Bucharest, science & tech OPML bundles", true),
        OpmlBundleSource("global-awesome", "Global & Topics", "plenaryapp", "awesome-rss-feeds", NewsRegion.INTERNATIONAL, "", "Curated topic and country OPML collections"),
        OpmlBundleSource("tech-rss", "Tech", "tuan3w", "awesome-tech-rss", NewsRegion.INTERNATIONAL, "English", "Technology & engineering OPML collection"),
        OpmlBundleSource("frontend-rss", "Frontend", "impressivewebs", "frontend-feeds", NewsRegion.INTERNATIONAL, "English", "Web & frontend development OPML collection"),
    )

    suspend fun listBundles(source: OpmlBundleSource, forceRefresh: Boolean = false): Result<List<RemoteOpmlBundle>> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                bundleCache[source.id]?.let { (ts, cached) ->
                    if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return@withContext Result.success(cached)
                }
            }
            try {
                val branch = httpGetJson("https://api.github.com/repos/${source.owner}/${source.repo}")
                    .optString("default_branch").ifBlank { "main" }
                val tree = httpGetJson("https://api.github.com/repos/${source.owner}/${source.repo}/git/trees/$branch?recursive=1")
                    .optJSONArray("tree") ?: JSONArray()
                val paths = (0 until tree.length()).mapNotNull { i ->
                    val o = tree.optJSONObject(i) ?: return@mapNotNull null
                    if (o.optString("type") != "blob") return@mapNotNull null
                    o.optString("path").takeIf { isOpmlName(it) }
                }
                val keep = if (paths.any { it.contains("with_category", true) }) {
                    paths.filterNot { it.contains("without_category", true) }
                } else paths
                val out = mutableListOf<RemoteOpmlBundle>()
                val seen = mutableSetOf<String>()
                keep.forEach { path ->
                    val name = path.substringAfterLast('/')
                    val url = "https://raw.githubusercontent.com/${source.owner}/${source.repo}/$branch/${encodePath(path)}"
                    out += RemoteOpmlBundle(
                        "${source.id}:$path", prettify(name), groupOf(path), url, source.id,
                        inferRegion(path, "", "", source.defaultRegion),
                        inferLanguage(path, "", "", source.defaultLanguage),
                    )
                    seen += name.lowercase(Locale.ROOT)
                }
                if (source.includeReleases) addReleaseBundles(source, seen, out)
                val sorted = out.sortedWith(
                    compareBy<RemoteOpmlBundle>({ priorityOf(it) }, { it.groupLabel.lowercase(Locale.ROOT) }, { it.title.lowercase(Locale.ROOT) }),
                )
                if (sorted.isEmpty()) return@withContext Result.failure(IllegalStateException("No OPML bundles in ${source.owner}/${source.repo}."))
                bundleCache[source.id] = now to sorted
                Result.success(sorted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }

    private fun addReleaseBundles(src: OpmlBundleSource, seen: MutableSet<String>, out: MutableList<RemoteOpmlBundle>) {
        runCatching {
            val assets = httpGetJson("https://api.github.com/repos/${src.owner}/${src.repo}/releases/latest")
                .optJSONArray("assets") ?: JSONArray()
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                val url = a.optString("browser_download_url")
                if (isOpmlName(name) && url.startsWith("https://") && seen.add(name.lowercase(Locale.ROOT))) {
                    out += RemoteOpmlBundle(
                        "${src.id}:rel:$name", prettify(name), "Latest release", url, src.id,
                        inferRegion(name, "", "", src.defaultRegion),
                        inferLanguage(name, "", "", src.defaultLanguage),
                    )
                }
            }
        }
    }

    suspend fun fetchRemoteOpml(
        url: String,
        bundleHint: String = "",
        defaultRegion: NewsRegion = NewsRegion.INTERNATIONAL,
        defaultLanguage: String = "",
    ): Result<List<OpmlFeedEntry>> = withContext(Dispatchers.IO) {
        try {
            val norm = normalizeHttp(url)
                ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid http:// or https:// OPML URL."))
            val bytes = httpGetBytes(norm, "text/x-opml, application/xml, text/xml, */*;q=0.8")
            parseResult(bytes, bundleHint.ifBlank { norm }, defaultRegion, defaultLanguage, "this OPML file")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun readLocalOpml(context: Context, uri: Uri, fileHint: String = ""): Result<List<OpmlFeedEntry>> =
        withContext(Dispatchers.IO) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { readBounded(it) }
                    ?: return@withContext Result.failure(IllegalStateException("Could not open the selected file."))
                parseResult(bytes, fileHint.ifBlank { uri.lastPathSegment.orEmpty() }, NewsRegion.INTERNATIONAL, "", "the selected file")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }

    private fun parseResult(bytes: ByteArray, hint: String, region: NewsRegion, lang: String, src: String): Result<List<OpmlFeedEntry>> {
        val parsed = parseXml(decodeBytes(bytes), hint, region, lang)
        return if (parsed.isEmpty()) Result.failure(IllegalStateException("No RSS or Atom feeds found in $src."))
        else Result.success(parsed)
    }

    fun parseXml(
        xmlText: String,
        bundleHint: String = "",
        defaultRegion: NewsRegion = NewsRegion.INTERNATIONAL,
        defaultLanguage: String = "",
    ): List<OpmlFeedEntry> {
        val clean = AMP_RX.replace(xmlText, "&amp;").trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (clean.isEmpty()) return emptyList()
        val parser = Xml.newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
        parser.setInput(StringReader(clean))
        val results = mutableListOf<OpmlFeedEntry>()
        val seen = HashSet<String>()
        val categories = ArrayDeque<String>()
        val pushed = ArrayDeque<Boolean>()
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT && results.size < MAX_ENTRIES) {
            if (ev == XmlPullParser.START_TAG && parser.name.equals("outline", true)) {
                val xmlUrl = parser.attrIgnoreCase("xmlUrl")?.trim().orEmpty()
                val label = parser.attrIgnoreCase("title")?.trim().orEmpty()
                    .ifBlank { parser.attrIgnoreCase("text")?.trim().orEmpty() }
                if (isHttp(xmlUrl)) {
                    if (seen.add(GlobalNewsFeedCatalog.normalizeRssUrl(xmlUrl))) {
                        val cat = categories.lastOrNull().orEmpty()
                        val html = parser.attrIgnoreCase("htmlUrl")?.trim()?.takeIf { isHttp(it) }
                        val desc = parser.attrIgnoreCase("description")?.trim().orEmpty()
                        results += OpmlFeedEntry(
                            label.ifBlank { runCatching { Uri.parse(xmlUrl).host?.removePrefix("www.").orEmpty() }.getOrDefault("RSS Feed") },
                            xmlUrl, html, cat, desc,
                            inferRegion(bundleHint, cat, xmlUrl, defaultRegion),
                            inferLanguage(bundleHint, cat, xmlUrl, defaultLanguage),
                        )
                    }
                    pushed.addLast(false)
                } else if (label.isNotBlank()) {
                    categories.addLast(label); pushed.addLast(true)
                } else pushed.addLast(false)
            } else if (ev == XmlPullParser.END_TAG && parser.name.equals("outline", true)) {
                if (pushed.removeLastOrNull() == true && categories.isNotEmpty()) categories.removeLast()
            }
            ev = parser.next()
        }
        return results
    }

    private fun httpGetJson(url: String): JSONObject =
        JSONObject(String(httpGetBytes(url, "application/vnd.github+json"), StandardCharsets.UTF_8))

    private fun httpGetBytes(url: String, accept: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", NewsHttp.USER_AGENT).header("Accept", accept).build()
        NewsHttp.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) {
                if ((r.code == 403 || r.code == 429) && r.header("X-RateLimit-Remaining") == "0") {
                    throw IllegalStateException("GitHub rate limit reached. Try later or import a local .opml file.")
                }
                throw IllegalStateException("HTTP ${r.code} loading OPML source.")
            }
            return (r.body ?: throw IllegalStateException("Empty response body.")).byteStream().use { readBounded(it) }
        }
    }

    private fun readBounded(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_OPML_BYTES) throw IllegalStateException("OPML file too large (limit 2 MB).")
        }
        return out.toByteArray()
    }

    private fun decodeBytes(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
            return String(b, 3, b.size - 3, StandardCharsets.UTF_8)
        }
        if (b.size >= 2 && ((b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) || (b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()))) {
            return String(b, StandardCharsets.UTF_16)
        }
        val head = String(b, 0, minOf(b.size, 256), StandardCharsets.ISO_8859_1)
        val enc = ENC_RX.find(head)?.groupValues?.getOrNull(1)
        val cs = if (!enc.isNullOrBlank()) runCatching { Charset.forName(enc) }.getOrDefault(StandardCharsets.UTF_8) else StandardCharsets.UTF_8
        return String(b, cs)
    }

    private fun XmlPullParser.attrIgnoreCase(name: String): String? =
        (0 until attributeCount).firstOrNull { getAttributeName(it).equals(name, true) }?.let { getAttributeValue(it) }

    private fun isOpmlName(p: String) = p.lowercase(Locale.ROOT).let { it.endsWith(".opml") || it.endsWith(".opml.xml") }
    private fun isHttp(u: String) = u.startsWith("http://", true) || u.startsWith("https://", true)
    private fun normalizeHttp(raw: String): String? {
        val c = raw.trim().ifEmpty { return null }.let { if (isHttp(it)) it else "https://$it" }
        return c.takeIf { isHttp(c) && !runCatching { Uri.parse(c).host }.getOrNull().isNullOrBlank() }
    }
    private fun encodePath(p: String) = p.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    private fun groupOf(p: String): String {
        val d = p.substringBeforeLast('/', "").ifBlank { return "Collection" }
        val l = d.lowercase(Locale.ROOT)
        return when {
            "countries" in l -> "Countries"
            "recommended" in l -> "Topics"
            else -> d.substringAfterLast('/').replace('_', ' ').replace('-', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }
    private fun prettify(n: String) = n.removeSuffix(".opml.xml").removeSuffix(".OPML.XML").removeSuffix(".opml").removeSuffix(".OPML")
        .replace('_', ' ').replace('-', ' ').trim().replaceFirstChar { it.titlecase(Locale.ROOT) }
    private fun priorityOf(b: RemoteOpmlBundle): Int = b.title.lowercase(Locale.ROOT).let {
        when { "romania free" in it -> 0; "romania" in it || "bucharest" in it -> 1; "ro news" in it || "science ro" in it || "tech ro" in it -> 2; b.groupLabel == "Topics" -> 3; else -> 4 }
    }
    private fun inferRegion(hint: String, cat: String, url: String, fallback: NewsRegion): NewsRegion {
        val host = runCatching { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        val ctx = "$hint $cat".lowercase(Locale.ROOT)
        return when {
            host.endsWith(".ro") || RO_RX.containsMatchIn(ctx) -> NewsRegion.ROMANIA
            UK_RX.containsMatchIn(ctx) || host.endsWith(".uk") -> NewsRegion.UK
            US_RX.containsMatchIn(ctx) -> NewsRegion.USA
            "australia" in ctx || host.endsWith(".au") -> NewsRegion.AUSTRALIA
            "africa" in ctx || "nigeria" in ctx || "kenya" in ctx -> NewsRegion.AFRICA
            "asia" in ctx || "india" in ctx || "japan" in ctx || "singapore" in ctx -> NewsRegion.ASIA
            "south america" in ctx || "latin america" in ctx || "brazil" in ctx || "argentina" in ctx -> NewsRegion.SOUTH_AMERICA
            else -> fallback
        }
    }
    private fun inferLanguage(hint: String, cat: String, url: String, fallback: String): String {
        val ctx = "$hint $cat".lowercase(Locale.ROOT)
        val u = url.lowercase(Locale.ROOT)
        val enRo = "romania-insider" in u || "thediplomat.ro" in u || "nineoclock.ro" in u
        return when {
            !enRo && RO_RX.containsMatchIn(ctx) -> "Romanian"
            "spain" in ctx || "spanish" in ctx -> "Spanish"
            "france" in ctx || "french" in ctx -> "French"
            "germany" in ctx || "german" in ctx -> "German"
            "italy" in ctx || "italian" in ctx -> "Italian"
            else -> fallback
        }
    }
}
