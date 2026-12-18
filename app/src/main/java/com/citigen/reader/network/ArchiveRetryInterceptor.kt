package com.citigen.reader.network

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException

object ArchiveRetryInterceptor : Interceptor {
    private val retryCodes = setOf(429, 500, 502, 503, 504)

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val isArchive = req.url.host.contains("archive.org", ignoreCase = true)
        val maxRetries = 1

        var lastError: IOException? = null
        for (attempt in 0..maxRetries) {
            var retryAfterSec: Long? = null
            try {
                val res = chain.proceed(req)
                if (res.code !in retryCodes || attempt == maxRetries) {
                    return res
                }
                retryAfterSec = res.header("Retry-After")?.trim()?.toLongOrNull()
                res.close()
            } catch (e: IOException) {
                if (e is SocketTimeoutException || e is InterruptedIOException || e is SSLException) {
                    throw e
                }
                lastError = e
                if (attempt == maxRetries) throw e
            }
            val baseDelay = if (isArchive) 1_000L * (attempt + 1) else 700L
            val delayMs = retryAfterSec?.times(1000L)?.coerceIn(1000L, 5_000L) ?: baseDelay
            try {
                Thread.sleep(delayMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw lastError ?: IOException("Request interrupted")
            }
        }
        throw lastError ?: IOException("Request failed after retries")
    }
}
