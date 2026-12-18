package com.citigen.reader.data.repository

import android.content.Context
import android.content.SharedPreferences

/**
 * Zero-dependency circuit breaker for AI providers.
 * Trips after [FAILURE_THRESHOLD] consecutive failures (or immediately on HTTP 429
 * using Retry-After) so requests route to the next configured engine without stalling.
 */
object AiCircuitBreaker {
    private const val PREFS_NAME = "citigen_ai_circuit_breaker"
    private const val FAILURE_THRESHOLD = 3
    private const val COOLDOWN_MS = 5 * 60 * 1000L
    private const val RATE_LIMIT_DEFAULT_MS = 65_000L
    private const val MAX_COOLDOWN_MS = 15 * 60 * 1000L

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun isTripped(engine: ActiveAiEngine, now: Long = System.currentTimeMillis()): Boolean {
        if (engine == ActiveAiEngine.NONE) return true
        val until = prefs?.getLong(keyCooldown(engine), 0L) ?: 0L
        return until > now
    }

    fun remainingCooldownSec(engine: ActiveAiEngine, now: Long = System.currentTimeMillis()): Long {
        val until = prefs?.getLong(keyCooldown(engine), 0L) ?: 0L
        return ((until - now).coerceAtLeast(0L) + 999L) / 1000L
    }

    fun recordSuccess(engine: ActiveAiEngine) {
        prefs?.edit()
            ?.remove(keyFailures(engine))
            ?.remove(keyCooldown(engine))
            ?.apply()
    }

    fun recordFailure(
        engine: ActiveAiEngine,
        isRateLimit: Boolean = false,
        now: Long = System.currentTimeMillis(),
        cooldownMs: Long? = null,
    ) {
        val store = prefs ?: return
        val nextCount = store.getInt(keyFailures(engine), 0) + 1
        val editor = store.edit().putInt(keyFailures(engine), nextCount)
        val duration = when {
            cooldownMs != null && cooldownMs > 0L -> cooldownMs.coerceIn(15_000L, MAX_COOLDOWN_MS)
            isRateLimit -> RATE_LIMIT_DEFAULT_MS
            nextCount >= FAILURE_THRESHOLD -> COOLDOWN_MS
            else -> 0L
        }
        if (duration > 0L) {
            val existingUntil = store.getLong(keyCooldown(engine), 0L)
            editor.putLong(keyCooldown(engine), maxOf(existingUntil, now + duration))
        }
        editor.apply()
    }

    fun prioritize(engines: List<ActiveAiEngine>): List<ActiveAiEngine> {
        val (tripped, healthy) = engines.partition { isTripped(it) }
        return healthy + tripped
    }

    fun resetAll() {
        prefs?.edit()?.clear()?.apply()
    }

    private fun keyFailures(engine: ActiveAiEngine) = "fail_${engine.name}"
    private fun keyCooldown(engine: ActiveAiEngine) = "cool_${engine.name}"
}
