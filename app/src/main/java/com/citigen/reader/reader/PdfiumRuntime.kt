package com.citigen.reader.reader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import kotlin.math.sqrt

/**
 * Native PDF inspection and rendering backend powered by Android's built-in PdfRenderer.
 *
 * Replaces direct AhmerPdfium 1.9.2 calls here to avoid SIGSEGV crashes inside
 * DocumentFile::~DocumentFile() during startup close/switch cycles while keeping
 * file-descriptor streaming, RGB_565 output, and the 4M px / 3200 px ceilings.
 */
object PdfiumRuntime {
    private const val TAG = "PdfiumRuntime"
    internal const val MAX_RENDER_PIXELS = 4_000_000L // ~8 MB in RGB_565
    internal const val MAX_RENDER_SIDE_PX = 3_200

    private var renderer: PdfRenderer? = null
    private var openDescriptor: ParcelFileDescriptor? = null
    private var openPath: String? = null
    private val failedPaths = mutableSetOf<String>()

    @Synchronized
    private fun open(path: String): PdfRenderer? {
        if (path in failedPaths) return null
        if (openPath == path && renderer != null) return renderer
        closeLocked()
        var descriptor: ParcelFileDescriptor? = null
        var newRenderer: PdfRenderer? = null
        return try {
            val file = File(path)
            if (!file.isFile || file.length() <= 0L) return null
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            newRenderer = PdfRenderer(descriptor)
            renderer = newRenderer
            openDescriptor = descriptor
            openPath = path
            newRenderer
        } catch (t: Throwable) {
            try {
                newRenderer?.close()
            } catch (_: Throwable) {
            }
            try {
                descriptor?.close()
            } catch (_: Throwable) {
            }
            Log.w(TAG, "PdfRenderer could not open $path", t)
            failedPaths += path
            null
        }
    }

    @Synchronized
    fun pageCount(path: String): Int = try {
        open(path)?.pageCount ?: 0
    } catch (t: Throwable) {
        Log.w(TAG, "PdfRenderer pageCount failed for $path", t)
        0
    }

    /** Returns the page's natural size in PDF points (1/72 inch). */
    @Synchronized
    fun pageSizePoints(path: String, pageIndex: Int): Pair<Int, Int>? {
        val active = open(path) ?: return null
        var page: PdfRenderer.Page? = null
        return try {
            if (pageIndex !in 0 until active.pageCount) return null
            page = active.openPage(pageIndex)
            val widthPts = page.width
            val heightPts = page.height
            if (widthPts > 0 && heightPts > 0) widthPts to heightPts else null
        } catch (t: Throwable) {
            Log.w(TAG, "PdfRenderer pageSizePoints failed for page $pageIndex", t)
            null
        } finally {
            try {
                page?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /** Page width / height aspect ratio from PdfRenderer. */
    @Synchronized
    fun pageAspect(path: String, pageIndex: Int): Float? {
        val (w, h) = pageSizePoints(path, pageIndex) ?: return null
        return if (w > 0 && h > 0) w.toFloat() / h.toFloat() else null
    }

    /** Deferred to pure-JVM PdfKiteRuntime so startup avoids AhmerPdfium teardown. */
    @Synchronized
    fun metadata(path: String): DocumentMetadata? = null

    /**
     * Renders [pageIndex] into an RGB_565 bitmap capped at 4M px (~8 MB) while
     * preserving aspect ratio. Returns null on failure so callers can fall back.
     */
    @Synchronized
    fun renderBitmap(path: String, pageIndex: Int, width: Int, height: Int): Bitmap? {
        val active = open(path) ?: return null
        val (w, h) = clampRenderDimensions(width, height)
        var page: PdfRenderer.Page? = null
        var argb: Bitmap? = null
        return try {
            if (pageIndex !in 0 until active.pageCount) return null
            val buffer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            argb = buffer
            buffer.eraseColor(Color.WHITE)
            page = active.openPage(pageIndex)
            page.render(buffer, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val rgb565 = buffer.copy(Bitmap.Config.RGB_565, false)
            if (rgb565 != null) {
                buffer.recycle()
                argb = null
                rgb565
            } else {
                argb = null
                buffer
            }
        } catch (t: Throwable) {
            argb?.recycle()
            Log.w(TAG, "PdfRenderer render failed for page $pageIndex (${w}x$h)", t)
            null
        } finally {
            try {
                page?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /** Preserves aspect ratio while enforcing the 4M px (~8 MB RGB_565) and 3200 px side ceilings. */
    internal fun clampRenderDimensions(width: Int, height: Int): Pair<Int, Int> {
        var w = width.coerceAtLeast(1)
        var h = height.coerceAtLeast(1)
        val maxSide = maxOf(w, h)
        if (maxSide > MAX_RENDER_SIDE_PX) {
            val ratio = MAX_RENDER_SIDE_PX.toDouble() / maxSide.toDouble()
            w = (w * ratio).toInt().coerceAtLeast(1)
            h = (h * ratio).toInt().coerceAtLeast(1)
        }
        val pixels = w.toLong() * h.toLong()
        if (pixels > MAX_RENDER_PIXELS) {
            val scale = sqrt(MAX_RENDER_PIXELS.toDouble() / pixels.toDouble())
            w = (w * scale).toInt().coerceAtLeast(1)
            h = (h * scale).toInt().coerceAtLeast(1)
        }
        return w to h
    }

    /** Release native resources and clear cached failure state when a document changes. */
    @Synchronized
    fun invalidate(path: String? = null) {
        if (path == null) {
            failedPaths.clear()
            closeLocked()
        } else {
            failedPaths.remove(path)
            if (path == openPath) closeLocked()
        }
    }

    @Synchronized
    private fun closeLocked() {
        try {
            renderer?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to close PdfRenderer", t)
        }
        try {
            openDescriptor?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to close PDF descriptor", t)
        }
        renderer = null
        openDescriptor = null
        openPath = null
    }
}
