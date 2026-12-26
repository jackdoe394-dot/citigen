package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.Highlight
import com.citigen.reader.data.repository.DefinitionOutcome
import com.citigen.reader.data.repository.DefinitionResult
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.data.repository.ReaderSettings
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.ttsLanguageTag
import com.citigen.reader.data.repository.VocabularyRepository
import com.citigen.reader.data.translation.TranslationModuleRouter
import com.citigen.reader.reader.DocxWriter
import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.reader.OcrLayerService
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.ScannedBookStore
import com.citigen.reader.reader.SearchResult
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.tts.TtsController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File

data class ReaderUiState(
    val book: Book? = null,
    val document: ReaderDocument? = null,
    val settings: ReaderSettings = ReaderSettings(),
    /** Exact theme for this book, already resolved from its override or format default. */
    val theme: ReaderTheme = ReaderTheme.SYSTEM,
    val currentChapter: Int = 0,
    val currentPage: Int = 0,
    val bookmarks: List<Bookmark> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val searchIndexing: Boolean = false,
    val searchIndexedPages: Int = 0,
    val searchTotalPages: Int = 0,
    val isLoading: Boolean = true,
    val error: String? = null,
    val isSpeaking: Boolean = false,
    val isTtsPaused: Boolean = false,
    val ttsProgress: Float = 0f,
    val highlights: List<Highlight> = emptyList(),
    val dictionaryMessage: String? = null,
    val dictionaryDefinition: DefinitionResult? = null,
    val dictionaryDefinitionLoading: Boolean = false,
    val dictionaryDefinitionStatus: String? = null,
    val definitionInVocabulary: Boolean = false,
    val chapterTranslation: String? = null,
    val translationLoading: Boolean = false,
    val translationMessage: String? = null,
    val translationModuleUsed: TranslationModule? = null,
    val translationAttempts: String? = null,
    /** True once a sampled page check finds a PDF/DjVu without a native text layer. */
    val scannedDocument: Boolean = false,
    val scannedPrompt: Boolean = false,
    val ocrBuilding: Boolean = false,
    val ocrPagesDone: Int = 0,
    val ocrPagesTotal: Int = 0,
    val ocrReady: Boolean = false,
    val ocrError: String? = null,
    /** Shown once the whole-book OCR build finishes. */
    val ocrCompletionVisible: Boolean = false,
    val ocrResultText: String? = null,
    val ocrResultBookId: String? = null,
    val ocrResultTxtBookId: String? = null,
    val ocrResultPages: Int = 0,
)

class ReaderViewModel(
    private val bookId: String,
    private val repository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val parsers: DocumentParserRegistry,
    private val tts: TtsController,
    private val dictionaryRepository: DictionaryRepository,
    private val translationRouter: TranslationModuleRouter,
    private val statsRepository: ReadingStatsRepository,
    /** Optional position requested by a page-history entry. */
    private val requestedChapter: Int? = null,
    private val requestedPage: Int? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null
    private var searchIndexJob: Job? = null
    private var searchIndexDocument: ReaderDocument? = null
    private var searchIndexCompletedFor: ReaderDocument? = null
    private var ocrResultPrepared = false

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { state ->
                    state.copy(settings = settings, theme = resolvedTheme(state))
                }
            }
        }
        viewModelScope.launch {
            OcrLayerService.progress.collect { progress ->
                if (progress.bookId != null && progress.bookId != bookId) return@collect
                // A new build invalidates any previously exported result.
                if (progress.running) ocrResultPrepared = false
                _uiState.update { state ->
                    state.copy(
                        ocrBuilding = progress.running,
                        ocrPagesDone = progress.pagesDone,
                        ocrPagesTotal = progress.pagesTotal,
                        ocrReady = if (progress.ready) true else state.ocrReady,
                        ocrError = progress.error,
                    )
                }
            }
        }
        viewModelScope.launch {
            OcrLayerService.pendingCompletion.collect { completedBookId ->
                if (completedBookId != bookId) return@collect
                if (prepareOcrResult()) OcrLayerService.consumeCompletion(bookId)
            }
        }
        viewModelScope.launch {
            repository.observeBookmarks(bookId).collect { bookmarks ->
                _uiState.update { it.copy(bookmarks = bookmarks) }
            }
        }
        viewModelScope.launch {
            repository.observeHighlights(bookId).collect { highlights ->
                _uiState.update { it.copy(highlights = highlights) }
            }
        }
        viewModelScope.launch {
            tts.isSpeaking.collect { speaking ->
                _uiState.update { it.copy(isSpeaking = speaking) }
            }
        }
        viewModelScope.launch {
            tts.isPaused.collect { paused ->
                _uiState.update { it.copy(isTtsPaused = paused) }
            }
        }
        viewModelScope.launch {
            tts.progress.collect { progress ->
                _uiState.update { it.copy(ttsProgress = progress) }
            }
        }
        load()
    }

    private fun load() {
        searchIndexJob?.cancel()
        searchIndexJob = null
        searchIndexDocument = null
        searchIndexCompletedFor = null
        ocrResultPrepared = false
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    searchQuery = "",
                    searchResults = emptyList(),
                    searchIndexing = false,
                    searchIndexedPages = 0,
                    searchTotalPages = 0,
                    scannedDocument = false,
                    scannedPrompt = false,
                    ocrError = null,
                    ocrCompletionVisible = false,
                    ocrResultText = null,
                    ocrResultBookId = null,
                    ocrResultTxtBookId = null,
                )
            }
            val book = repository.getBook(bookId)
            if (book == null) {
                _uiState.update { it.copy(isLoading = false, error = "Book not found") }
                return@launch
            }
            statsRepository.startSession(book.id, "compose")
            val file = File(book.filePath)
            if (!file.exists()) {
                _uiState.update {
                    it.copy(isLoading = false, error = "The imported file is missing: ${book.filePath}")
                }
                return@launch
            }

            val document = runCatching {
                withContext(Dispatchers.IO) { parsers.get(book.format).parse(file, file.name) }
            }.getOrElse { error ->
                CrashLogger.noteAiError(
                    CitigenApp.instance.applicationContext,
                    "Open book (${book.format}: ${book.title})",
                    error,
                )
                _uiState.update {
                    it.copy(isLoading = false, error = error.message ?: "Could not read this file")
                }
                return@launch
            }

            val restoredChapter = if (document.chapterCount > 1) {
                ((book.progress * document.chapterCount).toInt() - 1)
                    .coerceIn(0, document.chapterCount - 1)
            } else 0
            val restoredPage = if (document.pageCount > 0) {
                ((book.progress * document.pageCount).toInt() - 1)
                    .coerceIn(0, document.pageCount - 1)
            } else 0
            val initialChapter = requestedChapter
                ?.coerceIn(0, maxOf(0, document.chapterCount - 1))
                ?: restoredChapter
            val initialPage = requestedPage
                ?.coerceIn(0, maxOf(0, document.pageCount - 1))
                ?: restoredPage

            _uiState.update {
                it.copy(
                    book = book,
                    document = document,
                    theme = settingsRepository.resolvedTheme(book.id, book.format),
                    currentChapter = initialChapter,
                    currentPage = initialPage,
                    isLoading = false,
                )
            }

            // A build may have finished while the reader was closed. Prepare
            // the exports now that the document is available again.
            if (OcrLayerService.pendingCompletion.value == bookId && prepareOcrResult()) {
                OcrLayerService.consumeCompletion(bookId)
            }

            // Sample a few pages to offer the reusable OCR text layer that AI,
            // search and text selection all read from.
            viewModelScope.launch {
                val status = withContext(Dispatchers.IO) {
                    OcrLayerService.inspect(bookId, document)
                }
                if (_uiState.value.document !== document) return@launch
                _uiState.update { state ->
                    state.copy(
                        scannedDocument = status.scanned,
                        // Prompt on every open of a scanned document; only an
                        // explicit "Don't show me again" tick suppresses it.
                        scannedPrompt = false,
                        ocrReady = status.ready || state.ocrReady,
                    )
                }
                if (status.scanned && !status.ready) {
                    OcrLayerService.startBuild(bookId, document)
                }
            }
        }
    }

    /** User accepted the scanned-book prompt: optionally remember suppression and build. */
    fun confirmOcrBuild(dontShowAgain: Boolean = false) {
        val document = _uiState.value.document ?: return
        if (dontShowAgain) OcrLayerService.setDontShowAgain(document, true)
        _uiState.update {
            it.copy(
                scannedPrompt = false,
                ocrError = null,
                ocrCompletionVisible = false,
                ocrResultText = null,
                ocrResultBookId = null,
                ocrResultTxtBookId = null,
            )
        }
        OcrLayerService.startBuild(bookId, document)
    }

    /**
     * User closed the prompt without starting OCR. The prompt returns on the
     * next open unless the "Don't show me again" box was ticked.
     */
    fun declineOcrBuild(dontShowAgain: Boolean = false) {
        val document = _uiState.value.document ?: return
        if (dontShowAgain) OcrLayerService.setDontShowAgain(document, true)
        _uiState.update { it.copy(scannedPrompt = false) }
    }

    /** The "Start OCR" button re-opens the prompt even if it was suppressed. */
    fun showOcrPrompt() {
        if (_uiState.value.scannedDocument) {
            _uiState.update { it.copy(scannedPrompt = true) }
        }
    }

    /**
     * Manual retry from the reader menu. It follows the exact same path as
     * pressing "Build searchable text" in the scanned-document dialog, so the prompt
     * is dismissed and the build behaves identically.
     */
    fun startOcrBuild() = confirmOcrBuild(false)

    fun cancelOcrBuild() = OcrLayerService.cancel()

    /**
     * Once every page is recognized, assemble the reusable result and save both
     * a DOCX and a TXT copy to the library shelves. This happens whether or not
     * the user opens either file from the completion dialog. The ids are
     * remembered so a repeated build does not create duplicate books.
     */
    private suspend fun prepareOcrResult(): Boolean {
        val document = _uiState.value.document ?: return false
        val sourcePath = OcrLayerService.pathOf(document) ?: return false
        if (ocrResultPrepared || _uiState.value.ocrResultText != null) return false
        ocrResultPrepared = true
        val title = _uiState.value.book?.title?.takeIf { it.isNotBlank() } ?: document.title
        val exportTitle = "$title (OCR)"

        val result = withContext(Dispatchers.IO) {
            val pages = (0 until document.pageCount).mapNotNull { page ->
                TextExtractor.extractSearchText(document, page)
                    .trim()
                    .takeIf { it.isNotBlank() }
                    ?.let { page to it }
            }
            val combined = buildString {
                pages.forEach { (_, text) ->
                    append(text).append("\n\n")
                }
            }.trim()

            val stored = ScannedBookStore.status(sourcePath)
            val filesDir = com.citigen.reader.CitigenApp.instance.filesDir

            suspend fun reuseOrNull(id: String?) =
                id?.let { runCatching { repository.getBook(it) }.getOrNull()?.id }

            val docxBookId = reuseOrNull(stored.docxBookId) ?: run {
                val temp = File(filesDir, "ocr_export_${java.util.UUID.randomUUID()}.docx")
                val imported = runCatching {
                    DocxWriter.write(temp, exportTitle, pages)
                    repository.importGeneratedDocx(temp, exportTitle).getOrNull()
                }.onFailure { error ->
                    CrashLogger.noteAiError(
                        CitigenApp.instance.applicationContext,
                        "Save searchable DOCX ($exportTitle)",
                        error,
                    )
                }.getOrNull()
                temp.delete()
                imported?.id
            }?.also { id -> ScannedBookStore.markDocx(sourcePath, id) }

            val txtBookId = reuseOrNull(stored.txtBookId) ?: run {
                val temp = File(filesDir, "ocr_export_${java.util.UUID.randomUUID()}.txt")
                val imported = runCatching {
                    temp.writeText(combined)
                    repository.importGeneratedText(temp, exportTitle).getOrNull()
                }.onFailure { error ->
                    CrashLogger.noteAiError(
                        CitigenApp.instance.applicationContext,
                        "Save searchable text ($exportTitle)",
                        error,
                    )
                }.getOrNull()
                temp.delete()
                imported?.id
            }?.also { id -> ScannedBookStore.markTxt(sourcePath, id) }

            OcrResult(combined, docxBookId, txtBookId, pages.size)
        }

        _uiState.update {
            it.copy(
                ocrCompletionVisible = true,
                ocrResultText = result.text,
                ocrResultBookId = result.docxBookId,
                ocrResultTxtBookId = result.txtBookId,
                ocrResultPages = result.pages,
            )
        }
        return true
    }

    private data class OcrResult(
        val text: String,
        val docxBookId: String?,
        val txtBookId: String?,
        val pages: Int,
    )

    /** Hides the completion question but keeps the result available to open. */
    fun hideOcrCompletion() = _uiState.update { it.copy(ocrCompletionVisible = false) }

    fun dismissOcrCompletion() = _uiState.update {
        it.copy(ocrCompletionVisible = false, ocrResultText = null)
    }

    fun setChapter(index: Int) {
        val count = _uiState.value.document?.chapterCount ?: return
        val next = index.coerceIn(0, (count - 1).coerceAtLeast(0))
        stopSpeaking()
        _uiState.update {
            it.copy(
                currentChapter = next,
                currentPage = 0,
                searchResults = emptyList(),
                chapterTranslation = null,
                translationMessage = null,
            )
        }
        persistProgress()
    }

    fun setPage(index: Int) {
        val count = _uiState.value.document?.pageCount ?: return
        if (count <= 0) return
        val next = index.coerceIn(0, count - 1)
        stopSpeaking()
        _uiState.update { it.copy(currentPage = next) }
        persistProgress()
    }

    /** Updates the visible page while scrolling without writing progress on every frame. */
    fun setPageFromScroll(index: Int) {
        val count = _uiState.value.document?.pageCount ?: return
        if (count <= 0) return
        val next = index.coerceIn(0, count - 1)
        if (next == _uiState.value.currentPage) return
        stopSpeaking()
        _uiState.update { it.copy(currentPage = next) }
    }

    /** Persists the page reached after a continuous-scroll gesture settles. */
    fun commitScrollPosition() {
        persistProgress()
    }

    fun next() {
        val state = _uiState.value
        when (val document = state.document) {
            is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic -> setPage(state.currentPage + 1)
            is ReaderDocument.Textual, is ReaderDocument.Epub -> setChapter(state.currentChapter + 1)
            else -> Unit
        }
    }

    fun previous() {
        val state = _uiState.value
        when (state.document) {
            is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic -> setPage(state.currentPage - 1)
            is ReaderDocument.Textual, is ReaderDocument.Epub -> setChapter(state.currentChapter - 1)
            else -> Unit
        }
    }

    fun setTheme(theme: ReaderTheme) {
        val state = _uiState.value
        val book = state.book
        if (book != null) {
            settingsRepository.setThemeForBook(book.id, theme)
        }
        _uiState.update { it.copy(theme = theme) }
    }

    private fun resolvedTheme(state: ReaderUiState): ReaderTheme {
        val book = state.book ?: return ReaderTheme.SYSTEM
        return settingsRepository.resolvedTheme(book.id, book.format)
    }

    fun toggleBookmark() {
        val state = _uiState.value
        val book = state.book ?: return
        val existing = state.bookmarks.firstOrNull {
            it.chapterIndex == state.currentChapter && it.pageIndex == state.currentPage
        }
        viewModelScope.launch {
            if (existing != null) {
                repository.deleteBookmark(existing)
            } else {
                val document = state.document
                val label = when (document) {
                    is ReaderDocument.Textual ->
                        document.chapters.getOrNull(state.currentChapter)?.title
                    is ReaderDocument.Epub ->
                        "Chapter ${state.currentChapter + 1}"
                    is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic -> "Page ${state.currentPage + 1}"
                    else -> null
                }
                repository.addBookmark(
                    Bookmark(
                        bookId = book.id,
                        chapterIndex = state.currentChapter,
                        pageIndex = state.currentPage,
                        label = label,
                    ),
                )
            }

        }
    }

    fun search(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        val document = _uiState.value.document
        if (document == null || query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                runCatching { searchDocument(document, query) }.getOrDefault(emptyList())
            }
            if (query == _uiState.value.searchQuery && document === _uiState.value.document) {
                _uiState.update { it.copy(searchResults = results) }
            }
        }
    }

    /**
     * Builds the persistent OCR text layer one page at a time. Search itself
     * only reads finished layers, so typing never starts native rendering or
     * Tesseract work that could kill the app.
     */
    fun prepareSearchIndex() {
        val document = _uiState.value.document ?: return
        if (document !is ReaderDocument.Pdf && document !is ReaderDocument.Djvu) return
        if (searchIndexCompletedFor === document) return
        if (searchIndexJob?.isActive == true && searchIndexDocument === document) return

        searchIndexJob?.cancel()
        searchIndexDocument = document
        _uiState.update {
            it.copy(
                searchIndexing = true,
                searchIndexedPages = 0,
                searchTotalPages = document.pageCount,
            )
        }

        searchIndexJob = viewModelScope.launch {
            var completed = false
            try {
                withContext(Dispatchers.IO) {
                    for (page in 0 until document.pageCount) {
                        ensureActive()
                        val created = runCatching { TextExtractor.ensureOcrText(document, page) }
                            .getOrDefault("")

                        val currentQuery = _uiState.value.searchQuery
                        val refreshed = if (currentQuery.isNotBlank() && (created.isNotBlank() || page == 0)) {
                            runCatching { searchDocument(document, currentQuery) }.getOrDefault(emptyList())
                        } else {
                            null
                        }
                        withContext(Dispatchers.Main) {
                            _uiState.update { state ->
                                state.copy(
                                    searchIndexedPages = page + 1,
                                    searchResults = refreshed ?: state.searchResults,
                                )
                            }
                        }
                        yield()
                    }
                    completed = true
                }
            } catch (_: CancellationException) {
                // A new book or a new search index replaced this run.
            } finally {
                if (searchIndexDocument === document) {
                    if (completed) searchIndexCompletedFor = document
                    _uiState.update { it.copy(searchIndexing = false) }
                }
            }
        }
    }

    private suspend fun searchDocument(document: ReaderDocument, query: String): List<SearchResult> {
        fun snippet(text: String, index: Int): String {
            val start = (index - 60).coerceAtLeast(0)
            val end = (index + query.length + 100).coerceAtMost(text.length)
            return (if (start > 0) "…" else "") +
                text.substring(start, end).trim() +
                (if (end < text.length) "…" else "")
        }

        return when (document) {
            is ReaderDocument.Textual -> document.chapters.mapNotNull { chapter ->
                val index = chapter.plainText.indexOf(query, ignoreCase = true)
                if (index < 0) null else SearchResult(
                    chapterIndex = chapter.index,
                    chapterTitle = chapter.title,
                    snippet = snippet(chapter.plainText, index),
                )
            }

            is ReaderDocument.Epub -> document.spine.mapIndexedNotNull { index, path ->
                val text = TextExtractor.extractEpubChapter(document, index)
                val found = text.indexOf(query, ignoreCase = true)
                if (found < 0) null else SearchResult(
                    chapterIndex = index,
                    chapterTitle = path.substringAfterLast('/').substringBefore('#'),
                    snippet = snippet(text, found),
                )
            }

            is ReaderDocument.Pdf -> {
                // Search reads embedded text and finished OCR sidecars only.
                // OCR is produced by prepareSearchIndex(), never per keystroke.
                (0 until document.pageCount).mapNotNull { page ->
                    val text = TextExtractor.extractSearchText(document, page)
                    val found = text.indexOf(query, ignoreCase = true)
                    if (found < 0) null else SearchResult(
                        chapterIndex = page,
                        chapterTitle = "Page ${page + 1}",
                        snippet = snippet(text, found),
                        pageIndex = page,
                    )
                }
            }

            is ReaderDocument.Djvu -> {
                // Native DjVu text first; scanned pages use the finished OCR
                // sidecar (ocrodjvu-style), built by prepareSearchIndex().
                (0 until document.pageCount).mapNotNull { page ->
                    val text = TextExtractor.extractSearchText(document, page)
                    val found = text.indexOf(query, ignoreCase = true)
                    if (found < 0) null else SearchResult(
                        chapterIndex = page,
                        chapterTitle = "Page ${page + 1}",
                        snippet = snippet(text, found),
                        pageIndex = page,
                    )
                }
            }

            is ReaderDocument.Comic -> emptyList()
            is ReaderDocument.Unsupported -> emptyList()
        }
    }

    fun toggleTextToSpeech() {
        if (tts.isSpeaking.value) {
            stopSpeaking()
            return
        }
        val state = _uiState.value
        val document = state.document ?: return
        viewModelScope.launch {
            val text = when (document) {
                is ReaderDocument.Textual ->
                    document.chapters.getOrNull(state.currentChapter)?.plainText.orEmpty()
                // Only finished text layers/OCR sidecars are read aloud; this
                // never starts recognition or renders a new page.
                is ReaderDocument.Pdf, is ReaderDocument.Djvu ->
                    TextExtractor.extractSearchText(document, state.currentPage)
                else -> return@launch
            }
            if (text.isBlank()) return@launch
            val settings = state.settings
            tts.speak(
                text = text,
                title = state.book?.title ?: document.title,
                rate = settings.ttsRate,
                pitch = settings.ttsPitch,
                languageTag = settings.ttsLanguageTag(),
                sleepMinutes = settings.ttsSleepMinutes,
            )
        }
    }

    fun toggleTextToSpeechPause() {
        if (tts.isSpeaking.value) tts.togglePause()
    }

    fun stopTextToSpeech() {
        tts.stop()
    }

    private fun stopSpeaking() {
        tts.stop()
    }

    fun addHighlight(
        text: String,
        note: String?,
        category: String,
        color: String,
    ) {
        val state = _uiState.value
        val book = state.book ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.addHighlight(
                Highlight(
                    bookId = book.id,
                    chapterIndex = state.currentChapter,
                    pageIndex = state.currentPage,
                    text = text.trim(),
                    note = note?.takeIf { it.isNotBlank() }?.trim(),
                    color = color,
                    category = category,
                ),
            )
        }
    }

    fun deleteHighlight(highlight: Highlight) {
        viewModelScope.launch { repository.deleteHighlight(highlight) }
    }

    fun lookupWord(word: String) {
        val trimmed = word.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val result = dictionaryRepository.lookup(trimmed, _uiState.value.book?.id)
            val message = result.fold(
                onSuccess = { "Saved \"${it.word}\" to your dictionary." },
                onFailure = { it.message ?: "Could not look up this word." },
            )
            _uiState.update { it.copy(dictionaryMessage = message) }
        }
    }

    fun clearDictionaryMessage() {
        _uiState.update { it.copy(dictionaryMessage = null) }
    }

    /** Cache is scoped to the exact language pair and module chosen by the user. */
    private fun translationCacheKey(settings: ReaderSettings, scope: String): String {
        val translation = settings.translation
        return "$scope ${translation.module.name} ${translation.sourceLanguage}→${translation.targetLanguage} " +
            "${translation.geminiModel} ${translation.groqModel} ${translation.cloudflareModel}"
    }

    /** Uses the cached chapter translation when available; otherwise translates with the chosen modules. */
    fun loadChapterTranslation(text: String) {
        val chapter = _uiState.value.currentChapter
        if (_uiState.value.translationLoading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    translationLoading = true,
                    translationMessage = null,
                    chapterTranslation = null,
                    translationModuleUsed = null,
                    translationAttempts = null,
                )
            }
            val settings = settingsRepository.settings.value
            val cacheKey = translationCacheKey(settings, "Chapter")
            val cached = cachedChapterTranslation(chapter, cacheKey, text)
            if (cached != null) {
                _uiState.update {
                    it.copy(
                        translationLoading = false,
                        chapterTranslation = cached,
                        translationMessage = "Loaded saved translation.",
                    )
                }
                return@launch
            }
            if (text.isBlank()) {
                _uiState.update {
                    it.copy(
                        translationLoading = false,
                        translationMessage = "This chapter has no selectable text to translate. " +
                            "If it is a scanned book, convert it to EPUB or TXT with OCR first.",
                    )
                }
                return@launch
            }
            val result = translationRouter.translate(
                text = text,
                sourceLanguage = settings.translation.sourceLanguage,
                targetLanguage = settings.translation.targetLanguage,
            )
            result.fold(
                onSuccess = { output ->
                    cacheTranslation(
                        chapterIndex = chapter,
                        title = cacheKey,
                        prompt = text.take(2_000),
                        response = output.text,
                    )
                    _uiState.update {
                        it.copy(
                            translationLoading = false,
                            chapterTranslation = output.text,
                            translationMessage = "Translated with ${output.providerLabel.ifBlank { moduleLabel(output.module) }}.",
                            translationModuleUsed = output.module,
                            translationAttempts = output.attempts.joinToString("\n").takeIf { value -> value.isNotBlank() },
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            translationLoading = false,
                            translationMessage = error.message ?: "Could not translate this chapter.",
                            translationAttempts = error.message,
                        )
                    }
                },
            )
        }
    }

    fun clearChapterTranslation() {
        _uiState.update {
            it.copy(
                chapterTranslation = null,
                translationLoading = false,
                translationMessage = null,
                translationModuleUsed = null,
                translationAttempts = null,
            )
        }
    }

    /**
     * Page-scoped translation for PDF/DjVu. Each page has its own cache key, so
     * turning the page in the side-by-side window loads fresh text and can
     * generate a new translation with the selected module.
     */
    fun loadPageTranslation(page: Int, text: String) {
        if (_uiState.value.translationLoading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    translationLoading = true,
                    translationMessage = null,
                    chapterTranslation = null,
                    translationModuleUsed = null,
                    translationAttempts = null,
                )
            }
            val settings = settingsRepository.settings.value
            val cacheKey = translationCacheKey(settings, "Page ${page + 1}")
            val cached = cachedPageTranslation(page, cacheKey, text)
            if (cached != null) {
                _uiState.update {
                    it.copy(
                        translationLoading = false,
                        chapterTranslation = cached,
                        translationMessage = "Loaded saved translation.",
                    )
                }
                return@launch
            }
            if (text.isBlank()) {
                _uiState.update {
                    it.copy(
                        translationLoading = false,
                        translationMessage = "This page has no selectable text to translate. " +
                            "If it is a scanned page, convert the book to EPUB or TXT with OCR first.",
                    )
                }
                return@launch
            }
            val result = translationRouter.translate(
                text = text,
                sourceLanguage = settings.translation.sourceLanguage,
                targetLanguage = settings.translation.targetLanguage,
            )
            result.fold(
                onSuccess = { output ->
                    cacheTranslation(
                        chapterIndex = PAGE_TRANSLATION_OFFSET + page,
                        title = cacheKey,
                        prompt = text.take(2_000),
                        response = output.text,
                    )
                    _uiState.update {
                        it.copy(
                            translationLoading = false,
                            chapterTranslation = output.text,
                            translationMessage = "Translated with ${output.providerLabel.ifBlank { moduleLabel(output.module) }}.",
                            translationModuleUsed = output.module,
                            translationAttempts = output.attempts.joinToString("\n").takeIf { value -> value.isNotBlank() },
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            translationLoading = false,
                            translationMessage = error.message ?: "Could not translate this page.",
                            translationAttempts = error.message,
                        )
                    }
                },
            )
        }
    }

    private fun moduleLabel(module: TranslationModule): String = when (module) {
        TranslationModule.AUTOMATIC -> "automatic modules"
        TranslationModule.MY_MEMORY -> "MyMemory"
        TranslationModule.GEMINI -> "Gemini"
        TranslationModule.OPENROUTER -> "OpenRouter"
        TranslationModule.GROQ -> "Groq"
        TranslationModule.CLOUDFLARE_WORKERS_AI -> "Cloudflare Workers AI"
        TranslationModule.NVIDIA_NIM -> "NVIDIA NIM"
        TranslationModule.KILO_FREE -> "Kilo Auto Free"
        TranslationModule.LOCAL_AI -> "offline AI"
    }

    private fun persistProgress() {
        val state = _uiState.value
        val book = state.book ?: return
        val document = state.document ?: return
        val progress = when (document) {
            is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic ->
                (state.currentPage + 1) / document.pageCount.coerceAtLeast(1).toFloat()
            is ReaderDocument.Textual, is ReaderDocument.Epub ->
                (state.currentChapter + 1) / document.chapterCount.coerceAtLeast(1).toFloat()
            else -> 0f
        }.coerceIn(0f, 1f)
        viewModelScope.launch {
            repository.updateProgress(book.id, progress, System.currentTimeMillis())
            statsRepository.recordPosition(
                bookId = book.id,
                chapterIndex = state.currentChapter,
                pageIndex = state.currentPage,
                progress = progress,
            )
        }
    }

    // Translation results are cached in the AI interaction table so reopening
    // a chapter or page shows the saved text without another network call.
    private suspend fun cachedChapterTranslation(
        chapterIndex: Int,
        cacheKey: String,
        text: String,
    ): String? = repository.latestAiInteraction(
        bookId,
        AiInteraction.KIND_TRANSLATE_CHAPTER,
        chapterIndex,
    )?.takeIf { it.title == cacheKey && it.prompt == text.take(2_000) }?.response

    /** PDF/DjVu pages use a separate key range so they never collide with chapters. */
    private suspend fun cachedPageTranslation(
        page: Int,
        cacheKey: String,
        text: String,
    ): String? = repository.latestAiInteraction(
        bookId,
        AiInteraction.KIND_TRANSLATE_CHAPTER,
        PAGE_TRANSLATION_OFFSET + page,
    )?.takeIf { it.title == cacheKey && it.prompt == text.take(2_000) }?.response

    private suspend fun cacheTranslation(
        chapterIndex: Int,
        title: String,
        prompt: String,
        response: String,
    ) {
        repository.addAiInteraction(
            AiInteraction(
                bookId = bookId,
                chapterIndex = chapterIndex,
                kind = AiInteraction.KIND_TRANSLATE_CHAPTER,
                title = title,
                prompt = prompt,
                response = response,
            ),
        )
    }

    // TTS is intentionally not stopped here: playback continues in the
    // foreground service after the reader screen is closed or the screen locks.
    override fun onCleared() {        // The ViewModel scope is being cancelled here, so use a short-lived
        // application-backed scope to guarantee the session row is closed.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            statsRepository.endSession()
        }
        super.onCleared()
    }
}

/** Cached page translations live above this chapter index. */
private const val PAGE_TRANSLATION_OFFSET = 100_000
