package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * What the translate-whole-book dialog chose. [engineOverride] is "" for
 * automatic, an ActiveAiEngine name, or "MYMEMORY". [batchScale] shrinks or
 * grows the provider's per-request character budget (0.5 = small, 2 = large).
 */
data class WholeBookTranslationOptions(
    val targetLanguageCode: String,
    val targetLanguageName: String,
    val sourceLanguageCode: String = "",
    val sourceLanguageName: String = "",
    val mode: String = TranslationJob.MODE_BILINGUAL,
    val epub: Boolean = true,
    val engineOverride: String = "",
    val batchScale: Float = 1f,
) {
    companion object {
        const val ENGINE_MY_MEMORY = "MYMEMORY"
        const val ENGINE_AUTO = ""
    }
}

/**
 * One whole-book translation job. The row is the durable state: it survives
 * process death and provider outages, and the worker resumes from the
 * checkpoint file referenced by [id].
 */
@Entity(tableName = "translation_jobs")
data class TranslationJob(
    @PrimaryKey val id: String,
    val bookId: String,
    val bookTitle: String,
    val targetLanguageCode: String,
    val targetLanguageName: String,
    val sourceLanguageCode: String = "",
    val sourceLanguageName: String = "",
    val engineOverride: String = "",
    val batchScale: Float = 1f,
    val mode: String = MODE_BILINGUAL,
    val status: String = STATUS_QUEUED,
    val totalSegments: Int = 0,
    val doneSegments: Int = 0,
    val message: String? = null,
    val epubPath: String? = null,
    val savedBookId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progress: Float
        get() = if (totalSegments <= 0) 0f else (doneSegments.toFloat() / totalSegments).coerceIn(0f, 1f)

    val isActive: Boolean get() = status == STATUS_QUEUED || status == STATUS_RUNNING
    val isFinished: Boolean get() = status == STATUS_COMPLETED
    val canResume: Boolean
        get() = status == STATUS_PAUSED || status == STATUS_OUT_OF_TOKENS || status == STATUS_FAILED

    companion object {
        const val MODE_BILINGUAL = "BILINGUAL"
        const val MODE_TRANSLATION_ONLY = "TRANSLATION_ONLY"
        const val MODE_FIXED_LAYOUT = "FIXED_LAYOUT"

        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_OUT_OF_TOKENS = "OUT_OF_TOKENS"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"

        fun modeLabel(mode: String): String = when (mode) {
            MODE_BILINGUAL -> "Bilingual, side by side"
            MODE_TRANSLATION_ONLY -> "Translation only"
            MODE_FIXED_LAYOUT -> "Fixed layout with page images"
            else -> mode
        }

        fun statusLabel(status: String): String = when (status) {
            STATUS_QUEUED -> "Waiting"
            STATUS_RUNNING -> "Translating"
            STATUS_PAUSED -> "Paused"
            STATUS_OUT_OF_TOKENS -> "Out of tokens"
            STATUS_COMPLETED -> "Finished"
            STATUS_FAILED -> "Failed"
            STATUS_CANCELLED -> "Cancelled"
            else -> status
        }
    }
}
