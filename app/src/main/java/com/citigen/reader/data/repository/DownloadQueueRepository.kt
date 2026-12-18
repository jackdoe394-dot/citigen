package com.citigen.reader.data.repository

import com.citigen.reader.data.db.DownloadQueueDao
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.DownloadQueueItem
import com.citigen.reader.data.publicbooks.PublicBookDownloader
import com.citigen.reader.data.publicbooks.PublicBookResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Persistent download queue for Find books.
 *
 * The Room table is the source of truth, so queued and finished downloads
 * survive restarts. A single WorkManager worker drains it in order; live
 * progress and freshly completed books are broadcast in memory so the UI
 * can open newly downloaded books directly without visiting the library.
 */
class DownloadQueueRepository(
    private val dao: DownloadQueueDao,
    private val downloader: PublicBookDownloader,
    private val libraryRepository: LibraryRepository,
    /** Starts the drain worker; injected so this class stays WorkManager-free. */
    private val scheduleWork: () -> Unit,
) {
    val items: Flow<List<DownloadQueueItem>> = dao.observeAll()

    private val _progress = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val progress: StateFlow<Map<Long, Float>> = _progress.asStateFlow()

    private val _completedBooks = MutableSharedFlow<Book>(extraBufferCapacity = 8)
    val completedBooks: SharedFlow<Book> = _completedBooks.asSharedFlow()

    private val _completedBookIds = MutableStateFlow<Map<Long, String>>(emptyMap())
    val completedBookIds: StateFlow<Map<Long, String>> = _completedBookIds.asStateFlow()

    /** Adds a result once; tapping Download twice does not duplicate it. */
    suspend fun enqueue(result: PublicBookResult): Result<Long> = runCatching {
        val url = result.downloadUrl
            ?: error("No download link is available for this entry yet.")
        val existing = dao.activeForUrl(url)
        if (existing != null) return@runCatching existing.id
        val now = System.currentTimeMillis()
        val id = dao.insert(
            DownloadQueueItem(
                title = result.title,
                author = result.author,
                source = result.source.name,
                detailUrl = result.detailUrl,
                downloadUrl = url,
                format = result.format?.extension ?: "epub",
                createdAt = now,
                updatedAt = now,
            ),
        )
        _progress.update { it + (id to 0f) }
        scheduleWork()
        id
    }

    suspend fun nextWaiting(): DownloadQueueItem? = dao.nextWaiting()

    suspend fun markRunning(id: Long) {
        dao.setState(
            id,
            DownloadQueueItem.STATUS_RUNNING,
            0f,
            null,
            System.currentTimeMillis(),
        )
    }

    fun updateProgress(id: Long, value: Float) {
        _progress.update { it + (id to value.coerceIn(0f, 1f)) }
    }

    suspend fun markDone(id: Long, book: Book? = null) {
        dao.setState(
            id,
            DownloadQueueItem.STATUS_DONE,
            1f,
            null,
            System.currentTimeMillis(),
        )
        _progress.update { it - id }
        if (book != null) {
            _completedBookIds.update { it + (id to book.id) }
            _completedBooks.tryEmit(book)
        }
    }

    suspend fun markFailed(id: Long, message: String) {
        dao.setState(
            id,
            DownloadQueueItem.STATUS_FAILED,
            0f,
            message.take(500),
            System.currentTimeMillis(),
        )
        _progress.update { it - id }
    }

    suspend fun resetRunning() = dao.resetRunning()

    suspend fun retry(id: Long) {
        dao.setState(
            id,
            DownloadQueueItem.STATUS_WAITING,
            0f,
            null,
            System.currentTimeMillis(),
        )
        scheduleWork()
    }

    suspend fun remove(id: Long) {
        dao.delete(id)
        _progress.update { it - id }
        _completedBookIds.update { it - id }
    }

    suspend fun retryAllFailed() {
        dao.retryFailed()
        scheduleWork()
    }

    suspend fun clearDone() {
        dao.clearDone()
        _completedBookIds.value = emptyMap()
    }

    /** One queue item, run by the background worker. */
    suspend fun process(
        item: DownloadQueueItem,
        onProgress: (Float) -> Unit,
    ): Result<Book> = downloader.downloadAndImport(
        downloadUrl = item.downloadUrl,
        fileName = fileNameFor(item),
        detailUrl = item.detailUrl,
        libraryRepository = libraryRepository,
        onProgress = onProgress,
    )

    private fun fileNameFor(item: DownloadQueueItem): String {
        val base = listOf(item.title, item.author)
            .filter { it.isNotBlank() && !it.equals("Unknown author", ignoreCase = true) }
            .joinToString(" - ")
            .replace(Regex("[^A-Za-z0-9 ._-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifBlank { "book" }
        return "$base.${item.format.lowercase()}"
    }
}
