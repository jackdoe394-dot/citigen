package com.citigen.reader.ui

import android.webkit.URLUtil
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipFile

sealed interface WebDownloadStatus {
    data class Downloading(val label: String, val progress: Float?) : WebDownloadStatus
    data class Success(val message: String) : WebDownloadStatus
    data class Error(val message: String) : WebDownloadStatus
}

data class WebDownloadedPayload(
    val file: File,
    val displayName: String,
    val displayTitle: String,
    val mimeType: String?,
    val finalUrl: String,
    val isSupportedBook: Boolean,
)

internal object WebViewDownloadHelpers {
    private val BOOK_EXTENSIONS = setOf(
        "epub", "pdf", "djvu", "djv", "mobi", "azw", "azw3",
        "fb2", "txt", "md", "rtf", "doc", "docx", "cbz", "cbr", "chm",
    )

    fun finalizeDownloadedFile(
        file: File,
        suggestedName: String,
        mimeType: String?,
        finalUrl: String,
    ): WebDownloadedPayload {
        val head = ByteArray(512)
        val read = FileInputStream(file).use { it.read(head) }.coerceAtLeast(0)
        val trimmedLower = String(head, 0, read, Charsets.ISO_8859_1).trimStart().lowercase()
        val looksHtml = trimmedLower.startsWith("<!doctype html") ||
            trimmedLower.startsWith("<html") ||
            (mimeType?.lowercase()?.contains("text/html") == true && "<html" in trimmedLower)

        val currentExt = file.extension.lowercase()
        if (looksHtml && currentExt !in setOf("html", "htm")) {
            file.delete()
            throw IOException("This site returned a web page instead of a book file. Complete any prompt on the page and tap Download again.")
        }

        val sniffedExt = sniffExtension(file, head, read, currentExt)
        val finalFile = if (sniffedExt != null && sniffedExt != currentExt) {
            val base = suggestedName.substringBeforeLast('.').ifBlank { "book" }
            val renamed = uniqueFile(file.parentFile ?: file.absoluteFile.parentFile!!, "$base.$sniffedExt")
            if (file.renameTo(renamed)) renamed else file
        } else {
            file
        }

        val finalExt = finalFile.extension.lowercase()
        val displayTitle = finalFile.nameWithoutExtension
            .replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifBlank { finalFile.name }

        val resolvedMime = when (finalExt) {
            "epub" -> "application/epub+zip"
            "pdf" -> "application/pdf"
            "djvu", "djv" -> "image/vnd.djvu"
            "mobi", "azw3" -> "application/x-mobipocket-ebook"
            "txt" -> "text/plain"
            else -> mimeType
        }

        return WebDownloadedPayload(
            file = finalFile,
            displayName = finalFile.name,
            displayTitle = displayTitle,
            mimeType = resolvedMime,
            finalUrl = finalUrl,
            isSupportedBook = finalExt in BOOK_EXTENSIONS,
        )
    }

    private fun sniffExtension(file: File, head: ByteArray, read: Int, currentExt: String): String? {
        if (read < 4) return null
        val ascii = String(head, 0, read, Charsets.ISO_8859_1)
        if (ascii.startsWith("%PDF-")) return "pdf"
        if (ascii.startsWith("AT&TFORM")) return "djvu"
        if (ascii.startsWith("ITSF")) return "chm"
        if (ascii.startsWith("{\\rtf")) return "rtf"
        if (ascii.startsWith("Rar!")) return if (currentExt == "cbr") "cbr" else "rar"
        if (read >= 68 && String(head, 60, 8, Charsets.ISO_8859_1) == "BOOKMOBI") return "mobi"
        if ("<FictionBook" in ascii) return "fb2"
        if (head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() && head[2] == 0x03.toByte() && head[3] == 0x04.toByte()) {
            return runCatching {
                ZipFile(file).use { zip ->
                    val mime = zip.getEntry("mimetype")?.let { e -> zip.getInputStream(e).bufferedReader().use { it.readText() } }
                    if (mime != null && "epub" in mime.lowercase()) return@use "epub"
                    if (zip.getEntry("META-INF/container.xml") != null) return@use "epub"
                    if (zip.getEntry("word/document.xml") != null) return@use "docx"
                    if (currentExt == "cbz") return@use "cbz"
                    null
                }
            }.getOrNull()
        }
        return null
    }

    fun resolveFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        if (!contentDisposition.isNullOrBlank()) {
            val ext = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\r\n]+)""").find(contentDisposition)
            if (ext != null) {
                val decoded = runCatching { URLDecoder.decode(ext.groupValues[1].trim().trim('"'), "UTF-8") }.getOrNull()
                if (!decoded.isNullOrBlank()) return sanitizeFileName(decoded)
            }
            val plain = Regex("""filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(contentDisposition)
            val raw = plain?.groupValues?.getOrNull(1)?.ifBlank { plain.groupValues.getOrNull(2).orEmpty() }
            if (!raw.isNullOrBlank()) return sanitizeFileName(raw.trim().trim('"'))
        }
        return sanitizeFileName(URLUtil.guessFileName(url, contentDisposition, mimeType))
    }

    fun sanitizeFileName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trim('.')
            .take(140).ifBlank { "book_${System.currentTimeMillis()}.bin" }

    fun uniqueFile(dir: File, fileName: String): File {
        var c = File(dir, fileName)
        if (!c.exists()) return c
        val base = c.nameWithoutExtension; val ext = c.extension; var n = 2
        while (c.exists() && n < 1000) {
            c = File(dir, if (ext.isNotEmpty()) "${base}_$n.$ext" else "${base}_$n")
            n++
        }
        return c
    }

    fun buildBlobFetchJs(blobUrl: String, guess: String, mimeType: String?, currentUrl: String): String = """
        (function() {
          fetch(${JSONObject.quote(blobUrl)})
            .then(function(r) { return r.blob(); })
            .then(function(b) {
              var rd = new FileReader();
              rd.onloadend = function() {
                if (window.CitigenWebDownload) {
                  window.CitigenWebDownload.onBlobData(rd.result || "", ${JSONObject.quote(guess)}, b.type || ${JSONObject.quote(mimeType.orEmpty())},${JSONObject.quote(currentUrl)});
                }
              };
              rd.readAsDataURL(b);
            })
            .catch(function(e) {
              if (window.CitigenWebDownload) window.CitigenWebDownload.onBlobError(String(e));
            });
        })();
    """.trimIndent()
}
