package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.DownloadQueueItem
import com.citigen.reader.data.publicbooks.CanonicalBook
import com.citigen.reader.data.publicbooks.CanonicalBooks
import com.citigen.reader.data.publicbooks.PublicBookFormat
import com.citigen.reader.data.publicbooks.PublicBookQuery
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.publicbooks.PublicBookResult
import com.citigen.reader.data.publicbooks.PublicBookSource
import com.citigen.reader.data.repository.DownloadQueueRepository
import com.citigen.reader.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FindBooksUiState(
    val query: String = "",
    val source: PublicBookSource = PublicBookSource.ALL,
    val language: String? = null,
    val format: PublicBookFormat? = null,
    val isSearching: Boolean = false,
    val results: List<CanonicalBook> = emptyList(),
    val message: String? = null,
    /** Metadata entry currently being matched to a free copy. */
    val resolvingId: String? = null,
    /** Last few submitted searches, newest first. */
    val recentSearches: List<String> = emptyList(),
    /** Persistent background download queue, oldest first. */
    val queue: List<DownloadQueueItem> = emptyList(),
    /** Live progress for active queue rows, by queue id. */
    val queueProgress: Map<Long, Float> = emptyMap(),
)

class FindBooksViewModel(
    private val repository: PublicBookRepository,
    private val queueRepository: DownloadQueueRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(FindBooksUiState())
    val uiState: StateFlow<FindBooksUiState> = _uiState.asStateFlow()

    private var searchJob: kotlinx.coroutines.Job? = null

    private val recentPrefs
        get() = CitigenApp.instanceOrNull()
            ?.applicationContext
            ?.getSharedPreferences("find_books_recent", android.content.Context.MODE_PRIVATE)

    private fun loadRecentSearches(): List<String> =
        recentPrefs?.getString("queries", "").orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotBlank() }.take(8)

    private fun addRecentSearch(query: String) {
        val updated = (listOf(query) + _uiState.value.recentSearches.filterNot {
            it.equals(query, ignoreCase = true)
        }).take(8)
        recentPrefs?.edit()?.putString("queries", updated.joinToString("\n"))?.apply()
        _uiState.update { it.copy(recentSearches = updated) }
    }

    fun clearRecentSearches() {
        recentPrefs?.edit()?.remove("queries")?.apply()
        _uiState.update { it.copy(recentSearches = emptyList()) }
    }

    init {
        _uiState.update { it.copy(recentSearches = loadRecentSearches()) }
        viewModelScope.launch {
            queueRepository.items.collect { items ->
                _uiState.value = _uiState.value.copy(queue = items)
            }
        }
        viewModelScope.launch {
            queueRepository.progress.collect { progress ->
                _uiState.value = _uiState.value.copy(queueProgress = progress)
            }
        }
    }

    fun setQuery(value: String) {
        _uiState.value = _uiState.value.copy(query = value, message = null)
    }

    fun setSource(value: PublicBookSource) {
        _uiState.value = _uiState.value.copy(source = value, message = null)
    }

    fun setLanguage(value: String?) {
        _uiState.value = _uiState.value.copy(language = value, message = null)
    }

    fun setFormat(value: PublicBookFormat?) {
        _uiState.value = _uiState.value.copy(format = value, message = null)
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    fun search() {
        val state = _uiState.value
        if (state.query.isBlank()) {
            _uiState.value = state.copy(message = "Type a title, author or subject first.")
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSearching = true,
                message = null,
                results = emptyList(),
            )
            addRecentSearch(state.query.trim())
            val scientific = settingsRepository.settings.value.scientific
            runCatching {
                repository.search(
                    PublicBookQuery(
                        text = state.query,
                        source = state.source,
                        language = state.language,
                        format = state.format,
                        europeanaKey = scientific.europeanaApiKey,
                        dplaKey = scientific.dplaApiKey,
                    ),
                )
            }.onFailure {
                if (it !is kotlinx.coroutines.CancellationException) note("Find books search", it)
            }.fold(
                onSuccess = { results ->
                    val books = CanonicalBooks.group(results)
                    val needsKey = when (state.source) {
                        PublicBookSource.DPLA -> scientific.dplaApiKey.isBlank()
                        else -> false
                    }
                    _uiState.value = _uiState.value.copy(
                        isSearching = false,
                        results = books,
                        message = when {
                            needsKey && books.isEmpty() ->
                                "DPLA needs a free API key. Add it in the Science screen, then search again."
                            books.isEmpty() ->
                                "No public-domain books found. Try another title, author or source."
                            else -> null
                        },
                    )
                },
                onFailure = { error ->
                    if (error is kotlinx.coroutines.CancellationException) return@fold
                    _uiState.value = _uiState.value.copy(
                        isSearching = false,
                        results = emptyList(),
                        message = "Catalog search failed: " +
                            (error.message ?: error.javaClass.simpleName),
                    )
                },
            )
        }
    }

    /**
     * Goodreads entries are metadata only. This looks for the same title and
     * author in the catalogs that host real files and adds the download link
     * to the existing card.
     */
    fun findDownload(result: PublicBookResult) {
        if (_uiState.value.resolvingId != null) return
        if (result.canDownload) {
            download(result)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(resolvingId = result.id, message = null)
            runCatching { repository.findDownload(result) }
                .onFailure {
                    note("Find books download lookup (${result.source}: ${result.id})", it)
                }
                .fold(
                    onSuccess = { found ->
                        _uiState.value = _uiState.value.copy(
                            resolvingId = null,
                            results = if (found == null) {
                                _uiState.value.results
                            } else {
                                _uiState.value.results.map { canonical ->
                                    if (canonical.offers.none { it.id == result.id }) {
                                        canonical
                                    } else {
                                        canonical.copy(
                                            offers = canonical.offers.map { offer ->
                                                if (offer.id == result.id) found else offer
                                            },
                                        )
                                    }
                                }
                            },
                            message = if (found == null) {
                                "No free copy of \"${result.title}\" was found in Project " +
                                    "Gutenberg or Standard Ebooks."
                            } else {
                                null
                            },
                        )
                    },
                    onFailure = { error ->
                        _uiState.value = _uiState.value.copy(
                            resolvingId = null,
                            message = "Could not look for a download: " +
                                (error.message ?: "try again."),
                        )
                    },
                )
        }
    }

    /** Adds the book to the background queue instead of blocking the screen. */
    fun download(result: PublicBookResult) {
        if (!result.canDownload) {
            _uiState.value = _uiState.value.copy(
                message = "This catalog entry only has a browser link, so there is no file to download.",
            )
            return
        }
        viewModelScope.launch {
            queueRepository.enqueue(result).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        message = "\"${result.title}\" was added to the download queue.",
                    )
                },
                onFailure = { error ->
                    note("Find books queue (${result.source}: ${result.id})", error)
                    _uiState.value = _uiState.value.copy(
                        message = "Could not add the book to the queue: " +
                            (error.message ?: "try again."),
                    )
                },
            )
        }
    }

    fun retryQueued(item: DownloadQueueItem) {
        viewModelScope.launch { queueRepository.retry(item.id) }
    }

    fun removeQueued(item: DownloadQueueItem) {
        viewModelScope.launch { queueRepository.remove(item.id) }
    }

    fun retryAllFailed() {
        viewModelScope.launch { queueRepository.retryAllFailed() }
    }

    fun clearFinished() {
        viewModelScope.launch { queueRepository.clearDone() }
    }

    /** Every catalog failure also lands in the crash/diagnostics report. */
    private fun note(label: String, error: Throwable) {
        val context = CitigenApp.instanceOrNull()?.applicationContext ?: return
        CrashLogger.noteAiError(context, label, error)
    }
}
