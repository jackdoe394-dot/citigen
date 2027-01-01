package com.citigen.reader.ui

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

object WebViewDownloadManager {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    suspend fun downloadHttpFile(
        appContext: Context,
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?,
        cookies: String?,
        referer: String?,
        onProgress: (label: String, progress: Float?) -> Unit,
    ): WebDownloadedPayload = withContext(Dispatchers.IO) {
        val initialName = WebViewDownloadHelpers.resolveFileName(url, contentDisposition, mimeType)
        onProgress(initialName, null)

        val req = Request.Builder().url(url).apply {
            addSafeHeader(this, "User-Agent", userAgent)
            addSafeHeader(this, "Accept", "*/*")
            if (!cookies.isNullOrBlank()) addSafeHeader(this, "Cookie", cookies)
            if (!referer.isNullOrBlank() && referer.startsWith("http", ignoreCase = true)) {
                addSafeHeader(this, "Referer", referer)
            }
        }.build()

        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Download failed (HTTP ${response.code}).")
            val body = response.body ?: throw IOException("Server returned an empty file.")
            val finalUrl = response.request.url.toString()
            val respCd = response.header("Content-Disposition") ?: contentDisposition
            val respMime = response.header("Content-Type")?.substringBefore(';')?.trim() ?: mimeType
            val guessedName = WebViewDownloadHelpers.resolveFileName(finalUrl, respCd, respMime)

            val outDir = File(appContext.filesDir, "opds_web_downloads").apply { mkdirs() }
            val tempFile = WebViewDownloadHelpers.uniqueFile(outDir, guessedName)
            val totalBytes = body.contentLength()
            var copied = 0L
            var lastReportAt = 0L

            try {
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            copied += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportAt >= 120L) {
                                lastReportAt = now
                                val p = if (totalBytes > 0L) (copied.toFloat() / totalBytes).coerceIn(0f, 1f) else null
                                onProgress(guessedName, p)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            }

            if (copied == 0L) { tempFile.delete(); throw IOException("Downloaded file was empty.") }
            WebViewDownloadHelpers.finalizeDownloadedFile(tempFile, guessedName, respMime, finalUrl)
        }
    }

    suspend fun saveDataUrlToFile(
        appContext: Context,
        dataUrl: String,
        suggestedName: String?,
        mimeType: String?,
        sourceUrl: String,
    ): WebDownloadedPayload = withContext(Dispatchers.IO) {
        val commaIdx = dataUrl.indexOf(',')
        if (commaIdx < 0) throw IOException("Unsupported blob/data download payload.")
        val header = dataUrl.substring(0, commaIdx)
        val payload = dataUrl.substring(commaIdx + 1)
        val inferredMime = header.removePrefix("data:").substringBefore(';').ifBlank { mimeType.orEmpty() }
        val bytes = if (";base64" in header.lowercase()) {
            Base64.decode(payload, Base64.DEFAULT)
        } else {
            URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
        }
        if (bytes.isEmpty()) throw IOException("Downloaded file was empty.")

        val name = WebViewDownloadHelpers.sanitizeFileName(
            suggestedName?.takeIf { it.isNotBlank() }
                ?: WebViewDownloadHelpers.resolveFileName(sourceUrl, null, inferredMime),
        )
        val outDir = File(appContext.filesDir, "opds_web_downloads").apply { mkdirs() }
        val tempFile = WebViewDownloadHelpers.uniqueFile(outDir, name)
        tempFile.writeBytes(bytes)
        WebViewDownloadHelpers.finalizeDownloadedFile(tempFile, name, inferredMime.ifBlank { null }, sourceUrl)
    }

    suspend fun copyToPublicDownloads(
        appContext: Context,
        source: File,
        displayName: String,
        mimeType: String?,
    ): String = withContext(Dispatchers.IO) {
        val safeName = WebViewDownloadHelpers.sanitizeFileName(displayName)
        val mime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = appContext.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create file in Downloads.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { inp -> inp.copyTo(out) }
                } ?: throw IOException("Could not write to Downloads.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            source.copyTo(WebViewDownloadHelpers.uniqueFile(dir, safeName), overwrite = true)
        }
        safeName
    }

    private fun addSafeHeader(builder: Request.Builder, name: String, value: String) {
        val sanitized = value.filter { it.code in 0x20..0x7E }
        if (sanitized.isNotBlank()) runCatching { builder.header(name, sanitized) }
    }
}
