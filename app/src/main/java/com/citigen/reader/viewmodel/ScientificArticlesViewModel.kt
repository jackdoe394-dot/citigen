package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.research.ResearchDirectoryData
import com.citigen.reader.data.research.ResearchFilterStore
import com.citigen.reader.data.research.ResearchResource
import com.citigen.reader.data.scientific.ExtractedWebArticle
import com.citigen.reader.data.scientific.PaperLibraryImporter
import com.citigen.reader.data.scientific.ScientificArticle
import com.citigen.reader.data.scientific.ScientificArticleDeduper
import com.citigen.reader.data.scientific.ScientificArticlesRepository
import com.citigen.reader.data.scientific.ScientificSearchKeys
import com.citigen.reader.data.scientific.ScientificSearchType
import com.citigen.reader.data.scientific.FeedMode
import com.citigen.reader.data.scientific.PublicationWindow
import com.citigen.reader.data.scientific.ScientificSource
import com.citigen.reader.data.scientific.ScientificSubjectRouter
import com.citigen.reader.data.scientific.PresetSubFilter
import com.citigen.reader.data.scientific.ScienceTaxonomyNode
import com.citigen.reader.data.scientific.SubjectPreset
import com.citigen.reader.data.scientific.SnowballResult
import com.citigen.reader.data.scientific.WebArticleExtractor
import com.citigen.reader.data.scientific.WebArticlePdfRenderer
import com.citigen.reader.data.scientific.WebSearchBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ScientificArticlesUiState(
    val query: String = "",
    val source: ScientificSource = ScientificSource.ALL,
    val searchType: ScientificSearchType = ScientificSearchType.ALL,
    val openAlexApiKey: String = "",
    val europeanaApiKey: String = "",
    val semanticScholarApiKey: String = "",
    val coreApiKey: String = "",
    val dplaApiKey: String = "",
    val nasaAdsToken: String = "",
    val smithsonianApiKey: String = "",
    val troveApiKey: String = "",
    val scopusApiKey: String = "",
    val lensApiToken: String = "",
    val webSearchApiKey: String = "",
    val webSearchEndpoint: String = "",
    val crawl4aiEndpoint: String = "",
    val crawl4aiApiToken: String = "",
    val curatedOnly: Boolean = false,
    val selectedSources: List<ScientificSource> = emptyList(),
    val selectedWebResources: List<ResearchResource> = emptyList(),
    val webResourceCount: Int = 0,
    val webBridgeActive: Boolean = false,
    val totalSources: Int = 0,
    val completedSources: Int = 0,
    val activeFilterCount: Int = 0,
    val results: List<ScientificArticle> = emptyList(),
    val downloadedIds: Set<String> = emptySet(),
    val isSearching: Boolean = false,
    val downloadingId: String? = null,
    val downloadProgress: Float = 0f,
    val cleanReaderArticle: ScientificArticle? = null,
    val extractedArticle: ExtractedWebArticle? = null,
    val isExtractingClean: Boolean = false,
    val isSnowballing: Boolean = false,
    val snowballResult: SnowballResult? = null,
    val message: String? = null,
    /** Shows only results whose PDF is already saved on the phone. */
    val downloadedOnly: Boolean = false,
    val subjectPreset: SubjectPreset = SubjectPreset.GENERAL,
    val publicationWindow: PublicationWindow = PublicationWindow.AnyTime,
    val pdfOnly: Boolean = false,
    val expandPresetSources: Boolean = false,
    val feedMode: FeedMode = FeedMode.BEST_MATCH,
    val activeRouteNote: String? = null,
    val subFilter: PresetSubFilter? = null,
    val taxonomyNode: ScienceTaxonomyNode? = null,
    val currentPage: Int = 1,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
) {
    /** True when the search covers the databases chosen in the research filters. */
    val searchingSelectedDatabases: Boolean
        get() = source == ScientificSource.ALL
}

/**
 * Where the result list was left: index and pixel offset, plus the id of the
 * article at that index so a re-ranked list can still find the same row.
 */
data class SavedListPosition(
    val index: Int = 0,
    val offset: Int = 0,
    val articleId: String? = null,
)

class ScientificArticlesViewModel(
    private val repository: ScientificArticlesRepository,
    private val importer: PaperLibraryImporter,
    private val settingsRepository: SettingsRepository,
    private val filterStore: ResearchFilterStore,
    initialQuery: String = "",
    initialSource: ScientificSource = ScientificSource.ALL,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ScientificArticlesUiState(
            query = initialQuery,
            source = initialSource,
            openAlexApiKey = settingsRepository.settings.value.scientific.openAlexApiKey,
            europeanaApiKey = settingsRepository.settings.value.scientific.europeanaApiKey,
            semanticScholarApiKey = settingsRepository.settings.value.scientific.semanticScholarApiKey,
            coreApiKey = settingsRepository.settings.value.scientific.coreApiKey,
            dplaApiKey = settingsRepository.settings.value.scientific.dplaApiKey,
            nasaAdsToken = settingsRepository.settings.value.scientific.nasaAdsToken,
            smithsonianApiKey = settingsRepository.settings.value.art.smithsonianApiKey,
            troveApiKey = settingsRepository.settings.value.scientific.troveApiKey,
            scopusApiKey = settingsRepository.settings.value.scientific.scopusApiKey,
            lensApiToken = settingsRepository.settings.value.scientific.lensApiToken,
            webSearchApiKey = settingsRepository.settings.value.scientific.webSearchApiKey,
            webSearchEndpoint = settingsRepository.settings.value.scientific.webSearchEndpoint,
            crawl4aiEndpoint = settingsRepository.settings.value.scientific.crawl4aiEndpoint,
            crawl4aiApiToken = settingsRepository.settings.value.scientific.crawl4aiApiToken,
            curatedOnly = settingsRepository.settings.value.scientific.curatedOnly,
        ),
    )
    val uiState: StateFlow<ScientificArticlesUiState> = _uiState.asStateFlow()

    private val _openBookEvents = MutableSharedFlow<String>()
    val openBookEvents: SharedFlow<String> = _openBookEvents.asSharedFlow()

    private var searchJob: Job? = null
    private var searchGeneration = 0

    // The route's LaunchedEffect runs again whenever the reader returns, so the
    // initial query must only be searched once per ViewModel.
    private var initialSearchHandled = false

    // Scroll position of the result list, kept in the ViewModel because the
    // screen's composition (and its LazyListState) is recreated on return.
    // The article id lets the position survive a re-ranking of the list.
    private var savedListIndex = 0
    private var savedListOffset = 0
    private var savedListArticleId: String? = null

    init {
        val scientific = settingsRepository.settings.value.scientific
        WebSearchBridge.configure(scientific.webSearchEndpoint, scientific.webSearchApiKey)
        refreshSelection()
        viewModelScope.launch {
            filterStore.selection.collect { refreshSelection() }
        }
    }

    fun setQuery(value: String) {
        _uiState.update { it.copy(query = value, message = null) }
    }

    fun setSource(value: ScientificSource) {
        _uiState.update { it.copy(source = value, message = null) }
    }

    fun setSearchType(value: ScientificSearchType) {
        _uiState.update { it.copy(searchType = value, message = null) }
    }

    fun setOpenAlexApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(openAlexApiKey = key) }
        _uiState.update { it.copy(openAlexApiKey = key, message = null) }
    }

    fun setEuropeanaApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(europeanaApiKey = key) }
        _uiState.update { it.copy(europeanaApiKey = key, message = null) }
    }

    fun setSemanticScholarApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(semanticScholarApiKey = key) }
        _uiState.update { it.copy(semanticScholarApiKey = key, message = null) }
    }

    fun setCoreApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(coreApiKey = key) }
        _uiState.update { it.copy(coreApiKey = key, message = null) }
    }

    fun setDplaApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(dplaApiKey = key) }
        _uiState.update { it.copy(dplaApiKey = key, message = null) }
    }

    fun setNasaAdsToken(value: String) {
        val token = value.trim()
        settingsRepository.updateScientific { it.copy(nasaAdsToken = token) }
        _uiState.update { it.copy(nasaAdsToken = token, message = null) }
    }

    fun setSmithsonianApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateArt { it.copy(smithsonianApiKey = key) }
        _uiState.update { it.copy(smithsonianApiKey = key, message = null) }
    }

    fun setTroveApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(troveApiKey = key) }
        _uiState.update { it.copy(troveApiKey = key, message = null) }
    }

    fun setScopusApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(scopusApiKey = key) }
        _uiState.update { it.copy(scopusApiKey = key, message = null) }
    }

    fun setLensApiToken(value: String) {
        val token = value.trim()
        settingsRepository.updateScientific { it.copy(lensApiToken = token) }
        _uiState.update { it.copy(lensApiToken = token, message = null) }
    }

    fun setWebSearchApiKey(value: String) {
        val key = value.trim()
        settingsRepository.updateScientific { it.copy(webSearchApiKey = key) }
        WebSearchBridge.configure(_uiState.value.webSearchEndpoint, key)
        _uiState.update {
            it.copy(webSearchApiKey = key, webBridgeActive = WebSearchBridge.isConfigured, message = null)
        }
    }

    fun setWebSearchEndpoint(value: String) {
        val endpoint = value.trim()
        settingsRepository.updateScientific { it.copy(webSearchEndpoint = endpoint) }
        WebSearchBridge.configure(endpoint, _uiState.value.webSearchApiKey)
        _uiState.update {
            it.copy(webSearchEndpoint = endpoint, webBridgeActive = WebSearchBridge.isConfigured, message = null)
        }
    }

    fun setCrawl4AiEndpoint(value: String) {
        val endpoint = value.trim()
        settingsRepository.updateScientific { it.copy(crawl4aiEndpoint = endpoint) }
        _uiState.update { it.copy(crawl4aiEndpoint = endpoint, message = null) }
    }

    fun setCrawl4AiApiToken(value: String) {
        val token = value.trim()
        settingsRepository.updateScientific { it.copy(crawl4aiApiToken = token) }
        _uiState.update { it.copy(crawl4aiApiToken = token, message = null) }
    }

    fun setCuratedOnly(value: Boolean) {
        settingsRepository.updateScientific { it.copy(curatedOnly = value) }
        _uiState.update { it.copy(curatedOnly = value, message = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    /** True when the paper's PDF is already stored on the phone. */
    fun isDownloaded(articleId: String): Boolean = repository.isDownloaded(articleId)

    fun setDownloadedOnly(value: Boolean) {
        _uiState.update { it.copy(downloadedOnly = value) }
    }

    fun setSubjectPreset(preset: SubjectPreset) {
        _uiState.update { it.copy(subjectPreset = preset, subFilter = null, taxonomyNode = null, source = ScientificSource.ALL, feedMode = FeedMode.BEST_MATCH, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun setSubFilter(sub: PresetSubFilter?) {
        _uiState.update { it.copy(subFilter = sub, taxonomyNode = null, source = ScientificSource.ALL, feedMode = FeedMode.BEST_MATCH, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun setTaxonomyNode(node: ScienceTaxonomyNode?) {
        _uiState.update { it.copy(taxonomyNode = node, subFilter = null, subjectPreset = node?.preset ?: it.subjectPreset, source = ScientificSource.ALL, feedMode = FeedMode.BEST_MATCH, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun setPublicationWindow(window: PublicationWindow) {
        _uiState.update { it.copy(publicationWindow = window, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun setPdfOnly(value: Boolean) {
        _uiState.update { it.copy(pdfOnly = value, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun setExpandPresetSources(value: Boolean) {
        _uiState.update { it.copy(expandPresetSources = value, message = null) }
        if (_uiState.value.query.isNotBlank()) search()
    }

    fun loadTrending(mode: FeedMode = FeedMode.HOT) {
        searchJob?.cancel()
        val gen = ++searchGeneration
        _uiState.update {
            it.copy(isSearching = true, feedMode = mode, results = emptyList(), message = null, activeRouteNote = "HF Daily Papers · ${mode.displayName}")
        }
        searchJob = viewModelScope.launch {
            repository.fetchTrendingPapers(feedMode = mode).fold(
                onSuccess = { list ->
                    if (gen != searchGeneration) return@launch
                    val filtered = if (_uiState.value.pdfOnly) list.filter { !it.pdfUrl.isNullOrBlank() } else list
                    val dl = withContext(Dispatchers.IO) { filtered.map { it.id }.filter(repository::isDownloaded).toSet() }
                    _uiState.update { it.copy(isSearching = false, results = filtered, downloadedIds = dl, message = if (filtered.isEmpty()) "No trending papers returned right now." else null) }
                },
                onFailure = { err ->
                    if (gen != searchGeneration) return@launch
                    _uiState.update { it.copy(isSearching = false, message = err.message ?: "Trending feed failed") }
                },
            )
        }
    }

    /** Runs the route's initial query once; returning from a reader is a no-op. */
    fun autoSearchOnce() {
        if (initialSearchHandled) return
        initialSearchHandled = true
        search()
    }

    fun rememberListPosition(index: Int, offset: Int, articleId: String?) {
        savedListIndex = index
        savedListOffset = offset
        savedListArticleId = articleId
    }

    fun savedListPosition(): SavedListPosition =
        SavedListPosition(savedListIndex, savedListOffset, savedListArticleId)

    fun loadMore() {
        val st = _uiState.value; val q = st.query.trim()
        if (q.isEmpty() || st.isSearching || st.isLoadingMore || !st.canLoadMore) return
        val nextPage = st.currentPage + 1; val gen = searchGeneration
        val feed = if (st.feedMode == FeedMode.HOT || st.feedMode == FeedMode.POPULAR) FeedMode.BEST_MATCH else st.feedMode
        val useSmart = st.source == ScientificSource.ALL && st.activeFilterCount == 0
        val keys = ScientificSearchKeys(st.openAlexApiKey, st.europeanaApiKey, st.semanticScholarApiKey, st.coreApiKey, st.dplaApiKey, st.nasaAdsToken, st.smithsonianApiKey, st.troveApiKey, st.scopusApiKey, st.lensApiToken, st.webSearchApiKey, st.webSearchEndpoint, st.crawl4aiEndpoint, st.crawl4aiApiToken)
        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            val res = if (useSmart) {
                repository.searchSmart(query = q, preset = st.subjectPreset, window = st.publicationWindow, feedMode = feed, pdfOnly = st.pdfOnly, expandAll = st.expandPresetSources, searchType = st.searchType, perSourceLimit = 8, keys = keys, curatedOnly = st.curatedOnly, page = nextPage, subFilter = st.subFilter, taxonomyNode = st.taxonomyNode)
            } else {
                val srcs = if (st.source != ScientificSource.ALL) listOf(st.source) else st.selectedSources.ifEmpty { repository.defaultSources() }
                repository.searchSelected(query = q, sources = srcs, searchType = st.searchType, perSourceLimit = 6, keys = keys, curatedOnly = st.curatedOnly, window = st.publicationWindow, feedMode = feed, pdfOnly = st.pdfOnly, preset = st.subjectPreset, page = nextPage, subFilter = st.subFilter, taxonomyNode = st.taxonomyNode)
            }
            if (gen != searchGeneration) return@launch
            res.fold(onSuccess = { more ->
                val merged = ScientificArticleDeduper.dedupe(_uiState.value.results + more, query = q, window = st.publicationWindow, pdfOnly = st.pdfOnly, feedMode = feed)
                val dl = withContext(Dispatchers.IO) { merged.map { it.id }.filter(repository::isDownloaded).toSet() }
                _uiState.update { it.copy(results = merged, downloadedIds = dl, currentPage = nextPage, isLoadingMore = false, canLoadMore = merged.size > it.results.size) }
            }, onFailure = { _uiState.update { it.copy(isLoadingMore = false) } })
        }
    }

    fun search() {
        val state = _uiState.value
        val query = state.query.trim()
        if (query.isEmpty()) {
            _uiState.update { it.copy(message = "Type a subject, author, title or archive first.") }
            return
        }
        // Keyed sources are never blocked: without a key their adapter simply
        // returns nothing and the web fallback shows the public database pages,
        // so every implemented source can still contribute results.

        // A fresh search starts at the top; only returning from a reader keeps
        // the previous position.
        savedListIndex = 0
        savedListOffset = 0
        savedListArticleId = null

        searchJob?.cancel()
        val generation = ++searchGeneration
        val activeFeed = if (state.feedMode == FeedMode.HOT || state.feedMode == FeedMode.POPULAR) FeedMode.BEST_MATCH else state.feedMode
        val useSmart = state.source == ScientificSource.ALL && state.activeFilterCount == 0
        val explicit = when {
            state.source != ScientificSource.ALL -> listOf(state.source)
            state.activeFilterCount > 0 -> state.selectedSources.ifEmpty { repository.defaultSources() }
            else -> null
        }
        val plan = ScientificSubjectRouter.resolvePlan(query, state.subjectPreset, state.publicationWindow, state.expandPresetSources, explicit, state.subFilter, state.taxonomyNode)
        val selected = plan.apiSources.ifEmpty { explicit ?: repository.defaultSources() }
        val routeNote = buildString {
            when {
                plan.directIdentifier != null -> append("Direct ID · ${selected.size} APIs")
                state.source != ScientificSource.ALL -> append(state.source.displayName)
                useSmart -> append("${state.taxonomyNode?.name ?: state.subFilter?.label ?: state.subjectPreset.shortLabel} · ${selected.size} APIs")
                else -> append("Custom filters · ${selected.size} APIs")
            }
            if (state.publicationWindow.isActive) append(" · ${state.publicationWindow.label()}")
            if (plan.skippedTimeless.isNotEmpty()) append(" · ${plan.skippedTimeless.size} timeless skipped")
            if (plan.skippedPaused.isNotEmpty()) append(" · ${plan.skippedPaused.size} cooling down")
        }
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearching = true,
                    feedMode = activeFeed,
                    activeRouteNote = routeNote,
                    message = null,
                    results = emptyList(),
                    totalSources = selected.size,
                    completedSources = 0, currentPage = 1, isLoadingMore = false, canLoadMore = false,
                )
            }

            val keys = ScientificSearchKeys(
                openAlexApiKey = state.openAlexApiKey,
                europeanaApiKey = state.europeanaApiKey,
                semanticScholarApiKey = state.semanticScholarApiKey,
                coreApiKey = state.coreApiKey,
                dplaApiKey = state.dplaApiKey,
                nasaAdsToken = state.nasaAdsToken,
                smithsonianApiKey = state.smithsonianApiKey,
                troveApiKey = state.troveApiKey,
                scopusApiKey = state.scopusApiKey,
                lensApiToken = state.lensApiToken,
                webSearchApiKey = state.webSearchApiKey,
                webSearchEndpoint = state.webSearchEndpoint,
                crawl4aiEndpoint = state.crawl4aiEndpoint,
                crawl4aiApiToken = state.crawl4aiApiToken,
            )

            val accumulated =
                java.util.concurrent.ConcurrentHashMap<String, List<ScientificArticle>>()

            fun publishPartial(bucketKey: String, list: List<ScientificArticle>) {
                if (generation != searchGeneration) return
                accumulated[bucketKey] = list
                val merged = ScientificArticleDeduper.dedupe(
                    accumulated.values.flatten(),
                    query = query,
                    window = state.publicationWindow,
                    pdfOnly = state.pdfOnly,
                    feedMode = activeFeed,
                )
                _uiState.update {
                    it.copy(
                        results = merged,
                        completedSources = accumulated.keys.count { key ->
                            key.startsWith("api:")
                        },
                        isSearching = true,
                    )
                }
            }

            val outcome = if (useSmart) {
                repository.searchSmart(
                    query = query,
                    preset = state.subjectPreset,
                    window = state.publicationWindow,
                    feedMode = activeFeed,
                    pdfOnly = state.pdfOnly,
                    expandAll = state.expandPresetSources,
                    searchType = state.searchType,
                    perSourceLimit = 8,
                    keys = keys,
                    curatedOnly = state.curatedOnly,
                    allDirectoryResources = ResearchDirectoryData.resources, page = 1, subFilter = state.subFilter, taxonomyNode = state.taxonomyNode,
                    onWebPartial = { resource, list -> publishPartial("web:${resource.id}", list) },
                    onPartial = { source, list -> publishPartial("api:${source.name}", list) },
                )
            } else if (state.source == ScientificSource.ALL) {
                repository.searchSelected(
                    query = query,
                    sources = selected,
                    searchType = state.searchType,
                    perSourceLimit = 6,
                    keys = keys,
                    curatedOnly = state.curatedOnly,
                    webResources = state.selectedWebResources,
                    fallbackResources = ResearchDirectoryData.resources,
                    onWebPartial = { resource, list -> publishPartial("web:${resource.id}", list) },
                    onPartial = { source, list -> publishPartial("api:${source.name}", list) },
                    window = state.publicationWindow,
                    feedMode = activeFeed,
                    pdfOnly = state.pdfOnly,
                    preset = state.subjectPreset,
                )
            } else {
                // Every source - keyed or keyless - goes through the same
                // pipeline. A missing key no longer blocks the search; the
                // source's directory entry supplies the web fallback.
                repository.searchSelected(
                    query = query,
                    sources = listOf(state.source),
                    searchType = state.searchType,
                    perSourceLimit = 10,
                    keys = keys,
                    curatedOnly = state.curatedOnly,
                    webResources = emptyList(),
                    fallbackResources = ResearchDirectoryData.resources
                        .filter { it.apiSource == state.source },
                    onWebPartial = { resource, list ->
                        publishPartial("web:${resource.id}", list)
                    },
                    onPartial = { source, list ->
                        publishPartial("api:${source.name}", list)
                    },
                    window = state.publicationWindow,
                    feedMode = activeFeed,
                    pdfOnly = state.pdfOnly,
                    preset = state.subjectPreset,
                )
            }
            if (generation != searchGeneration) return@launch

            outcome.fold(
                onSuccess = { results ->
                    val downloaded = withContext(Dispatchers.IO) {
                        results.map { it.id }.filter(repository::isDownloaded).toSet()
                    }
                    _uiState.update {
                        it.copy(
                            isSearching = false, canLoadMore = true,
                            results = results,
                            downloadedIds = downloaded,
                            completedSources = it.totalSources,
                            message = if (results.isEmpty()) {
                                emptyMessage(state)
                            } else {
                                null
                            },
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            message = error.message ?: "Search failed",
                        )
                    }
                },
            )
        }
    }


    private fun emptyMessage(state: ScientificArticlesUiState): String {
        val web = state.webResourceCount
        return when {
            state.source != ScientificSource.ALL ->
                "No result found in ${state.source.displayName}. Try another word or field."
            web > 0 && !state.webBridgeActive && state.selectedSources.isEmpty() ->
                "$web selected websites need the web-search key. The API databases returned nothing."
            web > 0 && !state.webBridgeActive ->
                "No API result. $web selected websites still need the web-search key in the Science settings."
            else ->
                "No open-access result found. Try another word, field or database."
        }
    }

    private fun refreshSelection() {
        val selection = filterStore.selection.value
        val filteredSources = filterStore.selectedApiSources()
        val selected = if (selection.activeCount == 0) {
            repository.defaultSources()
        } else {
            filteredSources
        }
        val webResources = filterStore.selectedWebResources()
        val settings = settingsRepository.settings.value.scientific
        WebSearchBridge.configure(settings.webSearchEndpoint, settings.webSearchApiKey)
        _uiState.update {
            it.copy(
                selectedSources = selected,
                selectedWebResources = webResources,
                webResourceCount = webResources.size,
                webBridgeActive = WebSearchBridge.isConfigured,
                totalSources = if (it.source == ScientificSource.ALL) selected.size else 1,
                activeFilterCount = selection.activeCount,
            )
        }
    }

    fun downloadAndOpen(article: ScientificArticle) {
        if (_uiState.value.downloadingId != null) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    downloadingId = article.id,
                    downloadProgress = 0f,
                    message = null,
                )
            }
            try {
                val pdfFile = if (repository.isDownloaded(article.id)) {
                    repository.getDownloadedPaperFile(article.id)
                } else {
                    repository.downloadPdf(article) { progress ->
                        _uiState.update { it.copy(downloadProgress = progress) }
                    }.getOrElse { error ->
                        _uiState.update {
                            it.copy(message = error.message ?: "Could not download the PDF")
                        }
                        return@launch
                    }
                }
                importer.importArticlePdf(pdfFile, article)
                    .onSuccess { book ->
                        _uiState.update {
                            it.copy(
                                downloadedIds = it.downloadedIds + article.id,
                                downloadProgress = 1f,
                            )
                        }
                        _openBookEvents.emit(book.id)
                    }
                    .onFailure { error ->
                        _uiState.update {
                            it.copy(message = error.message ?: "Could not add the PDF to your library")
                        }
                    }
            } finally {
                _uiState.update { it.copy(downloadingId = null, downloadProgress = 0f) }
            }
        }
    }

    fun openCleanReader(article: ScientificArticle) {
        val url = article.landingUrl ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    cleanReaderArticle = article,
                    extractedArticle = null,
                    isExtractingClean = true,
                    message = null,
                )
            }
            WebArticleExtractor.extract(
                url = url,
                fallbackTitle = article.title,
                crawl4aiEndpoint = _uiState.value.crawl4aiEndpoint,
                crawl4aiApiToken = _uiState.value.crawl4aiApiToken,
            ).fold(
                onSuccess = { extracted ->
                    _uiState.update {
                        it.copy(isExtractingClean = false, extractedArticle = extracted)
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isExtractingClean = false,
                            message = error.message ?: "Could not extract page",
                        )
                    }
                },
            )
        }
    }

    fun closeCleanReader() {
        _uiState.update {
            it.copy(
                cleanReaderArticle = null,
                extractedArticle = null,
                isExtractingClean = false,
            )
        }
    }

    fun saveWebArticleToLibrary(
        article: ScientificArticle,
        extracted: ExtractedWebArticle,
    ) {
        if (_uiState.value.downloadingId != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(downloadingId = article.id, message = null) }
            try {
                val targetFile = repository.getDownloadedPaperFile(article.id)
                val pdfFile = WebArticlePdfRenderer.renderToPdf(extracted, targetFile)
                    .getOrElse { error ->
                        _uiState.update {
                            it.copy(message = error.message ?: "Could not render PDF")
                        }
                        return@launch
                    }
                importer.importArticlePdf(pdfFile, article)
                    .onSuccess { book ->
                        _uiState.update {
                            it.copy(downloadedIds = it.downloadedIds + article.id)
                        }
                        closeCleanReader()
                        _openBookEvents.emit(book.id)
                    }
                    .onFailure { error ->
                        _uiState.update {
                            it.copy(message = error.message ?: "Could not import PDF")
                        }
                    }
            } finally {
                _uiState.update { it.copy(downloadingId = null) }
            }
        }
    }

    fun loadSnowball(article: ScientificArticle) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isSnowballing = true, snowballResult = null, message = null)
            }
            repository.snowball(
                article = article,
                openAlexApiKey = _uiState.value.openAlexApiKey,
            ).fold(
                onSuccess = { result ->
                    _uiState.update {
                        it.copy(isSnowballing = false, snowballResult = result)
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSnowballing = false,
                            message = error.message ?: "Could not load citations",
                        )
                    }
                },
            )
        }
    }

    fun closeSnowball() {
        _uiState.update { it.copy(snowballResult = null, isSnowballing = false) }
    }
}
