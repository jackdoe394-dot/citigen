package com.citigen.reader.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import com.github.axet.djvulibre.DjvuLibre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.min

/** Renders small page images for library covers and the reader thumbnail grid. */
object PageThumbnails {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    private const val MAX_DIMENSION = 360

    /** Higher resolution used when page pictures are embedded in an EPUB. */
    private const val EXPORT_MAX_DIMENSION = 1400

    suspend fun cover(book: Book): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(book.filePath)
            when (book.format) {
                BookFormat.PDF -> pdfPage(file, 0)
                BookFormat.DJVU -> djvuPage(file, 0)
                BookFormat.CBZ, BookFormat.CBR, BookFormat.RAR, BookFormat.CB7, BookFormat.ZIP ->
                    extractedImages(file).firstOrNull()?.let(::decodeImage)
                BookFormat.EPUB -> extractedImages(file).firstOrNull()?.let(::decodeImage)
                BookFormat.MOBI, BookFormat.AZW3 -> null
                else -> null
            }
        }.getOrNull()
    }

    suspend fun page(book: Book, index: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(book.filePath)
            when (book.format) {
                BookFormat.PDF -> pdfPage(file, index)
                BookFormat.DJVU -> djvuPage(file, index)
                BookFormat.CBZ, BookFormat.CBR, BookFormat.RAR, BookFormat.CB7, BookFormat.ZIP ->
                    extractedImages(file).getOrNull(index)?.let(::decodeImage)
                else -> null
            }
        }.getOrNull()
    }

    suspend fun pageCount(book: Book): Int = withContext(Dispatchers.IO) {
        runCatching {
            when (book.format) {
                BookFormat.PDF -> PdfKiteRuntime.pageCount(book.filePath)
                BookFormat.DJVU -> withDjvu(File(book.filePath)) { it.getPagesCount() }
                BookFormat.CBZ, BookFormat.CBR, BookFormat.RAR, BookFormat.CB7, BookFormat.ZIP ->
                    extractedImages(File(book.filePath)).size
                else -> book.pageCount
            }
        }.getOrDefault(book.pageCount)
    }

    /**
     * Renders a full page at export resolution and compresses it as JPEG so a
     * book converter can embed it without ever holding the whole book in RAM.
     * Returns null when the page cannot be rendered (the caller skips it).
     */
    fun exportPageJpeg(book: Book, index: Int): ByteArray? {
        val file = File(book.filePath)
        val bitmap = when (book.format) {
            BookFormat.PDF -> pdfPage(file, index, EXPORT_MAX_DIMENSION)
            BookFormat.DJVU -> djvuPage(file, index, EXPORT_MAX_DIMENSION)
            else -> null
        } ?: return null
        return runCatching {
            java.io.ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                out.toByteArray()
            }
        }.also { bitmap.recycle() }.getOrNull()
    }

    private fun pdfPage(
        file: File,
        pageIndex: Int,
        maxDimension: Int = MAX_DIMENSION,
    ): Bitmap? =
        PdfKiteRuntime.renderBitmap(file.absolutePath, pageIndex, maxDimension, maxDimension)

    private fun djvuPage(
        file: File,
        pageIndex: Int,
        maxDimension: Int = MAX_DIMENSION,
    ): Bitmap? {
        val header = ByteArray(8)
        FileInputStream(file).use { probe ->
            if (probe.read(header) != header.size ||
                !header.contentEquals("AT&TFORM".toByteArray(Charsets.US_ASCII))
            ) return null
        }
        return withDjvu(file) { document ->
            val count = document.getPagesCount()
            if (count <= 0) return@withDjvu null
            val page = pageIndex.coerceIn(0, count - 1)
            val info = document.getPageInfo(page)
            val width = info.width.coerceAtLeast(1)
            val height = info.height.coerceAtLeast(1)
            val scale = min(
                maxDimension.toFloat() / width,
                maxDimension.toFloat() / height,
            ).coerceAtMost(1f)
            val bitmapWidth = (width * scale).toInt().coerceAtLeast(1)
            val bitmapHeight = (height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.RGB_565)
            bitmap.eraseColor(Color.WHITE)
            document.renderPage(
                bitmap,
                page,
                0, 0, width + 2, height + 2,
                0, 0, bitmapWidth, bitmapHeight,
            )
            bitmap
        }
    }

    private inline fun <T> withDjvu(file: File, crossinline block: (DjvuLibre) -> T): T =
        DjvuNative.withLock {
            val stream = FileInputStream(file)
            var document: DjvuLibre? = null
            try {
                document = DjvuLibre(stream.fd)
                block(document)
            } finally {
                runCatching { document?.close() }
                runCatching { stream.close() }
            }
        }

    private fun extractedImages(file: File): List<String> {
        val suffixes = listOf("_epub", "_cbz", "_cbr", "_cb7", "_zip")
        return suffixes.asSequence()
            .map { File(file.parentFile, file.nameWithoutExtension + it) }
            .filter { it.exists() }
            .flatMap { it.walkTopDown() }
            .filter { it.isFile && it.extension.lowercase() in imageExtensions }
            .sortedBy { it.name }
            .map { it.absolutePath }
            .toList()
    }

    private fun decodeImage(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = max(1, max(bounds.outWidth, bounds.outHeight) / (MAX_DIMENSION * 2))
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        val scale = min(
            MAX_DIMENSION.toFloat() / decoded.width,
            MAX_DIMENSION.toFloat() / decoded.height,
        ).coerceAtMost(1f)
        if (scale >= 0.99f) return decoded
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }
}
