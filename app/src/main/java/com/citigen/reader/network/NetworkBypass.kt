package com.citigen.reader.network

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URLEncoder
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Automatically bypasses carrier/ISP DNS blackholing and SNI-based TLS ClientHello drops
 * inside OkHttp without requiring a VPN or manual proxy configuration:
 * 1. RFC 8484 DNS-over-HTTPS against Cloudflare (1.1.1.1) and Google (8.8.8.8).
 * 2. TLS ClientHello fragmentation with TCP_NODELAY so SNI spans multiple TCP segments.
 */
object NetworkBypass {
    private const val DNS_TTL_NS = 5L * 60L * 1_000_000_000L
    private const val MAX_DNS_ENTRIES = 256
    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    @Volatile private var archiveReachableCache: Pair<Long, Boolean>? = null

    fun isArchiveOrgReachable(): Boolean {
        val now = System.nanoTime()
        archiveReachableCache?.let { (ts, ok) ->
            if (now - ts < DNS_TTL_NS) return ok
        }
        val reachable = runCatching {
            val addr = dohDns.lookup("archive.org").firstOrNull() ?: return@runCatching false
            Socket().use { sock ->
                sock.connect(java.net.InetSocketAddress(addr, 443), 2_000)
            }
            true
        }.getOrDefault(false)
        archiveReachableCache = now to reachable
        return reachable
    }

    private val dohBootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    val trustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    val sslSocketFactory: SSLSocketFactory by lazy {
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustManager), null)
        TlsFragmentSSLSocketFactory(context.socketFactory)
    }

    val dohDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isIpLiteral(hostname)) {
                return listOf(InetAddress.getByName(hostname))
            }
            val now = System.nanoTime()
            dnsCache[hostname]?.let { (ts, cached) ->
                if (now - ts < DNS_TTL_NS && cached.isNotEmpty()) return cached
            }

            val resolved = resolveViaDoh(hostname)
                .ifEmpty { fallbackSystemIpv4First(hostname) }

            if (resolved.isNotEmpty()) {
                if (dnsCache.size >= MAX_DNS_ENTRIES) {
                    dnsCache.entries.removeIf { (_, entry) -> now - entry.first >= DNS_TTL_NS }
                    if (dnsCache.size >= MAX_DNS_ENTRIES) dnsCache.clear()
                }
                dnsCache[hostname] = now to resolved
            }
            return resolved
        }
    }

    private fun resolveViaDoh(hostname: String): List<InetAddress> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=A",
            "https://8.8.8.8/resolve?name=$encoded&type=A",
        )
        for (url in endpoints) {
            val addresses = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/dns-json")
                    .build()
                dohBootstrapClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val body = resp.body?.string().orEmpty()
                    parseDnsJson(body)
                }
            }.getOrDefault(emptyList())
            if (addresses.isNotEmpty()) return addresses
        }
        return emptyList()
    }

    private fun parseDnsJson(raw: String): List<InetAddress> {
        if (raw.isBlank()) return emptyList()
        val root = JSONObject(raw)
        if (root.optInt("Status", -1) != 0) return emptyList()
        val answers = root.optJSONArray("Answer") ?: return emptyList()
        val out = ArrayList<InetAddress>(answers.length())
        for (i in 0 until answers.length()) {
            val item = answers.optJSONObject(i) ?: continue
            if (item.optInt("type", -1) != 1) continue
            val ip = item.optString("data").trim()
            if (ip.isNotEmpty()) {
                runCatching { InetAddress.getByName(ip) }.getOrNull()?.let(out::add)
            }
        }
        return out
    }

    private fun fallbackSystemIpv4First(hostname: String): List<InetAddress> {
        val all = Dns.SYSTEM.lookup(hostname)
        val v4 = all.filterIsInstance<Inet4Address>()
        val v6 = all.filterNot { it is Inet4Address }
        return if (v4.isNotEmpty()) v4 + v6 else all
    }

    private fun isIpLiteral(host: String): Boolean {
        val clean = host.trim()
        if (clean.contains(':')) return true
        val parts = clean.split('.')
        return parts.size == 4 && parts.all { part ->
            val n = part.toIntOrNull()
            n != null && n in 0..255
        }
    }

    private class TlsFragmentSSLSocketFactory(
        private val delegate: SSLSocketFactory,
    ) : SSLSocketFactory() {
        private val fragmentDomains = listOf(
            "archive.org",
            "openlibrary.org",
        )

        private fun shouldFragment(host: String?): Boolean {
            val h = host?.trim()?.lowercase(java.util.Locale.ROOT)?.trimEnd('.') ?: return false
            return fragmentDomains.any { d -> h == d || h.endsWith(".$d") }
        }

        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
            return if (shouldFragment(host)) {
                runCatching { s.tcpNoDelay = true }
                delegate.createSocket(TlsFragmentSocket(s), host, port, autoClose)
            } else {
                delegate.createSocket(s, host, port, autoClose)
            }
        }

        override fun createSocket(host: String, port: Int): Socket {
            return if (shouldFragment(host)) {
                val raw = Socket(host, port).apply { runCatching { tcpNoDelay = true } }
                delegate.createSocket(TlsFragmentSocket(raw), host, port, true)
            } else {
                delegate.createSocket(host, port)
            }
        }

        override fun createSocket(
            host: String,
            port: Int,
            localHost: InetAddress,
            localPort: Int,
        ): Socket {
            return if (shouldFragment(host)) {
                val raw = Socket(host, port, localHost, localPort).apply { runCatching { tcpNoDelay = true } }
                delegate.createSocket(TlsFragmentSocket(raw), host, port, true)
            } else {
                delegate.createSocket(host, port, localHost, localPort)
            }
        }

        override fun createSocket(host: InetAddress, port: Int): Socket {
            val hostName = host.hostName
            return if (shouldFragment(hostName)) {
                val raw = Socket(host, port).apply { runCatching { tcpNoDelay = true } }
                delegate.createSocket(TlsFragmentSocket(raw), hostName, port, true)
            } else {
                delegate.createSocket(host, port)
            }
        }

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket {
            val hostName = address.hostName
            return if (shouldFragment(hostName)) {
                val raw = Socket(address, port, localAddress, localPort).apply { runCatching { tcpNoDelay = true } }
                delegate.createSocket(TlsFragmentSocket(raw), hostName, port, true)
            } else {
                delegate.createSocket(address, port, localAddress, localPort)
            }
        }
    }
}
