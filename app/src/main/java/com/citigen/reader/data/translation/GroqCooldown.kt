package com.citigen.reader.data.translation

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicLong

/**
 * Shared Groq rate-limit cooldown.
 *
 * Translation and the AI assistant both call Groq. When either one receives a
 * 429, the cooldown applies to both so the app does not keep hitting a provider
 * that already asked it to wait.
 */
object GroqCooldown {
    private val untilMs = AtomicLong(0L)

    fun remainingMs(now: Long = SystemClock.elapsedRealtime()): Long =
        (untilMs.get() - now).coerceAtLeast(0L)

    fun isCoolingDown(now: Long = SystemClock.elapsedRealtime()): Boolean =
        now < untilMs.get()

    /** Honours Retry-After when present, otherwise uses the default window. */
    fun activate(
        retryAfterSeconds: Double?,
        defaultMs: Long = 60_000L,
        now: Long = SystemClock.elapsedRealtime(),
    ) {
        val durationMs = retryAfterSeconds
            ?.takeIf { it > 0 }
            ?.let { (it * 1000).toLong() }
            ?: defaultMs
        val targetUntil = now + durationMs
        // Never let a concurrent shorter cooldown replace a longer one.
        untilMs.updateAndGet { current -> maxOf(current, targetUntil) }
    }

    /** Call after the user changes the Groq key so the next attempt is immediate. */
    fun reset() {
        untilMs.set(0L)
    }
}
