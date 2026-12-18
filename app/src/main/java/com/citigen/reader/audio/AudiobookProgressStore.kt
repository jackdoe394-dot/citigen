package com.citigen.reader.audio

import android.content.Context

data class SavedAudioProgress(
    val chapterIndex: Int,
    val positionMs: Long,
    val speed: Float,
)

class AudiobookProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("audiobook_progress", Context.MODE_PRIVATE)

    fun save(bookId: String, chapterIndex: Int, positionMs: Long, speed: Float) {
        prefs.edit()
            .putInt("${bookId}_chapter", chapterIndex)
            .putLong("${bookId}_pos", positionMs)
            .putFloat("${bookId}_speed", speed)
            .apply()
    }

    fun load(bookId: String): SavedAudioProgress = SavedAudioProgress(
        chapterIndex = prefs.getInt("${bookId}_chapter", 0),
        positionMs = prefs.getLong("${bookId}_pos", 0L),
        speed = prefs.getFloat("${bookId}_speed", 1.0f),
    )
}
