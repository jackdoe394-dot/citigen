package com.citigen.reader.news

import java.io.InputStream

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class NewsUiState(
    val newspapers: List<NewspaperFeed> = emptyList(),
    val articles: List<NewsArticleItem> = emptyList(),
    val topics: List<NewsTopicSpec> = NewsTopicSpec.defaultTopics,
    val refreshingTopicIds: Set<String> = emptySet(),
    val selectedTickerTopic: NewsTopicSpec = NewsTopicSpec.allTopic,
    val refreshingAll: Boolean = false,
    val fetchMode: NewsFetchMode = NewsFetchMode.BALANCED,
    val engine: NewsDiscoveryEngine = NewsDiscoveryEngine.FEEDS,
    val searchingEngine: Boolean = false,
    val webSubSummary: String = "",
    val webSubCallback: String = "",
    val backgroundRefresh: Boolean = true,
)

data class ArticleReaderUiState(
    val article: NewsArticleItem? = null,
    val text: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val isFallbackSummary: Boolean = false,
)

class NewsViewModel(
    private val repository: NewspaperRepository,
) : ViewModel() {

    private val _selectedTickerTopic = MutableStateFlow(repository.tickerTopic())
    private val _refreshingAll = MutableStateFlow(false)
    private val _readerState = MutableStateFlow(ArticleReaderUiState())
    private var readerRequestId = 0
    private val _engine = MutableStateFlow(repository.discoveryEngine())
    private val _searchingEngine = MutableStateFlow(false)
    val archiveArticles: StateFlow<List<NewsArticleItem>> = repository.archiveArticles
    private val _onlineArchiveResults = MutableStateFlow<List<NewsArticleItem>>(emptyList())
    val onlineArchiveResults: StateFlow<List<NewsArticleItem>> = _onlineArchiveResults.asStateFlow()
    private val _searchingOnlineArchive = MutableStateFlow(false)
    val searchingOnlineArchive: StateFlow<Boolean> = _searchingOnlineArchive.asStateFlow()
    private val _onlineArchiveQuery = MutableStateFlow("")
    val onlineArchiveQuery: StateFlow<String> = _onlineArchiveQuery.asStateFlow()
    private val _webSubSummary = MutableStateFlow(repository.webSubSummary())
    private val _webSubCallback = MutableStateFlow(repository.webSubCallback())
    private val _backgroundRefresh = MutableStateFlow(repository.isBackgroundRefreshEnabled())

    private val dataState = combine(
        repository.newspapers,
        repository.articles,
        repository.topics,
    ) { feeds, articles, topics -> Triple(feeds, articles, topics) }

    private val refreshState = combine(
        repository.refreshingTopicIds,
        _selectedTickerTopic,
        _refreshingAll,
    ) { refreshingTopicIds, topic, refreshingAll ->
        Triple(refreshingTopicIds, topic, refreshingAll)
    }

    private val engineState = combine(_engine, _searchingEngine) { engine, searching ->
        engine to searching
    }

    private val discoverySettings = combine(
        _webSubSummary,
        _webSubCallback,
        _backgroundRefresh,
    ) { summary, callback, background -> Triple(summary, callback, background) }

    val uiState: StateFlow<NewsUiState> = combine(
        dataState,
        refreshState,
        repository.fetchMode,
        combine(engineState, discoverySettings) { engine, settings -> engine to settings },
    ) { data, refresh, fetchMode, controls ->
        NewsUiState(
            newspapers = data.first,
            articles = data.second,
            topics = data.third,
            refreshingTopicIds = refresh.first,
            selectedTickerTopic = refresh.second,
            refreshingAll = refresh.third,
            fetchMode = fetchMode,
            engine = controls.first.first,
            searchingEngine = controls.first.second,
            webSubSummary = controls.second.first,
            webSubCallback = controls.second.second,
            backgroundRefresh = controls.second.third,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NewsUiState(
            selectedTickerTopic = _selectedTickerTopic.value,
            topics = repository.topics.value,
            fetchMode = repository.fetchMode.value,
            engine = _engine.value,
            webSubSummary = _webSubSummary.value,
            webSubCallback = _webSubCallback.value,
            backgroundRefresh = _backgroundRefresh.value,
        ),
    )

    val readerState: StateFlow<ArticleReaderUiState> = _readerState.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            refreshMissingFeeds()
            repository.webSubSubscriptions.collect {
                _webSubSummary.value = repository.webSubSummary()
            }
        }
    }

    fun refreshMissingFeeds() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val missing = repository.newspapers.value.filter { feed ->
                repository.articles.value.none { it.newspaperId == feed.id } &&
                    now - feed.lastFetchedAt > 15 * 60_000L
            }
            if (missing.isNotEmpty()) {
                repository.refreshArticles(missing)
            }
        }
    }

    fun selectTickerTopic(topic: NewsTopicSpec) {
        repository.setTickerTopic(topic)
        _selectedTickerTopic.value = topic
        requestTopicRefresh(topic)
    }

    fun cycleFetchMode() {
        val next = when (repository.fetchMode.value) {
            NewsFetchMode.BALANCED -> NewsFetchMode.FAST
            NewsFetchMode.FAST -> NewsFetchMode.BETTER
            NewsFetchMode.BETTER -> NewsFetchMode.BALANCED
        }
        repository.setFetchMode(next)
        viewModelScope.launch {
            _messages.emit("Fetch mode: ${next.label}")
        }
    }

    fun setEngine(engine: NewsDiscoveryEngine) {
        repository.setDiscoveryEngine(engine)
        _engine.value = engine
        viewModelScope.launch {
            _messages.emit(
                when (engine) {
                    NewsDiscoveryEngine.FEEDS -> "Showing stories from your feeds"
                    NewsDiscoveryEngine.GDELT -> "GDELT live search selected — type a query and search"
                    NewsDiscoveryEngine.CC_NEWS -> "CC-NEWS historical archive selected — type a query and search"
                },
            )
        }
    }

    fun searchWithEngine(
        query: String,
        region: NewsRegion,
        topic: NewsTopicSpec,
    ) {
        val engine = repository.discoveryEngine()
        if (engine == NewsDiscoveryEngine.FEEDS) {
            viewModelScope.launch { _messages.emit("Choose GDELT or CC-NEWS to search a crawling engine") }
            return
        }
        if (query.isBlank()) {
            viewModelScope.launch { _messages.emit("Enter a search term first") }
            return
        }
        if (_searchingEngine.value) return
        viewModelScope.launch {
            _searchingEngine.value = true
            repository.searchEngine(query, region, topic)
                .onSuccess { count ->
                    _webSubSummary.value = repository.webSubSummary()
                    _messages.emit(
                        if (count > 0) "Added $count ${engine.label} stories to your cached papers"
                        else "No new ${engine.label} stories",
                    )
                }
                .onFailure { error ->
                    _messages.emit(error.message ?: "Search failed")
                }
            _searchingEngine.value = false
        }
    }

    fun clearOnlineArchiveResults() {
        _onlineArchiveResults.value = emptyList()
        _onlineArchiveQuery.value = ""
    }

    fun searchOlderOnline(
        query: String,
        newspaperId: String?,
        region: NewsRegion,
        topic: NewsTopicSpec,
    ) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch { _messages.emit("Enter a search term first") }
            return
        }
        if (_searchingOnlineArchive.value) return
        viewModelScope.launch {
            _searchingOnlineArchive.value = true
            repository.searchOnlineArchive(trimmed, newspaperId, region, topic)
                .onSuccess { results ->
                    _onlineArchiveResults.value = results
                    _onlineArchiveQuery.value = trimmed
                    _messages.emit("Found ${results.size} older articles online (not saved to device)")
                }
                .onFailure { error ->
                    _messages.emit(error.message ?: "Online archive search failed")
                }
            _searchingOnlineArchive.value = false
        }
    }

    fun savedRegion(): NewsRegion = repository.savedRegion()
    fun savedTopic(): NewsTopicSpec = repository.savedTopic()
    fun savedPaperId(): String? = repository.savedPaperId()
    fun savedViewModeName(): String = repository.savedViewModeName()
    fun saveFilterPreferences(region: NewsRegion, topicId: String, paperId: String?, viewModeName: String) =
        repository.saveFilterPreferences(region, topicId, paperId, viewModeName)

    fun setBackgroundRefresh(enabled: Boolean) {
        repository.setBackgroundRefreshEnabled(enabled)
        _backgroundRefresh.value = enabled
        viewModelScope.launch {
            _messages.emit(if (enabled) "Background news refresh enabled" else "Background news refresh disabled")
        }
    }

    fun setWebSubCallback(callback: String) {
        viewModelScope.launch {
            runCatching { repository.setWebSubCallback(callback) }.fold(
                onSuccess = {
                    _webSubCallback.value = repository.webSubCallback()
                    _webSubSummary.value = repository.webSubSummary()
                    _messages.emit(
                        if (_webSubCallback.value.isBlank()) {
                            "WebSub discovery kept; polling remains active"
                        } else {
                            "WebSub callback saved — hubs will subscribe on the next refresh"
                        },
                    )
                },
                onFailure = { error ->
                    _messages.emit(error.message ?: "Invalid WebSub callback")
                },
            )
        }
    }

    fun renewWebSub() {
        viewModelScope.launch {
            repository.renewWebSubSubscriptions()
                .onSuccess { count ->
                    _webSubSummary.value = repository.webSubSummary()
                    _messages.emit(
                        if (count > 0) "Renewed $count WebSub subscription(s)" else "No WebSub renewal needed",
                    )
                }
                .onFailure { error ->
                    _messages.emit(error.message ?: "WebSub renewal failed")
                }
        }
    }

    fun requestNewspaperRefresh(paperId: String) {
        val hasCached = repository.searchArticles("", paperId, NewsRegion.ALL, NewsTopicSpec.allTopic).isNotEmpty()
        if (hasCached) return
        viewModelScope.launch {
            repository.refreshArticlesForNewspaper(paperId)
        }
    }

    fun requestRegionRefresh(region: NewsRegion) {
        if (region == NewsRegion.ALL) return
        viewModelScope.launch {
            repository.refreshArticlesForRegion(region)
                .onFailure { error ->
                    _messages.emit(error.message ?: "Could not refresh ${region.label} feeds")
                }
        }
    }

    fun requestTopicRefresh(topic: NewsTopicSpec) {
        if (topic.id in repository.refreshingTopicIds.value) return
        val articles = repository.articles.value
        val hasCached = if (topic.id == NewsTopicSpec.BUILTIN_ALL_ID) {
            articles.isNotEmpty()
        } else {
            articles.any { topic.matchesArticle(it) }
        }
        if (hasCached) return
        viewModelScope.launch {
            repository.refreshArticlesForTopic(topic)
                .onFailure { error ->
                    _messages.emit(error.message ?: "Could not refresh headlines")
                }
        }
    }

    fun refreshAll() {
        if (_refreshingAll.value) return
        viewModelScope.launch {
            _refreshingAll.value = true
            repository.refreshArticles()
                .onSuccess {
                    _webSubSummary.value = repository.webSubSummary()
                    _messages.emit("Articles updated")
                }
                .onFailure { error -> _messages.emit(error.message ?: "Refresh failed") }
            _refreshingAll.value = false
        }
    }

    fun checkNewspaperSource(
        url: String,
        sourceKind: NewsSourceKind,
        selectors: NewsSelectors,
        onResult: (Result<FeedProbeResult>) -> Unit,
    ) {
        viewModelScope.launch {
            repository.probeFeedSource(url, sourceKind, selectors).fold(
                onSuccess = { result ->
                    onResult(Result.success(result))
                    _messages.emit("${result.format.label}: ${result.details} — ${result.url}")
                },
                onFailure = { error ->
                    onResult(Result.failure(error))
                    _messages.emit(error.message ?: "Feed check failed")
                },
            )
        }
    }

    fun checkNewspaper(paper: NewspaperFeed) {
        viewModelScope.launch {
            repository.probeNewspaper(paper).fold(
                onSuccess = { result ->
                    _messages.emit("${paper.name}: ${result.format.label} — ${result.details} (${result.url})")
                },
                onFailure = { error ->
                    _messages.emit("${paper.name}: ${error.message ?: "check failed"}")
                },
            )
        }
    }

    suspend fun applyDiscoverFeedChanges(toAdd: List<NewspaperFeed>, toDisableUrls: Set<String>): Result<Int> =
        repository.applyDiscoverFeedChanges(toAdd, toDisableUrls).map { (added, dis) ->
            val msg = listOfNotNull(if (added.isNotEmpty()) "enabled ${added.size}" else null, if (dis > 0) "disabled $dis" else null).joinToString(", ")
            if (msg.isNotEmpty()) _messages.emit("Feeds updated: $msg")
            if (added.isNotEmpty()) viewModelScope.launch { repository.refreshArticles(added) }
            added.size + dis
        }

    suspend fun importNewspapers(feeds: List<NewspaperFeed>): Result<Int> {
        return repository.addNewspapers(feeds).map { added ->
            if (added.isNotEmpty()) {
                _messages.emit("Added ${added.size} feed${if (added.size == 1) "" else "s"}")
                viewModelScope.launch { repository.refreshArticles(added) }
            } else {
                _messages.emit("All selected feeds are already added")
            }
            added.size
        }
    }

    fun retryFailingFeeds(paperIds: Set<String>? = null, label: String? = null) {
        viewModelScope.launch {
            repository.resetFeedHealthAndRetry(paperIds).fold(
                onSuccess = { (total, recovered) ->
                    val msg = when {
                        total == 0 -> "No failing feeds to retry"
                        label != null -> if (recovered > 0) "$label is healthy" else "$label still failing"
                        else -> "Retried $total: $recovered recovered, ${total - recovered} still failing"
                    }
                    _messages.emit(msg)
                },
                onFailure = { _messages.emit(it.message ?: "Retry failed") },
            )
        }
    }

    fun importOpml(
        input: InputStream,
        onResult: (Result<OpmlImportResult>) -> Unit,
    ) {
        viewModelScope.launch {
            val res = repository.importOpml(input)
            if (res.getOrNull()?.feeds?.isNotEmpty() == true) {
                refreshAll()
            }
            onResult(res)
        }
    }

    fun addNewspaper(
        name: String,
        url: String,
        region: NewsRegion,
        topic: NewsTopicSpec,
        sourceKind: NewsSourceKind = NewsSourceKind.FEED,
        selectors: NewsSelectors = NewsSelectors(),
        resolvedFeedUrl: String? = null,
    ) {
        viewModelScope.launch {
            repository.addNewspaper(
                name = name,
                rawUrl = url,
                region = region,
                topic = topic,
                sourceKind = sourceKind,
                selectors = selectors,
                resolvedFeedUrl = resolvedFeedUrl,
            ).fold(
                onSuccess = { feed -> _messages.emit("Added ${feed.name}") },
                onFailure = { error -> _messages.emit(error.message ?: "Could not add newspaper") },
            )
        }
    }

    fun addCustomTopic(
        label: String,
        keywords: String,
        optionalFeedUrl: String,
        region: NewsRegion,
    ) {
        viewModelScope.launch {
            repository.addCustomTopic(label, keywords, optionalFeedUrl, region).fold(
                onSuccess = { topic ->
                    _messages.emit("Added topic ${topic.label}")
                    selectTickerTopic(topic)
                },
                onFailure = { error -> _messages.emit(error.message ?: "Could not add topic") },
            )
        }
    }

    fun removeCustomTopic(topicId: String) {
        viewModelScope.launch {
            repository.removeCustomTopic(topicId)
            _messages.emit("Removed topic")
        }
    }

    fun removeNewspaper(id: String, label: String) {
        viewModelScope.launch {
            repository.removeNewspaper(id)
            _messages.emit("Removed $label")
        }
    }

    fun searchArticles(
        query: String,
        newspaperId: String?,
        region: NewsRegion,
        topic: NewsTopicSpec,
    ): List<NewsArticleItem> = repository.searchArticles(query, newspaperId, region, topic)

    fun openArticle(article: NewsArticleItem) {
        val requestId = ++readerRequestId
        _readerState.value = ArticleReaderUiState(article = article, loading = true)
        viewModelScope.launch {
            repository.fetchArticleText(article).fold(
                onSuccess = { result ->
                    if (requestId != readerRequestId) return@fold
                    _readerState.value = ArticleReaderUiState(
                        article = article,
                        text = result.text,
                        isFallbackSummary = result.isFallback,
                    )
                },
                onFailure = { error ->
                    if (requestId != readerRequestId) return@fold
                    _readerState.value = ArticleReaderUiState(
                        article = article,
                        error = error.message ?: "Could not load article text",
                    )
                },
            )
        }
    }

    fun closeArticle() {
        readerRequestId++
        _readerState.value = ArticleReaderUiState()
    }
}
