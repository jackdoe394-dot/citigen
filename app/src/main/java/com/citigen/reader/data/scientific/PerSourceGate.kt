package com.citigen.reader.data.scientific

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-source request pacing and cooldown gate modeled on Didakt's
 * repository/access.rs, keyed by ScientificSource or any host/provider ID.
 */
object PerSourceGate {
    const val DEFAULT_MIN_INTERVAL_MS = 500L
    const val DEFAULT_COOLDOWN_MS = 60_000L
    const val MAX_COOLDOWN_MS = 10 * 60_000L
    private const val FAILURE_THRESHOLD = 2

    private val startNanos = System.nanoTime()

    private data class Slot(
        val mutex: Mutex = Mutex(),
        @Volatile var lastRequestMs: Long = Long.MIN_VALUE,
        @Volatile var pausedUntilMs: Long = Long.MIN_VALUE,
        @Volatile var consecutiveFailures: Int = 0,
        @Volatile var lastStatus: Int = 0,
    )

    private val slots = ConcurrentHashMap<String, Slot>()

    private fun nowMs(): Long = (System.nanoTime() - startNanos) / 1_000_000L
    private fun key(source: ScientificSource): String = source.name
    private fun slot(key: String): Slot = slots.getOrPut(key) { Slot() }

    fun isPaused(source: ScientificSource): Boolean = isPaused(key(source))
    fun isPaused(sourceKey: String): Boolean {
        val until = slot(sourceKey).pausedUntilMs
        return until != Long.MIN_VALUE && nowMs() < until
    }

    fun remainingCooldownMs(source: ScientificSource): Long = remainingCooldownMs(key(source))
    fun remainingCooldownMs(sourceKey: String): Long {
        val until = slot(sourceKey).pausedUntilMs
        return if (until == Long.MIN_VALUE) 0L else (until - nowMs()).coerceAtLeast(0L)
    }

    fun pausedKeys(): Set<String> {
        val now = nowMs()
        return slots.entries
            .filter { it.value.pausedUntilMs != Long.MIN_VALUE && now < it.value.pausedUntilMs }
            .map { it.key }
            .toSet()
    }

    suspend fun acquire(
        source: ScientificSource,
        minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    ): Boolean = acquire(key(source), minIntervalMs)

    /** Returns false if this source is paused; otherwise enforces per-source spacing. */
    suspend fun acquire(
        sourceKey: String,
        minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    ): Boolean {
        val s = slot(sourceKey)
        return s.mutex.withLock {
            val now = nowMs()
            if (s.pausedUntilMs != Long.MIN_VALUE && now < s.pausedUntilMs) return@withLock false
            if (s.lastRequestMs != Long.MIN_VALUE) {
                val wait = (s.lastRequestMs + minIntervalMs) - now
                if (wait > 0L) delay(wait)
            }
            s.lastRequestMs = nowMs()
            true
        }
    }

    fun recordSuccess(source: ScientificSource) = recordSuccess(key(source))
    fun recordSuccess(sourceKey: String) {
        val s = slot(sourceKey)
        s.consecutiveFailures = 0
        s.lastStatus = 200
        s.pausedUntilMs = Long.MIN_VALUE
    }

    fun recordHttpStatus(source: ScientificSource, code: Int, retryAfterHeader: String? = null) =
        recordHttpStatus(key(source), code, retryAfterHeader)

    fun recordHttpStatus(sourceKey: String, code: Int, retryAfterHeader: String? = null) {
        val s = slot(sourceKey)
        s.lastStatus = code
        when {
            code in 200..299 -> recordSuccess(sourceKey)
            code == 429 || code == 503 -> {
                val wait = parseRetryAfterMs(retryAfterHeader) ?: DEFAULT_COOLDOWN_MS
                s.pausedUntilMs = nowMs() + wait
                s.consecutiveFailures += 1
            }
            code >= 500 -> recordFailure(sourceKey)
        }
    }

    fun recordFailure(source: ScientificSource) = recordFailure(key(source))
    fun recordFailure(sourceKey: String) {
        val s = slot(sourceKey)
        s.consecutiveFailures += 1
        if (s.consecutiveFailures >= FAILURE_THRESHOLD) {
            s.pausedUntilMs = nowMs() + DEFAULT_COOLDOWN_MS
        }
    }

    fun reset(sourceKey: String? = null) {
        if (sourceKey == null) slots.clear() else slots.remove(sourceKey)
    }

    internal fun parseRetryAfterMs(header: String?): Long? {
        val secs = header?.trim()?.toLongOrNull() ?: return null
        return (secs * 1_000L).coerceIn(1_000L, MAX_COOLDOWN_MS)
    }
}
