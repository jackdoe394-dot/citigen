package com.citigen.reader.reader

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Global gate for DjVuLibre calls.
 *
 * The native library keeps process-wide state, so opening, rendering, closing
 * and reading text from documents on different threads can crash the app. The
 * page view, page-curl renderer, thumbnails and search index all share this
 * lock. Long Tesseract work happens after the native page bitmap is produced,
 * never while the lock is held.
 */
object DjvuNative {
    private val lock = ReentrantLock()

    fun <T> withLock(block: () -> T): T = lock.withLock(block)
}
