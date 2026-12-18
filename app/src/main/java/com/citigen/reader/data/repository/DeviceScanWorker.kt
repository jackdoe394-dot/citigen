package com.citigen.reader.data.repository

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.citigen.reader.CitigenApp
import com.citigen.reader.ui.AppStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class DeviceScanBusState(
    val isScanning: Boolean = false,
    val progress: DeviceScanProgress = DeviceScanProgress(),
    val message: String? = null,
)

/**
 * Process-wide state bus so background scans survive screen/tab changes and
 * report non-blocking progress without locking the UI.
 */
object DeviceScanStateBus {
    private val _state = MutableStateFlow(DeviceScanBusState())
    val state: StateFlow<DeviceScanBusState> = _state.asStateFlow()

    fun markStarted() {
        _state.value = DeviceScanBusState(isScanning = true)
    }

    fun updateProgress(progress: DeviceScanProgress) {
        _state.update { current ->
            if (!current.isScanning) current else current.copy(progress = progress)
        }
    }

    fun markCompleted(progress: DeviceScanProgress, message: String) {
        _state.value = DeviceScanBusState(
            isScanning = false,
            progress = progress,
            message = message,
        )
    }

    fun markCancelled(message: String = "Background scan stopped.") {
        _state.update { current ->
            current.copy(
                isScanning = false,
                message = message,
            )
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}

/**
 * Runs shared-storage book discovery in the background via WorkManager so the
 * user can keep reading, browsing, or switch apps immediately.
 */
class DeviceScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as CitigenApp
        val scanner = DeviceBookScanner(applicationContext, app.libraryRepository)
        if (!scanner.hasAccess()) {
            DeviceScanStateBus.markCompleted(
                progress = DeviceScanProgress(),
                message = AppStrings.tr(
                    applicationContext,
                    "Storage access is required to scan the device.",
                ),
            )
            return Result.success()
        }

        DeviceScanStateBus.markStarted()
        var latestProgress = DeviceScanProgress()
        return try {
            val result = scanner.scan { progress ->
                latestProgress = progress
                DeviceScanStateBus.updateProgress(progress)
            }
            DeviceScanStateBus.markCompleted(
                progress = DeviceScanProgress(
                    scanned = result.scanned,
                    found = result.found,
                    imported = result.imported,
                    duplicates = result.duplicates,
                    failed = result.failed,
                ),
                message = formatResultMessage(applicationContext, result),
            )
            Result.success()
        } catch (e: CancellationException) {
            DeviceScanStateBus.markCancelled(
                AppStrings.tr(applicationContext, "Background scan stopped."),
            )
            throw e
        } catch (t: Throwable) {
            DeviceScanStateBus.markCompleted(
                progress = latestProgress,
                message = AppStrings.tr(
                    applicationContext,
                    t.message?.takeIf { it.isNotBlank() }
                        ?: "Background scan ended early.",
                ),
            )
            Result.success()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "citigen_background_device_scan"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<DeviceScanWorker>().build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_WORK_NAME)
        }

        fun formatResultMessage(context: Context, result: DeviceScanResult): String {
            val message = when {
                result.found == 0 -> "Background scan complete: no supported books found."
                result.imported == 0 -> "Background scan complete: all ${result.duplicates} books are already in your library."
                else -> buildString {
                    append("Added ${result.imported} new book${if (result.imported == 1) "" else "s"} in background")
                    if (result.duplicates > 0) append(" (${result.duplicates} already in library)")
                    if (result.failed > 0) append(" · ${result.failed} skipped")
                    append(".")
                }
            }
            return AppStrings.tr(context, message)
        }
    }
}
