package com.citigen.reader.news

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

data class ConditionalFetchResult(
    val url: String,
    val statusCode: Int,
    val body: String?,
    val etag: String?,
    val lastModified: String?,
    val linkHeaders: List<String>,
    val notModified: Boolean,
) {
    val successful: Boolean get() = statusCode == 200 && body != null
}

/** HTTP GET with ETag / Last-Modified validators and Link-header capture. */
object ConditionalFeedFetcher {
    suspend fun get(
        url: String,
        maxBytes: Int,
        client: OkHttpClient,
        etag: String? = null,
        lastModified: String? = null,
    ): ConditionalFetchResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", NewsHttp.USER_AGENT)
            .header(
                "Accept",
                "application/rss+xml, application/atom+xml, application/feed+json, " +
                    "application/json, application/xml, text/xml, text/html;q=0.9, */*;q=0.8",
            )
        if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
        if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)

        client.newCall(builder.build()).execute().use { response ->
            val responseEtag = response.header("ETag")?.takeIf { it.isNotBlank() }
            val responseModified = response.header("Last-Modified")?.takeIf { it.isNotBlank() }
            val linkHeaders = response.headers("Link")
            if (response.code == 304) {
                return@withContext ConditionalFetchResult(
                    url = url,
                    statusCode = 304,
                    body = null,
                    etag = responseEtag ?: etag,
                    lastModified = responseModified ?: lastModified,
                    linkHeaders = linkHeaders,
                    notModified = true,
                )
            }
            if (!response.isSuccessful) {
                return@withContext ConditionalFetchResult(
                    url = response.request.url.toString(),
                    statusCode = response.code,
                    body = null,
                    etag = responseEtag ?: etag,
                    lastModified = responseModified ?: lastModified,
                    linkHeaders = linkHeaders,
                    notModified = false,
                )
            }
            val body = response.body ?: throw IllegalStateException("Empty response")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > maxBytes) throw IllegalStateException("Response is too large")
                }
            }
            ConditionalFetchResult(
                url = response.request.url.toString(),
                statusCode = response.code,
                body = String(output.toByteArray(), StandardCharsets.UTF_8),
                etag = responseEtag,
                lastModified = responseModified,
                linkHeaders = linkHeaders,
                notModified = false,
            )
        }
    }
}
