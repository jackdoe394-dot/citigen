package com.citigen.reader.ui.components

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout

/**
 * Thin wrapper around [com.ahmer.pdfviewer.PDFView].
 *
 * PDFView installs its own [android.view.View.OnTouchListener]
 * (`DragPinchManager`) in its constructor, so calling `setOnTouchListener` on
 * the PDFView would silently replace it and break zoom, pan, tap and
 * long-press. This host observes the touch stream from the parent instead and
 * only consumes the moves of an active drag-to-extend selection, leaving every
 * other gesture untouched for PDFView.
 */
class PdfTouchHost(context: Context) : FrameLayout(context) {
    /** Resolved lazily so the host can be created before the reader overlay. */
    var selectionProvider: (() -> PdfViewerOverlay?)? = null

    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val overlay = selectionProvider?.invoke()
        if (overlay == null) return super.dispatchTouchEvent(ev)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger means pinch-zoom, not selection.
                dragging = false
                overlay.disarmDrag()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && overlay.hasArmedDrag()) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (dx * dx + dy * dy > slop * slop) {
                        dragging = overlay.beginSelectionDrag()
                    }
                }
                if (dragging) {
                    // Keep this move for the selection; do not let PDFView
                    // scroll the page while the user is extending text.
                    overlay.extendSelectionDrag(ev.x, ev.y)
                    return true
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                dragging = false
                overlay.endSelectionDrag()
                if (wasDragging) {
                    // Let PDFView's gesture detector see the up/cancel so it
                    // resets its long-press state, but report it consumed.
                    super.dispatchTouchEvent(ev)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
