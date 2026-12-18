package com.citigen.reader.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Observes a vertical drag without consuming it, so the page view can keep its
 * own pan/selection gestures. A deliberate up/down swipe turns the page.
 */
fun Modifier.observeVerticalPageSwipes(onSwipe: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        var downId: PointerId? = null
        var downY = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size != 1) {
                downId = null
                continue
            }
            val change = event.changes[0]
            if (change.pressed) {
                if (downId != change.id) {
                    downId = change.id
                    downY = change.position.y
                }
            } else if (downId == change.id) {
                val dy = change.position.y - downY
                if (abs(dy) > 140f) onSwipe(dy)
                downId = null
            }
        }
    }
}

/**
 * Observes a two-finger pinch without consuming touches. Page-curl readers do
 * not zoom natively, so they use this to scale their rendered pages.
 */
fun Modifier.observePinchZoom(onZoom: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        var lastDistance = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size >= 2) {
                val a = event.changes[0].position
                val b = event.changes[1].position
                val distance = hypot(a.x - b.x, a.y - b.y)
                if (lastDistance > 0f && distance > 0f) {
                    val factor = distance / lastDistance
                    if (factor > 1.002f || factor < 0.998f) onZoom(factor)
                }
                lastDistance = distance
            } else {
                lastDistance = 0f
            }
        }
    }
}

