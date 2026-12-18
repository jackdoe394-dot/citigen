package com.citigen.reader.news

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.Request
import org.jsoup.Jsoup

@Serializable
data class WebSubSubscription(
    val topic: String,
    val hub: String,
    val self: String = topic,
    val callback: String = "",
    val secret: String = "",
    val leaseSeconds: Long = 86_400L,
    val expiresAt: Long = 0L,
    val active: Boolean = false,
    /** 202 means the hub accepted the request but has not verified it yet. */
    val pending: Boolean = false,
)

/**
 * Discovers WebSub hubs from HTTP Link headers/feed links and manages
 * subscriptions. A phone cannot receive hub pings unless the user supplies a
 * publicly reachable HTTPS callback URL; without one the app keeps polling
 * normally and records the hub for later use.
 */
object WebSubManager {
    private val LINK_TARGET = Regex("""<([^>]+)>""")
    private val LINK_PARAM = Regex("""([A-Za-z0-9_-]+)\s*=\s*"?([^";]+)"?""")

    fun discover(
        topicUrl: String,
        linkHeaders: List<String>,
        body: String? = null,
        callback: String? = null,
    ): WebSubSubscription? {
        val hub = linkHeaderRel(linkHeaders, "hub")
            ?: body?.let { discoverHubInMarkup(topicUrl, it) }
            ?: return null
        val self = absoluteUrl(topicUrl, linkHeaderRel(linkHeaders, "self") ?: topicUrl)
        val secret = runCatching {
            java.security.SecureRandom().let { random ->
                val bytes = ByteArray(24)
                random.nextBytes(bytes)
                bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }
        }.getOrDefault("")
        return WebSubSubscription(
            topic = self,
            hub = absoluteUrl(topicUrl, hub),
            self = self,
            callback = callback.orEmpty(),
            secret = secret,
        )
    }

    /**
     * Link headers can carry several comma-separated entries and parameters in
     * any order, e.g. `<https://hub>; rel="hub", <https://self>; rel="self"`.
     */
    private fun parseLinkEntries(header: String): List<Pair<String, Map<String, String>>> {
        val entries = mutableListOf<StringBuilder>()
        var current = StringBuilder()
        var inAngleBrackets = false
        header.forEach { character ->
            when {
                character == '<' -> {
                    inAngleBrackets = true
                    current.append(character)
                }
                character == '>' -> {
                    inAngleBrackets = false
                    current.append(character)
                }
                character == ',' && !inAngleBrackets -> {
                    if (current.isNotBlank()) entries += current
                    current = StringBuilder()
                }
                else -> current.append(character)
            }
        }
        if (current.isNotBlank()) entries += current
        return entries.mapNotNull { entry ->
            val target = LINK_TARGET.find(entry.toString())?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val params = LINK_PARAM.findAll(entry.toString()).associate { match ->
                match.groupValues[1].lowercase(java.util.Locale.ROOT) to match.groupValues[2].trim()
            }
            target to params
        }
    }

    private fun linkHeaderRel(headers: List<String>, rel: String): String? =
        headers.asSequence()
            .flatMap { header -> parseLinkEntries(header).asSequence() }
            .firstOrNull { (_, params) ->
                params["rel"]?.split(Regex("[\\s]+"))?.any {
                    it.equals(rel, ignoreCase = true)
                } == true
            }?.first

    private fun discoverHubInMarkup(baseUrl: String, body: String): String? = runCatching {
        Jsoup.parse(body, baseUrl).select("link[rel], a[rel]").firstNotNullOfOrNull { element ->
            val rel = element.attr("rel").split(Regex("[\\s]+"))
            if (!rel.any { it.equals("hub", ignoreCase = true) }) return@firstNotNullOfOrNull null
            element.attr("abs:href").ifBlank { absoluteUrl(baseUrl, element.attr("href")) }
                .takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    suspend fun subscribe(subscription: WebSubSubscription): Result<WebSubSubscription> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (subscription.callback.isBlank()) {
                    throw IllegalStateException("WebSub needs a public HTTPS callback URL")
                }
                val form = FormBody.Builder()
                    .add("hub.mode", "subscribe")
                    .add("hub.topic", subscription.topic)
                    .add("hub.callback", subscription.callback)
                    .add("hub.verify", "async")
                    .add("hub.lease_seconds", subscription.leaseSeconds.toString())
                    .add("hub.secret", subscription.secret)
                    .build()
                val request = Request.Builder()
                    .url(subscription.hub)
                    .header("User-Agent", NewsHttp.USER_AGENT)
                    .post(form)
                    .build()
                NewsHttp.client.newCall(request).execute().use { response ->
                    when (response.code) {
                        202 -> subscription.copy(
                            active = false,
                            pending = true,
                            expiresAt = 0L,
                        )
                        in 200..299 -> subscription.copy(
                            active = true,
                            pending = false,
                            expiresAt = System.currentTimeMillis() +
                                subscription.leaseSeconds * 1_000L,
                        )
                        else -> throw IllegalStateException(
                            "WebSub hub returned HTTP ${response.code}",
                        )
                    }
                }
            }
        }

    fun needsRenewal(subscription: WebSubSubscription): Boolean {
        if (subscription.callback.isBlank() || subscription.hub.isBlank()) return false
        if (!subscription.active) return true
        return subscription.expiresAt <= System.currentTimeMillis() + 3_600_000L
    }

    private fun absoluteUrl(base: String, href: String): String = when {
        href.startsWith("http://", true) || href.startsWith("https://", true) -> href
        href.startsWith("//") -> "https:$href"
        href.startsWith("/") -> runCatching {
            val url = java.net.URL(base)
            "${url.protocol}://${url.authority}$href"
        }.getOrDefault(href)
        else -> runCatching { java.net.URL(java.net.URL(base), href).toString() }.getOrDefault(href)
    }
}
