package com.citigen.reader

import android.content.Context
import java.io.File

/**
 * Detects startup crash loops (2+ crashes within 30 seconds) and automatically
 * clears disposable caches without touching the Room database, books, or API keys.
 */
object SafeModeGuard {
    private const val PREFS_NAME = "citigen_safe_mode_guard"
    private const val KEY_BOOT_COUNT = "boot_count"
    private const val KEY_FIRST_BOOT_MS = "first_boot_ms"
    private const val CRASH_WINDOW_MS = 30_000L
    private const val CRASH_THRESHOLD = 2

    @Volatile
    var safeModeActive: Boolean = false
        private set

    /** Call at the very start of CitigenApp.onCreate(). Returns true if Safe Mode triggered. */
    fun onAppStart(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val firstBoot = prefs.getLong(KEY_FIRST_BOOT_MS, 0L)
        val prevCount = prefs.getInt(KEY_BOOT_COUNT, 0)

        val withinWindow = firstBoot > 0L && (now - firstBoot) <= CRASH_WINDOW_MS
        val nextCount = if (withinWindow) prevCount + 1 else 1

        prefs.edit()
            .putInt(KEY_BOOT_COUNT, nextCount)
            .putLong(KEY_FIRST_BOOT_MS, if (withinWindow) firstBoot else now)
            .commit() // synchronous commit so it survives an immediate crash

        if (nextCount >= CRASH_THRESHOLD) {
            safeModeActive = true
            runSelfHealCleanup(context.applicationContext)
            // Reset counter after healing so the next launch starts fresh
            prefs.edit().putInt(KEY_BOOT_COUNT, 0).putLong(KEY_FIRST_BOOT_MS, 0L).commit()
            return true
        }
        return false
    }

    /** Call ~5 seconds after MainActivity renders cleanly to confirm a healthy boot. */
    fun markBootHealthy(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BOOT_COUNT, 0)
            .putLong(KEY_FIRST_BOOT_MS, 0L)
            .apply()
    }

    private fun runSelfHealCleanup(context: Context) {
        // Clear only disposable caches — never touch Room DB, books/, or Encrypted SharedPrefs
        val disposableDirs = listOf(
            File(context.filesDir, "art_cache"),
            File(context.filesDir, "ocr_text"),
            context.cacheDir,
        )
        disposableDirs.forEach { dir ->
            runCatching {
                if (dir.isDirectory) {
                    dir.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
        }
    }
}
