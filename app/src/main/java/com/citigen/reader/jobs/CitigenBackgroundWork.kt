package com.citigen.reader.jobs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.citigen.reader.CrashLogger
import com.citigen.reader.MainActivity
import com.citigen.reader.R
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.export.BookEpubExporter
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.repository.AiModelCatalog
import com.citigen.reader.data.repository.AppLanguage
import com.citigen.reader.data.translation.TranslationLanguages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val CHANNEL_ID = "citigen_background_ai"
private const val CHANNEL_NAME = "Background AI work"

private fun notification(
    context: Context,
    title: String,
    text: String,
    ongoing: Boolean,
    openBookId: String? = null,
): NotificationCompat.Builder {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW),
        )
    }
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (!openBookId.isNullOrBlank()) {
            putExtra(MainActivity.EXTRA_OPEN_BOOK_ID, openBookId)
        }
    }
    val requestCode = openBookId?.hashCode() ?: 0
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(com.citigen.reader.ui.AppStrings.tr(context, title))
        .setContentText(com.citigen.reader.ui.AppStrings.tr(context, text))
        .setOngoing(ongoing)
        .setAutoCancel(!ongoing)
        .setContentIntent(PendingIntent.getActivity(context, requestCode, intent, flags))
}

internal suspend fun CoroutineWorker.showProgress(title: String, text: String) {
    val notificationId = (id.hashCode() and 0x7fffffff).coerceAtLeast(1)
    val foregroundInfo = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
        ForegroundInfo(
            notificationId,
            notification(applicationContext, title, text, ongoing = true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    } else {
        ForegroundInfo(
            notificationId,
            notification(applicationContext, title, text, ongoing = true).build(),
        )
    }
    setForegroundAsync(foregroundInfo)
}

internal fun showCompletion(
    context: Context,
    title: String,
    text: String,
    openBookId: String? = null,
) {
    runCatching {
        val notificationId = (openBookId ?: title).hashCode()
        context.getSystemService(NotificationManager::class.java)?.notify(
            notificationId,
            notification(context, title, text, ongoing = false, openBookId = openBookId).build(),
        )
    }
}

/** Background failures must reach the crash/diagnostics report too. */
internal fun noteWorkerError(context: Context, label: String, error: Throwable) {
    CrashLogger.noteAiError(context, label, error)
}

/** Downloads a TinyModel on WorkManager so navigation or screen lock cannot stop it. */
class AiModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val entry = AiModelCatalog.findById(inputData.getString(KEY_MODEL_ID).orEmpty())
            ?: return Result.failure()
        showProgress("Downloading local AI model", entry.label)
        val app = CitigenApp.instanceOrNull() ?: return Result.retry()
        val outcome = app.aiModelManager.install(entry)
        return outcome.fold(
            onSuccess = {
                showCompletion(applicationContext, "AI model ready", "${entry.label} is installed.")
                Result.success()
            },
            onFailure = { error ->
                noteWorkerError(applicationContext, "AI model download (${entry.label})", error)
                if (runAttemptCount >= 2) {
                    showCompletion(
                        applicationContext,
                        "AI model download paused",
                        "${error.message ?: "Could not download ${entry.label}."} Tap Resume in Settings to continue.",
                    )
                    Result.failure()
                } else {
                    // Keep the .part file; the next attempt resumes from it.
                    Result.retry()
                }
            },
        )
    }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val UNIQUE_PREFIX = "download_ai_model_"
    }
}

fun enqueueAiModelDownload(context: Context, modelId: String) {
    val request = OneTimeWorkRequestBuilder<AiModelDownloadWorker>()
        .setInputData(Data.Builder().putString(AiModelDownloadWorker.KEY_MODEL_ID, modelId).build())
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        "${AiModelDownloadWorker.UNIQUE_PREFIX}$modelId",
        ExistingWorkPolicy.REPLACE,
        request,
    )
}

/**
 * Translates a whole book or exports OCR text, then saves a non-duplicating TXT
 * copy in the library. The foreground notification keeps the job alive while
 * the reader is closed.
 */
class DocumentAiExportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = CitigenApp.instanceOrNull() ?: return@withContext Result.retry()
        val bookId = inputData.getString(KEY_BOOK_ID).orEmpty()
        val mode = inputData.getString(KEY_MODE).orEmpty()
        val sourceBook = app.libraryRepository.getBook(bookId) ?: return@withContext Result.failure()

        if (mode == MODE_EPUB) {
            val exportTitle = "${sourceBook.title} (EPUB)"
            showProgress("Converting to EPUB", sourceBook.title)
            val exported = BookEpubExporter(app.parserRegistry).export(
                book = sourceBook,
                outputDir = File(applicationContext.cacheDir, "epub_export"),
                language = if (app.settingsRepository.settings.value.language == AppLanguage.ROMANIAN) {
                    "ro"
                } else {
                    "en"
                },
                prebuildOcr = true,
                includePageImages = inputData.getBoolean(KEY_INCLUDE_IMAGES, false),
                onOcrProgress = { done, total ->
                    if (done == total || done % 5 == 0) {
                        showProgress(
                            "Recognizing & converting to EPUB",
                            "Recognized page $done of $total",
                        )
                    }
                },
            ) { done, total ->
                if (done == total || done % 5 == 0) {
                    showProgress("Converting to EPUB", "Page $done of $total")
                }
            }
            return@withContext exported.fold(
                onSuccess = { file ->
                    runCatching {
                        val existing = app.libraryRepository.allBooks().firstOrNull { book ->
                            book.format == BookFormat.EPUB &&
                                book.title.equals(exportTitle, ignoreCase = true)
                        }
                        val saved = app.libraryRepository.importGeneratedEpub(
                            file,
                            exportTitle,
                            existing?.id,
                        ).getOrThrow()
                        showCompletion(
                            context = applicationContext,
                            title = "Saved ${File(saved.filePath).name}",
                            text = "Tap to open directly.",
                            openBookId = saved.id,
                        )
                        Result.success(
                            Data.Builder()
                                .putString(KEY_SAVED_BOOK_ID, saved.id)
                                .putString(KEY_SAVED_TITLE, saved.title)
                                .build(),
                        )
                    }.getOrElse { error ->
                        noteWorkerError(
                            applicationContext,
                            "EPUB export save ($exportTitle)",
                            error,
                        )
                        showCompletion(
                            applicationContext,
                            "Could not save $exportTitle",
                            error.message ?: "Unknown error",
                        )
                        Result.failure()
                    }.also { file.delete() }
                },
                onFailure = { error ->
                    noteWorkerError(applicationContext, "EPUB export ($exportTitle)", error)
                    showCompletion(
                        applicationContext,
                        "$exportTitle failed",
                        error.message ?: "Background work failed.",
                    )
                    Result.failure()
                },
            )
        }

        val label = if (mode == MODE_TRANSLATE) "Translated" else "OCR txt"
        val exportTitle = "${sourceBook.title} ($label)"
        showProgress("Preparing $exportTitle", "Working in the background…")

        val outcome = if (mode == MODE_TRANSLATE) {
            val targetLanguageName = inputData.getString(KEY_TARGET_LANGUAGE)
                .orEmpty().ifBlank { "English" }
            val sourceLanguageCode = inputData.getString(KEY_SOURCE_LANGUAGE).orEmpty()
            app.bookCompanionRepository.translateWholeDocument(
                bookId = bookId,
                targetLanguageCode = TranslationLanguages.codeForName(targetLanguageName),
                targetLanguageName = targetLanguageName,
                sourceLanguageCode = sourceLanguageCode,
                onProgress = { _, _ -> },
            )
        } else {
            app.bookCompanionRepository.exportWholeDocumentText(bookId)
        }

        val text = outcome.getOrElse { error ->
            noteWorkerError(applicationContext, "$exportTitle", error)
            showCompletion(applicationContext, "$exportTitle failed", error.message ?: "Background work failed.")
            return@withContext Result.failure()
        }
        val temp = File(applicationContext.cacheDir, "citigen_export_${System.currentTimeMillis()}.txt")
        return@withContext runCatching {
            temp.writeText(text)
            val existing = app.libraryRepository.allBooks().firstOrNull { book ->
                book.format == BookFormat.TXT && book.title.equals(exportTitle, ignoreCase = true)
            }
            val saved = app.libraryRepository.importGeneratedText(temp, exportTitle, existing?.id)
                .getOrThrow()
            showCompletion(
                context = applicationContext,
                title = "Saved ${File(saved.filePath).name}",
                text = "Tap to open directly.",
                openBookId = saved.id,
            )
            Result.success(
                Data.Builder()
                    .putString(KEY_SAVED_BOOK_ID, saved.id)
                    .putString(KEY_SAVED_TITLE, saved.title)
                    .build(),
            )
        }.getOrElse { error ->
            noteWorkerError(applicationContext, "Save $exportTitle", error)
            showCompletion(applicationContext, "Could not save $exportTitle", error.message ?: "Unknown error")
            Result.failure()
        }.also { temp.delete() }
    }

    companion object {
        const val KEY_BOOK_ID = "book_id"
        const val KEY_MODE = "mode"
        const val KEY_TARGET_LANGUAGE = "target_language"
        const val KEY_SOURCE_LANGUAGE = "source_language"
        const val KEY_INCLUDE_IMAGES = "include_images"
        const val KEY_SAVED_BOOK_ID = "saved_book_id"
        const val KEY_SAVED_TITLE = "saved_title"
        const val MODE_TRANSLATE = "translate"
        const val MODE_OCR = "ocr"
        const val MODE_EPUB = "epub"
        const val UNIQUE_PREFIX = "document_ai_"
    }
}

fun enqueueDocumentTranslation(
    context: Context,
    bookId: String,
    targetLanguage: String,
    sourceLanguage: String = "",
) {
    enqueueDocumentExport(
        context,
        bookId,
        DocumentAiExportWorker.MODE_TRANSLATE,
        targetLanguage,
        sourceLanguage,
    )
}

fun enqueueDocumentOcrTxt(context: Context, bookId: String, targetLanguage: String) {
    enqueueDocumentExport(context, bookId, DocumentAiExportWorker.MODE_OCR, targetLanguage)
}

/**
 * Converts a book's readable text into a reflowable EPUB in the background.
 * When [includeImages] is true, each source page picture is embedded before
 * its text (supported for PDF and DjVu sources).
 */
fun enqueueDocumentEpub(
    context: Context,
    bookId: String,
    includeImages: Boolean = false,
) {
    enqueueDocumentExport(
        context,
        bookId,
        DocumentAiExportWorker.MODE_EPUB,
        "",
        includeImages = includeImages,
    )
}

private fun enqueueDocumentExport(
    context: Context,
    bookId: String,
    mode: String,
    targetLanguage: String,
    sourceLanguage: String = "",
    includeImages: Boolean = false,
) {
    val request = OneTimeWorkRequestBuilder<DocumentAiExportWorker>()
        .setInputData(
            Data.Builder()
                .putString(DocumentAiExportWorker.KEY_BOOK_ID, bookId)
                .putString(DocumentAiExportWorker.KEY_MODE, mode)
                .putString(DocumentAiExportWorker.KEY_TARGET_LANGUAGE, targetLanguage)
                .putString(DocumentAiExportWorker.KEY_SOURCE_LANGUAGE, sourceLanguage)
                .putBoolean(DocumentAiExportWorker.KEY_INCLUDE_IMAGES, includeImages)
                .build(),
        )
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        "${DocumentAiExportWorker.UNIQUE_PREFIX}${bookId}_$mode",
        ExistingWorkPolicy.REPLACE,
        request,
    )
}

/**
 * Drains the persistent Find Books download queue one book at a time.
 *
 * Failures are recorded on the queue row and the loop continues, so one bad
 * catalog link never blocks the books behind it. The queue itself lives in
 * Room, so stopping the worker (or the whole app) loses nothing.
 */
class BookDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = CitigenApp.instanceOrNull() ?: return Result.retry()
        val queue = app.downloadQueueRepository
        // A previous run may have been killed in the middle of a book.
        queue.resetRunning()
        while (!isStopped) {
            val item = queue.nextWaiting() ?: break
            queue.markRunning(item.id)
            showProgress("Downloading book", item.title)
            queue.process(item) { value -> queue.updateProgress(item.id, value) }.fold(
                onSuccess = { book ->
                    queue.markDone(item.id, book)
                    showCompletion(
                        context = applicationContext,
                        title = "Book downloaded",
                        text = "Tap to read: ${book.title}",
                        openBookId = book.id,
                    )
                },
                onFailure = { error ->
                    noteWorkerError(applicationContext, "Book download (${item.title})", error)
                    queue.markFailed(item.id, error.message ?: "Download failed")
                },
            )
        }
        // If the worker was stopped (system limit, app killed) the queue may
        // still have waiting books; retry so they are picked up again.
        return if (queue.nextWaiting() != null) Result.retry() else Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "book_download_queue"
    }
}

/** Starts the drain worker if it is not already running. */
fun enqueueBookDownloadQueue(context: Context) {
    val request = OneTimeWorkRequestBuilder<BookDownloadWorker>()
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build(),
        )
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        BookDownloadWorker.UNIQUE_NAME,
        ExistingWorkPolicy.KEEP,
        request,
    )
}
