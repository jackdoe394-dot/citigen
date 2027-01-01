package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.opds.*
import com.citigen.reader.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class OpdsCatalogUiState(
    val catalogs: List<CatalogSourceConfig> = emptyList(),
    val disabledIds: Set<String> = emptySet(),
    val configuredAuthIds: Set<String> = emptySet(),
    val selectedCatalogId: String = OpdsCatalogViewModel.ALL_BOOKS_ID,
    val globalPreferredFormat: CatalogFormat = CatalogFormat.EPUB,
    val downloadableOnly: Boolean = true,
    val sourceSummary: String? = null,
    val currentFeed: CatalogFeed? = null,
    val backStack: List<String> = emptyList(),
    val searchQuery: String = "",
    val isSearchMode: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val needsLoginPrompt: Boolean = false,
    val statusMessage: String? = null,
    val matchStates: Map<String, LibraryMatchState> = emptyMap(),
    val resolvingEntryId: String? = null,
    val formatPickerEntry: CatalogEntry? = null,
    val showSettingsDialog: Boolean = false,
    val showAddCatalogDialog: Boolean = false,
    val editingAuthCatalog: CatalogSourceConfig? = null,
) {
    val isAllBooksMode: Boolean
        get() = selectedCatalogId == OpdsCatalogViewModel.ALL_BOOKS_ID
    val selectedCatalog: CatalogSourceConfig?
        get() = if (isAllBooksMode) null else catalogs.firstOrNull { it.id == selectedCatalogId } ?: catalogs.firstOrNull()
    val visibleCatalogs: List<CatalogSourceConfig>
        get() = catalogs.filter { it.id !in disabledIds }
}

class OpdsCatalogViewModel(
    private val repository: CatalogRepository,
    private val downloadManager: CatalogDownloadManager,
    private val libraryRepository: LibraryRepository,
    private val importFile: suspend (DownloadedBookFile) -> Result<Book>,
) : ViewModel() {

    companion object {
        const val ALL_BOOKS_ID = "__all_books__"
        private const val SOURCE_TIMEOUT_MS = 14_000L
    }

    private val _uiState = MutableStateFlow(OpdsCatalogUiState())
    val uiState: StateFlow<OpdsCatalogUiState> = _uiState.asStateFlow()
    private val ownedBooks = MutableStateFlow<List<OwnedBookSnapshot>>(emptyList())
    private val activeDownloads: MutableStateFlow<Map<String, Float>> = MutableStateFlow(emptyMap())
    private val downloadJobs = mutableMapOf<String, Job>()
    private var loadJob: Job? = null
    private var lastSearchTemplateUrl: String? = null
    private var allBooksRawEntries: List<CatalogEntry> = emptyList()
    private var allBooksGeneration: Long = 0L

    init {
        viewModelScope.launch {
            repository.store.catalogs.collect { list ->
                val cur = _uiState.value
                val nextId = if (cur.selectedCatalogId == ALL_BOOKS_ID || list.any { it.id == cur.selectedCatalogId }) {
                    cur.selectedCatalogId
                } else {
                    ALL_BOOKS_ID
                }
                _uiState.update {
                    it.copy(
                        catalogs = list,
                        selectedCatalogId = nextId,
                        disabledIds = list.filterNot { c -> repository.store.isEnabled(c.id) }.map { c -> c.id }.toSet(),
                        configuredAuthIds = list.filter { c -> repository.store.credentialsFor(c.id) != null }.map { c -> c.id }.toSet(),
                        globalPreferredFormat = repository.store.globalPreferredFormat,
                    )
                }
            }
        }
        viewModelScope.launch {
            libraryRepository.observeBooks().collect { books ->
                ownedBooks.value = books.map { b -> OwnedBookSnapshot(b.id, b.title, b.author, b.filePath, null, b.sourceUri) }
                recomputeMatches()
            }
        }
        viewModelScope.launch { activeDownloads.collect { recomputeMatches() } }
        viewModelScope.launch { repository.syncRemoteAddons() }
        selectAllBooks()
    }

    fun selectAllBooks() {
        lastSearchTemplateUrl = null
        allBooksRawEntries = emptyList()
        _uiState.update {
            it.copy(
                selectedCatalogId = ALL_BOOKS_ID,
                currentFeed = null,
                backStack = emptyList(),
                isSearchMode = false,
                errorMessage = null,
                needsLoginPrompt = false,
                sourceSummary = null,
            )
        }
        startAllBooksLoad(query = "", isSearch = false)
    }

    fun selectCatalog(sourceId: String) {
        if (sourceId == ALL_BOOKS_ID) {
            selectAllBooks()
            return
        }
        val cfg = repository.store.catalogById(sourceId) ?: return
        lastSearchTemplateUrl = null
        _uiState.update {
            it.copy(
                selectedCatalogId = sourceId,
                currentFeed = null,
                backStack = emptyList(),
                isSearchMode = false,
                errorMessage = null,
                needsLoginPrompt = false,
                sourceSummary = null,
            )
        }
        startFeedLoad(cfg, cfg.rootUrl, isSearch = false, forceRefresh = false)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleDownloadableOnly() {
        val next = !_uiState.value.downloadableOnly
        _uiState.update { it.copy(downloadableOnly = next) }
        if (_uiState.value.isAllBooksMode) {
            publishAllBooksFeed(_uiState.value.searchQuery.trim(), isSearch = _uiState.value.isSearchMode)
        }
    }

    fun submitSearch() {
        val st = _uiState.value
        val q = st.searchQuery.trim()
        if (st.isAllBooksMode) {
            if (q.isEmpty()) {
                selectAllBooks()
                return
            }
            allBooksRawEntries = emptyList()
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isSearchMode = true,
                    currentFeed = null,
                    errorMessage = null,
                    needsLoginPrompt = false,
                    backStack = emptyList(),
                    sourceSummary = null,
                )
            }
            startAllBooksLoad(query = q, isSearch = true)
            return
        }
        val cfg = st.selectedCatalog ?: return
        if (q.isEmpty()) {
            selectCatalog(cfg.id)
            return
        }
        val discovered = st.currentFeed?.searchUrl ?: lastSearchTemplateUrl
        loadJob?.cancel()
        _uiState.update {
            it.copy(isLoading = true, isSearchMode = true, errorMessage = null, needsLoginPrompt = false, backStack = emptyList())
        }
        loadJob = viewModelScope.launch { repository.search(cfg, q, discoveredSearchUrl = discovered).collect { handleFeedResult(it) } }
    }

    fun openUrl(url: String, pushBack: Boolean = true) {
        val cfg = _uiState.value.selectedCatalog ?: return
        val cur = _uiState.value.currentFeed?.selfUrl
        val next = if (pushBack && !cur.isNullOrBlank() && cur != url) _uiState.value.backStack + cur else _uiState.value.backStack
        _uiState.update { it.copy(backStack = next, errorMessage = null, needsLoginPrompt = false) }
        startFeedLoad(cfg, url, isSearch = _uiState.value.isSearchMode, forceRefresh = false)
    }

    fun refresh() {
        val st = _uiState.value
        if (st.isAllBooksMode) {
            if (st.isSearchMode && st.searchQuery.isNotBlank()) {
                submitSearch()
            } else {
                selectAllBooks()
            }
            return
        }
        val cfg = st.selectedCatalog ?: return
        if (st.isSearchMode && st.searchQuery.isNotBlank() && cfg.kind == CatalogKind.PUBLIC_BOOKS) {
            submitSearch()
            return
        }
        startFeedLoad(cfg, st.currentFeed?.selfUrl ?: cfg.rootUrl, isSearch = st.isSearchMode, forceRefresh = true)
    }

    fun navigateBack(): Boolean {
        val st = _uiState.value
        if (st.isAllBooksMode) {
            if (st.isSearchMode) {
                _uiState.update { it.copy(searchQuery = "", isSearchMode = false) }
                selectAllBooks()
                return true
            }
            return false
        }
        val prev = st.backStack.lastOrNull()
        if (prev != null) {
            val cfg = st.selectedCatalog ?: return false
            _uiState.update { it.copy(backStack = st.backStack.dropLast(1), errorMessage = null) }
            startFeedLoad(cfg, prev, isSearch = false, forceRefresh = false)
            return true
        }
        if (st.isSearchMode) {
            val cfg = st.selectedCatalog ?: return false
            _uiState.update { it.copy(searchQuery = "", isSearchMode = false) }
            startFeedLoad(cfg, cfg.rootUrl, isSearch = false, forceRefresh = false)
            return true
        }
        return false
    }

    private fun startAllBooksLoad(query: String, isSearch: Boolean) {
        loadJob?.cancel()
        val gen = ++allBooksGeneration
        val enabled = repository.store.catalogs.value.filter { repository.store.isEnabled(it.id) }
        val browseIds = setOf(
            DefaultCatalogs.GUTENBERG_ID,
            DefaultCatalogs.STANDARD_EBOOKS_ID,
            DefaultCatalogs.INTERNET_ARCHIVE_ID,
            DefaultCatalogs.OPEN_LIBRARY_ID,
        )
        val targets = if (isSearch) {
            enabled.filter { cfg ->
                cfg.supportsSearch && (!cfg.requiresLogin || repository.store.credentialsFor(cfg.id)?.isConfigured() == true)
            }
        } else {
            enabled.filter { it.id in browseIds }.ifEmpty {
                enabled.filter { !it.requiresLogin || repository.store.credentialsFor(it.id)?.isConfigured() == true }.take(4)
            }
        }

        if (targets.isEmpty()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "No catalogs are enabled. Open Settings to enable at least one catalog.",
                    sourceSummary = "0 sources",
                )
            }
            return
        }

        val total = targets.size
        _uiState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
                needsLoginPrompt = false,
                sourceSummary = if (isSearch) "Searching $total sources…" else "Loading $total catalogs…",
            )
        }

        loadJob = viewModelScope.launch {
            val mutex = Mutex()
            var done = 0
            var responded = 0
            coroutineScope {
                targets.map { cfg ->
                    async {
                        val res = try {
                            withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                                if (isSearch) {
                                    repository.search(cfg, query).firstOrNull()
                                } else {
                                    repository.loadFeed(cfg, cfg.rootUrl, isSearch = false, forceRefresh = false).firstOrNull()
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            null
                        }

                        mutex.withLock {
                            if (gen != allBooksGeneration) return@withLock
                            done++
                            if (res is CatalogFeedResult.Loaded) {
                                responded++
                                val incoming = res.feed.entries + res.feed.groups.flatMap { it.entries }
                                if (incoming.isNotEmpty()) {
                                    allBooksRawEntries = allBooksRawEntries + incoming
                                }
                            }
                            val finished = done >= total
                            val shownCount = publishAllBooksFeed(query, isSearch)
                            val label = if (finished) {
                                "$shownCount books · $responded/$total sources"
                            } else {
                                "$shownCount books · $done/$total checked…"
                            }
                            _uiState.update { st ->
                                st.copy(
                                    isLoading = !finished,
                                    sourceSummary = label,
                                    errorMessage = if (finished && allBooksRawEntries.isEmpty()) {
                                        "No catalogs returned results. Check your connection or try another search."
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private fun publishAllBooksFeed(query: String, isSearch: Boolean): Int {
        val st = _uiState.value
        val preferred = repository.store.globalPreferredFormat
        val raw = if (st.downloadableOnly) allBooksRawEntries.filter { isDownloadable(it) } else allBooksRawEntries

        val bestByKey = LinkedHashMap<String, CatalogEntry>()
        for (entry in raw) {
            val key = dedupeKey(entry)
            val existing = bestByKey[key]
            if (existing == null || compareEntryQuality(entry, existing, preferred) < 0) {
                bestByKey[key] = entry
            }
        }

        val merged = if (isSearch) {
            bestByKey.values.sortedWith(
                compareBy<CatalogEntry> { titleRelevance(it.title, query) }
                    .thenBy { downloadTier(it, preferred) }
                    .thenBy { bestFormatRank(it, preferred) }
                    .thenBy { if (!it.coverUrl.isNullOrBlank()) 0 else 1 },
            )
        } else {
            interleaveBySource(bestByKey.values.toList())
        }

        val feed = CatalogFeed(
            sourceId = ALL_BOOKS_ID,
            title = if (isSearch) "Results for \"$query\"" else "Featured Books",
            selfUrl = ALL_BOOKS_ID,
            entries = merged,
        )
        _uiState.update { it.copy(currentFeed = feed) }
        recomputeMatches()
        return merged.size
    }

    private fun interleaveBySource(entries: List<CatalogEntry>): List<CatalogEntry> {
        val buckets = entries.groupBy { it.sourceId }.values.map { it.toMutableList() }
        val result = ArrayList<CatalogEntry>(entries.size)
        var added = true
        while (added) {
            added = false
            for (b in buckets) {
                if (b.isNotEmpty()) {
                    result += b.removeAt(0)
                    added = true
                }
            }
        }
        return result
    }

    private fun isDownloadable(entry: CatalogEntry): Boolean {
        if (entry.isBorrowOnly) return false
        return entry.acquisitionLinks.any { !it.isBorrowOrWeb } || entry.isLazyMetadata
    }

    private fun dedupeKey(e: CatalogEntry): String {
        val t = e.title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val a = e.authors.firstOrNull().orEmpty().lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        return if (t.isBlank()) "${e.sourceId}:${e.id}" else "$t|$a"
    }

    private fun downloadTier(entry: CatalogEntry, preferred: CatalogFormat): Int = when {
        entry.preferredAcquisition(preferred)?.format == preferred -> 0
        entry.acquisitionLinks.any { !it.isBorrowOrWeb } -> 1
        entry.isLazyMetadata && !entry.isBorrowOnly -> 2
        else -> 3
    }

    private fun bestFormatRank(entry: CatalogEntry, preferred: CatalogFormat): Int {
        val direct = entry.acquisitionLinks.filterNot { it.isBorrowOrWeb }
        if (direct.isEmpty()) return 99
        if (direct.any { it.format == preferred }) return -1
        return direct.minOfOrNull { it.format.rank } ?: 99
    }

    private fun compareEntryQuality(a: CatalogEntry, b: CatalogEntry, preferred: CatalogFormat): Int {
        val t = downloadTier(a, preferred).compareTo(downloadTier(b, preferred))
        if (t != 0) return t
        val f = bestFormatRank(a, preferred).compareTo(bestFormatRank(b, preferred))
        if (f != 0) return f
        val ac = if (!a.coverUrl.isNullOrBlank()) 0 else 1
        val bc = if (!b.coverUrl.isNullOrBlank()) 0 else 1
        return ac.compareTo(bc)
    }

    private fun titleRelevance(title: String, query: String): Int {
        val t = title.lowercase().trim()
        val q = query.lowercase().trim()
        if (q.isEmpty()) return 0
        if (t == q) return 0
        if (t.startsWith(q)) return 1
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isNotEmpty() && words.all { it in t }) return 2
        return 3
    }

    private fun startFeedLoad(cfg: CatalogSourceConfig, url: String, isSearch: Boolean, forceRefresh: Boolean) {
        loadJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null, needsLoginPrompt = false) }
        loadJob = viewModelScope.launch { repository.loadFeed(cfg, url, isSearch, forceRefresh).collect { handleFeedResult(it) } }
    }

    private fun handleFeedResult(result: CatalogFeedResult) = when (result) {
        is CatalogFeedResult.Loaded -> {
            if (!result.feed.searchUrl.isNullOrBlank()) lastSearchTemplateUrl = result.feed.searchUrl
            _uiState.update { it.copy(currentFeed = result.feed, isLoading = false, errorMessage = null, needsLoginPrompt = false) }
            recomputeMatches()
        }
        is CatalogFeedResult.Failed -> _uiState.update {
            it.copy(isLoading = false, errorMessage = result.message, needsLoginPrompt = result.needsLogin)
        }
    }

    private fun catalogFor(entry: CatalogEntry): CatalogSourceConfig? =
        repository.store.catalogById(entry.sourceId) ?: _uiState.value.selectedCatalog

    fun onDownloadTapped(entry: CatalogEntry, onOpenWebUrl: (String) -> Unit) {
        val cfg = catalogFor(entry) ?: return
        if (entry.isBorrowOnly) {
            entry.webFallbackUrl()?.let(onOpenWebUrl)
            return
        }
        if (entry.isLazyMetadata) {
            resolveAndDownload(cfg, entry, true, onOpenWebUrl)
            return
        }
        val link = entry.preferredAcquisition(repository.store.preferredFormatFor(cfg.id))
        if (link == null) {
            entry.webFallbackUrl()?.let(onOpenWebUrl) ?: _uiState.update {
                it.copy(statusMessage = "No downloadable file found for \"${entry.title}\".")
            }
            return
        }
        startDownload(cfg, entry, link)
    }

    fun onFormatsTapped(entry: CatalogEntry, onOpenWebUrl: (String) -> Unit) {
        val cfg = catalogFor(entry) ?: return
        if (entry.isLazyMetadata) {
            resolveAndDownload(cfg, entry, true, onOpenWebUrl)
            return
        }
        if (entry.acquisitionLinks.none { !it.isBorrowOrWeb }) {
            entry.webFallbackUrl()?.let(onOpenWebUrl)
            return
        }
        _uiState.update { it.copy(formatPickerEntry = entry) }
    }

    fun dismissFormatPicker() = _uiState.update { it.copy(formatPickerEntry = null) }

    fun downloadChosenFormat(entry: CatalogEntry, link: AcquisitionLink) {
        val cfg = catalogFor(entry) ?: return
        _uiState.update { it.copy(formatPickerEntry = null) }
        startDownload(cfg, entry, link)
    }

    fun cancelDownload(entryId: String) {
        downloadJobs.remove(entryId)?.cancel()
        activeDownloads.update { it - entryId }
    }

    private fun resolveAndDownload(cfg: CatalogSourceConfig, entry: CatalogEntry, pickIfMulti: Boolean, onOpenWebUrl: (String) -> Unit) {
        if (_uiState.value.resolvingEntryId == entry.id) return
        viewModelScope.launch {
            _uiState.update { it.copy(resolvingEntryId = entry.id, statusMessage = null) }
            try {
                val resolved = repository.resolveEntryForDownload(cfg, entry)
                allBooksRawEntries = allBooksRawEntries.map {
                    if (it.id == resolved.id && it.sourceId == resolved.sourceId) resolved else it
                }
                _uiState.update { st ->
                    st.copy(currentFeed = st.currentFeed?.let { replaceEntry(it, resolved) }, resolvingEntryId = null)
                }
                val direct = resolved.acquisitionLinks.filterNot { it.isBorrowOrWeb }
                when {
                    direct.isEmpty() -> {
                        _uiState.update {
                            it.copy(
                                statusMessage = if (cfg.kind == CatalogKind.INTERNET_ARCHIVE) {
                                    "Borrow / web-only on Internet Archive."
                                } else {
                                    "No free downloadable copy found — opening web page."
                                },
                            )
                        }
                        resolved.webFallbackUrl()?.let(onOpenWebUrl)
                    }
                    pickIfMulti && direct.size > 1 -> _uiState.update { it.copy(formatPickerEntry = resolved) }
                    else -> startDownload(
                        cfg,
                        resolved,
                        resolved.preferredAcquisition(repository.store.preferredFormatFor(cfg.id)) ?: direct.first(),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(resolvingEntryId = null, statusMessage = e.message ?: "Failed to load download files.") }
            }
        }
    }

    private fun startDownload(cfg: CatalogSourceConfig, entry: CatalogEntry, link: AcquisitionLink) {
        if (downloadJobs.containsKey(entry.id)) return
        activeDownloads.update { it + (entry.id to 0f) }
        downloadJobs[entry.id] = viewModelScope.launch {
            try {
                val dl = downloadManager.download(cfg, entry, link) { p ->
                    activeDownloads.update { m -> if (entry.id in m) m + (entry.id to p) else m }
                }
                val imp = importFile(dl)
                if (imp.isSuccess) {
                    _uiState.update { it.copy(statusMessage = "Added \"${entry.title}\" to Library.") }
                } else {
                    dl.file.delete()
                    _uiState.update { it.copy(statusMessage = imp.exceptionOrNull()?.message ?: "Could not import downloaded book.") }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(statusMessage = e.message ?: "Download failed.") }
            } finally {
                downloadJobs.remove(entry.id)
                activeDownloads.update { it - entry.id }
            }
        }
    }

    private fun recomputeMatches() {
        val feed = _uiState.value.currentFeed ?: return
        val owned = ownedBooks.value
        val active = activeDownloads.value
        val map = mutableMapOf<String, LibraryMatchState>()
        for (e in feed.entries + feed.groups.flatMap { it.entries }) {
            val pct = active[e.id]
            map[e.id] = if (pct != null) {
                LibraryMatchState.Downloading(pct)
            } else {
                LibraryMatcher.match(e, owned) ?: LibraryMatchState.NotOwned
            }
        }
        _uiState.update { it.copy(matchStates = map) }
    }

    private fun replaceEntry(feed: CatalogFeed, updated: CatalogEntry): CatalogFeed = feed.copy(
        entries = feed.entries.map { if (it.id == updated.id && it.sourceId == updated.sourceId) updated else it },
        groups = feed.groups.map { g ->
            g.copy(entries = g.entries.map { if (it.id == updated.id && it.sourceId == updated.sourceId) updated else it })
        },
    )

    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    private val _webDownloadStatus = MutableStateFlow<com.citigen.reader.ui.WebDownloadStatus?>(null)
    val webDownloadStatus: kotlinx.coroutines.flow.StateFlow<com.citigen.reader.ui.WebDownloadStatus?>
        get() = _webDownloadStatus

    fun clearWebDownloadStatus() { _webDownloadStatus.value = null }

    fun reportWebDownloadError(message: String) {
        _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Error(message)
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun downloadWebUrl(
        appContext: android.content.Context, url: String, userAgent: String,
        contentDisposition: String?, mimeType: String?, cookies: String?, referer: String?,
    ) {
        viewModelScope.launch {
            try {
                val payload = com.citigen.reader.ui.WebViewDownloadManager.downloadHttpFile(
                    appContext, url, userAgent, contentDisposition, mimeType, cookies, referer,
                ) { label, progress ->
                    _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Downloading(label, progress)
                }
                importOrSaveWebPayload(appContext, payload)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                reportWebDownloadError(e.message ?: "Download failed.")
            }
        }
    }

    fun downloadWebDataUrl(
        appContext: android.content.Context, dataUrl: String,
        suggestedName: String?, mimeType: String?, sourceUrl: String,
    ) {
        viewModelScope.launch {
            try {
                _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Downloading(suggestedName?.ifBlank { "file" } ?: "file", null)
                val payload = com.citigen.reader.ui.WebViewDownloadManager.saveDataUrlToFile(appContext, dataUrl, suggestedName, mimeType, sourceUrl)
                importOrSaveWebPayload(appContext, payload)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                reportWebDownloadError(e.message ?: "Download failed.")
            }
        }
    }

    private suspend fun importOrSaveWebPayload(appContext: android.content.Context, payload: com.citigen.reader.ui.WebDownloadedPayload) {
        if (payload.isSupportedBook) {
            val format = CatalogFormat.fromMimeOrUrl(payload.mimeType, payload.displayName)
            val entry = CatalogEntry(id = "web:${payload.finalUrl.hashCode()}:${System.currentTimeMillis()}", sourceId = "web_browser", title = payload.displayTitle, detailUrl = payload.finalUrl)
            val imp = importFile(DownloadedBookFile(payload.file, format, entry, payload.finalUrl))
            if (imp.isSuccess) {
                val msg = "Added \"${payload.displayTitle}\" to Library."
                _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Success(msg)
                _uiState.update { it.copy(statusMessage = msg) }
                return
            }
            val saved = runCatching { com.citigen.reader.ui.WebViewDownloadManager.copyToPublicDownloads(appContext, payload.file, payload.displayName, payload.mimeType) }.getOrNull()
            payload.file.delete()
            if (saved != null) {
                val msg = "Saved \"$saved\" to Downloads."
                _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Success(msg)
                _uiState.update { it.copy(statusMessage = msg) }
            } else {
                reportWebDownloadError(imp.exceptionOrNull()?.message ?: "Could not import downloaded book.")
            }
        } else {
            val saved = com.citigen.reader.ui.WebViewDownloadManager.copyToPublicDownloads(appContext, payload.file, payload.displayName, payload.mimeType)
            payload.file.delete()
            val msg = "Saved \"$saved\" to Downloads."
            _webDownloadStatus.value = com.citigen.reader.ui.WebDownloadStatus.Success(msg)
            _uiState.update { it.copy(statusMessage = msg) }
        }
    }
    fun openSettings() = _uiState.update { it.copy(showSettingsDialog = true) }
    fun closeSettings() = _uiState.update { it.copy(showSettingsDialog = false) }
    fun openAddCatalog() = _uiState.update { it.copy(showAddCatalogDialog = true) }
    fun closeAddCatalog() = _uiState.update { it.copy(showAddCatalogDialog = false) }
    fun openAuthEditor(c: CatalogSourceConfig) = _uiState.update { it.copy(editingAuthCatalog = c) }
    fun closeAuthEditor() = _uiState.update { it.copy(editingAuthCatalog = null) }

    fun setGlobalFormat(f: CatalogFormat) {
        repository.store.setGlobalPreferredFormat(f)
        refreshStoreMeta()
        if (_uiState.value.isAllBooksMode && allBooksRawEntries.isNotEmpty()) {
            publishAllBooksFeed(_uiState.value.searchQuery.trim(), isSearch = _uiState.value.isSearchMode)
        }
    }

    fun setCatalogEnabled(id: String, on: Boolean) {
        repository.store.setEnabled(id, on)
        refreshStoreMeta()
    }

    fun saveCredentials(sourceId: String, username: String, password: String, bearerToken: String) {
        val creds = CatalogAuthCredentials(username.trim(), password, bearerToken.trim())
        repository.store.setCredentials(sourceId, creds.takeIf { it.isConfigured() })
        _uiState.update { it.copy(editingAuthCatalog = null, statusMessage = "Catalog login updated.") }
        refreshStoreMeta()
        if (_uiState.value.selectedCatalogId == sourceId || _uiState.value.isAllBooksMode) refresh()
    }

    fun addCustomCatalog(name: String, url: String, username: String, password: String) {
        if (!url.trim().startsWith("http://") && !url.trim().startsWith("https://")) {
            _uiState.update { it.copy(statusMessage = "Catalog URL must start with http:// or https://") }
            return
        }
        val creds = if (username.isNotBlank()) CatalogAuthCredentials(username.trim(), password) else null
        val created = repository.store.addCustomCatalog(
            name,
            url,
            if (creds != null) CatalogAuthType.BASIC else CatalogAuthType.NONE,
            creds,
        )
        _uiState.update { it.copy(showAddCatalogDialog = false, statusMessage = "Added \"${created.name}\".") }
        refreshStoreMeta()
        selectCatalog(created.id)
    }

    fun removeCustomCatalog(id: String) {
        repository.store.removeCustomCatalog(id)
        refreshStoreMeta()
    }

    fun clearFeedCache() {
        viewModelScope.launch {
            repository.feedCache.clear()
            _uiState.update { it.copy(statusMessage = "Offline catalog cache cleared.") }
        }
    }

    private fun refreshStoreMeta() {
        val list = repository.store.catalogs.value
        _uiState.update {
            it.copy(
                catalogs = list,
                disabledIds = list.filterNot { c -> repository.store.isEnabled(c.id) }.map { c -> c.id }.toSet(),
                configuredAuthIds = list.filter { c -> repository.store.credentialsFor(c.id) != null }.map { c -> c.id }.toSet(),
                globalPreferredFormat = repository.store.globalPreferredFormat,
            )
        }
    }
}
