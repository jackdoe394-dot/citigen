package com.citigen.reader.art

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ImportedArkivismArtwork(
    val id: String,
    val title: String,
    val artist: String,
    val sourcePageUrl: String,
    val imageUrl: String,
    val localFilePath: String,
    val width: Int,
    val height: Int,
    val importedAtMs: Long,
)

/**
 * Downloads, validates and persists public-domain artworks discovered via
 * Arkivism, so imports remain available offline in the Art collection and as
 * Home & Library backgrounds.
 */
object ArkivismImporter {
    private const val FOLDER_NAME = "arkivism_imports"
    private const val MANIFEST_NAME = "imported.json"
    private const val MAX_IMAGE_BYTES = 25L * 1024L * 1024L

    internal val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _items = MutableStateFlow<List<ImportedArkivismArtwork>>(emptyList())
    val items: StateFlow<List<ImportedArkivismArtwork>> = _items.asStateFlow()

    fun load(context: Context): List<ImportedArkivismArtwork> {
        val dir = storageDir(context)
        val manifest = File(dir, MANIFEST_NAME)
        if (!manifest.isFile) {
            _items.value = emptyList()
            return emptyList()
        }
        val parsed = runCatching {
            val array = JSONArray(manifest.readText(Charsets.UTF_8))
            (0 until array.length()).mapNotNull { idx ->
                val obj = array.optJSONObject(idx) ?: return@mapNotNull null
                val path = obj.optString("localFilePath")
                if (path.isBlank() || !File(path).isFile) return@mapNotNull null
                ImportedArkivismArtwork(
                    id = obj.optString("id"),
                    title = obj.optString("title", "Untitled Artwork"),
                    artist = obj.optString("artist", "Public Domain (via Arkivism)"),
                    sourcePageUrl = obj.optString("sourcePageUrl"),
                    imageUrl = obj.optString("imageUrl"),
                    localFilePath = path,
                    width = obj.optInt("width", 0),
                    height = obj.optInt("height", 0),
                    importedAtMs = obj.optLong("importedAtMs", 0L),
                )
            }
        }.getOrDefault(emptyList())
        _items.value = parsed
        return parsed
    }

    suspend fun importFromUrl(
        context: Context,
        imageUrl: String,
        title: String = "",
        artist: String = "",
        sourcePageUrl: String = "https://arkivism.com",
    ): Result<ImportedArkivismArtwork> = withContext(Dispatchers.IO) {
        val dir = storageDir(context)
        val id = UUID.randomUUID().toString()
        val tempFile = File(dir, "$id.tmp")

        runCatching {
            val cleanUrl = imageUrl.trim()
            require(cleanUrl.startsWith("https://") || cleanUrl.startsWith("http://")) {
                "Invalid artwork URL."
            }

            val request = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "Citigen/1.0 (Android; PublicDomainArtReader)")
                .header("Accept", "image/jpeg,image/png,image/webp,image/*;q=0.8")
                .header("Referer", sourcePageUrl.trim().ifBlank { "https://arkivism.com" })
                .build()

            httpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "Server returned HTTP ${response.code}" }
                val body = response.body ?: error("Empty image response")
                val ct = body.contentType()?.let { "${it.type}/${it.subtype}".lowercase() }.orEmpty()
                require(ct.isBlank() || ct.startsWith("image/") || ct.startsWith("application/octet-stream")) {
                    "URL did not return an image ($ct)."
                }
                val length = body.contentLength()
                require(length <= MAX_IMAGE_BYTES) { "Image exceeds 25 MB limit." }

                var total = 0L
                val buffer = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= MAX_IMAGE_BYTES) { "Image exceeds 25 MB limit." }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                require(total > 0L) { "Empty image file." }
            }

            // Decoding bounds directly from disk avoids allocating a 25 MB ByteArray in heap.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
            val mime = bounds.outMimeType?.lowercase().orEmpty()
            val ok = bounds.outWidth in 33..12_000 && bounds.outHeight in 33..12_000 &&
                bounds.outWidth.toLong() * bounds.outHeight <= 50_000_000L &&
                mime in setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
            if (!ok) { tempFile.delete(); error("Invalid JPEG, PNG, or WebP artwork image.") }
            val ext = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }

            val outFile = File(dir, "$id.$ext")
            if (!tempFile.renameTo(outFile)) {
                tempFile.copyTo(outFile, overwrite = true)
                tempFile.delete()
            }

            val existing = load(context)
            val entry = ImportedArkivismArtwork(
                id = id,
                title = title.trim().ifBlank { "Arkivism Artwork #${existing.size + 1}" },
                artist = artist.trim().ifBlank { "Public Domain (CC0) • Arkivism" },
                sourcePageUrl = sourcePageUrl.trim().ifBlank { "https://arkivism.com" },
                imageUrl = cleanUrl,
                localFilePath = outFile.absolutePath,
                width = bounds.outWidth,
                height = bounds.outHeight,
                importedAtMs = System.currentTimeMillis(),
            )

            val updated = listOf(entry) + existing
            saveManifest(dir, updated)
            _items.value = updated
            entry
        }.onFailure {
            tempFile.delete()
            if (it is kotlinx.coroutines.CancellationException) throw it
        }
    }

    fun delete(context: Context, id: String) {
        val dir = storageDir(context)
        val current = load(context)
        current.firstOrNull { it.id == id }?.let { File(it.localFilePath).delete() }
        val remaining = current.filterNot { it.id == id }
        saveManifest(dir, remaining)
        _items.value = remaining
    }

    private fun storageDir(context: Context): File =
        File(context.filesDir, FOLDER_NAME).apply { mkdirs() }

    private fun saveManifest(dir: File, list: List<ImportedArkivismArtwork>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("sourcePageUrl", item.sourcePageUrl)
                    put("imageUrl", item.imageUrl)
                    put("localFilePath", item.localFilePath)
                    put("width", item.width)
                    put("height", item.height)
                    put("importedAtMs", item.importedAtMs)
                },
            )
        }
        val target = File(dir, MANIFEST_NAME)
        val temp = File(dir, "$MANIFEST_NAME.tmp")
        temp.writeText(array.toString(2), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }
}
