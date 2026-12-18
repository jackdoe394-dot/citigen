package com.citigen.reader.data.opds

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DownloadedBookFile(
    val file: File,
    val format: CatalogFormat,
    val entry: CatalogEntry,
    val sourceUrl: String,
)

class CatalogDownloadManager(
    private val httpClient: CatalogHttpClient,
    private val store: CatalogStore,
    private val targetDir: File,
    private val userAgent: String = CatalogHttpClient.DEFAULT_USER_AGENT,
) {
    suspend fun download(
        config: CatalogSourceConfig,
        entry: CatalogEntry,
        chosenLink: AcquisitionLink? = null,
        onProgress: (Float) -> Unit = {},
    ): DownloadedBookFile = withContext(Dispatchers.IO) {
        val preferred = store.preferredFormatFor(config.id)
        val link = chosenLink ?: entry.preferredAcquisition(preferred)
            ?: throw IOException("No direct download link available for \"${entry.title}\".")
        if (link.isBorrowOrWeb) {
            throw IOException("This title requires borrowing or viewing in the browser.")
        }
        targetDir.mkdirs()
        val authHeader = httpClient.authHeaderFor(config.authType, store.credentialsFor(config.id))
        val originHost = CatalogHttpClient.hostOf(link.url)
        var currentUrl = link.url

        for (hop in 0..MAX_REDIRECTS) {
            val httpUrl = currentUrl.toHttpUrlOrNull()
                ?: throw CatalogHttpException(0, message = "Invalid download URL: $currentUrl")
            val archive = CatalogHttpClient.isArchiveHost(httpUrl.host)
            val rb = Request.Builder()
                .url(httpUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
            if (authHeader != null && httpUrl.host.equals(originHost, ignoreCase = true)) {
                rb.header("Authorization", authHeader)
            }
            val outcome = executeStream(
                client = httpClient.clientForUrl(currentUrl),
                request = rb.build(),
                entry = entry,
                hintFormat = link.format,
                requestedUrl = link.url,
                onProgress = onProgress,
            )
            when (outcome) {
                is StreamOutcome.Redirect -> {
                    val next = httpUrl.resolve(outcome.location)
                        ?: throw CatalogHttpException(outcome.code, message = "Invalid redirect target.")
                    if (archive && httpUrl.isHttps && !next.isHttps) {
                        throw CatalogHttpException(outcome.code, message = "Blocked HTTPS downgrade on archive.org redirect.")
                    }
                    currentUrl = next.toString()
                }
                is StreamOutcome.Done -> return@withContext outcome.result
            }
        }
        throw CatalogHttpException(0, message = "Too many redirects while downloading.")
    }

    private sealed interface StreamOutcome {
        data class Redirect(val code: Int, val location: String) : StreamOutcome
        data class Done(val result: DownloadedBookFile) : StreamOutcome
    }

    private suspend fun executeStream(
        client: okhttp3.OkHttpClient,
        request: Request,
        entry: CatalogEntry,
        hintFormat: CatalogFormat,
        requestedUrl: String,
        onProgress: (Float) -> Unit,
    ): StreamOutcome = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                var partFile: File? = null
                try {
                    response.use { r ->
                        if (r.code in REDIRECT_CODES) {
                            val loc = r.header("Location")?.takeIf { it.isNotBlank() }
                                ?: throw CatalogHttpException(r.code, message = "Download redirect missing Location.")
                            if (cont.isActive) cont.resume(StreamOutcome.Redirect(r.code, loc))
                            return
                        }
                        if (r.code !in 200..299) {
                            val ct = r.header("Content-Type").orEmpty()
                            val msg = when (r.code) {
                                401 -> "Login required to download (HTTP 401)."
                                403 -> "Access denied (HTTP 403)."
                                429 -> "Rate-limited by server (HTTP 429). Try again shortly."
                                else -> "Download failed (HTTP ${r.code})."
                            }
                            throw CatalogHttpException(r.code, isHtmlErrorPage = "html" in ct.lowercase(), message = msg)
                        }
                        val ct = r.header("Content-Type").orEmpty().lowercase()
                        if ("text/html" in ct) {
                            throw CatalogHttpException(r.code, isHtmlErrorPage = true, message = "Server returned an HTML page instead of an ebook.")
                        }
                        val body = r.body ?: throw IOException("Empty download response.")
                        val total = body.contentLength()
                        if (total > MAX_DOWNLOAD_BYTES) {
                            throw IOException("File exceeds maximum allowed size.")
                        }
                        val disposition = r.header("Content-Disposition").orEmpty()
                        val dispName = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)", RegexOption.IGNORE_CASE)
                            .find(disposition)?.groupValues?.get(1)
                        val guessedFormat = resolveFormat(hintFormat, ct, dispName, r.request.url.toString())

                        val safeBase = sanitizeFileName(entry.title)
                        partFile = File.createTempFile("dl_", ".part", targetDir)
                        val header = ByteArray(16)
                        var headerLen = 0
                        var written = 0L
                        var lastEmitMs = 0L

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    if (!cont.isActive) throw CancellationException("Download cancelled")
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    if (headerLen < header.size) {
                                        val take = minOf(n, header.size - headerLen)
                                        System.arraycopy(buf, 0, header, headerLen, take)
                                        headerLen += take
                                    }
                                    output.write(buf, 0, n)
                                    written += n
                                    if (written > MAX_DOWNLOAD_BYTES) throw IOException("Download exceeded size limit.")
                                    val now = System.currentTimeMillis()
                                    if (total > 0L && now - lastEmitMs >= 150L) {
                                        lastEmitMs = now
                                        onProgress((written.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                                    }
                                }
                                output.fd.sync()
                            }
                        }
                        if (written <= 0L) throw IOException("Downloaded file was empty.")
                        val finalFormat = verifyAndRefineFormat(guessedFormat, header, headerLen)
                        val finalFile = uniqueTargetFile(safeBase, finalFormat.extension)
                        val pf = partFile ?: throw IOException("Temporary file missing.")
                        if (!pf.renameTo(finalFile)) {
                            pf.copyTo(finalFile, overwrite = true)
                            pf.delete()
                        }
                        partFile = null
                        onProgress(1f)
                        if (cont.isActive) {
                            cont.resume(StreamOutcome.Done(DownloadedBookFile(finalFile, finalFormat, entry, requestedUrl)))
                        }
                    }
                } catch (t: Throwable) {
                    partFile?.delete()
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }
        })
    }

    private fun resolveFormat(hint: CatalogFormat, ct: String, dispName: String?, finalUrl: String): CatalogFormat {
        if (hint != CatalogFormat.OTHER) return hint
        return listOfNotNull(
            CatalogFormat.fromMimeOrUrl(ct, dispName).takeIf { it != CatalogFormat.OTHER },
            CatalogFormat.fromMimeOrUrl(null, finalUrl).takeIf { it != CatalogFormat.OTHER },
        ).firstOrNull() ?: CatalogFormat.OTHER
    }

    private fun verifyAndRefineFormat(format: CatalogFormat, header: ByteArray, len: Int): CatalogFormat {
        val isZip = len >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
        val isPdf = len >= 5 && String(header, 0, 5, Charsets.US_ASCII) == "%PDF-"
        val isDjvu = len >= 4 && String(header, 0, 4, Charsets.US_ASCII) == "AT&T"
        val isHtml = len >= 6 && String(header, 0, len, Charsets.UTF_8).trimStart().lowercase().let {
            it.startsWith("<!doctype html") || it.startsWith("<html")
        }
        if (isHtml) throw CatalogHttpException(0, isHtmlErrorPage = true, message = "Downloaded content is an HTML page, not an ebook.")
        return when (format) {
            CatalogFormat.EPUB -> if (isZip) format else throw IOException("File is not a valid EPUB archive.")
            CatalogFormat.PDF -> if (isPdf) format else throw IOException("File is not a valid PDF document.")
            CatalogFormat.DJVU -> if (isDjvu) format else throw IOException("File is not a valid DjVu document.")
            CatalogFormat.OTHER -> when {
                isPdf -> CatalogFormat.PDF
                isDjvu -> CatalogFormat.DJVU
                isZip -> CatalogFormat.EPUB
                else -> format
            }
            else -> format
        }
    }

    private fun uniqueTargetFile(base: String, ext: String): File {
        val safeExt = ext.ifBlank { "bin" }
        var candidate = File(targetDir, "$base.$safeExt")
        var n = 2
        while (candidate.exists()) {
            candidate = File(targetDir, "$base ($n).$safeExt")
            n++
        }
        return candidate
    }

    private fun sanitizeFileName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '.')
            .take(80)
            .ifBlank { "book" }

    companion object {
        private const val MAX_REDIRECTS = 6
        private const val MAX_DOWNLOAD_BYTES = 500L * 1024L * 1024L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
