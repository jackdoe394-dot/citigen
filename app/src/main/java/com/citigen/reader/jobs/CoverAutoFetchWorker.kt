package com.citigen.reader.jobs

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.citigen.reader.CitigenApp
import java.util.concurrent.TimeUnit

/**
 * Low-priority Wi-Fi worker that backfills missing covers via BookCoverFetcher.
 * Imported books always show their instant typographic Title + Author fallback
 * until a real cover is cached.
 */
class CoverAutoFetchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CitigenApp ?: return Result.success()
        return runCatching {
            val missing = app.libraryRepository.allBooks().filter { book ->
                book.coverPath.isNullOrBlank() || !app.bookCoverFetcher.hasCachedCover(book.id)
            }
            if (missing.isNotEmpty()) {
                app.bookCoverFetcher.backfillMissingCovers(missing)
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "citigen_cover_auto_fetch"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<CoverAutoFetchWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
