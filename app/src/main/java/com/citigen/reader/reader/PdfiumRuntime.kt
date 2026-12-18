package com.citigen.reader.reader

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.util.Log
import com.ahmer.pdfium.PdfDocument
import com.ahmer.pdfium.PdfiumCore
import com.citigen.reader.CitigenApp
import java.io.File
import kotlin.math.sqrt

/**
 * Fast native PDFium rendering and inspection backend, powered by AhmerPdfium.
 *
 * Uses file-descriptor streaming (zero full-file JVM heap copy), caps every
 * rendered bitmap at 4M px (~8 MB in RGB_565) for crisp tablet rendering without
 * OOM spikes, and serializes native handle access across threads.
 */
object PdfiumRuntime {
    private const val TAG = "PdfiumRuntime"
    internal const val MAX_RENDER_PIXELS = 4_000_000L // ~8 MB in RGB_565
    internal const val MAX_RENDER_SIDE_PX = 3_200

    private var core: PdfiumCore? = null
    private var document: PdfDocument? = null
    private var openDescriptor: ParcelFileDescriptor? = null
    private var openPath: String? = null
    private val failedPaths = mutableSetOf<String>()
    private var nativeUnavailable = false

    @Synchronized
    private fun open(path: String): PdfDocument? {
        if (nativeUnavailable || path in failedPaths) return null
        if (openPath == path && document != null) return document
        closeLocked()
        var descriptor: ParcelFileDescriptor? = null
        var newCore: PdfiumCore? = null
        return try {
            val file = File(path)
            if (!file.isFile || file.length() <= 0L) return null
            val context = CitigenApp.instance.applicationContext
            newCore = PdfiumCore(context)
            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val doc = newCore.newDocument(descriptor, null)
            core = newCore
            document = doc
            openDescriptor = descriptor
            openPath = path
            doc
        } catch (error: UnsatisfiedLinkError) {
            runCatching { newCore?.close() }
            runCatching { descriptor?.close() }
            Log.w(TAG, "PDFium native libraries unavailable", error)
            nativeUnavailable = true
            null
        } catch (t: Throwable) {
            runCatching { newCore?.close() }
            runCatching { descriptor?.close() }
            Log.w(TAG, "PDFium could not open $path", t)
            failedPaths += path
            null
        }
    }

    @Synchronized
    fun pageCount(path: String): Int = open(path)?.totalPages ?: 0

    /** Returns the page's natural size in PDF points (1/72 inch), opening the page if needed. */
    @Synchronized
    fun pageSizePoints(path: String, pageIndex: Int): Pair<Int, Int>? {
        val doc = open(path) ?: return null
        val activeCore = core ?: return null
        if (pageIndex !in 0 until doc.totalPages) return null
        return try {
            if (!doc.hasPage(pageIndex)) doc.openPage(pageIndex)
            val widthPts = activeCore.getPageWidthPoint(pageIndex)
            val heightPts = activeCore.getPageHeightPoint(pageIndex)
            if (widthPts > 0 && heightPts > 0) widthPts to heightPts else null
        } catch (t: Throwable) {
            Log.w(TAG, "PDFium pageSizePoints failed for page $pageIndex", t)
            null
        }
    }

    /** Page width / height aspect ratio from native PDFium. */
    @Synchronized
    fun pageAspect(path: String, pageIndex: Int): Float? {
        val (w, h) = pageSizePoints(path, pageIndex) ?: return null
        return if (w > 0 && h > 0) w.toFloat() / h.toFloat() else null
    }

    /** Embedded title and author from native PDFium without loading the PDF into JVM heap. */
    @Synchronized
    fun metadata(path: String): DocumentMetadata? {
        val doc = open(path) ?: return null
        return try {
            val meta = runCatching { doc.metaData }.getOrNull() ?: return null
            val title = meta.title?.trim()?.takeIf { it.isNotBlank() }
            val author = meta.author?.trim()?.takeIf { it.isNotBlank() }
            if (title == null && author == null) null else DocumentMetadata(title = title, author = author)
        } catch (t: Throwable) {
            Log.w(TAG, "PDFium metadata read failed for $path", t)
            null
        }
    }

    /**
     * Renders [pageIndex] into an RGB_565 bitmap capped at 4M px (~8 MB) while
     * preserving aspect ratio. Returns null on failure so callers can fall back.
     */
    @Synchronized
    fun renderBitmap(path: String, pageIndex: Int, width: Int, height: Int): Bitmap? {
        val doc = open(path) ?: return null
        val activeCore = core ?: return null
        val (w, h) = clampRenderDimensions(width, height)
        return try {
            if (pageIndex !in 0 until doc.totalPages) return null
            if (!doc.hasPage(pageIndex)) doc.openPage(pageIndex)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            activeCore.renderPageBitmap(pageIndex, bitmap, 0, 0, w, h, false)
            bitmap
        } catch (t: Throwable) {
            Log.w(TAG, "PDFium render failed for page $pageIndex (${w}x$h)", t)
            null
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
            core?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to close PDFium document", t)
        }
        runCatching { openDescriptor?.close() }
        core = null
        document = null
        openDescriptor = null
        openPath = null
    }
}
