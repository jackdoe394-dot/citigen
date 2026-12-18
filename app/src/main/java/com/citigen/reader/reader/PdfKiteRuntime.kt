package com.citigen.reader.reader

import android.graphics.Bitmap
import android.util.Log
import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.core.KiteLink
import io.github.yuroyami.kitepdf.core.KiteStructuredText
import io.github.yuroyami.kitepdf.core.render.KiteMatrix
import io.github.yuroyami.kitepdf.core.render.KiteRasterCanvas
import io.github.yuroyami.kitepdf.core.render.RgbColor
import io.github.yuroyami.kitepdf.rasterGeometry
import java.io.File
import kotlin.math.sqrt

data class PdfRenderResult(
    val bitmap: Bitmap,
    val deviceCtm: KiteMatrix,
    val structuredText: KiteStructuredText?,
    val links: List<KiteLink> = emptyList(),
)

/**
 * Unified PDF runtime: native PDFium leads for opening, page count, aspect ratio,
 * and pixel rendering (handling large >48 MB textbooks and quirky Telegram PDFs
 * without JVM heap spikes), while KitePDF provides pure-Kotlin text extraction,
 * selectable word boxes, hyperlinks, and fallback rendering for PDFs <= 48 MB.
 */
object PdfKiteRuntime {
    private const val TAG = "PdfKiteRuntime"
    private const val MAX_KITE_FILE_BYTES = 48L * 1024L * 1024L

    private var cachedPath: String? = null
    private var cachedDocument: PdfDocument? = null
    private val failedKitePaths = mutableSetOf<String>()

    /**
     * Opens the PDF in KitePDF if it is <= 48 MB and parses cleanly; otherwise
     * returns null so callers degrade gracefully to native PDFium without crashing.
     */
    @Synchronized
    private fun openOrNull(path: String): PdfDocument? {
        val current = cachedDocument
        if (cachedPath == path && current != null) return current
        if (path in failedKitePaths) return null

        val file = File(path)
        if (!file.isFile) return null
        val fileLength = file.length()
        if (fileLength <= 0L || fileLength > MAX_KITE_FILE_BYTES) {
            if (fileLength > MAX_KITE_FILE_BYTES) {
                Log.i(TAG, "Skipping KitePDF for large PDF (${fileLength / (1024 * 1024)} MB); using native PDFium")
            }
            return null
        }

        // Release any previous document BEFORE reading the next file's ByteArray into heap.
        cachedDocument = null
        cachedPath = null

        return try {
            val document = PdfDocument.open(file.readBytes())
            document.imageCacheBudgetBytes = 8L * 1024L * 1024L
            document.operationCacheBudgetBytes = 2L * 1024L * 1024L
            cachedPath = path
            cachedDocument = document
            document
        } catch (t: Throwable) {
            Log.w(TAG, "KitePDF failed to parse $path; falling back to native PDFium", t)
            failedKitePaths += path
            null
        }
    }

    /** Drop cached PDF handles in both KitePDF and PDFium (e.g. after a file is replaced). */
    @Synchronized
    fun invalidate(path: String? = null) {
        if (path == null) {
            cachedDocument = null
            cachedPath = null
            failedKitePaths.clear()
        } else {
            failedKitePaths.remove(path)
            if (path == cachedPath) {
                cachedDocument = null
                cachedPath = null
            }
        }
        PdfiumRuntime.invalidate(path)
    }

    /** Native PDFium first; KitePDF fallback only if PDFium could not open the file. */
    @Synchronized
    fun pageCount(path: String): Int {
        val nativeCount = PdfiumRuntime.pageCount(path)
        if (nativeCount > 0) return nativeCount
        return openOrNull(path)?.pageCount ?: 0
    }

    /** Embedded title and author, preferring native PDFium so large/quirky PDFs never throw. */
    @Synchronized
    fun metadata(path: String): DocumentMetadata {
        val nativeMeta = PdfiumRuntime.metadata(path)
        if (nativeMeta != null && !nativeMeta.title.isNullOrBlank() && !nativeMeta.author.isNullOrBlank()) {
            return nativeMeta
        }
        val kiteInfo = runCatching { openOrNull(path)?.info }.getOrNull()
        val kiteTitle = kiteInfo?.title?.trim()?.takeIf { it.isNotBlank() }
        val kiteAuthor = kiteInfo?.author?.trim()?.takeIf { it.isNotBlank() }
        return DocumentMetadata(
            title = nativeMeta?.title ?: kiteTitle,
            author = nativeMeta?.author ?: kiteAuthor,
        )
    }

    /** Page width / height after rotation, preferring native PDFium. */
    @Synchronized
    fun pageAspect(path: String, pageIndex: Int): Float? {
        PdfiumRuntime.pageAspect(path, pageIndex)?.let { return it }
        val page = openOrNull(path)?.pages?.getOrNull(pageIndex) ?: return null
        val width = page.rotatedWidth.toFloat()
        val height = page.rotatedHeight.toFloat()
        return if (width > 0f && height > 0f) width / height else null
    }

    @Synchronized
    fun text(path: String, pageIndex: Int): String? {
        val pages = openOrNull(path)?.pages ?: return null
        if (pageIndex !in pages.indices) return null
        return runCatching { pages[pageIndex].extractText().trim().takeIf(String::isNotBlank) }.getOrNull()
    }

    /**
     * Extracts selectable word boxes for a page from KitePDF's text layer.
     * Returns emptyList cleanly for >48 MB or KitePDF-incompatible PDFs.
     */
    @Synchronized
    fun textWords(path: String, pageIndex: Int): List<OcrWord> {
        val document = openOrNull(path) ?: return emptyList()
        val page = document.pages.getOrNull(pageIndex) ?: return emptyList()
        val text = runCatching { page.textContent() }.getOrNull() ?: return emptyList()
        if (text.plainText.isBlank()) return emptyList()

        val width = page.rotatedWidth.toFloat().takeIf { it > 0f } ?: return emptyList()
        val height = page.rotatedHeight.toFloat().takeIf { it > 0f } ?: return emptyList()
        val words = ArrayList<OcrWord>()

        for (block in text.blocks) {
            for (line in block.lines) {
                val value = line.text
                if (value.isBlank()) continue
                val edges = line.charEdges
                val boxLeft = minOf(line.bounds.left, line.bounds.right).toFloat()
                val boxRight = maxOf(line.bounds.left, line.bounds.right).toFloat()
                val boxTop = minOf(line.bounds.top, line.bounds.bottom).toFloat()
                val boxBottom = maxOf(line.bounds.top, line.bounds.bottom).toFloat()
                val boxWidth = boxRight - boxLeft
                val boxHeight = boxBottom - boxTop

                val canUseEdges = edges.size >= value.length + 1
                val edgeMin = if (canUseEdges) edges.minOrNull()?.toFloat() ?: 0f else 0f
                val edgeMax = if (canUseEdges) edges.maxOrNull()?.toFloat() ?: 0f else 0f
                val edgeSpan = if (canUseEdges) edgeMax - edgeMin else 0f
                val verticalText = canUseEdges && boxHeight > boxWidth &&
                    kotlin.math.abs(edgeSpan - boxHeight) < kotlin.math.abs(edgeSpan - boxWidth)

                var index = 0
                while (index < value.length) {
                    val start = index
                    while (index < value.length && !value[index].isWhitespace()) index++
                    val end = index
                    if (end > start) {
                        val wordText = value.substring(start, end)
                        val startPos = if (canUseEdges) {
                            edges[start].toFloat()
                        } else if (verticalText) {
                            boxTop + (boxHeight * start / value.length)
                        } else {
                            boxLeft + (boxWidth * start / value.length)
                        }
                        val endPos = if (canUseEdges) {
                            edges[end].toFloat()
                        } else if (verticalText) {
                            boxTop + (boxHeight * end / value.length)
                        } else {
                            boxLeft + (boxWidth * end / value.length)
                        }
                        val low = minOf(startPos, endPos)
                        val high = maxOf(startPos, endPos)
                        val safeHigh = if (high - low < 0.5f) low + 2f else high
                        val wordLeft: Float
                        val wordRight: Float
                        val wordTop: Float
                        val wordBottom: Float
                        if (verticalText) {
                            wordLeft = boxLeft
                            wordRight = boxRight
                            wordTop = low
                            wordBottom = safeHigh
                        } else {
                            wordLeft = low
                            wordRight = safeHigh
                            wordTop = boxTop
                            wordBottom = boxBottom
                        }
                        words += OcrWord(
                            text = wordText,
                            left = (wordLeft / width).coerceIn(0f, 1f),
                            top = (wordTop / height).coerceIn(0f, 1f),
                            right = (wordRight / width).coerceIn(0f, 1f),
                            bottom = (wordBottom / height).coerceIn(0f, 1f),
                        )
                    }
                    while (index < value.length && value[index].isWhitespace()) index++
                }
            }
        }
        return words
    }

    @Synchronized
    fun renderBitmap(path: String, pageIndex: Int, dpi: Int): Bitmap? {
        val scale = dpi.coerceIn(36, 600) / 72.0
        PdfiumRuntime.pageSizePoints(path, pageIndex)?.let { (ptsW, ptsH) ->
            val (w, h) = PdfiumRuntime.clampRenderDimensions(
                (ptsW * scale).toInt().coerceAtLeast(1),
                (ptsH * scale).toInt().coerceAtLeast(1),
            )
            PdfiumRuntime.renderBitmap(path, pageIndex, w, h)?.let { return it }
        }
        val page = openOrNull(path)?.pages?.getOrNull(pageIndex) ?: return null
        val clampedScale = clampScaleToBudget(page, scale)
        return renderFast(path, pageIndex, page, page.rasterGeometry(clampedScale))
    }

    @Synchronized
    fun renderBitmap(path: String, pageIndex: Int, targetWidth: Int, targetHeight: Int): Bitmap? {
        PdfiumRuntime.pageSizePoints(path, pageIndex)?.let { (ptsW, ptsH) ->
            val (w, h) = fitDimensions(ptsW.toFloat(), ptsH.toFloat(), targetWidth, targetHeight)
            PdfiumRuntime.renderBitmap(path, pageIndex, w, h)?.let { return it }
        }
        val page = openOrNull(path)?.pages?.getOrNull(pageIndex) ?: return null
        val scale = fitScale(page, targetWidth, targetHeight)
        return renderFast(path, pageIndex, page, page.rasterGeometry(scale))
    }

    @Synchronized
    fun renderResult(
        path: String,
        pageIndex: Int,
        targetWidth: Int,
        targetHeight: Int,
        includeText: Boolean = true,
        includeLinks: Boolean = true,
    ): PdfRenderResult? {
        val kitePage = openOrNull(path)?.pages?.getOrNull(pageIndex)
        if (kitePage != null) {
            val scale = fitScale(kitePage, targetWidth, targetHeight)
            val geometry = kitePage.rasterGeometry(scale)
            val bitmap = renderFast(path, pageIndex, kitePage, geometry) ?: return null
            val text = if (includeText) runCatching { kitePage.textContent() }.getOrNull() else null
            val links = if (includeLinks) {
                runCatching { kitePage.hyperlinks }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            return PdfRenderResult(bitmap, geometry.deviceCtm, text, links)
        }

        // PDFium-only path for >48 MB files and PDFs that KitePDF cannot parse (e.g. Telegram PDFs).
        val (ptsW, ptsH) = PdfiumRuntime.pageSizePoints(path, pageIndex) ?: (595 to 842)
        val (w, h) = fitDimensions(ptsW.toFloat(), ptsH.toFloat(), targetWidth, targetHeight)
        val bitmap = PdfiumRuntime.renderBitmap(path, pageIndex, w, h) ?: return null
        return PdfRenderResult(
            bitmap = bitmap,
            deviceCtm = KiteMatrix.IDENTITY,
            structuredText = null,
            links = emptyList(),
        )
    }

    private fun fitScale(
        page: io.github.yuroyami.kitepdf.PdfPage,
        targetWidth: Int,
        targetHeight: Int,
    ): Double {
        val base = page.rasterGeometry(1.0)
        val baseW = base.widthPx.coerceAtLeast(1)
        val baseH = base.heightPx.coerceAtLeast(1)
        val desired = minOf(
            targetWidth.toFloat() / baseW,
            targetHeight.toFloat() / baseH,
        ).toDouble().coerceIn(36.0 / 72.0, 6.0)
        return clampScaleToBudget(page, desired)
    }

    private fun clampScaleToBudget(
        page: io.github.yuroyami.kitepdf.PdfPage,
        desiredScale: Double,
    ): Double {
        val base = page.rasterGeometry(1.0)
        val baseW = base.widthPx.coerceAtLeast(1)
        val baseH = base.heightPx.coerceAtLeast(1)
        var scale = desiredScale.coerceAtLeast(0.1)
        val maxSide = maxOf(baseW * scale, baseH * scale)
        if (maxSide > PdfiumRuntime.MAX_RENDER_SIDE_PX) {
            scale *= PdfiumRuntime.MAX_RENDER_SIDE_PX.toDouble() / maxSide
        }
        val pixels = (baseW * scale) * (baseH * scale)
        if (pixels > PdfiumRuntime.MAX_RENDER_PIXELS) {
            scale *= sqrt(PdfiumRuntime.MAX_RENDER_PIXELS.toDouble() / pixels)
        }
        return scale.coerceAtLeast(0.1)
    }

    private fun fitDimensions(
        srcWidth: Float,
        srcHeight: Float,
        targetWidth: Int,
        targetHeight: Int,
    ): Pair<Int, Int> {
        val safeSrcW = srcWidth.takeIf { it > 0f } ?: 595f
        val safeSrcH = srcHeight.takeIf { it > 0f } ?: 842f
        val safeTargetW = targetWidth.coerceAtLeast(1)
        val safeTargetH = targetHeight.coerceAtLeast(1)
        val scale = minOf(
            safeTargetW.toFloat() / safeSrcW,
            safeTargetH.toFloat() / safeSrcH,
        ).coerceIn(0.5f, 6.0f)
        val rawW = (safeSrcW * scale).toInt().coerceAtLeast(1)
        val rawH = (safeSrcH * scale).toInt().coerceAtLeast(1)
        return PdfiumRuntime.clampRenderDimensions(rawW, rawH)
    }

    /**
     * Native PDFium draws the pixels; KitePDF supplies the geometry and text
     * layer. If PDFium is unavailable the pure-Kotlin renderer is used instead.
     */
    private fun renderFast(
        path: String,
        pageIndex: Int,
        page: io.github.yuroyami.kitepdf.PdfPage,
        geometry: io.github.yuroyami.kitepdf.PdfRasterGeometry,
    ): Bitmap? {
        val (width, height) = PdfiumRuntime.clampRenderDimensions(
            geometry.widthPx.coerceAtLeast(1),
            geometry.heightPx.coerceAtLeast(1),
        )
        PdfiumRuntime.renderBitmap(path, pageIndex, width, height)?.let { return it }
        return renderWithKite(page, geometry)
    }

    private fun renderWithKite(
        page: io.github.yuroyami.kitepdf.PdfPage,
        geometry: io.github.yuroyami.kitepdf.PdfRasterGeometry,
    ): Bitmap? = try {
        val (width, height) = PdfiumRuntime.clampRenderDimensions(
            geometry.widthPx.coerceAtLeast(1),
            geometry.heightPx.coerceAtLeast(1),
        )
        val canvas = KiteRasterCanvas(width, height)
        canvas.clear(RgbColor(1.0, 1.0, 1.0), 1.0)
        page.renderTo(canvas, geometry.deviceCtm)
        val raster = canvas.toRaster()
        Bitmap.createBitmap(raster.pixels, raster.width, raster.height, Bitmap.Config.RGB_565)
    } catch (t: Throwable) {
        Log.w(TAG, "KitePDF fallback render failed", t)
        null
    }
}
