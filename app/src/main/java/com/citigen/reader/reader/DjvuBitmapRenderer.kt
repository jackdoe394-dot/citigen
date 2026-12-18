package com.citigen.reader.reader

import android.graphics.Bitmap
import android.graphics.Color
import com.github.axet.djvulibre.DjvuLibre
import java.io.File
import java.io.FileInputStream
import kotlin.math.sqrt

/**
 * Renders a single DjVu page into a bitmap for the page-curl reader.
 *
 * The native document is kept open and all access is serialized through
 * [DjvuNative] because DjVuLibre is not thread-safe. Bitmaps are capped at
 * 4M px (~8 MB RGB_565) and 3200 px per side.
 */
object DjvuBitmapRenderer {
    private var document: DjvuLibre? = null
    private var stream: FileInputStream? = null
    private var path: String? = null

    fun render(file: File, pageIndex: Int, maxDimension: Int = 1600): Bitmap? = DjvuNative.withLock {
        if (!file.isFile || file.length() < 8L) return@withLock null
        val header = ByteArray(8)
        val validHeader = runCatching {
            FileInputStream(file).use { probe ->
                probe.read(header) == header.size &&
                    header.contentEquals("AT&TFORM".toByteArray(Charsets.US_ASCII))
            }
        }.getOrDefault(false)
        if (!validHeader) return@withLock null

        if (path != file.absolutePath || document == null) {
            close()
            var input: FileInputStream? = null
            try {
                input = FileInputStream(file)
                // The DjvuLibre constructor calls create(); do not call it again.
                val opened = DjvuLibre(input.fd)
                stream = input
                document = opened
                path = file.absolutePath
            } catch (_: Throwable) {
                runCatching { input?.close() }
                close()
                return@withLock null
            }
        }

        val doc = document ?: return@withLock null
        val count = doc.getPagesCount().coerceAtLeast(1)
        val page = pageIndex.coerceIn(0, count - 1)
        val info = runCatching { doc.getPageInfo(page) }.getOrNull() ?: return@withLock null
        val pageWidth = info.width.coerceAtLeast(1)
        val pageHeight = info.height.coerceAtLeast(1)

        val cappedMaxDim = maxDimension.coerceIn(64, MAX_RENDER_SIDE_PX)
        val fit = (cappedMaxDim.toFloat() / maxOf(pageWidth, pageHeight)).coerceAtMost(1f)
        var width = (pageWidth * fit).toInt().coerceAtLeast(1)
        var height = (pageHeight * fit).toInt().coerceAtLeast(1)
        if (width.toLong() * height > MAX_BITMAP_PIXELS) {
            val factor = sqrt(MAX_BITMAP_PIXELS.toFloat() / (width.toFloat() * height))
            width = (width * factor).toInt().coerceAtLeast(1)
            height = (height * factor).toInt().coerceAtLeast(1)
        }

        val scaleX = width.toFloat() / pageWidth
        val scaleY = height.toFloat() / pageHeight
        val allocWidth = (pageWidth * scaleX).toInt() + 2
        val allocHeight = (pageHeight * scaleY).toInt() + 2

        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        } catch (_: OutOfMemoryError) {
            return@withLock null
        }
        try {
            bitmap.eraseColor(Color.WHITE)
            doc.renderPage(
                bitmap,
                page,
                0, 0, allocWidth, allocHeight,
                0, 0, width, height,
            )
            bitmap
        } catch (_: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            null
        }
    }

    /** Drop the native document, e.g. when the book changes. */
    fun invalidate() = DjvuNative.withLock { close() }

    private fun close() {
        runCatching { document?.close() }
        runCatching { stream?.close() }
        document = null
        stream = null
        path = null
    }

    private const val MAX_BITMAP_PIXELS = 4_000_000L
    private const val MAX_RENDER_SIDE_PX = 3_200
}
