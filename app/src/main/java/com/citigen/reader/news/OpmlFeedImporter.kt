package com.citigen.reader.news

import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.Locale
import java.util.UUID

data class OpmlImportResult(
    val feeds: List<NewspaperFeed>,
    val skippedDuplicates: Int,
)

object OpmlFeedImporter {
    fun normalizeFeedUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return trimmed.lowercase(Locale.ROOT).trimEnd('/')
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (scheme.isEmpty() || host.isEmpty()) return trimmed.lowercase(Locale.ROOT).trimEnd('/')
        val port = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        val path = uri.encodedPath.orEmpty().trimEnd('/')
        val query = uri.encodedQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return "$scheme://$host$port$path$query"
    }

    fun parse(input: InputStream, existingUrls: Set<String> = emptySet()): OpmlImportResult {
        val seen = existingUrls.map { normalizeFeedUrl(it) }.filter { it.isNotEmpty() }.toMutableSet()
        val out = mutableListOf<NewspaperFeed>()
        var skipped = 0
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)) {
                val xmlUrl = parser.getAttributeValue(null, "xmlUrl")?.trim().orEmpty()
                if (xmlUrl.startsWith("http://", true) || xmlUrl.startsWith("https://", true)) {
                    val norm = normalizeFeedUrl(xmlUrl)
                    if (!seen.add(norm)) {
                        skipped++
                    } else {
                        val title = parser.getAttributeValue(null, "title")
                            ?: parser.getAttributeValue(null, "text")
                            ?: Uri.parse(xmlUrl).host.orEmpty()
                        val siteUrl = parser.getAttributeValue(null, "htmlUrl")?.takeIf { it.isNotBlank() }
                        out.add(
                            NewspaperFeed(
                                id = "opml_${UUID.nameUUIDFromBytes(norm.toByteArray())}",
                                name = title.trim().ifBlank { "RSS Feed" },
                                feedUrl = xmlUrl,
                                siteUrl = siteUrl,
                                isUserAdded = true,
                            ),
                        )
                    }
                }
            }
            event = parser.next()
        }
        return OpmlImportResult(feeds = out, skippedDuplicates = skipped)
    }
}
