package com.citigen.reader.reader

import android.content.Context
import android.content.SharedPreferences
import com.citigen.reader.CitigenApp

/**
 * Remembers scanned-book detection and OCR text-layer state per imported file.
 *
 * The key is the absolute path of the source document. OCR sidecars use the
 * path plus modification time, so replacing a book naturally starts with a
 * fresh detection and a fresh layer here as well.
 */
object ScannedBookStore {
    private const val PREFS = "scanned_book_status"

    private fun prefs(): SharedPreferences =
        CitigenApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Status(
        val checked: Boolean = false,
        val scanned: Boolean = false,
        /** Only this flag suppresses the "OCR this book?" prompt. */
        val dontShowAgain: Boolean = false,
        val ready: Boolean = false,
        val pages: Int = 0,
        val totalPages: Int = 0,
        val docxBookId: String? = null,
        val txtBookId: String? = null,
    )

    fun status(path: String): Status {
        val p = prefs()
        return Status(
            checked = p.getBoolean("$path|checked", false),
            scanned = p.getBoolean("$path|scanned", false),
            dontShowAgain = p.getBoolean("$path|dontShowAgain", false),
            ready = p.getBoolean("$path|ready", false),
            pages = p.getInt("$path|pages", 0),
            totalPages = p.getInt("$path|totalPages", 0),
            docxBookId = p.getString("$path|docxBookId", null),
            txtBookId = p.getString("$path|txtBookId", null),
        )
    }

    fun markScanned(path: String, totalPages: Int, ready: Boolean) = edit(path) {
        putBoolean("$path|checked", true)
        putBoolean("$path|scanned", true)
        putInt("$path|totalPages", totalPages)
        putBoolean("$path|ready", ready)
    }

    fun markNotScanned(path: String) = edit(path) {
        putBoolean("$path|checked", true)
        putBoolean("$path|scanned", false)
    }

    /** Persists the user's "Don't show me again" choice. */
    fun setDontShowAgain(path: String, value: Boolean) = edit(path) {
        putBoolean("$path|dontShowAgain", value)
    }

    fun markReady(path: String, pages: Int, totalPages: Int) = edit(path) {
        putBoolean("$path|checked", true)
        putBoolean("$path|scanned", true)
        putBoolean("$path|ready", true)
        putInt("$path|pages", pages)
        putInt("$path|totalPages", totalPages)
    }

    fun markDocx(path: String, bookId: String) = edit(path) {
        putString("$path|docxBookId", bookId)
    }

    fun markTxt(path: String, bookId: String) = edit(path) {
        putString("$path|txtBookId", bookId)
    }

    private fun edit(path: String, block: SharedPreferences.Editor.() -> Unit) {
        prefs().edit().apply(block).apply()
    }
}
