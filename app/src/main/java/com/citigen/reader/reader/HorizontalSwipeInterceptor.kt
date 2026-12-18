package com.citigen.reader.reader

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Wraps the Readium container and steals only clear horizontal drags.
 * Taps, links, footnotes, long-press selection and pinch still reach the WebView.
 * Once a page curl is claimed, every move and the release are reported so the
 * fold can follow the finger instead of merely starting an animation.
 */
class HorizontalSwipeInterceptor @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var swipeEnabled: Boolean = false

    var onSwipeStart: ((forward: Boolean, x: Float, y: Float) -> Unit)? = null
    var onSwipeMove: ((travel: Float, dy: Float, x: Float, y: Float) -> Unit)? = null
    var onSwipeEnd: ((alongVelocity: Float) -> Unit)? = null
    var onSwipeCancel: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val velocityTracker = VelocityTracker.obtain()

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var startX = 0f
    private var startY = 0f
    private var forward = true
    private var intercepting = false
    private var consumedUntilUp = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeEnabled) return false

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetGesture()
                activePointerId = ev.getPointerId(0)
                startX = ev.x
                startY = ev.y
                velocityTracker.addMovement(ev)
            }

            MotionEvent.ACTION_MOVE -> {
                val index = ev.findPointerIndex(activePointerId)
                if (index < 0) return false
                velocityTracker.addMovement(ev)

                if (ev.pointerCount != 1) {
                    // A second finger before the claim belongs to Readium's
                    // pinch/zoom. If the curl was already claimed, put it back
                    // and keep consuming until every finger has left.
                    if (intercepting) {
                        cancelInterception()
                        consumedUntilUp = true
                        return true
                    }
                    resetGesture()
                    return false
                }

                val dx = ev.getX(index) - startX
                val dy = ev.getY(index) - startY
                if (!intercepting) {
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.5f) {
                        intercepting = true
                        forward = dx < 0f
                        onSwipeStart?.invoke(forward, ev.getX(index), ev.getY(index))
                        onSwipeMove?.invoke(travel(dx), dy, ev.getX(index), ev.getY(index))
                        return true
                    }
                    if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                        // Clearly vertical: leave scrolling to the WebView.
                        resetGesture()
                    }
                } else {
                    onSwipeMove?.invoke(travel(dx), dy, ev.getX(index), ev.getY(index))
                    return true
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (intercepting) {
                    cancelInterception()
                    consumedUntilUp = true
                    return true
                }
                resetGesture()
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (intercepting) {
                    cancelInterception()
                    consumedUntilUp = true
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                if (intercepting) {
                    val index = ev.findPointerIndex(activePointerId)
                    if (index >= 0) velocityTracker.addMovement(ev)
                    finishInterception()
                }
                resetGesture()
            }

            MotionEvent.ACTION_CANCEL -> {
                if (intercepting) cancelInterception()
                resetGesture()
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!intercepting && !consumedUntilUp) return super.onTouchEvent(ev)

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (intercepting) {
                    if (ev.pointerCount != 1) {
                        cancelInterception()
                        consumedUntilUp = true
                        return true
                    }
                    val index = ev.findPointerIndex(activePointerId)
                    if (index >= 0) {
                        velocityTracker.addMovement(ev)
                        val x = ev.getX(index)
                        val y = ev.getY(index)
                        val dx = x - startX
                        val dy = y - startY
                        onSwipeMove?.invoke(travel(dx), dy, x, y)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (intercepting) {
                    val index = ev.findPointerIndex(activePointerId)
                    if (index >= 0) velocityTracker.addMovement(ev)
                    finishInterception()
                }
                intercepting = false
                consumedUntilUp = false
                resetGesture()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                if (intercepting) {
                    cancelInterception()
                    consumedUntilUp = true
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (intercepting) cancelInterception()
                intercepting = false
                consumedUntilUp = false
                resetGesture()
                return true
            }
        }
        return true
    }

    private fun travel(dx: Float): Float = (if (forward) -dx else dx).coerceAtLeast(0f)

    private fun finishInterception() {
        velocityTracker.computeCurrentVelocity(1000)
        val vx = runCatching { velocityTracker.getXVelocity(activePointerId) }.getOrDefault(0f)
        val along = if (forward) -vx else vx
        intercepting = false
        onSwipeEnd?.invoke(along)
    }

    private fun cancelInterception() {
        if (!intercepting) return
        intercepting = false
        onSwipeCancel?.invoke()
    }

    private fun resetGesture() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        velocityTracker.clear()
    }
}
