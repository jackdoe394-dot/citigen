package com.citigen.reader.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class CustomFont(val name: String, val path: String)

/** Stores reader-supplied TTF/OTF files inside the app's private storage. */
class FontRepository(context: Context) {
    private val appContext = context.applicationContext
    private val fontDir = File(appContext.filesDir, "fonts").apply { mkdirs() }

    fun listFonts(): List<CustomFont> = fontDir.listFiles()
        .orEmpty()
        .filter { it.isFile && it.extension.lowercase() in setOf("ttf", "otf") }
        .sortedBy { it.name }
        .map { CustomFont(it.name.substringBeforeLast('.'), it.absolutePath) }

    suspend fun import(uri: Uri): Result<CustomFont> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = displayName(uri)
            val extension = displayName.substringAfterLast('.', "").lowercase()
            require(extension in setOf("ttf", "otf")) { "Only TTF and OTF font files are supported." }
            val base = displayName.substringBeforeLast('.').replace(Regex("""[\\/:*?"<>|]"""), "_")
            var target = File(fontDir, "$base.$extension")
            var counter = 1
            while (target.exists()) {
                target = File(fontDir, "${base}_${counter++}.$extension")
            }
            val input = appContext.contentResolver.openInputStream(uri)
                ?: error("Cannot open the selected font file")
            input.use { stream -> FileOutputStream(target).use { output -> stream.copyTo(output) } }
            CustomFont(target.nameWithoutExtension, target.absolutePath)
        }
    }

    /** Downloads a TTF/OTF from a GitHub raw URL into the normal font folder. */
    suspend fun download(
        url: String,
        fileName: String,
        onProgress: (Float) -> Unit = {},
    ): Result<CustomFont> = withContext(Dispatchers.IO) {
        runCatching {
            val extension = fileName.substringAfterLast('.', "").lowercase()
            require(extension in setOf("ttf", "otf")) { "Only TTF and OTF font files are supported." }
            val base = fileName.substringBeforeLast('.').replace(Regex("""[\\/:*?"<>|]"""), "_")
            var target = File(fontDir, "$base.$extension")
            var counter = 1
            while (target.exists()) {
                target = File(fontDir, "${base}_${counter++}.$extension")
            }
            PublicBookHttp.download(url = url, target = target, onProgress = onProgress)
            CustomFont(target.nameWithoutExtension, target.absolutePath)
        }
    }

    fun delete(font: CustomFont) {
        File(font.path).delete()
    }

    private fun displayName(uri: Uri): String {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                val name = cursor.getString(index)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "custom.ttf"
    }
}
