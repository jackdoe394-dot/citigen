package com.citigen.reader.art

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Silent 6-hour Arkivism artwork rotation worker.
 * Updates only the in-app Home & Library artwork — never touches the device
 * wallpaper and never posts a notification.
 */
class DailyArtWallpaperWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val app = appContext.applicationContext as? com.citigen.reader.CitigenApp
    private val store = app?.artWallpaperStore ?: ArtWallpaperStore(appContext.applicationContext)
    private val cache = app?.artImageCache ?: ArtImageCache(appContext.applicationContext)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            store.purgeLegacyMuseumArtworks()
            val existing = store.getArtworks()
            if (existing.size < ArtWallpaperStore.MAX_ROTATION_COUNT) {
                syncArkivismCollection(
                    context = applicationContext,
                    maxResults = ArtWallpaperStore.MAX_ROTATION_COUNT,
                    resetRotation = false,
                )
            }

            if (store.getArtworks().isEmpty()) {
                return@withContext Result.success()
            }

            val art = store.pickNextArtwork() ?: return@withContext Result.success()
            val file = cache.getOrDownload(art.id, art.imageUrl)
                ?: return@withContext retryOrFail()
            if (cache.decodeThumbnail(art.id, 128) == null) {
                cache.deleteCachedFile(art.id)
                return@withContext retryOrFail()
            }

            val keep = buildSet {
                add(art.id)
                store.peekNextArtwork()?.id?.let(::add)
                addAll(store.getArtworks().map { it.id })
                addAll(store.getFavoriteIds())
            }
            cache.pruneExcept(keep)
            enqueueNextArtPrefetch(applicationContext, store.wifiOnlyFlow.first())
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            retryOrFail()
        }
    }

    private fun retryOrFail(): Result =
        if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()

    companion object {
        const val UNIQUE_WORK_NAME = "daily_art_wallpaper_rotation"
        private const val MAX_ATTEMPTS = 3
    }
}

/** Best-effort silent warm-up for the next Arkivism artwork in rotation. */
class PrefetchNextArtWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val app = appContext.applicationContext as? com.citigen.reader.CitigenApp
    private val store = app?.artWallpaperStore ?: ArtWallpaperStore(appContext.applicationContext)
    private val cache = app?.artImageCache ?: ArtImageCache(appContext.applicationContext)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val upcoming = store.peekNextArtwork() ?: return@withContext Result.success()
            if (!cache.exists(upcoming.id)) {
                cache.getOrDownload(upcoming.id, upcoming.imageUrl)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success()
        }
    }

    companion object {
        const val UNIQUE_PREFETCH_NAME = "prefetch_next_art_wallpaper"
    }
}

/** Schedules silent Arkivism rotation every 6 hours across up to 20 artworks. */
fun scheduleDailyArtWallpaper(
    context: Context,
    wifiOnly: Boolean,
    replaceExisting: Boolean,
) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    val request = PeriodicWorkRequestBuilder<DailyArtWallpaperWorker>(6, TimeUnit.HOURS)
        .setConstraints(constraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
        .build()

    val policy = if (replaceExisting) {
        ExistingPeriodicWorkPolicy.UPDATE
    } else {
        ExistingPeriodicWorkPolicy.KEEP
    }
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        DailyArtWallpaperWorker.UNIQUE_WORK_NAME,
        policy,
        request,
    )
}

fun cancelDailyArtWallpaper(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(DailyArtWallpaperWorker.UNIQUE_WORK_NAME)
}

fun enqueueNextArtPrefetch(context: Context, wifiOnly: Boolean = true) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()
    val request = OneTimeWorkRequestBuilder<PrefetchNextArtWorker>()
        .setConstraints(constraints)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        PrefetchNextArtWorker.UNIQUE_PREFETCH_NAME,
        ExistingWorkPolicy.KEEP,
        request,
    )
}

/**
 * Called silently on foreground resume (CitigenApp).
 * Never displays a Home notification; silently rotates if >= 6 hours have elapsed.
 */
suspend fun initializeArtRotation(context: Context) {
    val store = ArtWallpaperStore(context)
    store.purgeLegacyMuseumArtworks()

    if (store.getArtworks().isEmpty()) {
        syncArkivismCollection(
            context = context,
            maxResults = ArtWallpaperStore.MAX_ROTATION_COUNT,
            resetRotation = true,
        )
    }

    if (store.dailyRotationEnabledFlow.first()) {
        if (store.getArtworks().size > 1 && store.shouldRotateNow()) {
            store.pickNextArtwork()
        }
        scheduleDailyArtWallpaper(
            context = context,
            wifiOnly = store.wifiOnlyFlow.first(),
            replaceExisting = false,
        )
    }
}
