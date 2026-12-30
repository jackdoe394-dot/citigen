package com.citigen.reader.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** Progress of the reusable whole-book OCR text layer. */
data class OcrLayerProgress(
    val running: Boolean = false,
    val bookId: String? = null,
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val ready: Boolean = false,
    val error: String? = null,
)

/**
 * Owns the document-level OCR text layer that search, text selection and the
 * AI assistant all read from.
 *
 * Recognition runs on a single bounded background job so closing the reader
 * does not stop it and two screens can never OCR the same book twice. Pages
 * with a native text layer are skipped by [TextExtractor.ensureOcrText].
 */
object OcrLayerService {
    private val _progress = MutableStateFlow(OcrLayerProgress())
    val progress: StateFlow<OcrLayerProgress> = _progress.asStateFlow()

    /** Remembers a finished build until a reader consumes the completion prompt. */
    private val _pendingCompletion = MutableStateFlow<String?>(null)
    val pendingCompletion: StateFlow<String?> = _pendingCompletion.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun pathOf(document: ReaderDocument): String? = when (document) {
        is ReaderDocument.Pdf -> document.filePath
        is ReaderDocument.Djvu -> document.filePath
        else -> null
    }

    /** Detects scanned books once and reports the persisted prompt state. */
    suspend fun inspect(bookId: String, document: ReaderDocument): ScannedBookStore.Status {
        val path = pathOf(document) ?: return ScannedBookStore.Status()
        var status = ScannedBookStore.status(path)
        if (!status.checked) {
            val scanned = TextExtractor.isScanned(document)
            if (scanned) {
                ScannedBookStore.markScanned(path, document.pageCount, status.ready)
            } else {
                ScannedBookStore.markNotScanned(path)
                return status.copy(checked = true, scanned = false)
            }
            status = ScannedBookStore.status(path)
        }
        if (status.ready) {
            _progress.value = OcrLayerProgress(
                ready = true,
                bookId = bookId,
                pagesDone = status.pages,
                pagesTotal = status.totalPages,
            )
        }
        return status
    }

    /** Remembers only an explicit "Don't show me again" tick. */
    fun setDontShowAgain(document: ReaderDocument, value: Boolean) {
        val path = pathOf(document) ?: return
        ScannedBookStore.setDontShowAgain(path, value)
    }

    fun isReady(document: ReaderDocument): Boolean {
        val path = pathOf(document) ?: return false
        return ScannedBookStore.status(path).ready
    }

    /** Starts (or restarts) the all-pages OCR build for a document. */
    fun startBuild(bookId: String, document: ReaderDocument) {
        val total = document.pageCount
        job?.cancel()
        _progress.value = OcrLayerProgress(running = true, bookId = bookId, pagesTotal = total)
        job = scope.launch {
            var pagesDone = 0
            try {
                withContext(Dispatchers.IO) {
                    val prevPriority = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
                    runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                    try {
                        for (page in 0 until total) {
                            ensureActive()
                            runCatching { TextExtractor.ensureOcrText(document, page) }
                            pagesDone = page + 1
                            _progress.value = OcrLayerProgress(
                                running = true,
                                bookId = bookId,
                                pagesDone = pagesDone,
                                pagesTotal = total,
                            )
                            kotlinx.coroutines.delay(250L)
                        }
                    } finally {
                        if (prevPriority != null) {
                            runCatching { android.os.Process.setThreadPriority(prevPriority) }
                        }
                    }
                }
                pathOf(document)?.let {
                    withContext(Dispatchers.IO) { runCatching { com.citigen.reader.ocr.quality.OcrQualityPipeline.refineBookCache(document, it) } }
                    ScannedBookStore.markReady(it, pagesDone, total)
                }
                _progress.value = OcrLayerProgress(
                    ready = true,
                    bookId = bookId,
                    pagesDone = pagesDone,
                    pagesTotal = total,
                )
                _pendingCompletion.value = bookId
            } catch (_: CancellationException) {
                _progress.value = OcrLayerProgress(
                    bookId = bookId,
                    pagesDone = pagesDone,
                    pagesTotal = total,
                )
            } catch (error: Exception) {
                _progress.value = OcrLayerProgress(
                    bookId = bookId,
                    pagesDone = pagesDone,
                    pagesTotal = total,
                    error = error.message ?: "Could not build the OCR text layer.",
                )
            }
        }
    }

    /**
     * Builds the OCR layer inside the caller's coroutine, used by background
     * document jobs (EPUB conversion) so recognition and export happen in one
     * run. If the reader is already building the layer, waits for that job
     * instead of recognizing the same pages twice. Returns the pages done.
     */
    suspend fun buildAndAwait(
        bookId: String,
        document: ReaderDocument,
        onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val running = job
        if (running != null && running.isActive) running.join()

        val path = pathOf(document) ?: return 0
        val existing = ScannedBookStore.status(path)
        if (existing.ready) return existing.pages

        val total = document.pageCount
        var pagesDone = 0
        _progress.value = OcrLayerProgress(running = true, bookId = bookId, pagesTotal = total)
        try {
            for (page in 0 until total) {
                currentCoroutineContext().ensureActive()
                runCatching { TextExtractor.ensureOcrText(document, page) }
                pagesDone = page + 1
                _progress.value = OcrLayerProgress(
                    running = true,
                    bookId = bookId,
                    pagesDone = pagesDone,
                    pagesTotal = total,
                )
                onProgress(pagesDone, total)
                yield()
            }
            withContext(Dispatchers.IO) { runCatching { com.citigen.reader.ocr.quality.OcrQualityPipeline.refineBookCache(document, path) } }
            ScannedBookStore.markReady(path, pagesDone, total)
            _progress.value = OcrLayerProgress(
                ready = true,
                bookId = bookId,
                pagesDone = pagesDone,
                pagesTotal = total,
            )
            _pendingCompletion.value = bookId
            return pagesDone
        } catch (error: CancellationException) {
            _progress.value = OcrLayerProgress(
                bookId = bookId,
                pagesDone = pagesDone,
                pagesTotal = total,
            )
            throw error
        } catch (error: Exception) {
            _progress.value = OcrLayerProgress(
                bookId = bookId,
                pagesDone = pagesDone,
                pagesTotal = total,
                error = error.message ?: "Could not build the OCR text layer.",
            )
            throw error
        }
    }

    fun consumeCompletion(bookId: String) {        if (_pendingCompletion.value == bookId) _pendingCompletion.value = null
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
