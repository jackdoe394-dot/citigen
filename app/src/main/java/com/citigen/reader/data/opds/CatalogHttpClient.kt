package com.citigen.reader.data.opds

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

sealed interface CatalogFetchResult {
    class Success(
        val requestedUrl: String,
        val finalUrl: String,
        val bodyBytes: ByteArray,
        val contentType: String?,
        val etag: String?,
        val lastModified: String?,
        val statusCode: Int,
    ) : CatalogFetchResult {
        fun bodyText(): String = bodyBytes.toString(Charsets.UTF_8)
    }

    class NotModified(
        val requestedUrl: String,
        val finalUrl: String,
        val etag: String?,
        val lastModified: String?,
    ) : CatalogFetchResult
}

class CatalogHttpClient(
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    private val standardClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    // Dedicated single-flight HTTP/1.1 client for archive.org
    private val archiveClient: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    private val hostMutexes = ConcurrentHashMap<String, Mutex>()
    private val lastHitMs = ConcurrentHashMap<String, Long>()
    private val archiveMutex = Mutex()

    fun clientForUrl(url: String): OkHttpClient =
        if (isArchiveHost(hostOf(url))) archiveClient else standardClient

    fun authHeaderFor(type: CatalogAuthType, creds: CatalogAuthCredentials?): String? {
        if (creds == null || !creds.isConfigured()) return null
        return when (type) {
            CatalogAuthType.BASIC -> Credentials.basic(creds.username, creds.password)
            CatalogAuthType.BEARER -> creds.bearerToken.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
            CatalogAuthType.NONE -> null
        }
    }

    suspend fun get(
        url: String,
        accept: String = OPDS_ACCEPT,
        etag: String? = null,
        lastModified: String? = null,
        authType: CatalogAuthType = CatalogAuthType.NONE,
        credentials: CatalogAuthCredentials? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): CatalogFetchResult = withContext(Dispatchers.IO) {
        val archive = isArchiveHost(hostOf(url))
        val maxRetries = if (archive) 1 else 2
        val authHeader = authHeaderFor(authType, credentials)
        var lastError: Throwable? = null
        for (attempt in 0..maxRetries) {
            try {
                return@withContext throttledExecute(
                    url = url,
                    accept = accept,
                    etag = etag,
                    lastModified = lastModified,
                    authHeader = authHeader,
                    extraHeaders = extraHeaders,
                    archive = archive,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (he: CatalogHttpException) {
                lastError = he
                val retryable = he.statusCode == 429 || he.statusCode == 503
                if (!retryable || attempt >= maxRetries) throw he
                val waitMs = (he.retryAfterSeconds?.coerceIn(1L, 15L)?.times(1000L)
                    ?: (1500L shl attempt)) + Random.nextLong(150L, 650L)
                delay(waitMs)
            } catch (io: IOException) {
                lastError = io
                if (attempt >= maxRetries) throw io
                delay((1000L shl attempt) + Random.nextLong(100L, 450L))
            }
        }
        throw (lastError ?: IOException("Request failed: $url"))
    }

    private suspend fun throttledExecute(
        url: String,
        accept: String,
        etag: String?,
        lastModified: String?,
        authHeader: String?,
        extraHeaders: Map<String, String>,
        archive: Boolean,
    ): CatalogFetchResult {
        val host = hostOf(url)
        val mutex = if (archive) archiveMutex else hostMutexes.computeIfAbsent(host) { Mutex() }
        val minGap = if (archive) 1200L else 250L
        return mutex.withLock {
            val prev = lastHitMs[host] ?: 0L
            val wait = minGap - (System.currentTimeMillis() - prev)
            if (wait > 0L) delay(wait)
            try {
                executeWithRedirects(url, accept, etag, lastModified, authHeader, extraHeaders)
            } finally {
                lastHitMs[host] = System.currentTimeMillis()
            }
        }
    }

    private suspend fun executeWithRedirects(
        initialUrl: String,
        accept: String,
        etag: String?,
        lastModified: String?,
        authHeader: String?,
        extraHeaders: Map<String, String>,
    ): CatalogFetchResult {
        val originHost = hostOf(initialUrl)
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            val httpUrl = currentUrl.toHttpUrlOrNull()
                ?: throw CatalogHttpException(0, message = "Invalid URL: $currentUrl")
            val archive = isArchiveHost(httpUrl.host)
            val rb = Request.Builder()
                .url(httpUrl)
                .header("User-Agent", userAgent)
                .header("Accept", accept)
            if (!etag.isNullOrBlank()) rb.header("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) rb.header("If-Modified-Since", lastModified)
            if (authHeader != null && httpUrl.host.equals(originHost, ignoreCase = true)) {
                rb.header("Authorization", authHeader)
            }
            extraHeaders.forEach { (k, v) -> if (v.isNotBlank()) rb.header(k, v) }

            val client = if (archive) archiveClient else standardClient
            val outcome = suspendCancellableCoroutine<RawOutcome> { cont ->
                val call = client.newCall(rb.build())
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        response.use { r ->
                            try {
                                val cl = r.body?.contentLength() ?: -1L
                                if (r.code in 200..299 && cl > MAX_FEED_BYTES) {
                                    throw CatalogHttpException(r.code, message = "Feed exceeds size limit ($cl bytes).")
                                }
                                val bytes = if (r.code in REDIRECT_CODES || r.code == 304) ByteArray(0)
                                    else r.body?.bytes() ?: ByteArray(0)
                                if (cont.isActive) cont.resume(
                                    RawOutcome(
                                        code = r.code,
                                        bytes = bytes,
                                        contentType = r.header("Content-Type"),
                                        etag = r.header("ETag"),
                                        lastModified = r.header("Last-Modified"),
                                        location = r.header("Location"),
                                        retryAfter = r.header("Retry-After")?.trim()?.toLongOrNull(),
                                    ),
                                )
                            } catch (t: Throwable) {
                                if (cont.isActive) cont.resumeWithException(t)
                            }
                        }
                    }
                })
            }

            if (outcome.code in REDIRECT_CODES) {
                val loc = outcome.location?.takeIf { it.isNotBlank() }
                    ?: throw CatalogHttpException(outcome.code, message = "Redirect missing Location header.")
                val next = httpUrl.resolve(loc)
                    ?: throw CatalogHttpException(outcome.code, message = "Invalid redirect target: $loc")
                if (archive && httpUrl.isHttps && !next.isHttps) {
                    throw CatalogHttpException(outcome.code, message = "Blocked HTTPS downgrade on archive.org redirect.")
                }
                currentUrl = next.toString()
                return@repeat
            }

            if (outcome.code == 304) {
                return CatalogFetchResult.NotModified(initialUrl, currentUrl, outcome.etag ?: etag, outcome.lastModified ?: lastModified)
            }
            if (outcome.code in 200..299) {
                return CatalogFetchResult.Success(initialUrl, currentUrl, outcome.bytes, outcome.contentType, outcome.etag, outcome.lastModified, outcome.code)
            }

            val text = outcome.bytes.toString(Charsets.UTF_8).take(4000)
            val problem = parseProblem(text, outcome.contentType)
            val isHtml = outcome.contentType.orEmpty().contains("text/html", true) || text.trimStart().startsWith("<", true)
            val msg = when {
                problem != null && (!problem.detail.isNullOrBlank() || !problem.title.isNullOrBlank()) ->
                    listOfNotNull(problem.title, problem.detail).joinToString(": ")
                outcome.code == 401 -> "Authentication required (HTTP 401). Add login in Settings."
                outcome.code == 403 -> "Access denied (HTTP 403)."
                outcome.code == 429 -> "Rate-limited by server (HTTP 429). Try again shortly."
                isHtml -> "Server returned an HTML page (HTTP ${outcome.code})."
                else -> "HTTP ${outcome.code} from ${httpUrl.host}."
            }
            throw CatalogHttpException(outcome.code, problem, outcome.retryAfter, isHtml, msg)
        }
        throw CatalogHttpException(0, message = "Too many redirects ($MAX_REDIRECTS).")
    }

    private fun parseProblem(body: String, contentType: String?): ProblemDetails? {
        val ct = contentType.orEmpty().lowercase()
        if (!ct.contains("problem+json") && !ct.contains("json")) return null
        if (!body.trimStart().startsWith("{")) return null
        return runCatching { json.decodeFromString<ProblemDetails>(body) }.getOrNull()
    }

    private class RawOutcome(
        val code: Int,
        val bytes: ByteArray,
        val contentType: String?,
        val etag: String?,
        val lastModified: String?,
        val location: String?,
        val retryAfter: Long?,
    )

    companion object {
        const val DEFAULT_USER_AGENT = "CitigenReader/1.0 (Android; OPDS)"
        const val OPDS_ACCEPT = "application/opds+json, application/atom+xml;q=0.9, application/xml;q=0.8, application/json;q=0.7, */*;q=0.5"
        private const val MAX_REDIRECTS = 6
        private const val MAX_FEED_BYTES = 8L * 1024L * 1024L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun hostOf(url: String): String =
            url.toHttpUrlOrNull()?.host?.lowercase()
                ?: url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()

        fun isArchiveHost(host: String): Boolean {
            val h = host.lowercase()
            return h == "archive.org" || h.endsWith(".archive.org")
        }
    }
}
