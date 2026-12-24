package com.citigen.reader

import android.app.Application
import android.content.ComponentCallbacks2
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.citigen.reader.art.ArtImageCache
import com.citigen.reader.art.ArtWallpaperController
import com.citigen.reader.art.ArtWallpaperStore
import com.citigen.reader.art.initializeArtRotation
import com.citigen.reader.covers.BookCoverFetcher
import com.citigen.reader.data.db.CitigenDatabase
import com.citigen.reader.data.dictionary.DocumentFormat
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import com.citigen.reader.data.discovery.DiscoveryCatalogs
import com.citigen.reader.data.discovery.DiscoveryRepository
import com.citigen.reader.data.publicbooks.PublicBookDownloader
import com.citigen.reader.data.publicbooks.PublicBookRepository
import com.citigen.reader.data.repository.AiCircuitBreaker
import com.citigen.reader.data.repository.AiModelManager
import com.citigen.reader.data.repository.AiSettingsStore
import com.citigen.reader.data.repository.BookCompanionRepository
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.DownloadQueueRepository
import com.citigen.reader.data.repository.FontRepository
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TranslationJobRepository
import com.citigen.reader.data.repository.VocabularyRepository
import com.citigen.reader.data.research.ResearchFilterStore
import com.citigen.reader.data.scientific.DownloadedPapersRepository
import com.citigen.reader.data.scientific.PaperLibraryImporter
import com.citigen.reader.data.scientific.ScientificArticlesRepository
import com.citigen.reader.data.scientific.WebSearchBridge
import com.citigen.reader.data.translation.TranslationModuleRouter
import com.citigen.reader.jobs.CoverAutoFetchWorker
import com.citigen.reader.jobs.NewsRefreshScheduler
import com.citigen.reader.jobs.enqueueBookDownloadQueue
import com.citigen.reader.news.NewspaperRepository
import com.citigen.reader.reader.DjvuBitmapRenderer
import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.PdfiumRuntime
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.tts.TtsController
import com.citigen.reader.ui.components.PageCurlBitmapCache
import com.citigen.reader.ui.components.PdfPageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class CitigenApp : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.10)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(true)
            .build()
            .also { coilLoader = it }

    @Volatile
    private var coilLoader: ImageLoader? = null

    companion object {
        @Volatile
        lateinit var instance: CitigenApp
            private set

        fun instanceOrNull(): CitigenApp? =
            if (::instance.isInitialized) instance else null
    }

    @Volatile
    var lastReaderDiagnostics: String = "No reader has been opened in this process yet."
        private set

    fun setReaderDiagnostics(value: String) {
        lastReaderDiagnostics = value
    }

    val database: CitigenDatabase by lazy { CitigenDatabase.get(this) }
    val parserRegistry: DocumentParserRegistry by lazy { DocumentParserRegistry() }
    val bookCoverFetcher: BookCoverFetcher by lazy { BookCoverFetcher(this, database.bookDao()) }
    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(this, database.bookDao(), parserRegistry, bookCoverFetcher)
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val fontRepository: FontRepository by lazy { FontRepository(this) }
    val dictionaryRepository: DictionaryRepository by lazy {
        DictionaryRepository(libraryRepository, settingsRepository)
    }
    val offlineDictionaryManager: OfflineDictionaryManager by lazy { OfflineDictionaryManager(this) }
    val vocabularyRepository: VocabularyRepository by lazy {
        VocabularyRepository(database.vocabularyDao())
    }
    val aiSettingsStore: AiSettingsStore by lazy { AiSettingsStore(this) }
    val aiModelManager: AiModelManager by lazy { AiModelManager(this) }
    val translationRouter: TranslationModuleRouter by lazy {
        TranslationModuleRouter(settingsRepository, aiSettingsStore)
    }
    val bookCompanionRepository: BookCompanionRepository by lazy {
        BookCompanionRepository(
            libraryRepository = libraryRepository,
            parsers = parserRegistry,
            configProvider = { val s = settingsRepository.settings.value; com.citigen.reader.data.repository.mergeRoutingConfig(s.ai, s.translation, aiSettingsStore.currentConfig()) },
            translationModuleProvider = {
                settingsRepository.settings.value.translation.module
            },
            pageTranslator = { pages, sourceLanguage, targetLanguage, onProgress ->
                translationRouter.translateWholeBook(
                    pages = pages,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    onProgress = onProgress,
                ).map { it.text }
            },
        )
    }
    val bookCompanionSessionManager: com.citigen.reader.data.repository.BookCompanionSessionManager by lazy {
        com.citigen.reader.data.repository.BookCompanionSessionManager(applicationContext, bookCompanionRepository, aiSettingsStore, settingsRepository)
    }

    val readingStatsRepository: ReadingStatsRepository by lazy {
        ReadingStatsRepository(database.readingStatsDao())
    }
    val ttsController: TtsController by lazy { TtsController(this) }
    val artWallpaperStore: ArtWallpaperStore by lazy { ArtWallpaperStore(this) }

    private val artImageCacheLazy = lazy { ArtImageCache(this) }
    val artImageCache: ArtImageCache by artImageCacheLazy

    val artWallpaperController: ArtWallpaperController by lazy {
        ArtWallpaperController(
            context = this,
            store = artWallpaperStore,
            imageCache = artImageCache,
        )
    }
    val publicBookRepository: PublicBookRepository by lazy { PublicBookRepository() }
    val publicBookDownloader: PublicBookDownloader by lazy { PublicBookDownloader(this) }
    val catalogStore by lazy { com.citigen.reader.data.opds.CatalogStore(this) }
    val catalogHttpClient by lazy { com.citigen.reader.data.opds.CatalogHttpClient() }
    val opdsFeedCache by lazy { com.citigen.reader.data.opds.OpdsFeedCache(cacheDir) }
    val catalogRepository by lazy {
        com.citigen.reader.data.opds.CatalogRepository(catalogStore, catalogHttpClient, opdsFeedCache, publicBookRepository)
    }
    val catalogDownloadManager by lazy {
        com.citigen.reader.data.opds.CatalogDownloadManager(
            catalogHttpClient,
            catalogStore,
            java.io.File(cacheDir, "opds_downloads"),
        )
    }
    val downloadQueueRepository: DownloadQueueRepository by lazy {
        DownloadQueueRepository(
            dao = database.downloadQueueDao(),
            downloader = publicBookDownloader,
            libraryRepository = libraryRepository,
            scheduleWork = { enqueueBookDownloadQueue(this) },
        )
    }
    val discoveryRepository: DiscoveryRepository by lazy {
        DiscoveryRepository(
            dao = database.discoveryDao(),
            catalogs = DiscoveryCatalogs(publicBookRepository),
            publicBooks = publicBookRepository,
            downloader = publicBookDownloader,
            settingsRepository = settingsRepository,
        )
    }
    val scientificArticlesRepository: ScientificArticlesRepository by lazy {
        ScientificArticlesRepository(this)
    }
    val translationJobRepository: TranslationJobRepository by lazy {
        TranslationJobRepository(
            dao = database.translationJobDao(),
            storageDir = File(filesDir, "translation_jobs"),
        )
    }
    val paperLibraryImporter: PaperLibraryImporter by lazy {
        PaperLibraryImporter(libraryRepository)
    }
    val downloadedPapersRepository: DownloadedPapersRepository by lazy {
        DownloadedPapersRepository(this, libraryRepository)
    }

    private val newspaperRepositoryLazy = lazy { NewspaperRepository(this) }
    val newspaperRepository: NewspaperRepository by newspaperRepositoryLazy

    val researchFilterStore: ResearchFilterStore by lazy { ResearchFilterStore() }

    private val appIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val foregroundWorkStarted = AtomicBoolean(false)

    val aiTestScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val backgroundHealthScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val sourceHealthStore: com.citigen.reader.viewmodel.SourceHealthStore by lazy {
        com.citigen.reader.viewmodel.SourceHealthStore(this)
    }

    val pendingNavRoute = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val openBookRequests = Channel<String>(Channel.BUFFERED)
    val openAiRequests = Channel<Pair<String, Int>>(Channel.BUFFERED)

    private val _dictionaryRequests = MutableStateFlow<DictionaryLookupRequest?>(null)
    val dictionaryRequests: StateFlow<DictionaryLookupRequest?> = _dictionaryRequests

    fun requestDictionary(request: DictionaryLookupRequest) {
        _dictionaryRequests.value = request
    }

    fun clearDictionaryRequest() {
        _dictionaryRequests.value = null
    }

    fun onDefineWord(
        selectedWord: String,
        format: DocumentFormat,
        sentence: String? = null,
        bookId: String? = null,
        bookTitle: String? = null,
        locator: String? = null,
    ) {
        val word = selectedWord.trim().take(200)
        if (word.isBlank()) return
        requestDictionary(
            DictionaryLookupRequest(
                word = word,
                sentence = sentence,
                bookId = bookId,
                bookTitle = bookTitle,
                locator = locator,
                format = format,
            ),
        )
    }

    private val _externalImportError = MutableStateFlow<String?>(null)
    val externalImportError: StateFlow<String?> = _externalImportError

    fun reportExternalImportError(message: String?) {
        _externalImportError.value = message
    }

    fun clearCrashLog() {
        CrashLogger.clear(this)
        lastCrashText = null
    }

    fun onForegroundActivityResumed(source: String) {
        if (!foregroundWorkStarted.compareAndSet(false, true)) return
        CrashLogger.note(applicationContext, "Foreground work started by $source")

        appIoScope.launch {
            delay(1_000L)
            runCatching {
                val activeJobs = translationJobRepository.jobs.first().filter {
                    it.status == com.citigen.reader.data.model.TranslationJob.STATUS_RUNNING ||
                    it.status == com.citigen.reader.data.model.TranslationJob.STATUS_QUEUED
                }
                for (job in activeJobs) {
                    com.citigen.reader.jobs.enqueueTranslationJob(this@CitigenApp, job.id)
                }
            }
            runCatching { NewsRefreshScheduler.schedule(this@CitigenApp) }
            runCatching { CoverAutoFetchWorker.schedule(this@CitigenApp) }
        }
        appIoScope.launch {
            delay(3_500L)
            runCatching { initializeArtRotation(this@CitigenApp) }
        }
        appIoScope.launch {
            delay(8_000L)
            runCatching { bookCoverFetcher.backfillMissingCovers(libraryRepository.allBooks()) }
        }
    }

    @Volatile
    var lastCrashText: String? = null
        private set

    override fun onCreate() {
        CrashLogger.install(applicationContext)
        CrashLogger.note(applicationContext, "App process created")
        super.onCreate()
        SafeModeGuard.onAppStart(this)
        AiCircuitBreaker.init(this)
        instance = this
        lastCrashText = CrashLogger.readLastCrash(this)
        WebSearchBridge.configureTavily { aiSettingsStore.currentConfig().tavilyApiKey }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            if (artImageCacheLazy.isInitialized()) {
                artImageCache.clearMemoryCache()
            }
            coilLoader?.memoryCache?.clear()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            PageCurlBitmapCache.clear()
            PdfKiteRuntime.invalidate()
            PdfiumRuntime.invalidate()
            DjvuBitmapRenderer.invalidate()
            PdfPageView.clearAllSharedCache()
            TextExtractor.clearOcrCache()
            if (newspaperRepositoryLazy.isInitialized()) {
                runCatching { newspaperRepository.clearArticleTextCache() }
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        PageCurlBitmapCache.clear()
        PdfKiteRuntime.invalidate()
        PdfiumRuntime.invalidate()
        DjvuBitmapRenderer.invalidate()
        PdfPageView.clearAllSharedCache()
        TextExtractor.clearOcrCache()
        if (artImageCacheLazy.isInitialized()) {
            artImageCache.clearMemoryCache()
        }
        coilLoader?.memoryCache?.clear()
        if (newspaperRepositoryLazy.isInitialized()) {
            runCatching { newspaperRepository.clearArticleTextCache() }
        }
    }
}
