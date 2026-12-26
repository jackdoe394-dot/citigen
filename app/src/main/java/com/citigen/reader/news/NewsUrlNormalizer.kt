package com.citigen.reader.news

import java.net.URI
import java.util.Locale

private val TRACKING_PARAMS = setOf(
    "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
    "utm_id", "fbclid", "gclid", "gbraid", "wbraid", "mc_cid", "mc_eid",
    "ref", "ref_src", "source", "output", "amp", "guccounter", "oc",
    "fb_ref", "ns_mchannel", "ns_campaign", "ito", "cmpid", "cid", "smid", "taid", "mod", "intcmp", "ocid", "cvid", "xid", "icid", "ncid", "partner", "rss", "si", "share", "unlocked_article_code", "nlid", "emc",
)

/** Canonicalises syndicated/tracking URLs before deduplication. */
object NewsUrlNormalizer {
    fun canonical(url: String?): String {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank()) return ""
        return runCatching {
            val uri = URI(absoluteNewsUrl(raw) ?: return raw)
            val host = (uri.host ?: return raw).lowercase(Locale.ROOT)
                .removePrefix("www.").removePrefix("m.").removePrefix("mobile.").removePrefix("amp.").removePrefix("edition.")
            val path = uri.path.orEmpty()
                .removeSuffix("/")
                .replace(Regex("""/amp/?$"""), "")
            val query = uri.query.orEmpty()
                .split("&")
                .filter { part ->
                    part.isNotBlank() &&
                        part.substringBefore('=').lowercase(Locale.ROOT).let { k -> k !in TRACKING_PARAMS && listOf("utm_","at_","pk_","mtm_","ns_","fb_","mc_").none { k.startsWith(it) } }
                }
                .sorted()
                .joinToString("&")
            buildString {
                append("https://").append(host)
                if (path.isNotBlank()) append(path)
                if (query.isNotBlank()) append('?').append(query)
            }
        }.getOrDefault(raw)
    }

    /**
     * Dedupe key. Tracking parameters are removed by [canonical], but any
     * remaining query parameter can identify a distinct story (?id=1/?id=2),
     * so it must be preserved.
     */
    fun key(url: String?): String = canonical(url)

    fun host(url: String?): String = runCatching {
        URI(absoluteNewsUrl(url) ?: return "").host.orEmpty()
            .lowercase(Locale.ROOT).removePrefix("www.")
    }.getOrDefault("")
}
