package com.citigen.reader.reader

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Hosts the Readium/curl surface and lets the activity observe touch events
 * without consuming them. This is used for pinch-to-zoom on reflowable EPUBs
 * while taps, drags, pinch handling and text selection stay with the reader.
 */
class TouchObservingFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var onObservedTouch: ((MotionEvent) -> Unit)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        onObservedTouch?.invoke(ev)
        return super.dispatchTouchEvent(ev)
    }
}
