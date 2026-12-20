package com.citigen.reader.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

class ArtImageCache(private val context: Context) {
    private val cacheDir: File by lazy {
        File(context.filesDir, "art_cache").apply { mkdirs() }
    }

    private val memoryCache = object : LruCache<String, Bitmap>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1)
    }

    private val scrimAlphaCache = ConcurrentHashMap<String, Float>()

    fun cachedBitmap(artId: String): Bitmap? =
        memoryCache.get(cacheKey(artId, BUCKET_BACKDROP))?.takeUnless { it.isRecycled }

    fun cachedBitmap(artId: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        val m = context.resources.displayMetrics
        val w = reqWidth.coerceIn(1, minOf(m.widthPixels.coerceAtLeast(1), MAX_BACKDROP_WIDTH))
        val h = reqHeight.coerceIn(1, minOf(m.heightPixels.coerceAtLeast(1), MAX_BACKDROP_HEIGHT))
        return memoryCache.get(cacheKey(artId, bucketFor(w, h)))?.takeUnless { it.isRecycled }
    }

    fun cachedScrimAlpha(artId: String): Float? = scrimAlphaCache[artId]

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    fun evict(artId: String) {
        memoryCache.remove(cacheKey(artId, BUCKET_THUMB))
        memoryCache.remove(cacheKey(artId, BUCKET_PREVIEW))
        memoryCache.remove(cacheKey(artId, BUCKET_BACKDROP))
        scrimAlphaCache.remove(artId)
    }

    suspend fun deleteCachedFile(artId: String) = withContext(Dispatchers.IO) {
        lockFor(artId).withLock { runCatching { fileFor(artId).delete() }; evict(artId) }
    }

    fun fileFor(artId: String): File {
        val safe = safeFileStem(artId)
        return File(cacheDir, "$safe.img")
    }

    fun exists(artId: String): Boolean {
        val file = fileFor(artId)
        return file.exists() && file.length() > 0L
    }

    suspend fun getOrDownload(
        artId: String,
        imageUrl: String,
        forceRefresh: Boolean = false,
    ): File? = withContext(Dispatchers.IO) {
        val lock = lockFor(artId)
        lock.withLock {
            val target = fileFor(artId)
            if (!forceRefresh && target.exists() && target.length() > 0L) {
                return@withLock target
            }

            val localSource = resolveLocalFile(imageUrl)
            if (localSource != null && localSource.isFile && localSource.length() > 0L) {
                return@withLock copyIntoCache(localSource, target, artId)
            }

            if (imageUrl.isBlank()) return@withLock null
            val temp = File(cacheDir, "${target.name}.${System.nanoTime()}.tmp")
            try {
                val downloaded = streamDownloadWithRetry(imageUrl, temp)
                if (!downloaded) {
                    temp.delete()
                    return@withLock if (target.exists() && target.length() > 0L) target else null
                }

                if (!isValidImageFile(temp)) {
                    temp.delete()
                    return@withLock null
                }

                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                evict(artId)
                target
            } catch (e: CancellationException) {
                temp.delete()
                throw e
            } catch (_: Exception) {
                temp.delete()
                if (target.exists() && target.length() > 0L) target else null
            }
        }
    }

    private fun resolveLocalFile(imageUrl: String): File? {
        val trimmed = imageUrl.trim()
        return when {
            trimmed.startsWith("file://", ignoreCase = true) -> android.net.Uri.parse(trimmed).path?.let(::File)
            trimmed.startsWith("/") -> File(trimmed)
            else -> null
        }
    }

    private fun copyIntoCache(source: File, target: File, artId: String): File? {
        val temp = File(cacheDir, "${target.name}.${System.nanoTime()}.tmp")
        return try {
            source.copyTo(temp, overwrite = true)
            if (!isValidImageFile(temp)) {
                temp.delete()
                return null
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            evict(artId)
            target
        } catch (_: Exception) {
            temp.delete()
            if (target.exists() && target.length() > 0L) target else null
        }
    }

    private fun isValidImageFile(file: File): Boolean {
        if (!file.isFile || file.length() <= 16L || file.length() > MAX_IMAGE_BYTES) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth in 1..12_000 && bounds.outHeight in 1..12_000 && bounds.outWidth.toLong() * bounds.outHeight <= MAX_RAW_PIXELS
    }

    private suspend fun streamDownloadWithRetry(
        imageUrl: String,
        destFile: File,
        attempts: Int = 3,
    ): Boolean {
        val isArkivism = imageUrl.contains("arkivism", ignoreCase = true)
        repeat(attempts) { attempt ->
            val isLastAttempt = attempt == attempts - 1
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Accept", "image/jpeg,image/png,image/webp")
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; CITIGEN) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
                    )
                    if (isArkivism) {
                        setRequestProperty("Referer", "https://arkivism.com/")
                    }
                }

                val code = connection.responseCode
                val contentType = connection.contentType.orEmpty().lowercase()
                val retryAfterMs = connection.getHeaderField("Retry-After")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.times(1_000L)

                val okType = contentType.isBlank() || contentType.startsWith("image/") ||
                    contentType.startsWith("application/octet-stream")
                if (code in 200..299 && okType) {
                    if (connection.contentLengthLong > MAX_IMAGE_BYTES) { destFile.delete(); return false }

                    var total = 0L
                    val buffer = ByteArray(16 * 1024)
                    connection.inputStream.use { input ->
                        FileOutputStream(destFile).use { output ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > MAX_IMAGE_BYTES) {
                                    destFile.delete()
                                    return false
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (total > 0L) return true
                    destFile.delete()
                } else {
                    connection.errorStream?.close()
                }

                if (code in 400..499 && code != 408 && code != 429) return false
                if (!isLastAttempt) {
                    val waitMs = when {
                        code == 429 -> (retryAfterMs ?: (2_000L * (attempt + 1))).coerceIn(1_000L, 15_000L)
                        code >= 500 -> (1_000L shl attempt).coerceAtMost(8_000L)
                        else -> (500L * (attempt + 1)).coerceAtMost(2_000L)
                    }
                    delay(waitMs)
                }
            } catch (e: CancellationException) {
                destFile.delete()
                throw e
            } catch (_: Exception) {
                destFile.delete()
                if (!isLastAttempt) {
                    delay((500L * (attempt + 1)).coerceAtMost(2_000L))
                }
            } finally {
                connection?.disconnect()
            }
        }
        return false
    }

    suspend fun decodeSampledBitmap(
        artId: String,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val metrics = context.resources.displayMetrics
        val safeWidth = reqWidth.coerceIn(1, minOf(metrics.widthPixels.coerceAtLeast(1), MAX_BACKDROP_WIDTH))
        val safeHeight = reqHeight.coerceIn(1, minOf(metrics.heightPixels.coerceAtLeast(1), MAX_BACKDROP_HEIGHT))
        val key = cacheKey(artId, bucketFor(safeWidth, safeHeight))

        memoryCache.get(key)?.takeUnless { it.isRecycled }?.let { return@withContext it }

        lockFor(artId).withLock {
            memoryCache.get(key)?.takeUnless { it.isRecycled }?.let { return@withLock it }

            val file = fileFor(artId)
            if (!file.exists() || file.length() <= 16L || file.length() > MAX_IMAGE_BYTES) {
                runCatching { file.delete() }
                evict(artId)
                return@withLock null
            }

            val decoded = decodeFileSafely(file, safeWidth, safeHeight)
            if (decoded == null) {
                runCatching { file.delete() }
                evict(artId)
                return@withLock null
            }

            scrimAlphaCache.putIfAbsent(artId, computeScrimAlpha(decoded))
            memoryCache.put(key, decoded)
            decoded
        }
    }

    suspend fun decodeThumbnail(artId: String, size: Int = 128): Bitmap? =
        withContext(Dispatchers.IO) {
            lockFor(artId).withLock {
                val file = fileFor(artId)
                if (!file.exists() || file.length() <= 16L || file.length() > MAX_IMAGE_BYTES) return@withLock null
                val target = size.coerceIn(16, 256)
                decodeFileSafely(file, target, target)
            }
        }

    private fun decodeFileSafely(file: File, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW !in 1..12_000 || rawH !in 1..12_000 || rawW.toLong() * rawH > MAX_RAW_PIXELS) return null
        val sample = calculateInSampleSize(rawW, rawH, reqWidth, reqHeight)
        val tW = (rawW / sample).coerceAtLeast(1)
        val tH = (rawH / sample).coerceAtLeast(1)
        val isJpeg = bounds.outMimeType.equals("image/jpeg", ignoreCase = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    d.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
                    d.isMutableRequired = false
                    d.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                    d.setTargetSize(tW, tH)
                }
            }.getOrNull()?.let { return it }
        }
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = if (isJpeg) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                inMutable = false
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private fun computeScrimAlpha(bitmap: Bitmap): Float {
        if (bitmap.isRecycled || bitmap.width == 0 || bitmap.height == 0 || bitmap.config == Bitmap.Config.HARDWARE) return 0.60f
        return runCatching {
            val thumb = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
            var luminanceSum = 0.0
            val total = thumb.width * thumb.height
            for (y in 0 until thumb.height) {
                for (x in 0 until thumb.width) {
                    val pixel = thumb.getPixel(x, y)
                    val r = android.graphics.Color.red(pixel) / 255.0
                    val g = android.graphics.Color.green(pixel) / 255.0
                    val b = android.graphics.Color.blue(pixel) / 255.0
                    luminanceSum += (0.2126 * r + 0.7152 * g + 0.0722 * b)
                }
            }
            if (thumb !== bitmap) thumb.recycle()
            val avgLuminance = (luminanceSum / total).toFloat().coerceIn(0f, 1f)
            (0.42f + avgLuminance * 0.36f).coerceIn(0.42f, 0.78f)
        }.getOrDefault(0.60f)
    }

    suspend fun pruneExcept(keepIds: Set<String>) = withContext(Dispatchers.IO) {
        val allowed = keepIds.map { fileFor(it).name }.toSet()
        val stems = keepIds.map(::safeFileStem).toSet()
        scrimAlphaCache.keys.removeIf { safeFileStem(it) !in stems }
        cacheDir.listFiles()?.forEach { file ->
            if (file.name !in allowed && !file.name.endsWith(".tmp")) {
                FILE_LOCKS.computeIfAbsent(file.name.removeSuffix(".img")) { Mutex() }.withLock {
                    if (file.name !in allowed) runCatching { file.delete() }
                }
            }
        }
    }

    private fun calculateInSampleSize(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Int {
        var sample = 1
        if (rawH > reqH || rawW > reqW) {
            val halfH = rawH / 2
            val halfW = rawW / 2
            while (halfH / sample >= reqH || halfW / sample >= reqW) {
                sample *= 2
            }
        }
        while ((rawW.toLong() / sample) * (rawH.toLong() / sample) > MAX_DECODE_PIXELS) {
            sample *= 2
        }
        return max(1, sample)
    }

    private fun safeFileStem(artId: String): String =
        artId.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun lockFor(artId: String): Mutex =
        FILE_LOCKS.computeIfAbsent(safeFileStem(artId)) { Mutex() }

    private fun bucketFor(width: Int, height: Int): String {
        val maxDim = max(width, height)
        return when {
            maxDim <= 400 -> BUCKET_THUMB
            maxDim <= 960 -> BUCKET_PREVIEW
            else -> BUCKET_BACKDROP
        }
    }

    private fun cacheKey(artId: String, bucket: String): String = "$artId:$bucket"

    private companion object {
        const val MEMORY_CACHE_BYTES = 16 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 25L * 1024L * 1024L
        const val MAX_RAW_PIXELS = 50_000_000L
        const val MAX_BACKDROP_WIDTH = 1080
        const val MAX_BACKDROP_HEIGHT = 1600
        const val MAX_DECODE_PIXELS = 1_500_000L

        const val BUCKET_THUMB = "thumb"
        const val BUCKET_PREVIEW = "preview"
        const val BUCKET_BACKDROP = "backdrop"

        val FILE_LOCKS = ConcurrentHashMap<String, Mutex>()
    }
}
