package com.citigen.reader.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.github.axet.djvulibre.DjvuLibre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.min

/** Renders reader pages at OCR resolution. */
object OcrPageRenderer {
    private const val MAX_DIMENSION = 1800
    private const val INDEX_MAX_DIMENSION = 1400

    /** [forIndex] lowers resolution for the background searchable-text build. */
    suspend fun render(
        document: ReaderDocument,
        pageIndex: Int,
        forIndex: Boolean = false,
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            when (document) {
                is ReaderDocument.Pdf ->
                    pdfPage(File(document.filePath), pageIndex, if (forIndex) 150 else 200)
                is ReaderDocument.Djvu ->
                    djvuPage(File(document.filePath), pageIndex, if (forIndex) INDEX_MAX_DIMENSION else MAX_DIMENSION)
                is ReaderDocument.Comic ->
                    document.imagePaths.getOrNull(pageIndex)?.let { decodeImage(it, forIndex) }
                else -> null
            }
        }.getOrNull()
    }

    private fun pdfPage(file: File, pageIndex: Int, dpi: Int): Bitmap? =
        PdfKiteRuntime.renderBitmap(file.absolutePath, pageIndex, dpi)

    private fun djvuPage(file: File, pageIndex: Int, maxDimension: Int): Bitmap? {
        val header = ByteArray(8)
        FileInputStream(file).use { probe ->
            if (probe.read(header) != header.size ||
                !header.contentEquals("AT&TFORM".toByteArray(Charsets.US_ASCII))
            ) {
                return null
            }
        }
        return withDjvu(file) { document ->
            val count = document.getPagesCount()
            if (count <= 0) return@withDjvu null
            val page = pageIndex.coerceIn(0, count - 1)
            val info = document.getPageInfo(page)
            val (width, height) = scaledDimensions(
                info.width.coerceAtLeast(1),
                info.height.coerceAtLeast(1),
                maxDimension,
            )
            // The allocation rectangle sets the render scale; using the native
            // page size here would render at 1:1 and clip the smaller bitmap.
            val scaleX = width.toFloat() / info.width
            val scaleY = height.toFloat() / info.height
            val allocWidth = (info.width * scaleX).toInt() + 2
            val allocHeight = (info.height * scaleY).toInt() + 2
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            bitmap.eraseColor(Color.WHITE)
            document.renderPage(
                bitmap,
                page,
                0, 0, allocWidth, allocHeight,
                0, 0, width, height,
            )
            bitmap
        }
    }

    private fun decodeImage(path: String, forIndex: Boolean): Bitmap? {
        val maxDimension = if (forIndex) INDEX_MAX_DIMENSION else MAX_DIMENSION
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = max(1, max(bounds.outWidth, bounds.outHeight) / (maxDimension * 2))
        val decoded = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        val (width, height) = scaledDimensions(decoded.width, decoded.height, maxDimension)
        if (width == decoded.width && height == decoded.height) return decoded
        val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun scaledDimensions(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val scale = min(
            maxDimension.toFloat() / width,
            maxDimension.toFloat() / height,
        ).coerceIn(0.05f, 2f)
        return (width * scale).toInt().coerceAtLeast(1) to
            (height * scale).toInt().coerceAtLeast(1)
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
}
