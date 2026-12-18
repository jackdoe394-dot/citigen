package com.citigen.reader.data.publicbooks

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Shared OkHttp bridge for catalog metadata, covers, radio directories, and
 * large book/model downloads. All calls are cancellable from the caller's scope.
 */
object PublicBookHttp {
    const val USER_AGENT =
        "CITIGEN/1.0 (Android; public-domain catalog and research reader)"

    private const val DNS_TTL_NS = 5L * 60L * 1_000_000_000L
    private const val MAX_DNS_ENTRIES = 256
    private const val MAX_TEXT_BODY_BYTES = 8 * 1024 * 1024
    private const val PROGRESS_EMIT_INTERVAL_NS = 100_000_000L

    private const val RELAY_PREFIX = "https://r.jina.ai/"
    private const val BLOCK_TTL_MS = 10 * 60 * 1000L
    private val blockedUntil = ConcurrentHashMap<String, Long>()

    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.nanoTime()
            dnsCache[hostname]?.let { (ts, cached) ->
                if (now - ts < DNS_TTL_NS) return cached
            }
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            val v6 = all.filterNot { it is Inet4Address }
            val ordered = if (v4.isNotEmpty()) v4 + v6 else all
            if (dnsCache.size >= MAX_DNS_ENTRIES) {
                dnsCache.entries.removeIf { (_, entry) -> now - entry.first >= DNS_TTL_NS }
                if (dnsCache.size >= MAX_DNS_ENTRIES) dnsCache.clear()
            }
            dnsCache[hostname] = now to ordered
            return ordered
        }
    }

    private val sharedConnectionPool = ConnectionPool(8, 5, TimeUnit.MINUTES)
    private val sharedDispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 2
    }

    private val requestGate = Semaphore(permits = 8)

    private val apiClient = OkHttpClient.Builder()
        .addInterceptor(com.citigen.reader.network.ArchiveRetryInterceptor)
        .dispatcher(sharedDispatcher)
        .connectionPool(sharedConnectionPool)
        .dns(com.citigen.reader.network.NetworkBypass.dohDns)
        .sslSocketFactory(
            com.citigen.reader.network.NetworkBypass.sslSocketFactory,
            com.citigen.reader.network.NetworkBypass.trustManager,
        )
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            if (original.header("User-Agent") == null) {
                builder.header("User-Agent", USER_AGENT)
            }
            if (original.header("Accept") == null) {
                builder.header(
                    "Accept",
                    "application/json, application/xml, text/plain;q=0.9, */*;q=0.8",
                )
            }
            if (original.header("Accept-Language") == null) {
                builder.header("Accept-Language", "en-US,en;q=0.9")
            }
            chain.proceed(builder.build())
        }
        .build()

    /** Fast-fail direct probe without retry sleeps so dropped TLS fails over to relay quickly. */
    private val fastProbeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .dns(com.citigen.reader.network.NetworkBypass.dohDns)
            .sslSocketFactory(
                com.citigen.reader.network.NetworkBypass.sslSocketFactory,
                com.citigen.reader.network.NetworkBypass.trustManager,
            )
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Clean client for r.jina.ai relay without TLS fragmentation or archive retry delays. */
    private val relayClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .dns(com.citigen.reader.network.NetworkBypass.dohDns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(22, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val client: OkHttpClient
        get() = apiClient

    private val downloadClient = OkHttpClient.Builder()
        .addInterceptor(com.citigen.reader.network.ArchiveRetryInterceptor)
        .dispatcher(sharedDispatcher)
        .connectionPool(sharedConnectionPool)
        .dns(com.citigen.reader.network.NetworkBypass.dohDns)
        .sslSocketFactory(
            com.citigen.reader.network.NetworkBypass.sslSocketFactory,
            com.citigen.reader.network.NetworkBypass.trustManager,
        )
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun hostOf(url: String): String =
        url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()

    private fun isRelayHost(host: String): Boolean =
        host == "openlibrary.org" || host == "www.openlibrary.org"

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val host = hostOf(url)
            if (isRelayHost(host)) {
                return@withContext getWithRelayFallback(host, url, headers)
            }

            var lastCode = 0
            repeat(2) { attempt ->
                val request = request(url, headers)
                var retryDelayMs = 0L
                val body = requestGate.withPermit {
                    apiClient.newCall(request).await().use { response ->
                        if (response.isSuccessful) {
                            return@withPermit response.body
                                ?.readBoundedUtf8(MAX_TEXT_BODY_BYTES)
                                ?.takeIf { it.isNotBlank() }
                                ?: error("Catalog returned an empty response")
                        }
                        lastCode = response.code
                        val retryable = response.code == 429 || response.code in 500..599
                        if (!retryable || attempt == 1) {
                            error("Catalog request failed (${response.code})")
                        }
                        retryDelayMs = response.header("Retry-After")?.toLongOrNull()
                            ?.coerceIn(1, 5)?.times(1_000)
                            ?: 1_500L
                        null
                    }
                }
                if (body != null) return@withContext body
                delay(retryDelayMs)
            }
            error("Catalog request failed ($lastCode)")
        }

    private suspend fun getWithRelayFallback(
        host: String,
        url: String,
        headers: Map<String, String>,
    ): String {
        val now = System.currentTimeMillis()
        val isBlocked = blockedUntil[host]?.let { it > now } == true

        if (!isBlocked) {
            val direct = runCatching {
                val req = request(url, headers)
                requestGate.withPermit {
                    fastProbeClient.newCall(req).await().use { res ->
                        if (!res.isSuccessful) error("Catalog request failed (${res.code})")
                        res.body?.readBoundedUtf8(MAX_TEXT_BODY_BYTES)?.takeIf { it.isNotBlank() }
                            ?: error("Catalog returned an empty response")
                    }
                }
            }
            if (direct.isSuccess) return direct.getOrThrow()
            blockedUntil[host] = System.currentTimeMillis() + BLOCK_TTL_MS
        }

        val relayHeaders = buildMap {
            headers.forEach { (k, v) ->
                if (!k.equals("Accept", ignoreCase = true)) put(k, v)
            }
            put("Accept", "text/plain, application/json;q=0.9, */*;q=0.8")
        }
        val relayReq = request(RELAY_PREFIX + url, relayHeaders)
        return requestGate.withPermit {
            relayClient.newCall(relayReq).await().use { res ->
                if (!res.isSuccessful) error("Relay request failed (${res.code})")
                val raw = res.body?.readBoundedUtf8(MAX_TEXT_BODY_BYTES).orEmpty()
                val payload = raw.substringAfter("Markdown Content:", raw).trim()
                val start = payload.indexOfFirst { it == '{' || it == '[' }
                val end = payload.indexOfLast { it == '}' || it == ']' }
                if (start < 0 || end <= start) error("Relay did not return JSON")
                payload.substring(start, end + 1)
            }
        }
    }

    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", USER_AGENT)
            .apply { headers.forEach { (key, value) -> header(key, value) } }
            .build()
        requestGate.withPermit {
            apiClient.newCall(request).await().use { response ->
                if (response.isSuccessful) {
                    response.body
                        ?.readBoundedUtf8(MAX_TEXT_BODY_BYTES)
                        ?.takeIf { it.isNotBlank() }
                        ?: error("Catalog returned an empty response")
                } else {
                    val detail = runCatching { response.body?.readBoundedUtf8(4_096) }
                        .getOrNull()
                        ?.take(300)
                        ?.replace(Regex("\\s+"), " ")
                        ?.trim()
                    error(
                        "Catalog request failed (${response.code})" +
                            if (!detail.isNullOrBlank()) ": $detail" else "",
                    )
                }
            }
        }
    }

    suspend fun headContentType(url: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .head()
            .build()
        requestGate.withPermit {
            apiClient.newCall(request).await().use { response ->
                response.header("Content-Type")?.takeIf { response.isSuccessful }
            }
        }
    }

    suspend fun download(
        url: String,
        target: File,
        expectedBytes: Long? = null,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            error("Could not create the download folder")
        }

        val partial = File(target.absolutePath + ".part")
        val legacyPartial = File(target.absolutePath + ".tmp")
        if (!partial.exists() && legacyPartial.isFile) {
            runCatching { legacyPartial.renameTo(partial) }
        }
        if (expectedBytes != null && target.isFile && target.length() == expectedBytes) {
            onProgress(1f)
            return@withContext target
        }

        var already = if (partial.isFile) partial.length() else 0L
        if (expectedBytes != null && already >= expectedBytes) {
            if (already > expectedBytes || !partial.renameTo(target)) {
                partial.delete()
                already = 0L
            } else {
                onProgress(1f)
                return@withContext target
            }
        }

        try {
            val headers = mutableMapOf("Accept" to "*/*")
            if (already > 0L) headers["Range"] = "bytes=$already-"
            val request = request(url, headers)
            downloadClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) {
                    error(
                        when (response.code) {
                            401, 403 ->
                                "The catalog refused the download (${response.code}). " +
                                    "This copy may be borrow-only or restricted; try another copy."
                            404, 410 ->
                                "The file link is gone (${response.code}). Try another copy."
                            429 ->
                                "The catalog is rate limiting downloads (429). " +
                                    "Wait a moment, then try again."
                            in 500..599 ->
                                "The catalog had a server error (${response.code}). " +
                                    "Try again later or choose another copy."
                            else -> "Download failed (${response.code} ${response.message})."
                        },
                    )
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.startsWith("text/html") ||
                    contentType.startsWith("application/xhtml")
                ) {
                    error(
                        "The catalog link opened a web page instead of a book file. " +
                            "Try another copy of this book.",
                    )
                }
                val body = response.body ?: error("Download returned an empty response")
                val partialLength = body.contentLength().takeIf { it > 0 }
                val supportsRange = response.code == 206 && already > 0L
                val total = expectedBytes
                    ?: if (supportsRange && partialLength != null) already + partialLength
                    else partialLength

                if (!supportsRange && already > 0L) {
                    partial.delete()
                    already = 0L
                }
                if (expectedBytes != null && total != null && total != expectedBytes) {
                    error("The file changed while downloading. Expected $expectedBytes bytes, got $total.")
                }

                var copied = already
                var lastEmitNs = 0L
                if (total != null && total > 0L) {
                    onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                    lastEmitNs = System.nanoTime()
                }
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(partial, supportsRange).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (total != null && total > 0L) {
                                val now = System.nanoTime()
                                if (now - lastEmitNs >= PROGRESS_EMIT_INTERVAL_NS) {
                                    lastEmitNs = now
                                    onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            val downloaded = partial.length()
            if (downloaded <= 0L) error("Downloaded file is empty")
            if (expectedBytes != null && downloaded != expectedBytes) {
                error("Download incomplete: got $downloaded of $expectedBytes bytes. It will resume next time.")
            }
            if (target.isFile && !target.delete()) error("Could not replace an older download")
            if (!partial.renameTo(target)) error("Could not save the downloaded file")
            onProgress(1f)
            target
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            coroutineContext.ensureActive()
            throw error
        }
    }

    private fun ResponseBody.readBoundedUtf8(maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    error("Response exceeded ${maxBytes / (1024 * 1024)} MB limit")
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun request(url: String, headers: Map<String, String>): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
        if (headers.keys.none { it.equals("Accept-Language", ignoreCase = true) }) {
            builder.header("Accept-Language", "en-US,en;q=0.9")
        }
        headers.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isCancelled) return
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                continuation.resume(response)
            }
        })
    }
}
