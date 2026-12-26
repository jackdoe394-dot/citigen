package com.citigen.reader.news

import java.io.InputStream

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A feed result that either replaces its cached stories or keeps them intact. */
private const val FAST_SKIP_FAILURE_THRESHOLD = 3
private const val FAST_SKIP_COOLDOWN_MS = 24L * 60L * 60L * 1000L

private data class FeedFetchOutcome(
    val articles: List<NewsArticleItem>,
    val refreshed: Boolean,
    val healthSuccess: Boolean? = null,
    val errorCode: Int = 0,
)

class NewspaperRepository(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val newsDir = File(appContext.filesDir, "newspapers").apply { mkdirs() }
    private val feedsFile = File(newsDir, "feeds.json")
    private val articlesFile = File(newsDir, "articles.json")
    private val archiveFile = File(newsDir, "archive_7d.json")
    private val topicsFile = File(newsDir, "topics.json")
    private val webSubFile = File(newsDir, "websub.json")
    private val preferences = appContext.getSharedPreferences("newspaper_prefs", Context.MODE_PRIVATE)
    private val localWriteLock = Any()

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // Fast fetch favours responsiveness on slower mobile networks. Better
    // fetch allows slower sites enough time to return a complete article.
    private val fastClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val betterClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _fetchMode = MutableStateFlow(loadFetchMode())
    val fetchMode: StateFlow<NewsFetchMode> = _fetchMode.asStateFlow()

    // Probing can try a dozen paths; keep each attempt short so the Check
    // button cannot freeze the UI with a long chain of slow timeouts.
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val articleTextCache = ConcurrentHashMap<String, NewsReadabilityExtractor.Extraction>()

    private val _newspapers = MutableStateFlow(emptyList<NewspaperFeed>())
    val newspapers: StateFlow<List<NewspaperFeed>> = _newspapers.asStateFlow()

    private val _articles = MutableStateFlow(emptyList<NewsArticleItem>())
    val articles: StateFlow<List<NewsArticleItem>> = _articles.asStateFlow()

    private val _archiveArticles = MutableStateFlow(emptyList<NewsArticleItem>())
    val archiveArticles: StateFlow<List<NewsArticleItem>> = _archiveArticles.asStateFlow()

    private val _topics = MutableStateFlow(emptyList<NewsTopicSpec>())
    val topics: StateFlow<List<NewsTopicSpec>> = _topics.asStateFlow()

    private val _webSubSubscriptions = MutableStateFlow(readWebSubSubscriptions())
    val webSubSubscriptions: StateFlow<List<WebSubSubscription>> = _webSubSubscriptions.asStateFlow()

    private val _refreshingTopicIds = MutableStateFlow<Set<String>>(emptySet())
    val refreshingTopicIds: StateFlow<Set<String>> = _refreshingTopicIds.asStateFlow()

    init {
        val migratedFeeds = readFeeds()
            .filterNot { it.id in RETIRED_FEED_IDS }
            .map { feed ->
                val replacementUrl = STARTER_FEED_URL_FIXES[feed.id]
                if (replacementUrl != null && !replacementUrl.equals(feed.feedUrl, ignoreCase = true)) {
                    feed.copy(
                        feedUrl = replacementUrl,
                        etag = null,
                        lastModified = null,
                        webSubHub = null,
                    )
                } else {
                    feed
                }
            }
        val savedFeeds = migratedFeeds.map { it.withPerspective() }
        val starterFeeds = FlipboardStyleNewspaperCatalog.feeds.map { it.withPerspective() }
        val globalFeeds = GlobalNewsFeedCatalog.load(appContext).map { it.withPerspective() }
        val mergedFeeds = GlobalNewsFeedCatalog.mergeUnique(savedFeeds, starterFeeds, globalFeeds)
        _newspapers.value = if (mergedFeeds.isEmpty()) {
            starterFeeds.also { writeFeeds(it) }
        } else {
            if (mergedFeeds != savedFeeds) writeFeeds(mergedFeeds)
            mergedFeeds
        }
        val storedArticles = readArticles()
        val repairedArticles = storedArticles.map { article ->
            val feedTag = _newspapers.value.firstOrNull { it.id == article.newspaperId }
                ?.perspectiveTag.orEmpty()
            val withPerspective = if (article.perspectiveTag.isBlank() && feedTag.isNotBlank()) {
                article.copy(perspectiveTag = feedTag)
            } else {
                article
            }
            if (withPerspective.publishedAtEpochMs <= 0L && withPerspective.publishedLabel.isNotBlank()) {
                val parsed = parseFlexibleDate(withPerspective.publishedLabel)
                if (parsed > 0L) withPerspective.copy(publishedAtEpochMs = parsed) else withPerspective
            } else {
                withPerspective
            }
        }
        val rankedArticles = NewsFreshnessRanker.rankArticles(repairedArticles)
        _articles.value = rankedArticles
        if (rankedArticles != storedArticles) writeArticles(rankedArticles)
        val storedArchive = readArchive()
        val prunedArchive = pruneArchive(rankedArticles + storedArchive)
        _archiveArticles.value = prunedArchive
        if (prunedArchive != storedArchive) runCatching { writeArchive(prunedArchive) }
        val savedTopics = readTopics()
        val mergedTopics = NewsTopicSpec.defaultTopics + savedTopics.filter { saved ->
            NewsTopicSpec.defaultTopics.none { it.id == saved.id }
        }
        _topics.value = mergedTopics
        if (mergedTopics != savedTopics) writeTopics(mergedTopics)
    }

    fun tickerTopic(): NewsTopicSpec {
        val id = preferences.getString(KEY_TICKER_TOPIC, NewsTopicSpec.BUILTIN_ALL_ID).orEmpty()
        return _topics.value.firstOrNull { it.id == id } ?: NewsTopicSpec.allTopic
    }

    fun setTickerTopic(topic: NewsTopicSpec) {
        preferences.edit().putString(KEY_TICKER_TOPIC, topic.id).apply()
    }

    fun savedRegion(): NewsRegion = runCatching {
        enumValueOf<NewsRegion>(preferences.getString(KEY_SELECTED_REGION, NewsRegion.ALL.name).orEmpty())
    }.getOrDefault(NewsRegion.ALL)

    fun savedTopic(): NewsTopicSpec {
        val id = preferences.getString(KEY_SELECTED_TOPIC_ID, NewsTopicSpec.BUILTIN_ALL_ID).orEmpty()
        return _topics.value.firstOrNull { it.id == id } ?: NewsTopicSpec.allTopic
    }

    fun savedPaperId(): String? =
        preferences.getString(KEY_SELECTED_PAPER_ID, null)?.takeIf { id ->
            id.isNotBlank() && _newspapers.value.any { it.id == id }
        }

    fun savedViewModeName(): String =
        preferences.getString(KEY_VIEW_MODE, "LIST").orEmpty().ifBlank { "LIST" }

    fun saveFilterPreferences(region: NewsRegion, topicId: String, paperId: String?, viewModeName: String) {
        preferences.edit().putString(KEY_SELECTED_REGION, region.name)
            .putString(KEY_SELECTED_TOPIC_ID, topicId)
            .putString(KEY_SELECTED_PAPER_ID, paperId.orEmpty())
            .putString(KEY_VIEW_MODE, viewModeName).apply()
    }

    fun setFetchMode(mode: NewsFetchMode) {
        preferences.edit().putString(KEY_FETCH_MODE, mode.name).apply()
        _fetchMode.value = mode
        articleTextCache.clear()
    }

    private fun loadFetchMode(): NewsFetchMode =
        runCatching {
            enumValueOf<NewsFetchMode>(
                preferences.getString(KEY_FETCH_MODE, NewsFetchMode.BALANCED.name).orEmpty(),
            )
        }.getOrDefault(NewsFetchMode.BALANCED)

    private fun activeClient(): OkHttpClient = when (_fetchMode.value) {
        NewsFetchMode.BALANCED -> client
        NewsFetchMode.FAST -> fastClient
        NewsFetchMode.BETTER -> betterClient
    }

    private fun feedByteLimit(): Int = when (_fetchMode.value) {
        NewsFetchMode.FAST -> 1_200_000
        NewsFetchMode.BALANCED, NewsFetchMode.BETTER -> MAX_FEED_BYTES
    }

    private fun articleByteLimit(): Int = when (_fetchMode.value) {
        NewsFetchMode.FAST -> 1_500_000
        NewsFetchMode.BALANCED, NewsFetchMode.BETTER -> MAX_ARTICLE_BYTES
    }

    private fun articleContentSelector(): String = when (_fetchMode.value) {
        NewsFetchMode.BETTER ->
            "$CONTENT_SELECTORS, [role=main], .entry-content, .article-content, .content"
        NewsFetchMode.BALANCED, NewsFetchMode.FAST -> CONTENT_SELECTORS
    }

    fun backupFiles(): List<Pair<String, File>> = buildList {
        if (feedsFile.isFile) add(FEEDS_BACKUP_PATH to feedsFile)
        if (articlesFile.isFile) add(ARTICLES_BACKUP_PATH to articlesFile)
        if (topicsFile.isFile) add(TOPICS_BACKUP_PATH to topicsFile)
        if (webSubFile.isFile) add(WEBSUB_BACKUP_PATH to webSubFile)
    }

    fun restoreBackupFiles(stagedRoot: File) {
        val staged = File(stagedRoot, "newspapers")
        readStagedList<NewspaperFeed>(File(staged, "feeds.json"))?.let { stagedFeeds ->
            val valid = stagedFeeds.filter { feed ->
                feed.id.isNotBlank() && feed.name.isNotBlank() &&
                    normalizeHttpUrl(feed.feedUrl) != null
            }.map { it.withPerspective() }
            val merged = (_newspapers.value + valid).distinctBy { it.id }
            _newspapers.value = merged
            writeFeeds(merged)
        }
        readStagedList<NewsArticleItem>(File(staged, "articles.json"))?.let { stagedArticles ->
            val knownFeedIds = _newspapers.value.map { it.id }.toSet()
            val valid = stagedArticles.mapNotNull { article ->
                val url = normalizeHttpUrl(article.articleUrl) ?: return@mapNotNull null
                if (article.id.isBlank() || article.title.isBlank()) return@mapNotNull null
                val knownSource = article.newspaperId in knownFeedIds ||
                    article.newspaperId.startsWith("engine_")
                if (!knownSource) return@mapNotNull null
                val parsedDate = if (article.publishedAtEpochMs <= 0 &&
                    article.publishedLabel.isNotBlank()
                ) {
                    parseFlexibleDate(article.publishedLabel)
                } else 0L
                article.copy(
                    articleUrl = url,
                    publishedAtEpochMs = article.publishedAtEpochMs.takeIf { it > 0 } ?: parsedDate,
                    fetchedAtEpochMs = article.fetchedAtEpochMs.takeIf { it > 0 }
                        ?: System.currentTimeMillis(),
                ).withPerspectiveTag(knownFeedIds)
            }
            val merged = (valid + _articles.value)
                .distinctBy { NewsUrlNormalizer.key(it.articleUrl) }
                .take(MAX_ARTICLES)
            _articles.value = merged
            writeArticles(merged)
        }
        readStagedList<NewsTopicSpec>(File(staged, "topics.json"))?.let { stagedTopics ->
            val valid = stagedTopics.filter { it.id.isNotBlank() && it.label.isNotBlank() }
            val merged = (_topics.value + valid).distinctBy { it.id }
            _topics.value = merged
            writeTopics(merged)
        }
        readStagedList<WebSubSubscription>(File(staged, "websub.json"))?.let { stagedSubscriptions ->
            val valid = stagedSubscriptions.filter { subscription ->
                subscription.topic.isNotBlank() &&
                    normalizeHttpUrl(subscription.topic) != null &&
                    normalizeHttpUrl(subscription.hub) != null
            }
            val merged = (_webSubSubscriptions.value + valid)
                .distinctBy { it.topic to it.hub }
            _webSubSubscriptions.value = merged
            writeWebSubSubscriptions(merged)
        }
    }

    private fun NewsArticleItem.withPerspectiveTag(knownFeedIds: Set<String>): NewsArticleItem {
        if (perspectiveTag.isNotBlank()) return this
        val tag = _newspapers.value.firstOrNull { it.id == newspaperId }?.perspectiveTag.orEmpty()
            .takeIf { newspaperId in knownFeedIds }
            .orEmpty()
        return if (tag.isBlank()) this else copy(perspectiveTag = tag)
    }

    /** Used by the Check button: discovers feed paths without changing saved sources. */
    suspend fun probeFeedSource(
        rawUrl: String,
        sourceKind: NewsSourceKind = NewsSourceKind.FEED,
        selectors: NewsSelectors = NewsSelectors(),
    ): Result<FeedProbeResult> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeHttpUrl(rawUrl)
                ?: throw IllegalArgumentException("Enter a valid http(s) newspaper or feed URL")
            if (sourceKind == NewsSourceKind.SELECTOR) {
                if (!selectors.isConfigured) {
                    throw IllegalArgumentException("Configure item, title and link selectors first")
                }
                val html = httpGet(normalizedUrl, MAX_ARTICLE_BYTES, probeClient)
                val document = Jsoup.parse(html, normalizedUrl)
                val matched = runCatching { document.select(selectors.item) }
                    .getOrElse { throw IllegalArgumentException("Invalid item selector") }
                if (matched.isEmpty()) throw IllegalStateException("No items matched those selectors")
                val structureValid = runCatching {
                    matched.any { element ->
                        val hasTitle = element.selectFirst(selectors.title) != null ||
                            element.`is`(selectors.title)
                        val hasLink = element.selectFirst(selectors.link) != null ||
                            element.`is`(selectors.link)
                        hasTitle && hasLink
                    }
                }.getOrDefault(false)
                if (!structureValid) {
                    throw IllegalStateException("Title or link selector did not match a story")
                }
                FeedProbeResult(
                    url = normalizedUrl,
                    format = FeedFormat.SELECTOR,
                    details = "${matched.size} selector items matched",
                )
            } else {
                probeFeedCandidates(normalizedUrl)
                    ?: throw IllegalStateException("No RSS, Atom, RDF or JSON Feed was found")
            }
        }
    }

    /** Checks the actual URL stored for an existing source. */
    suspend fun probeNewspaper(paper: NewspaperFeed): Result<FeedProbeResult> =
        probeFeedSource(paper.siteUrl ?: paper.feedUrl, paper.sourceKind, paper.selectors)

    suspend fun addNewspaper(
        name: String,
        rawUrl: String,
        region: NewsRegion = NewsRegion.ALL,
        topic: NewsTopicSpec = NewsTopicSpec.dailyNews,
        sourceKind: NewsSourceKind = NewsSourceKind.FEED,
        selectors: NewsSelectors = NewsSelectors(),
        resolvedFeedUrl: String? = null,
    ): Result<NewspaperFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeHttpUrl(rawUrl)
                ?: throw IllegalArgumentException("Enter a valid http(s) newspaper or feed URL")
            if (sourceKind == NewsSourceKind.SELECTOR && !selectors.isConfigured) {
                throw IllegalArgumentException("Configure the item, title and link selectors before adding a selector source")
            }
            val feedUrl = when {
                sourceKind == NewsSourceKind.SELECTOR -> normalizedUrl
                !resolvedFeedUrl.isNullOrBlank() -> resolvedFeedUrl
                else -> probeFeedCandidates(normalizedUrl)?.url
                    ?: throw IllegalStateException("Could not find an RSS, Atom, RDF or JSON feed at that address")
            }
            val displayName = name.trim().ifBlank {
                runCatching { URL(feedUrl).host.removePrefix("www.") }.getOrDefault(feedUrl)
            }
            val id = "paper_${displayName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')}_${System.currentTimeMillis()}"
            val feed = NewspaperFeed(
                id = id,
                name = displayName,
                feedUrl = feedUrl,
                region = region,
                topicId = topic.id,
                topicLabel = topic.label,
                siteUrl = normalizedUrl,
                isUserAdded = true,
                sourceKind = sourceKind,
                selectors = if (sourceKind == NewsSourceKind.SELECTOR) selectors else NewsSelectors(),
                perspectiveTag = NewsSourcePerspective.infer(displayName, region, normalizedUrl),
            )
            val updated = _newspapers.value + feed
            _newspapers.value = updated
            writeFeeds(updated)
            refreshArticles(listOf(feed))
            feed
        }
    }

    suspend fun addNewspapers(feeds: List<NewspaperFeed>): Result<List<NewspaperFeed>> = withContext(Dispatchers.IO) {
        runCatching {
            val current = _newspapers.value
            val existing = current.mapTo(HashSet()) { GlobalNewsFeedCatalog.normalizeRssUrl(it.feedUrl) }
            val added = mutableListOf<NewspaperFeed>()
            for (raw in feeds) {
                val url = normalizeHttpUrl(raw.feedUrl) ?: continue
                val key = GlobalNewsFeedCatalog.normalizeRssUrl(url)
                if (!existing.add(key)) continue
                added += raw.copy(
                    feedUrl = url,
                    siteUrl = raw.siteUrl?.let { normalizeHttpUrl(it) },
                    isUserAdded = true,
                ).withPerspective()
            }
            if (added.isNotEmpty()) {
                val updated = current + added
                _newspapers.value = updated
                writeFeeds(updated)
            }
            added
        }
    }

    suspend fun importOpml(input: InputStream): Result<OpmlImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = _newspapers.value.mapTo(HashSet()) { GlobalNewsFeedCatalog.normalizeRssUrl(it.feedUrl) }
            val parsed = SimpleOpmlParser.parse(input, existing)
            val added = addNewspapers(parsed.feeds).getOrThrow()
            OpmlImportResult(
                feeds = added,
                skippedDuplicates = parsed.skippedDuplicates + (parsed.feeds.size - added.size),
            )
        }
    }

    suspend fun applyDiscoverFeedChanges(toAdd: List<NewspaperFeed>, toDisableUrls: Set<String>): Result<Pair<List<NewspaperFeed>, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val dis = toDisableUrls.mapTo(HashSet()) { GlobalNewsFeedCatalog.normalizeRssUrl(it) }
            val add = toAdd.mapTo(HashSet()) { GlobalNewsFeedCatalog.normalizeRssUrl(it.feedUrl) }
            val act = mutableListOf<NewspaperFeed>(); val disIds = HashSet<String>(); val seen = HashSet<String>()
            val upd = _newspapers.value.map { f ->
                val k = GlobalNewsFeedCatalog.normalizeRssUrl(f.feedUrl); seen.add(k)
                when { k in dis && f.enabled -> { disIds.add(f.id); f.copy(enabled = false) }; k in add && !f.enabled -> f.copy(enabled = true).also { act.add(it) }; else -> f }
            }.toMutableList()
            for (r in toAdd) {
                val u = normalizeHttpUrl(r.feedUrl) ?: continue
                if (!seen.add(GlobalNewsFeedCatalog.normalizeRssUrl(u))) continue
                r.copy(feedUrl = u, siteUrl = r.siteUrl?.let { normalizeHttpUrl(it) }, isUserAdded = true, enabled = true).withPerspective().also { upd.add(it); act.add(it) }
            }
            _newspapers.value = upd; writeFeeds(upd)
            if (disIds.isNotEmpty()) _articles.value.filterNot { it.newspaperId in disIds }.also { _articles.value = it; writeArticles(it) }
            act to disIds.size
        }
    }

    suspend fun removeNewspaper(id: String) = withContext(Dispatchers.IO) {
        val updated = _newspapers.value.filterNot { it.id == id }
        _newspapers.value = updated
        writeFeeds(updated)
        val remaining = _articles.value.filterNot { it.newspaperId == id }
        _articles.value = remaining
        writeArticles(remaining)
    }

    suspend fun refreshArticles(
        targetFeeds: List<NewspaperFeed> = _newspapers.value,
    ): Result<List<NewsArticleItem>> = withContext(Dispatchers.IO) {
        val targetFeeds = targetFeeds.filter { it.enabled }
        if (targetFeeds.isEmpty()) return@withContext Result.success(_articles.value)
        runCatching {
            val now = System.currentTimeMillis()
            val toFetch = if (_fetchMode.value == NewsFetchMode.FAST && targetFeeds.size > 1) {
                targetFeeds.filterNot { shouldSkipInFastFetch(it, now) }
            } else targetFeeds
            if (toFetch.isEmpty()) return@runCatching NewsFreshnessRanker.rankArticles(_articles.value)
            // Fetch more feeds at once; each request is still bounded by the
            // OkHttp timeouts, so slow feeds cannot hold up the whole magazine.
            val limiter = Semaphore(
                when (_fetchMode.value) {
                    NewsFetchMode.FAST -> 16
                    NewsFetchMode.BALANCED -> 8
                    NewsFetchMode.BETTER -> 4
                },
            )
            val fetched = coroutineScope {
                toFetch.map { feed ->
                    async {
                        limiter.withPermit {
                            try {
                                fetchFeedArticles(feed)
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = 0)
                            }
                        }
                    }
                }.awaitAll()
            }
            val healthById = buildMap {
                fetched.forEachIndexed { i, out -> if (out.healthSuccess != null) put(toFetch[i].id, out) }
            }
            if (healthById.isNotEmpty()) applyFeedHealthBatch(healthById, now)
            val refreshedIds = fetched.mapIndexedNotNull { i, out ->
                if (out.refreshed) toFetch[i].id else null
            }.toSet()
            val incoming = fetched.flatMap { it.articles }
            if (refreshedIds.isEmpty()) {
                return@runCatching NewsFreshnessRanker.rankArticles(_articles.value)
            }
            val merged = NewsArticleMerge.merge(
                incoming = incoming,
                cached = _articles.value,
                maxResults = MAX_ARTICLES,
            )
            _articles.value = merged
            writeArticles(merged)
            updateArchive(incoming + merged)
            merged
        }
    }

    private fun shouldSkipInFastFetch(feed: NewspaperFeed, now: Long): Boolean =
        feed.consecutiveFailures >= FAST_SKIP_FAILURE_THRESHOLD &&
            feed.lastFailureMs > 0L && (now - feed.lastFailureMs) < FAST_SKIP_COOLDOWN_MS

    private fun applyFeedHealthBatch(outcomes: Map<String, FeedFetchOutcome>, now: Long) {
        var changed = false
        val updated = _newspapers.value.map { feed ->
            val out = outcomes[feed.id] ?: return@map feed
            val next = if (out.healthSuccess == true) {
                feed.copy(consecutiveFailures = 0, lastSuccessMs = now, lastErrorCode = 0)
            } else {
                feed.copy(consecutiveFailures = (feed.consecutiveFailures + 1).coerceAtMost(99), lastFailureMs = now, lastErrorCode = out.errorCode)
            }
            if (next != feed) changed = true
            next
        }
        if (changed) { _newspapers.value = updated; writeFeeds(updated) }
    }

    suspend fun resetFeedHealthAndRetry(
        paperIds: Set<String>? = null,
    ): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        val current = _newspapers.value
        val targetIds = paperIds
            ?: current.filter { it.consecutiveFailures > 0 }.mapTo(HashSet()) { it.id }
        if (targetIds.isEmpty()) return@withContext Result.success(0 to 0)
        var changed = false
        val reset = current.map { feed ->
            if (feed.id in targetIds &&
                (feed.consecutiveFailures > 0 || feed.lastFailureMs > 0L || feed.lastErrorCode != 0)
            ) {
                changed = true
                feed.copy(consecutiveFailures = 0, lastFailureMs = 0L, lastErrorCode = 0)
            } else feed
        }
        if (changed) { _newspapers.value = reset; writeFeeds(reset) }
        val targets = reset.filter { it.id in targetIds }
        refreshArticles(targets).getOrElse { return@withContext Result.failure(it) }
        val after = _newspapers.value.associateBy { it.id }
        val recovered = targetIds.count { id -> after[id]?.consecutiveFailures == 0 }
        Result.success(targets.size to recovered)
    }

    suspend fun refreshArticlesForNewspaper(paperId: String): Result<List<NewsArticleItem>> {
        val feed = _newspapers.value.firstOrNull { it.id == paperId }
            ?: return Result.success(_articles.value)
        return refreshArticles(listOf(feed))
    }

    fun searchArticles(
        query: String,
        newspaperId: String? = null,
        region: NewsRegion = NewsRegion.ALL,
        topic: NewsTopicSpec = NewsTopicSpec.allTopic,
    ): List<NewsArticleItem> {
        val q = query.trim()
        val targetFeed = newspaperId?.let { id -> _newspapers.value.firstOrNull { it.id == id } }
        val targetName = targetFeed?.name?.trim()?.lowercase().orEmpty()
        val pool = if (q.isEmpty()) {
            _articles.value
        } else {
            val seenKeys = HashSet<String>()
            val seenIds = HashSet<String>()
            buildList {
                (_articles.value + _archiveArticles.value).forEach { item ->
                    val key = NewsUrlNormalizer.key(item.articleUrl).ifBlank { item.id }
                    if (seenKeys.add(key) && seenIds.add(item.id)) add(item)
                }
            }
        }
        return pool.filter { item ->
            val matchesPaper = newspaperId == null ||
                item.newspaperId == newspaperId ||
                (targetName.isNotEmpty() && item.newspaperName.trim().equals(targetName, ignoreCase = true))
            val matchesRegion = region == NewsRegion.ALL || item.region == region
            val matchesTopic = topic.id == NewsTopicSpec.BUILTIN_ALL_ID || item.topicId == topic.id || topic.matchesArticle(item)
            val matchesQuery = q.isEmpty() ||
                q.split(NEWS_WHITESPACE).all { token ->
                    item.title.contains(token, ignoreCase = true) ||
                        item.summary.contains(token, ignoreCase = true) ||
                        item.newspaperName.contains(token, ignoreCase = true) ||
                        item.perspectiveTag.contains(token, ignoreCase = true) ||
                        item.author?.contains(token, ignoreCase = true) == true ||
                        item.topicLabel.contains(token, ignoreCase = true) ||
                        item.autoTopics.any { it.contains(token, ignoreCase = true) } ||
                        item.articleUrl.contains(token, ignoreCase = true)
                }
            matchesPaper && matchesRegion && matchesTopic && matchesQuery
        }.let { NewsFreshnessRanker.rankArticles(it) }
    }

    suspend fun fetchArticleText(
        article: NewsArticleItem,
    ): Result<NewsReadabilityExtractor.Extraction> = withContext(Dispatchers.IO) {
        runCatching {
            articleTextCache[article.articleUrl]?.let { return@runCatching it }
            val fallback = article.summary
                .split(Regex("\\n+|(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.length >= 12 }
                .joinToString("\n\n")
            val extracted = try {
                NewsReadabilityExtractor.fetchAndExtract(
                    url = article.articleUrl,
                    preferredSelectors = articleContentSelector(),
                    maxChars = MAX_ARTICLE_TEXT_CHARS,
                    maxBytes = maxOf(articleByteLimit(), 4 * 1024 * 1024),
                    onHtmlFetched = { enrichArticleMetadata(article.articleUrl, NewsMetadataExtractor.parse(it)) },
                )
            } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            val ext = extracted?.text?.trim().orEmpty()
            val useFb = ext.isBlank() || (extracted?.isFallback == true && fallback.length > ext.length + 120)
            val text = if (useFb) fallback else ext
            if (text.isBlank()) throw IllegalStateException("No readable article text was found")
            val result = NewsReadabilityExtractor.Extraction(text, useFb || extracted?.isFallback == true)
            if (articleTextCache.size >= 12) articleTextCache.clear()
            articleTextCache[article.articleUrl] = result
            result
        }
    }

    suspend fun addCustomTopic(
        label: String,
        keywordsInput: String = "",
        optionalFeedUrl: String = "",
        region: NewsRegion = NewsRegion.ALL,
    ): Result<NewsTopicSpec> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanLabel = label.trim()
            if (cleanLabel.isEmpty()) throw IllegalArgumentException("Enter a topic name")
            _topics.value.firstOrNull { it.label.equals(cleanLabel, ignoreCase = true) }?.let { return@runCatching it }

            val slug = cleanLabel.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val topicId = "topic_custom_${slug}_${System.currentTimeMillis()}"
            val parsedKeywords = keywordsInput.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(cleanLabel) }
            val newTopic = NewsTopicSpec(
                id = topicId,
                label = cleanLabel,
                isCustom = true,
                keywords = parsedKeywords,
            )
            val updatedTopics = _topics.value + newTopic
            _topics.value = updatedTopics
            writeTopics(updatedTopics)

            val cleanFeedInput = optionalFeedUrl.trim()
            if (cleanFeedInput.isNotEmpty()) {
                val normalizedUrl = normalizeHttpUrl(cleanFeedInput)
                    ?: throw IllegalArgumentException("Enter a valid http(s) feed or site URL")
                val resolvedFeedUrl = probeFeedCandidates(normalizedUrl)?.url
                    ?: throw IllegalStateException("Could not find an RSS, Atom, RDF or JSON feed at that URL")
                val feed = NewspaperFeed(
                    id = "paper_${slug}_${System.currentTimeMillis()}",
                    name = "$cleanLabel Feed",
                    feedUrl = resolvedFeedUrl,
                    region = region,
                    topicId = newTopic.id,
                    topicLabel = newTopic.label,
                    siteUrl = normalizedUrl,
                    isUserAdded = true,
                    perspectiveTag = NewsSourcePerspective.infer("$cleanLabel Feed", region, normalizedUrl),
                )
                val updatedFeeds = _newspapers.value + feed
                _newspapers.value = updatedFeeds
                writeFeeds(updatedFeeds)
                refreshArticles(listOf(feed))
            }
            newTopic
        }
    }

    suspend fun removeCustomTopic(topicId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = _topics.value.firstOrNull { it.id == topicId && it.isCustom } ?: return@runCatching Unit
            val updated = _topics.value.filterNot { it.id == target.id }
            _topics.value = updated
            writeTopics(updated)
            Unit
        }
    }

    suspend fun refreshArticlesForRegion(region: NewsRegion): Result<List<NewsArticleItem>> {
        val matchingFeeds = if (region == NewsRegion.ALL) {
            _newspapers.value
        } else {
            _newspapers.value.filter { it.region == region }
        }
        if (matchingFeeds.isEmpty()) return Result.success(_articles.value)
        return refreshArticles(matchingFeeds)
    }

    suspend fun refreshArticlesForTopic(topic: NewsTopicSpec): Result<List<NewsArticleItem>> {
        if (topic.id in _refreshingTopicIds.value) return Result.success(_articles.value)
        // Most built-in topics are produced by the local classifier rather than
        // by a dedicated feed, and custom topics may have no feed at all. Poll
        // every feed in that case so the topic can actually gain new stories.
        val matchingFeeds = if (topic.id == NewsTopicSpec.BUILTIN_ALL_ID) {
            _newspapers.value
        } else {
            _newspapers.value.filter { it.topicId == topic.id }
                .ifEmpty { _newspapers.value }
        }
        if (matchingFeeds.isEmpty()) return Result.success(_articles.value)

        _refreshingTopicIds.update { it + topic.id }
        return try {
            refreshArticles(matchingFeeds)
        } finally {
            _refreshingTopicIds.update { it - topic.id }
        }
    }

    // ---- News discovery settings -------------------------------------------------

    fun discoveryEngine(): NewsDiscoveryEngine = runCatching {
        enumValueOf<NewsDiscoveryEngine>(
            preferences.getString(KEY_DISCOVERY_ENGINE, NewsDiscoveryEngine.FEEDS.name).orEmpty(),
        )
    }.getOrDefault(NewsDiscoveryEngine.FEEDS)

    fun setDiscoveryEngine(engine: NewsDiscoveryEngine) {
        preferences.edit().putString(KEY_DISCOVERY_ENGINE, engine.name).apply()
    }

    fun isBackgroundRefreshEnabled(): Boolean =
        preferences.getBoolean(KEY_NEWS_BACKGROUND, true)

    fun setBackgroundRefreshEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_NEWS_BACKGROUND, enabled).apply()
    }

    fun webSubCallback(): String = preferences.getString(KEY_WEBSUB_CALLBACK, "").orEmpty()

    fun setWebSubCallback(callback: String) {
        val trimmed = callback.trim()
        if (trimmed.isNotBlank() && !trimmed.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("WebSub callbacks must use public HTTPS")
        }
        preferences.edit().putString(KEY_WEBSUB_CALLBACK, trimmed).apply()
        val updated = if (trimmed.isBlank()) {
            _webSubSubscriptions.value.map { it.copy(callback = "", active = false) }
        } else {
            _webSubSubscriptions.value.map { it.copy(callback = trimmed, active = false) }
        }
        _webSubSubscriptions.value = updated
        writeWebSubSubscriptions(updated)
    }

    fun webSubSummary(): String {
        val subscriptions = _webSubSubscriptions.value
        if (subscriptions.isEmpty()) return "No WebSub hubs discovered yet"
        val active = subscriptions.count { it.active }
        return "${subscriptions.size} hub(s) discovered · $active active"
    }

    // ---- Cached-data helpers -----------------------------------------------------

    private fun patchFeed(id: String, transform: NewspaperFeed.() -> NewspaperFeed) {
        synchronized(localWriteLock) {
            val updated = _newspapers.value.map { if (it.id == id) transform(it) else it }
            _newspapers.value = updated
            writeFeeds(updated)
        }
    }

    private fun enrichArticleMetadata(articleUrl: String, metadata: NewsMetadata) {
        if (metadata.title.isBlank() && metadata.description.isBlank() &&
            metadata.imageUrl == null && metadata.author == null && metadata.publishedAt == 0L
        ) return
        synchronized(localWriteLock) {
            var changed = false
            val updated = _articles.value.map { article ->
                if (article.articleUrl != articleUrl) return@map article
                val enriched = article.copy(
                    summary = article.summary.ifBlank { metadata.description.take(260) },
                    imageUrl = article.imageUrl ?: metadata.imageUrl,
                    author = article.author ?: metadata.author,
                    publishedAtEpochMs = article.publishedAtEpochMs.takeIf { it > 0 }
                        ?: metadata.publishedAt,
                )
                changed = enriched != article
                enriched
            }
            if (changed) {
                _articles.value = updated
                writeArticles(updated)
            }
        }
    }

    private fun NewspaperFeed.withPerspective(): NewspaperFeed = this.copy(
        perspectiveTag = perspectiveTag.ifBlank {
            NewsSourcePerspective.infer(name, region, siteUrl ?: feedUrl)
        },
    )

    private fun customTopicLabels(): List<String> =
        _topics.value.filter { it.isCustom }.map { it.label }

    private fun classifyFor(
        feed: NewspaperFeed,
        title: String,
        summary: String,
        source: String,
    ): List<String> {
        val classification = NewsTopicClassifier.classify(
            title = title,
            summary = summary,
            source = source,
            customTopics = customTopicLabels(),
        )
        return (classification.topics + feed.topicLabel).distinct().take(8)
    }

    private fun classifyDiscovered(
        primary: String,
        topics: List<String>,
    ): Pair<NewsTopicSpec, List<String>> {
        val classification = NewsTopicClassifier.classify(
            title = primary,
            summary = topics.joinToString(" "),
            customTopics = customTopicLabels(),
        )
        val primaryTopic = NewsTopicSpec.forLabel(primary)
            ?: NewsTopicSpec.forLabel(topics.firstOrNull().orEmpty())
            ?: NewsTopicSpec.forLabel(classification.primary)
            ?: NewsTopicSpec.world
        return primaryTopic to (topics + classification.topics + primaryTopic.label)
            .distinct().take(8)
    }

    // ---- WebSub -----------------------------------------------------------------

    private suspend fun registerWebSub(
        feed: NewspaperFeed,
        linkHeaders: List<String>,
        body: String,
    ) {
        val callback = webSubCallback()
        val existing = _webSubSubscriptions.value.firstOrNull {
            it.topic.equals(feed.feedUrl, ignoreCase = true) || it.hub.equals(feed.webSubHub, ignoreCase = true)
        }
        val discovered = WebSubManager.discover(feed.feedUrl, linkHeaders, body, callback)
        if (discovered == null) {
            if (existing != null && feed.webSubHub.isNullOrBlank()) {
                patchFeed(feed.id) { copy(webSubHub = existing.hub) }
            }
            return
        }
        patchFeed(feed.id) { copy(webSubHub = discovered.hub) }
        if (callback.isBlank()) {
            upsertWebSub(discovered.copy(active = false))
            return
        }
        if (existing != null && existing.hub == discovered.hub &&
            existing.callback == callback && !WebSubManager.needsRenewal(existing)
        ) return
        val subscribed = WebSubManager.subscribe(discovered).getOrElse {
            discovered.copy(active = false)
        }
        upsertWebSub(subscribed)
    }

    suspend fun renewWebSubSubscriptions(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val callback = webSubCallback()
            if (callback.isBlank()) return@runCatching 0
            var renewed = 0
            _webSubSubscriptions.value.filter { WebSubManager.needsRenewal(it) }.forEach { subscription ->
                WebSubManager.subscribe(subscription.copy(callback = callback))
                    .onSuccess { updated ->
                        upsertWebSub(updated)
                        renewed++
                    }
                    .onFailure { upsertWebSub(subscription.copy(active = false)) }
            }
            renewed
        }
    }

    private fun upsertWebSub(subscription: WebSubSubscription) {
        synchronized(localWriteLock) {
            val updated = (_webSubSubscriptions.value.filterNot {
                it.topic.equals(subscription.topic, ignoreCase = true)
            } + subscription).distinctBy { it.topic to it.hub }
            _webSubSubscriptions.value = updated
            writeWebSubSubscriptions(updated)
        }
    }

    // ---- Search / crawling engines ----------------------------------------------

    suspend fun searchEngine(
        queryText: String,
        region: NewsRegion = NewsRegion.ALL,
        topic: NewsTopicSpec = NewsTopicSpec.allTopic,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val engine = discoveryEngine()
            if (engine == NewsDiscoveryEngine.FEEDS) return@runCatching 0
            val selectedTerms = if (topic.id == NewsTopicSpec.BUILTIN_ALL_ID ||
                topic.id == NewsTopicSpec.BUILTIN_DAILY_ID
            ) {
                emptyList()
            } else {
                (topic.keywords + listOf(topic.label)).filter { it.isNotBlank() }
            }
            val customTerms = _topics.value.filter { it.isCustom }
                .flatMap { it.keywords + listOf(it.label) }
                .filter { it.isNotBlank() }
            val topics = (selectedTerms + customTerms).distinct().take(8)
            val searchQuery = NewsSearchQuery(
                text = queryText.trim(),
                topics = topics,
                region = region.name,
                timespan = if (engine == NewsDiscoveryEngine.CC_NEWS) "all" else "72h",
                limit = 80,
            )
            val result = when (engine) {
                NewsDiscoveryEngine.FEEDS -> NewsEngineResult(NewsOrigin.RSS, emptyList())
                NewsDiscoveryEngine.GDELT -> GdeltNewsSearch.search(searchQuery)
                NewsDiscoveryEngine.CC_NEWS -> CommonCrawlNewsSearch.search(searchQuery)
            }
            if (!result.ok) throw IllegalStateException(
                result.message.ifBlank { "${engine.label} search failed" },
            )
            if (result.stories.isEmpty()) {
                throw IllegalStateException(result.message.ifBlank { "No stories found" })
            }
            val articles = result.stories.map { story ->
                story.toArticle(region, topic)
            }.filter { article ->
                topic.id == NewsTopicSpec.BUILTIN_ALL_ID ||
                    article.topicId == topic.id || topic.matchesArticle(article)
            }
            if (articles.isEmpty()) {
                throw IllegalStateException("No ${topic.label.lowercase(Locale.ROOT)} stories matched")
            }
            val cached = _articles.value
            val knownUrls = cached.map { NewsUrlNormalizer.key(it.articleUrl) }.toSet()
            val merged = NewsArticleMerge.merge(articles, cached, MAX_ARTICLES)
            val added = merged.count { NewsUrlNormalizer.key(it.articleUrl) !in knownUrls }
            _articles.value = merged
            writeArticles(merged)
            added
        }
    }

    private fun DiscoveredNewsStory.toArticle(
        fallbackRegion: NewsRegion,
        topic: NewsTopicSpec,
    ): NewsArticleItem {
        val (classifiedTopic, topics) = classifyDiscovered(this.topic, this.topics)
        // An engine search made under a selected topic keeps that topic even if
        // the engine's own classifier chooses a neighbouring label.
        val primaryTopic = if (topic.id == NewsTopicSpec.BUILTIN_ALL_ID) {
            classifiedTopic
        } else {
            topic
        }
        val publishedLabel = if (publishedAt > 0) {
            runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date(publishedAt))
            }.getOrDefault("")
        } else ""
        val engineName = when (origin) {
            NewsOrigin.GDELT -> "GDELT · ${source.ifBlank { NewsUrlNormalizer.host(url) }}"
            NewsOrigin.CC_NEWS -> "CC-NEWS · ${source.ifBlank { NewsUrlNormalizer.host(url) }}"
            else -> source.ifBlank { origin.label }
        }
        return NewsArticleItem(
            id = "${origin.name.lowercase()}_${NewsUrlNormalizer.key(url)}",
            newspaperId = "engine_${origin.name.lowercase()}",
            newspaperName = engineName,
            region = regionFor(sourceCountry, fallbackRegion, source),
            topicId = primaryTopic.id,
            topicLabel = primaryTopic.label,
            title = cleanNewsText(title),
            summary = cleanNewsText(summary).take(260),
            articleUrl = url,
            publishedLabel = publishedLabel,
            publishedAtEpochMs = publishedAt,
            imageUrl = imageUrl,
            author = author,
            autoTopics = (topics + primaryTopic.label).distinct().take(8),
            origin = origin,
            perspectiveTag = NewsSourcePerspective.infer(
                name = source.ifBlank { NewsUrlNormalizer.host(url) },
                region = regionFor(sourceCountry, fallbackRegion, source),
                url = url,
            ),
        )
    }

    private fun regionFor(
        country: String?,
        fallback: NewsRegion,
        source: String? = null,
    ): NewsRegion {
        when (country?.trim()?.uppercase(Locale.ROOT)) {
            "US", "USA" -> return NewsRegion.USA
            "GB", "UK" -> return NewsRegion.UK
            "RO", "ROU" -> return NewsRegion.ROMANIA
        }
        val host = source?.let { NewsUrlNormalizer.host(it) }.orEmpty()
            .ifBlank { source.orEmpty() }.lowercase(Locale.ROOT)
        return when {
            host.endsWith(".ro") -> NewsRegion.ROMANIA
            host.endsWith(".co.uk") || host.endsWith(".uk") -> NewsRegion.UK
            host.endsWith(".us") || host.contains(".gov") -> NewsRegion.USA
            else -> fallback
        }
    }

    private fun resolveFeedUrl(urlString: String): String? =
        probeFeedCandidatesBlocking(urlString)?.url

    private suspend fun probeFeedCandidates(urlString: String): FeedProbeResult? =
        withContext(Dispatchers.IO) {
            val body = runCatching { httpGet(urlString, MAX_FEED_BYTES, probeClient) }.getOrNull()
            if (body != null) {
                detectFeedFormat(body)?.let {
                    return@withContext FeedProbeResult(urlString, it, "Feed found at this address")
                }
            }

            val candidates = feedCandidates(urlString, body.orEmpty()).distinctBy { it.first }
            if (candidates.isEmpty()) return@withContext null
            val limiter = Semaphore(if (_fetchMode.value == NewsFetchMode.FAST) 10 else 6)
            val matches = coroutineScope {
                candidates.map { (candidate, source) ->
                    async {
                        limiter.withPermit {
                            val candidateBody = runCatching {
                                httpGet(candidate, MAX_FEED_BYTES, probeClient)
                            }.getOrNull() ?: return@withPermit null
                            detectFeedFormat(candidateBody)?.let {
                                FeedProbeResult(candidate, it, source)
                            }
                        }
                    }
                }.awaitAll()
            }
            matches.firstOrNull()
        }

    private fun probeFeedCandidatesBlocking(urlString: String): FeedProbeResult? {
        val body = runCatching { httpGet(urlString, MAX_FEED_BYTES, probeClient) }.getOrNull()
        if (body != null) {
            detectFeedFormat(body)?.let { return FeedProbeResult(urlString, it, "Feed found at this address") }
        }
        for ((candidate, source) in feedCandidates(urlString, body.orEmpty()).distinctBy { it.first }) {
            val candidateBody = runCatching {
                httpGet(candidate, MAX_FEED_BYTES, probeClient)
            }.getOrNull() ?: continue
            detectFeedFormat(candidateBody)?.let { return FeedProbeResult(candidate, it, source) }
        }
        return null
    }

    /** Alternate <link> tags, feed-looking anchors, then common feed paths. */
    private fun feedCandidates(urlString: String, html: String): List<Pair<String, String>> {
        val found = mutableListOf<Pair<String, String>>()
        if (html.isNotBlank()) {
            runCatching { Jsoup.parse(html, urlString) }.getOrNull()?.let { document ->
                document.select("link[rel], link[href]").forEach { tag ->
                    val rel = tag.attr("rel")
                    val type = tag.attr("type")
                    val href = tag.absUrl("href").ifBlank { tag.attr("href") }
                    if (href.isBlank()) return@forEach
                    val isAlternate = rel.isBlank() || rel.contains("alternate", ignoreCase = true)
                    val feedType = type.contains("rss", ignoreCase = true) ||
                        type.contains("atom", ignoreCase = true) ||
                        type.contains("xml", ignoreCase = true) ||
                        type.contains("json", ignoreCase = true) ||
                        type.contains("feed", ignoreCase = true) ||
                        looksLikeFeedPath(href)
                    if (isAlternate && feedType) {
                        absoluteUrl(urlString, href).takeIf { it.isNotBlank() }?.let {
                            found += it to "alternate <link>"
                        }
                    }
                }
                document.select("a[href]").forEach { tag ->
                    val href = tag.absUrl("href").ifBlank { tag.attr("href") }
                    if (href.isNotBlank() && looksLikeFeedPath(href)) {
                        found += absoluteUrl(urlString, href) to "feed link on page"
                    }
                }
            }
        }

        val base = runCatching { URL(urlString) }.getOrNull() ?: return found
        val origin = buildString {
            append(base.protocol).append("://").append(base.host)
            if (base.port != -1) append(':').append(base.port)
        }
        val basePath = when {
            base.path.isBlank() || base.path == "/" -> ""
            base.path.endsWith('/') -> "/${base.path.trim('/')}"
            else -> "/${base.path.trim('/').substringBeforeLast('/')}"
        }
        val prefixes = linkedSetOf<String>()
        if (basePath.isNotBlank()) prefixes += basePath
        prefixes += ""

        val paths = listOf(
            "/feed", "/rss", "/rss.xml", "/atom.xml", "/feed.xml",
            "/index.xml", "/.rss", "/rss/all.xml", "/news/rss.xml",
            "/blog/feed", "/feed/", "/rss/", "?feed=rss", "?feed=atom",
        )
        prefixes.forEach { prefix ->
            paths.forEach { path ->
                found += "$origin$prefix$path" to "common feed path"
            }
        }
        return found
    }

    private fun looksLikeFeedPath(href: String): Boolean {
        val lower = href.lowercase(Locale.ROOT)
        return lower.contains("feed") || lower.contains("rss") || lower.contains("atom") ||
            lower.contains("json") || lower.endsWith(".xml") || lower.endsWith(".rdf") ||
            lower.contains("feed=")
    }

    private fun absoluteUrl(base: String, href: String): String =
        runCatching { URL(URL(base), href).toString() }.getOrDefault(href)

    private suspend fun fetchFeedArticles(feed: NewspaperFeed): FeedFetchOutcome {
        if (feed.sourceKind == NewsSourceKind.SELECTOR) {
            val items = fetchSelectorArticles(feed)
            return FeedFetchOutcome(items, items.isNotEmpty())
        }

        // A conditional failure (network error, 404, 5xx) is not a fresh feed.
        // Retrying it unconditionally would double the load and duplicate work.
        val conditional = try {
            ConditionalFeedFetcher.get(
                url = feed.feedUrl,
                maxBytes = feedByteLimit(),
                client = activeClient(),
                etag = feed.etag,
                lastModified = feed.lastModified,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        } ?: return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = 0)

        if (conditional.notModified) {
            registerWebSub(feed, conditional.linkHeaders, "")
            patchFeed(feed.id) { copy(lastFetchedAt = System.currentTimeMillis()) }
            return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = true, errorCode = 0)
        }
        if (!conditional.successful) {
            return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = conditional.statusCode)
        }

        var body = conditional.body.orEmpty()
        var resolvedFeed = feed.copy(feedUrl = conditional.url)
        registerWebSub(resolvedFeed, conditional.linkHeaders, body)

        var format = detectFeedFormat(body)
        if (format == null) {
            val resolved = try {
                resolveFeedUrl(resolvedFeed.feedUrl)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            } ?: return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = -1)
            if (resolved.equals(resolvedFeed.feedUrl, ignoreCase = true)) {
                return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = -1)
            }
            body = try {
                httpGet(resolved, feedByteLimit())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            } ?: return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = 0)
            resolvedFeed = feed.copy(feedUrl = resolved)
            format = detectFeedFormat(body) ?: return FeedFetchOutcome(emptyList(), refreshed = false, healthSuccess = false, errorCode = -1)
        }

        val items = when (format) {
            FeedFormat.JSON_FEED -> parseJsonFeed(body, resolvedFeed)
            else -> {
                val xmlItems = try {
                    parseXmlFeed(body, resolvedFeed)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    null
                }
                if (!xmlItems.isNullOrEmpty()) xmlItems else parseWithRssParser(body, resolvedFeed)
            }
        }
        val refreshed = !items.isNullOrEmpty()
        if (refreshed) {
            patchFeed(feed.id) {
                copy(
                    feedUrl = resolvedFeed.feedUrl,
                    etag = conditional.etag,
                    lastModified = conditional.lastModified,
                    lastFetchedAt = System.currentTimeMillis(),
                )
            }
        } else {
            patchFeed(feed.id) { copy(lastFetchedAt = System.currentTimeMillis()) }
        }
        return FeedFetchOutcome(items.orEmpty(), refreshed, healthSuccess = true, errorCode = 0)
    }

    /** Minimal pull parser for RSS 2.0, Atom, RDF and MediaRSS extensions. */
    private fun parseXmlFeed(xml: String, feed: NewspaperFeed): List<NewsArticleItem> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xml))

        val items = mutableListOf<NewsArticleItem>()
        var inItem = false
        var itemTag = ""
        var title = StringBuilder()
        var summary = StringBuilder()
        var link = ""
        var pubDate = StringBuilder()
        var guid = StringBuilder()
        var author = StringBuilder()
        var image = StringBuilder()
        // XHTML/Atom content nests markup inside a text element. A stack keeps
        // the active text field instead of clearing it on every END_TAG.
        val textTags = mutableListOf<String>()

        fun activeTextTag(): String = textTags.lastOrNull().orEmpty()

        fun resetItem() {
            title = StringBuilder()
            summary = StringBuilder()
            link = ""
            pubDate = StringBuilder()
            guid = StringBuilder()
            author = StringBuilder()
            image = StringBuilder()
            textTags.clear()
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val rawTag = parser.name.lowercase(Locale.ROOT)
                    val tag = rawTag.substringAfterLast(':')
                    if (!inItem && (tag == "item" || tag == "entry")) {
                        inItem = true
                        itemTag = tag
                        resetItem()
                        // RSS 1.0 / RDF stores the article URL in rdf:about.
                        for (index in 0 until parser.attributeCount) {
                            val attributeName = parser.getAttributeName(index)
                                .substringAfterLast(':')
                                .lowercase(Locale.ROOT)
                            if (attributeName == "about") {
                                parser.getAttributeValue(index)?.let { link = it }
                            }
                        }
                    } else if (inItem) {
                        when {
                            tag == "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")
                                if (!href.isNullOrBlank() &&
                                    (rel.isNullOrBlank() || rel.equals("alternate", ignoreCase = true))
                                ) {
                                    link = href
                                } else if (!rawTag.contains(':')) {
                                    textTags.add("link")
                                }
                            }
                            // Any namespace (media:, itunes:, ...) may carry a thumbnail.
                            rawTag.contains(':') &&
                                tag in setOf("thumbnail", "content", "image") -> {
                                val url = parser.getAttributeValue(null, "url")
                                if (!url.isNullOrBlank()) image.append(url) else textTags.add("image")
                            }
                            tag in setOf("creator", "author") -> textTags.add("author")
                            tag == "enclosure" -> parser.getAttributeValue(null, "url")?.let {
                                image.append(it)
                            }
                            tag in setOf("image", "thumbnail", "thumb") -> {
                                val url = parser.getAttributeValue(null, "url")
                                if (!url.isNullOrBlank()) image.append(url) else textTags.add("image")
                            }
                            tag in setOf(
                                "title", "description", "summary", "content", "encoded",
                                "pubdate", "published", "updated", "date", "guid", "id",
                            ) -> textTags.add(tag)
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inItem) {
                    val value = parser.text.orEmpty()
                    when (activeTextTag()) {
                        "title" -> title.append(value)
                        "description", "summary", "content", "encoded" -> summary.append(value)
                        "link" -> if (link.isBlank()) link += value
                        "pubdate", "published", "updated", "date" -> pubDate.append(value)
                        "guid", "id" -> guid.append(value)
                        "author" -> author.append(value)
                        "image" -> image.append(value)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfterLast(':').lowercase(Locale.ROOT)
                    if (inItem && tag == itemTag) {
                        val cleanTitle = stripHtml(title.toString())
                        val rawLink = link.trim().ifBlank { guid.toString().trim() }
                        val cleanLink = if (rawLink.startsWith("http://", ignoreCase = true) ||
                            rawLink.startsWith("https://", ignoreCase = true)
                        ) {
                            rawLink
                        } else {
                            absoluteUrl(feed.siteUrl ?: feed.feedUrl, rawLink)
                                .takeIf { it.startsWith("http", ignoreCase = true) }
                                .orEmpty()
                        }
                        if (cleanTitle.isNotBlank() && cleanLink.isNotBlank()) {
                            val cleanSummary = stripHtml(summary.toString()).take(260)
                            val published = stripHtml(pubDate.toString()).take(40)
                            val cleanAuthor = stripHtml(author.toString())
                                .takeIf { it.isNotBlank() }?.take(80)
                            val cleanImage = absoluteNewsUrl(
                                stripHtml(image.toString()),
                                baseUrl = feed.siteUrl ?: feed.feedUrl,
                            )
                            val classification = classifyFor(
                                feed = feed,
                                title = cleanTitle,
                                summary = cleanSummary,
                                source = cleanAuthor.orEmpty(),
                            )
                            items += NewsArticleItem(
                                id = "${feed.id}_${NewsUrlNormalizer.key(cleanLink)}",
                                newspaperId = feed.id,
                                newspaperName = feed.name,
                                region = feed.region,
                                topicId = feed.topicId,
                                topicLabel = feed.topicLabel,
                                title = cleanTitle,
                                summary = cleanSummary,
                                articleUrl = cleanLink,
                                publishedLabel = published,
                                publishedAtEpochMs = parseFlexibleDate(published),
                                imageUrl = cleanImage,
                                author = cleanAuthor,
                                autoTopics = classification,
                                origin = NewsOrigin.RSS,
                                perspectiveTag = feed.perspectiveTag,
                            )
                        }
                        inItem = false
                        itemTag = ""
                        resetItem()
                    }
                    val lastTextTag = textTags.lastIndexOf(tag)
                    if (lastTextTag >= 0) textTags.removeAt(lastTextTag)
                }
            }
            event = parser.next()
        }
        return items
    }

    /** RSS Parser fallback for unusual RSS/Atom/RDF variants. */
    private suspend fun parseWithRssParser(
        body: String,
        feed: NewspaperFeed,
    ): List<NewsArticleItem>? {
        val channel = NewsRssParserBridge.parse(body) ?: return null
        return channel.items.mapNotNull { item ->
            val cleanTitle = stripHtml(item.title.orEmpty()).take(200)
            val rawLink = item.link.orEmpty().ifBlank { item.guid.orEmpty() }
            val base = feed.siteUrl ?: feed.feedUrl
            val link = if (rawLink.startsWith("http://", ignoreCase = true) ||
                rawLink.startsWith("https://", ignoreCase = true)
            ) {
                normalizeHttpUrl(rawLink).orEmpty()
            } else {
                absoluteUrl(base, rawLink)
                    .takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty()
            }
            if (cleanTitle.isBlank() || link.isBlank()) return@mapNotNull null

            val cleanSummary = stripHtml(item.description.orEmpty().ifBlank { item.content.orEmpty() })
                .take(260)
            val published = item.pubDate.orEmpty().take(40)
            val cleanAuthor = stripHtml(item.author.orEmpty())
                .takeIf { it.isNotBlank() }?.take(80)
            val cleanImage = absoluteNewsUrl(
                stripHtml(item.image.orEmpty()),
                baseUrl = feed.siteUrl ?: feed.feedUrl,
            )
            val classification = classifyFor(
                feed = feed,
                title = cleanTitle,
                summary = cleanSummary,
                source = cleanAuthor.orEmpty(),
            )
            NewsArticleItem(
                id = "${feed.id}_${NewsUrlNormalizer.key(link)}",
                newspaperId = feed.id,
                newspaperName = feed.name,
                region = feed.region,
                topicId = feed.topicId,
                topicLabel = feed.topicLabel,
                title = cleanTitle,
                summary = cleanSummary,
                articleUrl = link,
                publishedLabel = published,
                publishedAtEpochMs = parseFlexibleDate(published),
                imageUrl = cleanImage,
                author = cleanAuthor,
                autoTopics = classification,
                origin = NewsOrigin.RSS,
                perspectiveTag = feed.perspectiveTag,
            )
        }.take(MAX_PER_FEED)
    }

    private fun looksLikeFeed(body: String): Boolean = detectFeedFormat(body) != null

    private fun detectFeedFormat(body: String): FeedFormat? {
        var head = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t').take(1200)
        if (head.startsWith("<?xml", ignoreCase = true)) {
            head = head.substringAfter("?>", head)
        }
        if (head.startsWith("<!--")) {
            head = head.substringAfter("-->", head)
        }
        // Require the feed root element, not just the word "feed" somewhere in
        // an HTML page, otherwise discovery can mistake articles for feeds.
        val rootTag = Regex("""<([A-Za-z][\w:.-]*)""")
            .find(head)?.groupValues?.firstOrNull().orEmpty()
            .substringAfter('<').lowercase(Locale.ROOT)
        when (rootTag) {
            "rdf:rdf" -> return FeedFormat.RDF
            "rss" -> return FeedFormat.RSS
            "feed" -> return FeedFormat.ATOM
        }
        val trimmed = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val isJsonFeed = runCatching {
                val root = JSONObject(trimmed)
                root.has("items") || root.optString("version").contains("jsonfeed.org", ignoreCase = true)
            }.getOrDefault(false)
            if (isJsonFeed) return FeedFormat.JSON_FEED
        }
        return null
    }

    private fun parseJsonFeed(body: String, feed: NewspaperFeed): List<NewsArticleItem>? {
        val items = runCatching { JSONObject(body).optJSONArray("items") }.getOrNull() ?: return null
        val base = feed.siteUrl ?: feed.feedUrl
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val rawLink = item.optString("url").ifBlank { item.optString("external_url") }
            val link = if (rawLink.startsWith("http://", ignoreCase = true) ||
                rawLink.startsWith("https://", ignoreCase = true)
            ) {
                normalizeHttpUrl(rawLink).orEmpty()
            } else {
                absoluteUrl(base, rawLink)
                    .takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty()
            }
            val htmlContent = item.optString("content_html")
            val textContent = item.optString("content_text")
            val title = item.optString("title").ifBlank {
                stripHtml(textContent.ifBlank { htmlContent }).lineSequence().firstOrNull().orEmpty()
            }.let { stripHtml(it) }.take(200)
            if (title.isBlank() || link.isBlank()) return@mapNotNull null
            val summary = item.optString("summary")
                .ifBlank { textContent.ifBlank { htmlContent } }
                .let { stripHtml(it) }
                .take(260)
            val published = item.optString("date_published")
                .ifBlank { item.optString("date_modified") }
                .take(40)
            val author = item.optJSONObject("author")?.optString("name").orEmpty()
                .ifBlank { item.optString("author") }
                .let { stripHtml(it) }.takeIf { it.isNotBlank() }?.take(80)
            val rawImage = item.opt("image")
            val image = when (rawImage) {
                is String -> rawImage
                is JSONObject -> rawImage.optString("url")
                else -> item.optString("image")
            }.let { absoluteNewsUrl(it, baseUrl = base) }
            val tags = item.optJSONArray("tags")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it).takeIf { tag -> tag.isNotBlank() } }
            }.orEmpty().take(6)
            val classification = (classifyFor(feed, title, summary, author.orEmpty()) + tags)
                .distinct().take(8)
            NewsArticleItem(
                id = "${feed.id}_${NewsUrlNormalizer.key(link)}",
                newspaperId = feed.id,
                newspaperName = feed.name,
                region = feed.region,
                topicId = feed.topicId,
                topicLabel = feed.topicLabel,
                title = title,
                summary = summary,
                articleUrl = link,
                publishedLabel = published,
                publishedAtEpochMs = parseFlexibleDate(published),
                imageUrl = image,
                author = author,
                autoTopics = classification,
                origin = NewsOrigin.RSS,
                perspectiveTag = feed.perspectiveTag,
            )
        }.take(MAX_PER_FEED)
    }

    private fun fetchSelectorArticles(feed: NewspaperFeed): List<NewsArticleItem> {
        val selectors = feed.selectors
        if (!selectors.isConfigured) return emptyList()
        val html = httpGet(feed.feedUrl, MAX_ARTICLE_BYTES)
        val baseUrl = feed.siteUrl ?: feed.feedUrl
        return runCatching {
            Jsoup.parse(html, baseUrl).select(selectors.item).mapNotNull { element ->
                val title = stripHtml(element.selectFirst(selectors.title)?.text().orEmpty()).take(200)
                val linkElement = element.selectFirst(selectors.link)
                    ?: element.takeIf { it.`is`(selectors.link) }
                val href = linkElement?.attr("abs:href")?.ifBlank { linkElement.attr("href") }.orEmpty()
                val link = absoluteUrl(baseUrl, href).takeIf {
                    it.startsWith("http", ignoreCase = true)
                }.orEmpty()
                if (title.isBlank() || link.isBlank()) return@mapNotNull null
                val summary = selectors.summary.takeIf { it.isNotBlank() }
                    ?.let { element.selectFirst(it) }?.text().orEmpty().take(260)
                val published = selectors.date.takeIf { it.isNotBlank() }
                    ?.let { element.selectFirst(it) }?.text().orEmpty().take(40)
                val author = selectors.author.takeIf { it.isNotBlank() }
                    ?.let { element.selectFirst(it) }?.text().orEmpty()
                    .ifBlank { element.selectFirst("[rel=author], .author, .byline")?.text().orEmpty() }
                    .let { stripHtml(it) }.takeIf { it.isNotBlank() }?.take(80)
                val image = selectors.image.takeIf { it.isNotBlank() }
                    ?.let { element.selectFirst(it) }
                    ?: element.selectFirst("img[src], img[data-src]")
                val imageUrl = image?.attr("abs:src").orEmpty()
                    .ifBlank { image?.attr("data-src").orEmpty() }
                    .let { absoluteNewsUrl(it, baseUrl = baseUrl) }
                val classification = classifyFor(feed, title, summary, author.orEmpty())
                NewsArticleItem(
                    id = "${feed.id}_${NewsUrlNormalizer.key(link)}",
                    newspaperId = feed.id,
                    newspaperName = feed.name,
                    region = feed.region,
                    topicId = feed.topicId,
                    topicLabel = feed.topicLabel,
                    title = title,
                    summary = summary,
                    articleUrl = link,
                    publishedLabel = published,
                    publishedAtEpochMs = parseFlexibleDate(published),
                    imageUrl = imageUrl,
                    author = author,
                    autoTopics = classification,
                    origin = NewsOrigin.RSS,
                    perspectiveTag = feed.perspectiveTag,
                )
            }.take(MAX_PER_FEED)
        }.getOrDefault(emptyList())
    }

    private fun normalizeHttpUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val withScheme = if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true)
        ) raw else "https://$raw"
        return runCatching {
            val url = URL(withScheme)
            if (url.host.isBlank()) null else url.toString()
        }.getOrNull()
    }

    private fun stripHtml(raw: String): String = runCatching {
        Jsoup.parseBodyFragment(raw).text().replace(NEWS_WHITESPACE, " ").trim()
    }.getOrDefault(
        raw.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(NEWS_WHITESPACE, " ")
            .trim()
    )

    private fun httpGet(
        urlString: String,
        maxBytes: Int,
        okHttp: OkHttpClient = activeClient(),
    ): String {
        val request = Request.Builder()
            .url(urlString)
            .header("User-Agent", USER_AGENT)
            .header(
                "Accept",
                "application/rss+xml, application/atom+xml, application/feed+json, " +
                    "application/json, application/xml, text/xml, text/html;q=0.9, */*;q=0.8",
            )
            .build()
        okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val body = response.body ?: throw IllegalStateException("Empty response")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > maxBytes) throw IllegalStateException("Response is too large")
                }
            }
            return String(output.toByteArray(), StandardCharsets.UTF_8)
        }
    }

    fun clearArticleTextCache() {
        articleTextCache.clear()
    }

    /** Searches up to 3 months of online news via GDELT without saving results to disk. */
    suspend fun searchOnlineArchive(
        queryText: String,
        newspaperId: String? = null,
        region: NewsRegion = NewsRegion.ALL,
        topic: NewsTopicSpec = NewsTopicSpec.allTopic,
    ): Result<List<NewsArticleItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = queryText.trim()
            if (q.length < 2) throw IllegalStateException("Enter at least 2 characters to search online")
            val targetFeed = newspaperId?.let { id -> _newspapers.value.firstOrNull { it.id == id } }
            val domains = targetFeed?.let { feed ->
                val host = NewsUrlNormalizer.host(feed.siteUrl ?: feed.feedUrl)
                    .removePrefix("www.").trim()
                if (host.isNotBlank()) listOf(host) else emptyList()
            }.orEmpty()
            val selectedTerms = if (topic.id == NewsTopicSpec.BUILTIN_ALL_ID ||
                topic.id == NewsTopicSpec.BUILTIN_DAILY_ID
            ) emptyList() else listOf(topic.label).filter { it.isNotBlank() }
            val searchQuery = NewsSearchQuery(
                text = q,
                domains = domains,
                topics = selectedTerms,
                region = region.name,
                timespan = "3m",
                limit = 60,
            )
            val result = GdeltNewsSearch.search(searchQuery)
            if (!result.ok) throw IllegalStateException(result.message.ifBlank { "Online archive search failed" })
            val seenKeys = HashSet<String>()
            val seenIds = HashSet<String>()
            val articles = result.stories.map { it.toArticle(region, topic) }.filter { item ->
                val key = NewsUrlNormalizer.key(item.articleUrl).ifBlank { item.id }
                seenKeys.add(key) && seenIds.add(item.id)
            }
            if (articles.isEmpty()) throw IllegalStateException(result.message.ifBlank { "No older articles found online" })
            NewsFreshnessRanker.rankArticles(articles)
        }
    }

    private fun pruneArchive(
        items: List<NewsArticleItem>,
        now: Long = System.currentTimeMillis(),
    ): List<NewsArticleItem> {
        val cutoff = now - ARCHIVE_RETENTION_MS
        val byKey = LinkedHashMap<String, NewsArticleItem>()
        items.forEach { raw ->
            val effectiveFetched = raw.fetchedAtEpochMs.takeIf { it > 0L } ?: now
            val item = if (raw.fetchedAtEpochMs > 0L) raw else raw.copy(fetchedAtEpochMs = effectiveFetched)
            if (effectiveFetched < cutoff) return@forEach
            val key = NewsUrlNormalizer.key(item.articleUrl).ifBlank { item.id }
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = item
            } else {
                val preferred = if (
                    item.summary.length > existing.summary.length ||
                    (item.imageUrl != null && existing.imageUrl == null)
                ) item else existing
                val latestFetch = maxOf(existing.fetchedAtEpochMs, item.fetchedAtEpochMs)
                byKey[key] = if (preferred.fetchedAtEpochMs == latestFetch) preferred
                else preferred.copy(fetchedAtEpochMs = latestFetch)
            }
        }
        return byKey.values
            .sortedByDescending { it.publishedAtEpochMs.takeIf { ts -> ts > 0L } ?: it.fetchedAtEpochMs }
            .take(MAX_ARCHIVE_ARTICLES)
    }

    private fun updateArchive(incoming: List<NewsArticleItem>) = synchronized(localWriteLock) {
        val pruned = pruneArchive(incoming + _archiveArticles.value)
        _archiveArticles.value = pruned
        runCatching { writeArchive(pruned) }
    }

    private fun readArchive(): List<NewsArticleItem> = runCatching {
        if (!archiveFile.isFile) emptyList()
        else json.decodeFromString<List<NewsArticleItem>>(archiveFile.readText(StandardCharsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeArchive(articles: List<NewsArticleItem>) =
        writeJson(archiveFile, json.encodeToString(articles))

    private fun readFeeds(): List<NewspaperFeed> = runCatching {
        if (!feedsFile.isFile) emptyList()
        else json.decodeFromString<List<NewspaperFeed>>(feedsFile.readText(StandardCharsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeFeeds(feeds: List<NewspaperFeed>) = writeJson(feedsFile, json.encodeToString(feeds))

    private fun readArticles(): List<NewsArticleItem> = runCatching {
        if (!articlesFile.isFile) emptyList()
        else json.decodeFromString<List<NewsArticleItem>>(articlesFile.readText(StandardCharsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeArticles(articles: List<NewsArticleItem>) =
        writeJson(articlesFile, json.encodeToString(articles))

    private fun readTopics(): List<NewsTopicSpec> = runCatching {
        if (!topicsFile.isFile) emptyList()
        else json.decodeFromString<List<NewsTopicSpec>>(topicsFile.readText(StandardCharsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeTopics(topics: List<NewsTopicSpec>) = writeJson(topicsFile, json.encodeToString(topics))

    private fun readWebSubSubscriptions(): List<WebSubSubscription> = runCatching {
        if (!webSubFile.isFile) emptyList()
        else json.decodeFromString<List<WebSubSubscription>>(webSubFile.readText(StandardCharsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeWebSubSubscriptions(subscriptions: List<WebSubSubscription>) =
        writeJson(webSubFile, json.encodeToString(subscriptions))

    private fun writeJson(file: File, value: String) {
        newsDir.mkdirs()
        val temporary = File(file.absolutePath + ".tmp")
        temporary.writeText(value, StandardCharsets.UTF_8)
        // On Android/Linux rename replaces an existing file atomically; deleting
        // first would leave a window where a crash loses the whole cache.
        if (!temporary.renameTo(file)) throw IllegalStateException("Could not save ${file.name}")
    }

    private inline fun <reified T> readStagedList(file: File): List<T>? {
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString<List<T>>(file.readText(StandardCharsets.UTF_8))
        }.getOrNull()
    }

    private companion object {
        const val USER_AGENT = "CITIGEN/1.0 (newspaper RSS reader)"
        const val KEY_TICKER_TOPIC = "ticker_topic"
        const val KEY_SELECTED_REGION = "selected_region"
        const val KEY_SELECTED_TOPIC_ID = "selected_topic_id"
        const val KEY_SELECTED_PAPER_ID = "selected_paper_id"
        const val KEY_VIEW_MODE = "view_mode"
        const val KEY_FETCH_MODE = "fetch_mode"
        const val KEY_DISCOVERY_ENGINE = "discovery_engine"
        const val KEY_NEWS_BACKGROUND = "news_background_refresh"
        const val KEY_WEBSUB_CALLBACK = "websub_callback"
        const val FEEDS_BACKUP_PATH = "newspapers/feeds.json"
        const val ARTICLES_BACKUP_PATH = "newspapers/articles.json"
        const val TOPICS_BACKUP_PATH = "newspapers/topics.json"
        const val WEBSUB_BACKUP_PATH = "newspapers/websub.json"
        val RETIRED_FEED_IDS = setOf(
            "us-pbs-newshour",
            "uk-reuters",
            "ro-romania-libera",
        )
        val STARTER_FEED_URL_FIXES = mapOf(
            "us-cnn-rss" to "https://rss.cnn.com/rss/edition.rss",
            "ro-hotnews" to "https://www.hotnews.ro/rss/",
            "ro-curierul-national" to "https://curierulnational.ro/feed",
        )
        const val MAX_ARTICLES = 600
        const val ARCHIVE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
        const val MAX_ARCHIVE_ARTICLES = 6_000
        const val MAX_PER_FEED = 25
        const val MAX_FEED_BYTES = 2_000_000
        const val MAX_ARTICLE_BYTES = 3_000_000
        const val MAX_ARTICLE_TEXT_CHARS = 60_000
        const val CONTENT_SELECTORS =
            "article, [itemprop=articleBody], .article-body, .story-body, .post-content, main"
    }
}
