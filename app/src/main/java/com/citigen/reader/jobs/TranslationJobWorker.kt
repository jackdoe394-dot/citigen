package com.citigen.reader.jobs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.repository.mergeRoutingConfig
import com.citigen.reader.data.translation.BookTranslationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs one whole-book translation job in the background. One unique work per
 * job id, so several translations can run at the same time while pause,
 * cancel and continue only ever affect their own job.
 */
class TranslationJobWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = CitigenApp.instanceOrNull() ?: return@withContext Result.retry()
        val jobId = inputData.getString(KEY_JOB_ID).orEmpty()
        if (jobId.isBlank()) return@withContext Result.failure()
        val job = app.translationJobRepository.get(jobId) ?: return@withContext Result.failure()
        if (job.status == TranslationJob.STATUS_CANCELLED) return@withContext Result.failure()

        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = android.app.NotificationChannel(
                    "download",
                    "Downloads & Translations",
                    android.app.NotificationManager.IMPORTANCE_LOW
                )
                val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                notificationManager?.createNotificationChannel(channel)
            }
            val notificationId = (jobId.hashCode() and 0x7fffffff).coerceAtLeast(1)
            setForeground(
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    androidx.work.ForegroundInfo(
                        notificationId,
                        androidx.core.app.NotificationCompat.Builder(applicationContext, "download")
                            .setContentTitle("Translating ${job.bookTitle}")
                            .setContentText("Preparing the book…")
                            .setSmallIcon(android.R.drawable.ic_menu_upload)
                            .setOngoing(true)
                            .build(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    androidx.work.ForegroundInfo(
                        notificationId,
                        androidx.core.app.NotificationCompat.Builder(applicationContext, "download")
                            .setContentTitle("Translating ${job.bookTitle}")
                            .setContentText("Preparing the book…")
                            .setSmallIcon(android.R.drawable.ic_menu_upload)
                            .setOngoing(true)
                            .build()
                    )
                }
            )
        } catch (_: Exception) {}

        val service = BookTranslationService(
            libraryRepository = app.libraryRepository,
            parsers = app.parserRegistry,
            jobs = app.translationJobRepository,
            configProvider = {
                val cur = app.settingsRepository.settings.value
                mergeRoutingConfig(cur.ai, cur.translation, app.aiSettingsStore.currentConfig())
            },
            translationModuleProvider = {
                app.settingsRepository.settings.value.translation.module
            },
            workDir = File(applicationContext.cacheDir, "translation_export"),
        )

        when (val outcome = service.run(jobId)) {
            is BookTranslationService.Outcome.Completed -> {
                showCompletion(
                    applicationContext,
                    "Translated EPUB saved",
                    "${outcome.title} is saved on your library shelf (${outcome.outputPath ?: "imported"}).",
                )
                Result.success()
            }
            BookTranslationService.Outcome.OutOfTokens -> {
                showCompletion(
                    applicationContext,
                    "Out of tokens",
                    "Open Settings → Translation progress and tap Continue later.",
                )
                Result.failure()
            }
            BookTranslationService.Outcome.RetryableError -> Result.retry()
            BookTranslationService.Outcome.Stopped -> Result.failure()
            is BookTranslationService.Outcome.Failed -> {
                showCompletion(applicationContext, "Translation failed", outcome.message)
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val UNIQUE_PREFIX = "translation_job_"

        fun uniqueName(jobId: String) = "$UNIQUE_PREFIX$jobId"
    }
}

fun enqueueTranslationJob(context: Context, jobId: String) {
    val request = OneTimeWorkRequestBuilder<TranslationJobWorker>()
        .setInputData(Data.Builder().putString(TranslationJobWorker.KEY_JOB_ID, jobId).build())
        .setBackoffCriteria(
            androidx.work.BackoffPolicy.EXPONENTIAL,
            androidx.work.WorkRequest.MIN_BACKOFF_MILLIS,
            java.util.concurrent.TimeUnit.MILLISECONDS
        )
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        TranslationJobWorker.uniqueName(jobId),
        ExistingWorkPolicy.KEEP,
        request,
    )
}

fun cancelTranslationJob(context: Context, jobId: String) {
    WorkManager.getInstance(context).cancelUniqueWork(TranslationJobWorker.uniqueName(jobId))
}
