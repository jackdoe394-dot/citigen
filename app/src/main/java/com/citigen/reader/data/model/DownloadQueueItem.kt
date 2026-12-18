package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One book waiting to be downloaded and imported. The row is the persistent
 * queue: it survives app restarts, and a WorkManager worker drains it in order.
 */
@Entity(tableName = "download_queue")
data class DownloadQueueItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String,
    val source: String,
    val detailUrl: String?,
    val downloadUrl: String,
    val format: String,
    val status: String = STATUS_WAITING,
    val progress: Float = 0f,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isActive: Boolean get() = status == STATUS_WAITING || status == STATUS_RUNNING
    val isDone: Boolean get() = status == STATUS_DONE
    val isFailed: Boolean get() = status == STATUS_FAILED

    companion object {
        const val STATUS_WAITING = "WAITING"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_DONE = "DONE"
        const val STATUS_FAILED = "FAILED"
    }
}
