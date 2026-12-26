package com.citigen.reader.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.AlertDialog
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.citigen.reader.EpubReaderActivity
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.data.model.isEpub
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.jobs.enqueueTranslationJob
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.BookCompanionRepository
import com.citigen.reader.data.repository.BackupRepository
import com.citigen.reader.data.repository.DeviceScanPreferences
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.VocabularyRepository
import com.citigen.reader.data.repository.FontRepository
import com.citigen.reader.data.repository.LibraryLayout
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.scientific.ScientificSource
import com.citigen.reader.domain.LibraryFormatGroup
import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.tts.TtsController
import com.citigen.reader.ui.components.DictionaryLookupBottomSheet
import com.citigen.reader.ui.theme.AppThemeCatalog
import com.citigen.reader.ui.modern.ModernTokens
import com.citigen.reader.art.ArtImportViewModel
import com.citigen.reader.art.ImportSheetUiState
import com.citigen.reader.news.NewspaperRepository
import com.citigen.reader.news.NewsArticleItem
import com.citigen.reader.news.NewspapersSearchScreen
import com.citigen.reader.news.NewspaperArticleReaderScreen
import com.citigen.reader.news.NewsViewModel
import com.citigen.reader.ui.TtsMiniPlayer
import com.citigen.reader.viewmodel.BookCompanionViewModel
import com.citigen.reader.viewmodel.ArtWallpaperViewModel
import com.citigen.reader.viewmodel.BackupViewModel
import com.citigen.reader.viewmodel.DeviceScanViewModel
import com.citigen.reader.viewmodel.DictionariesViewModel
import com.citigen.reader.viewmodel.DictionaryViewModel
import com.citigen.reader.viewmodel.DownloadedPapersViewModel
import com.citigen.reader.viewmodel.AudiobookViewModel
import com.citigen.reader.viewmodel.FindBooksViewModel
import com.citigen.reader.viewmodel.RadioViewModel
import com.citigen.reader.viewmodel.HomeViewModel
import com.citigen.reader.data.repository.LibraryIndexRepository
import com.citigen.reader.viewmodel.LibrarySearchViewModel
import com.citigen.reader.viewmodel.LibraryViewModel
import com.citigen.reader.viewmodel.ReaderViewModel
import com.citigen.reader.viewmodel.ResearchDirectoryViewModel
import com.citigen.reader.viewmodel.ScientificArticlesViewModel
import com.citigen.reader.viewmodel.SourceHealthViewModel
import com.citigen.reader.viewmodel.TranslationProgressViewModel
import com.citigen.reader.viewmodel.StatsViewModel
import com.citigen.reader.viewmodel.VocabularyViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.citigen.reader.ui.notebook.NotebookScreen
import com.citigen.reader.ui.ai.StandaloneAiScreen
import com.citigen.reader.ui.standalone.StandaloneDictionaryScreen
import com.citigen.reader.viewmodel.NotebookViewModel

internal object Route {
    const val HOME = "home"
    const val ART = "art"
    const val FIND_BOOKS = "find_books"
    const val AUDIOBOOKS = "audiobooks"
    const val RADIO = "radio"

    const val SCIENTIFIC_ARTICLES = "scientific_articles"
    const val SCIENTIFIC_SEARCH = "scientific_search?source={source}&query={query}"
    const val RESEARCH_DIRECTORY = "research_directory"
    const val DOWNLOADED_PAPERS = "downloaded_papers"
    const val LIBRARY = "library?format={format}"
    const val LIBRARY_SEARCH = "library_search"
    const val SETTINGS = "settings"
    const val API_KEYS_GUIDE = "api_keys_guide"
    const val SOURCE_HEALTH = "source_health"
    const val TRANSLATION_PROGRESS = "translation_progress"
    const val READER = "reader"

    const val DICTIONARY = "dictionary"
    const val STANDALONE_DICTIONARY = "standalone_dictionary"
    const val DICTIONARIES = "dictionaries"
    const val VOCABULARY = "vocabulary"
    const val NOTEBOOK = "notebook"
    const val GENERAL_AI = "general_ai"
    const val AI = "ai"
    const val STATS = "stats"
    const val NEWSPAPERS = "newspapers"
    const val NEWS_READER = "news_reader"

    fun library(format: LibraryFormatGroup = LibraryFormatGroup.ALL) =
        "library?format=${format.name}"

    fun scientificSearch(source: ScientificSource, query: String) =
        "scientific_search?source=${source.name}&query=${Uri.encode(query)}"

}

@Composable
fun ReaderApp(
    libraryRepository: LibraryRepository,
    settingsRepository: SettingsRepository,
    fontRepository: FontRepository,
    dictionaryRepository: DictionaryRepository,
    vocabularyRepository: VocabularyRepository,
    bookCompanionRepository: BookCompanionRepository,
    readingStatsRepository: ReadingStatsRepository,
    ttsController: TtsController,
    newspaperRepository: NewspaperRepository? = null,
    parsers: DocumentParserRegistry,
    openBookRequests: Channel<String>,
    openAiRequests: Channel<Pair<String, Int>>,
    externalImportError: StateFlow<String?>,
    onClearExternalImportError: () -> Unit,
    artImportViewModel: ArtImportViewModel,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val readerApp = context.applicationContext as CitigenApp
    val dictionaryRequest by readerApp.dictionaryRequests.collectAsStateWithLifecycle()
    val artImportState by artImportViewModel.sheetState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val importError by externalImportError.collectAsStateWithLifecycle()

    val artImportVisible = artImportState !is ImportSheetUiState.Hidden
    LaunchedEffect(artImportVisible) {
        if (artImportVisible) {
            navController.navigate(Route.ART) { launchSingleTop = true }
        }
    }
    var firstLibraryBookId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        libraryRepository.observeBooks().collect { books ->
            firstLibraryBookId = books.firstOrNull()?.id
        }
    }
    val newsViewModel: NewsViewModel? = newspaperRepository?.let { repository ->
        viewModel(
            factory = viewModelFactory {
                initializer { NewsViewModel(repository) }
            },
        )
    }
    val audiobookViewModel: AudiobookViewModel = viewModel()
    val radioViewModel: RadioViewModel = viewModel()
    val audiobookState by audiobookViewModel.uiState.collectAsStateWithLifecycle()
    val radioState by radioViewModel.uiState.collectAsStateWithLifecycle()
    var activeNewsArticle by remember { mutableStateOf<com.citigen.reader.news.NewsArticleItem?>(null) }

    val deviceScanViewModel: DeviceScanViewModel = viewModel(
        factory = viewModelFactory {
            initializer { DeviceScanViewModel(context.applicationContext, libraryRepository) }
        },
    )
    val deviceScanState by deviceScanViewModel.uiState.collectAsStateWithLifecycle()
    val deviceScanPreferences = remember { DeviceScanPreferences(context.applicationContext) }
    var showFirstRunScanPrompt by rememberSaveable {
        mutableStateOf(deviceScanPreferences.shouldPrompt())
    }
    var showStoragePermissionDialog by rememberSaveable { mutableStateOf(false) }
    var waitingForStoragePermission by rememberSaveable { mutableStateOf(false) }
    val currentWaitingForPermission by rememberUpdatedState(waitingForStoragePermission)

    val requestReadStorage = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        waitingForStoragePermission = false
        deviceScanViewModel.refreshPermission()
        if (granted) {
            deviceScanViewModel.startDeviceScan()
        } else {
            showStoragePermissionDialog = true
        }
    }
    val manageStorage = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        waitingForStoragePermission = false
        deviceScanViewModel.refreshPermission()
        if (deviceScanViewModel.hasAccess()) {
            deviceScanViewModel.startDeviceScan()
        } else {
            showStoragePermissionDialog = true
        }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) deviceScanViewModel.scanFolder(uri)
    }

    fun dismissFirstRunScanPrompt() {
        deviceScanPreferences.markPromptShown()
        showFirstRunScanPrompt = false
    }

    fun requestDeviceScan() {
        if (deviceScanViewModel.hasAccess()) {
            deviceScanViewModel.startDeviceScan()
            android.widget.Toast.makeText(
                context,
                com.citigen.reader.ui.AppStrings.tr(context, "Scanning for books in the background — you can keep reading."),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            waitingForStoragePermission = true
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            val ok = listOf(
                intent,
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            ).any { runCatching { manageStorage.launch(it) }.isSuccess }
            if (!ok) { waitingForStoragePermission = false; showStoragePermissionDialog = true }
        } else {
            requestReadStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event != androidx.lifecycle.Lifecycle.Event.ON_RESUME || !currentWaitingForPermission) return
                waitingForStoragePermission = false
                deviceScanViewModel.refreshPermission()
                if (deviceScanViewModel.hasAccess()) {
                    deviceScanViewModel.startDeviceScan()
                } else {
                    showStoragePermissionDialog = true
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) { deviceScanViewModel.refreshPermission() }

    // Final routing guard: every open request for a .epub goes to Readium,
    // even if it arrived through the generic Compose reader channel.
    fun openBookById(bookId: String) {
        scope.launch {
            val book = libraryRepository.getBook(bookId)
            if (book?.isEpub == true) {
                context.startActivity(
                    Intent(context, EpubReaderActivity::class.java).apply {
                        putExtra(EpubReaderActivity.EXTRA_PATH, book.filePath)
                    },
                )
            } else {
                navController.navigate("${Route.READER}/$bookId") {
                    launchSingleTop = true
                }
            }
        }
    }

    // A history entry reopens at its recorded position. EPUBs use the exact
    // Readium locator; other formats pass chapter/page to the reader ViewModel.
    fun openHistoryEvent(event: PageHistoryEvent) {
        scope.launch {
            val book = libraryRepository.getBook(event.bookId) ?: return@launch
            if (book.isEpub) {
                context.startActivity(
                    Intent(context, EpubReaderActivity::class.java).apply {
                        putExtra(EpubReaderActivity.EXTRA_PATH, book.filePath)
                        event.locatorJson?.let { putExtra(EpubReaderActivity.EXTRA_LOCATOR, it) }
                    },
                )
            } else {
                navController.navigate(
                    "${Route.READER}/${book.id}?chapter=${event.chapterIndex}&page=${event.pageIndex}",
                ) { launchSingleTop = true }
            }
        }
    }

    CompositionLocalProvider(LocalAppLanguage provides settings.language) {
    if (importError != null) {
        AlertDialog(
            onDismissRequest = onClearExternalImportError,
            title = { Text("Could not open document") },
            text = { Text(importError.orEmpty()) },
            confirmButton = {
                TextButton(onClick = onClearExternalImportError) { Text("OK") }
            },
        )
    }

    if (showFirstRunScanPrompt && !deviceScanState.isScanning &&
        deviceScanState.message == null && !showStoragePermissionDialog
    ) {
        AlertDialog(
            onDismissRequest = ::dismissFirstRunScanPrompt,
            title = { Text("Find books on this device?") },
            text = {
                Text(
                    "CITIGEN can search shared storage for books and add them to your library. " +
                        "Android will ask you to allow All files access. Other apps' private data cannot be scanned.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    dismissFirstRunScanPrompt()
                    requestDeviceScan()
                }) { Text("Scan device") }
            },
            dismissButton = {
                TextButton(onClick = ::dismissFirstRunScanPrompt) { Text("Not now") }
            },
        )
    }

    if (showStoragePermissionDialog && !deviceScanState.isScanning) {
        AlertDialog(
            onDismissRequest = { showStoragePermissionDialog = false },
            title = { Text("Storage access needed") },
            text = {
                Text(
                    deviceScanState.permissionMessage
                        ?: "Android needs All files access to search shared storage. You can also choose one folder instead.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showStoragePermissionDialog = false
                    deviceScanViewModel.clearPermissionMessage()
                    requestDeviceScan()
                }) { Text("Open settings") }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = {
                        showStoragePermissionDialog = false
                        deviceScanViewModel.clearPermissionMessage()
                        folderPicker.launch(null)
                    }) { Text("Choose folder") }
                    TextButton(onClick = {
                        showStoragePermissionDialog = false
                        deviceScanViewModel.clearPermissionMessage()
                    }) { Text("Cancel") }
                }
            },
        )
    }

    LaunchedEffect(deviceScanState.isScanning, deviceScanState.message) {
        val msg = deviceScanState.message
        if (!deviceScanState.isScanning && msg != null) {
            android.widget.Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, msg), android.widget.Toast.LENGTH_LONG).show()
            deviceScanViewModel.clearMessage()
        }
    }

    val pendingNavRoute by readerApp.pendingNavRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pendingNavRoute) {
        val route = pendingNavRoute ?: return@LaunchedEffect
        readerApp.pendingNavRoute.value = null
        navController.navigate(route) { launchSingleTop = true; restoreState = true }
    }

    LaunchedEffect(Unit) {
        for (bookId in openBookRequests) {
            openBookById(bookId)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        readerApp.downloadQueueRepository.completedBooks.collect { book ->
            val isForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            val inReader = navController.currentDestination?.route?.startsWith(Route.READER) == true
            if (isForeground && !inReader) {
                openBookById(book.id)
            } else if (isForeground) {
                android.widget.Toast.makeText(
                    context,
                    com.citigen.reader.ui.AppStrings.tr(context, "Downloaded \"${book.title}\" — saved to library."),
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        for ((bookId, chapterIndex) in openAiRequests) {
            navController.navigate("${Route.AI}/$bookId/$chapterIndex") {
                launchSingleTop = true
            }
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(Route.HOME) { inclusive = route == Route.HOME }
            launchSingleTop = true
        }
    }

    /** Opens the standalone General AI Assistant, isolated from any book chat. */
    fun openUniversalAi() {
        navigateTopLevel(Route.GENERAL_AI)
    }

    val radioActive = radioState.activeStation != null &&
        (radioState.isPlaying || radioState.isConnecting)
    val audiobookActive = audiobookState.activeBook != null &&
        (audiobookState.isPlaying || audiobookState.isBuffering)

    val dynamicIslandMedia = when {
        audiobookActive && (!radioActive || audiobookState.isPlaying) -> DynamicIslandMedia(
            isRadio = false,
            title = audiobookState.activeBook?.title.orEmpty(),
            subtitle = if (audiobookState.isBuffering) {
                "Buffering audiobook..."
            } else {
                buildString {
                    append(audiobookState.currentChapter?.title ?: "Audiobook")
                    if (audiobookState.playbackSpeed != 1.0f) {
                        append(" • ${audiobookState.playbackSpeed}×")
                    }
                }
            },
            isBuffering = audiobookState.isBuffering,
            onOpenScreen = { navigateTopLevel(Route.AUDIOBOOKS) },
            onPause = { audiobookViewModel.togglePlayPause() },
        )
        radioActive -> DynamicIslandMedia(
            isRadio = true,
            title = radioState.activeStation?.name.orEmpty(),
            subtitle = when {
                radioState.isConnecting -> "Connecting stream..."
                !radioState.nowPlayingTrack.isNullOrBlank() -> radioState.nowPlayingTrack.orEmpty()
                else -> "Live radio"
            },
            isBuffering = radioState.isConnecting,
            onOpenScreen = { navigateTopLevel(Route.RADIO) },
            onPause = { radioViewModel.togglePlayPause() },
        )
        else -> null
    }

    val activeAppTheme = AppThemeCatalog.resolve(
        settings.appThemePresetId,
        settings.customAppThemeAccentArgb,
        settings.customAppThemeSurfaceArgb,
    )
    val appThemeRoutes = setOf(
        Route.NEWSPAPERS,
        Route.FIND_BOOKS,
        Route.SCIENTIFIC_ARTICLES,
        Route.SCIENTIFIC_SEARCH,
        Route.GENERAL_AI,
        Route.RADIO,
        Route.AUDIOBOOKS,
        Route.SETTINGS,
    )

    CitigenAdaptiveScaffold(
        navController = navController,
        dynamicIsland = dynamicIslandMedia,
        appTheme = activeAppTheme,
        appThemeRoutes = appThemeRoutes,
    ) {
    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = Route.HOME,
            modifier = Modifier.fillMaxSize(),
        ) {
        composable(Route.HOME) {
            val viewModel: HomeViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { HomeViewModel(libraryRepository, readingStatsRepository) }
                },
            )
            HomeScreen(
                viewModel = viewModel,
                onOpenBook = { bookId -> openBookById(bookId) },
                onOpenFormat = { format -> navController.navigate(Route.library(format)) },
                onOpenLibrary = { navController.navigate(Route.library()) },
                onFindBooks = { navController.navigate(Route.FIND_BOOKS) },
                onAudiobooks = { navController.navigate(Route.AUDIOBOOKS) },
                onRadio = { navController.navigate(Route.RADIO) },
                onScientificArticles = { navController.navigate(Route.SCIENTIFIC_ARTICLES) },
                newsViewModel = newsViewModel,
                onOpenNewspapers = { navController.navigate(Route.NEWSPAPERS) },
                onReadNewsArticle = { article ->
                    activeNewsArticle = article
                    newsViewModel?.openArticle(article)
                    navController.navigate(Route.NEWS_READER)
                },
                dailyGoal = settings.dailyPageGoal,
                weeklyGoal = settings.weeklyPageGoal,
                onStats = { navController.navigate(Route.STATS) },
            )
        }

        composable(Route.NEWSPAPERS) {
            val vm = newsViewModel
            if (vm != null) {
                NewspapersSearchScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onReadArticle = { article ->
                        activeNewsArticle = article
                        vm.openArticle(article)
                        navController.navigate(Route.NEWS_READER)
                    },
                )
            }
        }

        composable(Route.NEWS_READER) {
            val vm = newsViewModel
            if (vm != null) {
                val readerState by vm.readerState.collectAsStateWithLifecycle()
                NewspaperArticleReaderScreen(
                    state = readerState,
                    settingsRepository = settingsRepository,
                    translationRouter = readerApp.translationRouter,
                    onBack = {
                        vm.closeArticle()
                        navController.popBackStack()
                    },
                    onOpenBrowser = {
                        val url = readerState.article?.articleUrl
                            ?: activeNewsArticle?.articleUrl
                        url?.takeIf { it.isNotBlank() }?.let { target ->
                            scope.launch {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                }
                            }
                        }
                    },
                )
            }
        }

        composable(Route.FIND_BOOKS) {
            val viewModel: com.citigen.reader.viewmodel.OpdsCatalogViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        com.citigen.reader.viewmodel.OpdsCatalogViewModel(
                            repository = readerApp.catalogRepository,
                            downloadManager = readerApp.catalogDownloadManager,
                            libraryRepository = readerApp.libraryRepository,
                            importFile = { dl ->
                                try {
                                    readerApp.libraryRepository.importDownloadedFile(
                                        source = dl.file,
                                        displayName = dl.file.name,
                                        sourceUrl = dl.entry.detailUrl ?: dl.sourceUrl,
                                    )
                                } finally {
                                    dl.file.delete()
                                }
                            },
                        )
                    }
                },
            )
            OpdsCatalogScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onOpenBook = { bookId -> openBookById(bookId) },
                onOpenWebUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
            )
        }

        composable(Route.AUDIOBOOKS) {
            AudiobooksScreen(
                viewModel = audiobookViewModel,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.RADIO) {
            RadioScreen(
                viewModel = radioViewModel,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.SCIENTIFIC_ARTICLES) {
            val owner = androidx.compose.ui.platform.LocalContext.current as? androidx.activity.ComponentActivity
            val viewModel: ScientificArticlesViewModel = viewModel(
                viewModelStoreOwner = owner ?: checkNotNull(navController.currentBackStackEntry),
                key = "shared_scientific_vm",
                factory = viewModelFactory {
                    initializer {
                        ScientificArticlesViewModel(
                            repository = readerApp.scientificArticlesRepository,
                            importer = readerApp.paperLibraryImporter,
                            settingsRepository = settingsRepository,
                            filterStore = readerApp.researchFilterStore,
                        )
                    }
                },
            )
            ScientificArticlesScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onOpenDownloadedPapers = { navController.navigate(Route.DOWNLOADED_PAPERS) },
                onOpenBook = { bookId -> openBookById(bookId) },
                onOpenResearchDirectory = {
                    navController.navigate(Route.RESEARCH_DIRECTORY) { launchSingleTop = true }
                },
                onOpenSettings = { navController.navigate(Route.SETTINGS) },
                onOpenApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
            )
        }

        composable(
            route = Route.SCIENTIFIC_SEARCH,
            arguments = listOf(
                navArgument("source") {
                    type = NavType.StringType
                    defaultValue = ScientificSource.ALL.name
                },
                navArgument("query") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            val initialSource = runCatching {
                ScientificSource.valueOf(
                    entry.arguments?.getString("source") ?: ScientificSource.ALL.name,
                )
            }.getOrDefault(ScientificSource.ALL)
            val initialQuery = entry.arguments?.getString("query").orEmpty()
            val viewModel: ScientificArticlesViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        ScientificArticlesViewModel(
                            repository = readerApp.scientificArticlesRepository,
                            importer = readerApp.paperLibraryImporter,
                            settingsRepository = settingsRepository,
                            filterStore = readerApp.researchFilterStore,
                            initialQuery = initialQuery,
                            initialSource = initialSource,
                        )
                    }
                },
            )
            LaunchedEffect(viewModel, initialQuery) {
                if (initialQuery.isNotBlank()) viewModel.autoSearchOnce()
            }
            ScientificArticlesScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onOpenDownloadedPapers = { navController.navigate(Route.DOWNLOADED_PAPERS) },
                onOpenBook = { bookId -> openBookById(bookId) },
                onOpenResearchDirectory = {
                    navController.navigate(Route.RESEARCH_DIRECTORY) { launchSingleTop = true }
                },
                onOpenSettings = { navController.navigate(Route.SETTINGS) },
                onOpenApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
            )
        }

        composable(Route.RESEARCH_DIRECTORY) {
            val viewModel: ResearchDirectoryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        ResearchDirectoryViewModel(
                            noteDao = readerApp.database.researchResourceNoteDao(),
                            filterStore = readerApp.researchFilterStore,
                        )
                    }
                },
            )
            ResearchDirectoryScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onSearchInApp = { source, query ->
                    navController.navigate(Route.scientificSearch(source, query))
                },
                onSearchAll = { query ->
                    navController.navigate(Route.scientificSearch(ScientificSource.ALL, query))
                },
            )
        }

        composable(Route.DOWNLOADED_PAPERS) {
            val viewModel: DownloadedPapersViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DownloadedPapersViewModel(
                            repository = readerApp.downloadedPapersRepository,
                            importer = readerApp.paperLibraryImporter,
                        )
                    }
                },
            )
            DownloadedPapersScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onOpenBook = { bookId -> openBookById(bookId) },
            )
        }

        composable(
            route = Route.LIBRARY,
            arguments = listOf(navArgument("format") {
                type = NavType.StringType
                defaultValue = LibraryFormatGroup.ALL.name
            }),
        ) { entry ->
            val initialFormat = runCatching {
                LibraryFormatGroup.valueOf(entry.arguments?.getString("format") ?: LibraryFormatGroup.ALL.name)
            }.getOrDefault(LibraryFormatGroup.ALL)
            val viewModel: LibraryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { LibraryViewModel(libraryRepository, initialFormat) }
                },
            )
            LibraryScreen(
                viewModel = viewModel,
                libraryLayout = settings.libraryLayout,
                onSelectLayout = { layout -> settingsRepository.update { it.copy(libraryLayout = layout) } },
                onOpenBook = { bookId -> openBookById(bookId) },
                onAi = { bookId -> navController.navigate("${Route.AI}/$bookId/0") },
                onSearchEverything = { navController.navigate(Route.LIBRARY_SEARCH) },
                onOpenNotebook = { navController.navigate(Route.NOTEBOOK) },
                onScanDevice = ::requestDeviceScan,
                isScanningDevice = deviceScanState.isScanning,
            )
        }

        composable(Route.LIBRARY_SEARCH) {
            val viewModel: LibrarySearchViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        LibrarySearchViewModel(
                            repository = LibraryIndexRepository(
                                indexDao = readerApp.database.libraryIndexDao(),
                                bookDao = readerApp.database.bookDao(),
                                vocabularyDao = readerApp.database.vocabularyDao(),
                            ),
                        )
                    }
                },
            )
            LibrarySearchScreen(
                viewModel = viewModel,
                onOpenBook = { bookId -> openBookById(bookId) },
                onBack = navController::popBackStack,
            )
        }

        composable(
            route = "${Route.READER}/{bookId}?chapter={chapterIndex}&page={pageIndex}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapterIndex") { type = NavType.IntType; defaultValue = -1 },
                navArgument("pageIndex") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val chapterIndex = entry.arguments?.getInt("chapterIndex")?.takeIf { it >= 0 }
            val pageIndex = entry.arguments?.getInt("pageIndex")?.takeIf { it >= 0 }
            val viewModel: ReaderViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        ReaderViewModel(
                            bookId = bookId,
                            repository = libraryRepository,
                            settingsRepository = settingsRepository,
                            parsers = parsers,
                            tts = ttsController,
                            dictionaryRepository = dictionaryRepository,
                            translationRouter = (context.applicationContext as CitigenApp).translationRouter,
                            statsRepository = readingStatsRepository,
                            requestedChapter = chapterIndex,
                            requestedPage = pageIndex,
                        )
                    }
                },
            )
            ReaderScreen(
                viewModel = viewModel,
                settingsRepository = settingsRepository,
                onBack = navController::popBackStack,
                onOpenAi = { chapter, passage ->
                    val passageArg = passage
                        ?.takeIf { it.isNotBlank() }
                        ?.take(8_000)
                        ?.let { "?passage=${Uri.encode(it)}" }
                        .orEmpty()
                    navController.navigate("${Route.AI}/$bookId/$chapter$passageArg")
                },
                onOpenBook = ::openBookById,
                onDictionaryLookup = readerApp::requestDictionary,
            )
        }

        composable(
            route = "${Route.AI}/{bookId}/{chapterIndex}?passage={passage}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapterIndex") { type = NavType.IntType },
                navArgument("passage") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val chapterIndex = entry.arguments?.getInt("chapterIndex") ?: 0
            val passage = entry.arguments
                ?.getString("passage")
                ?.takeIf { it.isNotBlank() }
            val viewModel: BookCompanionViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        BookCompanionViewModel(readerApp.bookCompanionSessionManager)
                    }
                },
            )
            LaunchedEffect(bookId, chapterIndex, passage) {
                libraryRepository.getBook(bookId)?.let { book ->
                    viewModel.openForBook(
                        bookId = book.id,
                        bookTitle = book.title,
                        bookAuthor = book.author,
                        currentPageZeroBased = chapterIndex,
                        initialPassage = passage,
                    )
                }
            }
            val companionState by viewModel.uiState.collectAsStateWithLifecycle()
            val targetLanguageName = settings.translation.targetLanguage.ifBlank { "English" }
            val targetLanguageCode = remember(targetLanguageName) {
                TranslationLanguages.codeForName(targetLanguageName)
            }
            BookCompanionScreen(
                state = companionState,
                defaultTargetLangCode = targetLanguageCode,
                defaultTargetLangName = targetLanguageName,
                onToggleWebSearch = viewModel::toggleWebSearch,
                onTogglePageScope = viewModel::togglePageScope,
                onSelectEngine = viewModel::selectEngine,
                onSendMessage = viewModel::sendMessage,
                onTranslateSelection = viewModel::translateSelectionNow,
                onClearPassage = viewModel::clearPassage,
                onClearConversation = viewModel::clearConversation,
                onTranslateWholeBook = viewModel::translateWholeBook,
                onStartEpubTranslation = { options ->
                    scope.launch {
                        libraryRepository.getBook(bookId)?.let { book ->
                            val job = readerApp.translationJobRepository.create(
                                book = book,
                                mode = options.mode,
                                targetLanguageCode = options.targetLanguageCode,
                                targetLanguageName = options.targetLanguageName,
                                sourceLanguageCode = options.sourceLanguageCode,
                                sourceLanguageName = options.sourceLanguageName,
                                engineOverride = options.engineOverride,
                                batchScale = options.batchScale,
                            )
                            enqueueTranslationJob(context, job.id)
                            android.widget.Toast.makeText(
                                context,
                                com.citigen.reader.ui.AppStrings.tr(context, "Translation started. Track it in Settings → Translation progress."),
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                },
                onExportWholeBook = viewModel::exportWholeBookText,
                onClearExportedText = viewModel::clearExportedText,
                onDismissError = viewModel::dismissError,
                onSaveNote = { note ->
                    scope.launch {
                        libraryRepository.addBookmark(
                            Bookmark(
                                bookId = bookId,
                                chapterIndex = chapterIndex,
                                label = note.take(500),
                            ),
                        )
                    }
                },
                onJumpToPage = { navController.popBackStack() },
                onOpenWebUrl = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onBack = navController::popBackStack,
                onOpenSettings = { navController.navigate(Route.SETTINGS) },
                onOpenApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
            )
        }

        composable(Route.STATS) {
            val viewModel: StatsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        StatsViewModel(
                            libraryRepository = libraryRepository,
                            statsRepository = readingStatsRepository,
                        )
                    }
                },
            )
            StatsScreen(
                viewModel = viewModel,
                dailyGoal = settings.dailyPageGoal,
                weeklyGoal = settings.weeklyPageGoal,
                onBack = navController::popBackStack,
                onOpenHistoryEvent = ::openHistoryEvent,
            )
        }

        composable(Route.ART) {
            val artWallpaperViewModel: ArtWallpaperViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        val app = context.applicationContext as CitigenApp
                        ArtWallpaperViewModel(
                            context = context.applicationContext,
                            store = app.artWallpaperStore,
                            imageCache = app.artImageCache,
                            controller = app.artWallpaperController,
                            settingsRepository = app.settingsRepository,
                        )
                    }
                },
            )
            ArtScreen(
                viewModel = artWallpaperViewModel,
                importViewModel = artImportViewModel,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.SETTINGS) {
            val backupViewModel: BackupViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        val app = context.applicationContext as CitigenApp
                        BackupViewModel(
                            context = context.applicationContext,
                            repository = BackupRepository(
                                context = context.applicationContext,
                                dao = app.database.bookDao(),
                                statsDao = app.database.readingStatsDao(),
                                vocabularyDao = app.database.vocabularyDao(),
                                researchNoteDao = app.database.researchResourceNoteDao(),
                                settingsRepository = settingsRepository,
                                offlineDictionaryManager = app.offlineDictionaryManager,
                            ),
                        )
                    }
                },
            )
            SettingsScreen(
                settingsRepository = settingsRepository,
                fontRepository = fontRepository,
                aiModelManager = readerApp.aiModelManager,
                backupViewModel = backupViewModel,
                onScanDevice = ::requestDeviceScan,
                onDictionaries = { navController.navigate(Route.DICTIONARIES) },
                onDictionary = { navController.navigate(Route.DICTIONARY) },
                onApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
                onSourceHealth = { navController.navigate(Route.SOURCE_HEALTH) },
                onTranslationProgress = { navController.navigate(Route.TRANSLATION_PROGRESS) },
                onBack = navController::popBackStack,
            )
        }

        composable(Route.API_KEYS_GUIDE) {
            ApiKeysGuideScreen(onBack = navController::popBackStack)
        }

        composable(Route.SOURCE_HEALTH) {
            val viewModel: SourceHealthViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SourceHealthViewModel(
                            repository = readerApp.publicBookRepository,
                            settingsRepository = settingsRepository,
                            scientificRepository = readerApp.scientificArticlesRepository,
                            translationRouter = readerApp.translationRouter,
                            aiSettingsStore = readerApp.aiSettingsStore,
                            store = readerApp.sourceHealthStore,
                        )
                    }
                },
            )
            SourceHealthScreen(viewModel = viewModel, onBack = navController::popBackStack)
        }

        composable(Route.TRANSLATION_PROGRESS) {
            val viewModel: TranslationProgressViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        TranslationProgressViewModel(
                            jobs = readerApp.translationJobRepository,
                            context = context.applicationContext,
                        )
                    }
                },
            )
            TranslationProgressScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onOpenSettings = { navController.navigate(Route.SETTINGS) },
                onOpenApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
            )
        }

        composable(Route.DICTIONARIES) {
            val viewModel: DictionariesViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DictionariesViewModel(
                            manager = (context.applicationContext as CitigenApp).offlineDictionaryManager,
                        )
                    }
                },
            )
            DictionariesScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.DICTIONARY) {
            val viewModel: DictionaryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DictionaryViewModel(
                            dictionaryRepository = dictionaryRepository,
                            vocabularyRepository = vocabularyRepository,
                            settingsRepository = settingsRepository,
                            libraryRepository = libraryRepository,
                        )
                    }
                },
            )
            DictionaryScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
                onVocabulary = { navController.navigate(Route.VOCABULARY) },
            )
        }

        composable(Route.VOCABULARY) {
            val viewModel: VocabularyViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { VocabularyViewModel(vocabularyRepository) }
                },
            )
            VocabularyScreen(
                viewModel = viewModel,
                onBack = navController::popBackStack,
            )
        }

        composable(Route.STANDALONE_DICTIONARY) {
            StandaloneDictionaryScreen(
                offlineDictionaryManager = readerApp.offlineDictionaryManager,
                aiSettingsStore = readerApp.aiSettingsStore,
                settingsRepository = settingsRepository,
                onManageDictionaries = { navController.navigate(Route.DICTIONARIES) },
                onOpenVocabulary = { navController.navigate(Route.VOCABULARY) },
            )
        }

        composable(Route.GENERAL_AI) {
            val appSettings by settingsRepository.settings.collectAsState()
            val storeConfig by readerApp.aiSettingsStore.config.collectAsState()
            val mergedConfig = remember(appSettings.ai, appSettings.translation, storeConfig) {
                com.citigen.reader.data.repository.mergeRoutingConfig(
                    appSettings.ai,
                    appSettings.translation,
                    storeConfig,
                )
            }
            val resolvedEngine = AiProviderRouter.resolveChatEngine(mergedConfig)
            val pinned = storeConfig.preferredEngine
            val displayEngine = pinned ?: resolvedEngine
            val baseLabel = if (displayEngine == com.citigen.reader.data.repository.ActiveAiEngine.TINY_MODEL) {
                mergedConfig.localModelLabel.ifBlank { displayEngine.displayName }
            } else {
                displayEngine.displayName
            }
            val activeEngineLabel = if (pinned == null && resolvedEngine != com.citigen.reader.data.repository.ActiveAiEngine.NONE) {
                "Auto · $baseLabel"
            } else {
                baseLabel
            }
            val availableEngines = listOf(
                com.citigen.reader.data.repository.ActiveAiEngine.GEMINI,
                com.citigen.reader.data.repository.ActiveAiEngine.OPENROUTER,
                com.citigen.reader.data.repository.ActiveAiEngine.GROQ,
                com.citigen.reader.data.repository.ActiveAiEngine.CLOUDFLARE,
                com.citigen.reader.data.repository.ActiveAiEngine.NVIDIA_NIM,
                com.citigen.reader.data.repository.ActiveAiEngine.KILO_FREE,
                com.citigen.reader.data.repository.ActiveAiEngine.TINY_MODEL,
            ).filter { engine ->
                engine != com.citigen.reader.data.repository.ActiveAiEngine.TINY_MODEL ||
                    AiProviderRouter.isConfigured(engine, mergedConfig)
            }.map { engine -> engine to AiProviderRouter.isConfigured(engine, mergedConfig) }
            StandaloneAiScreen(
                activeEngineLabel = activeEngineLabel,
                preferredEngine = pinned,
                availableEngines = availableEngines,
                onSelectPreferredEngine = { chosen ->
                    readerApp.aiSettingsStore.update { it.copy(preferredEngine = chosen) }
                },
                onAskGeneralAi = { question, history ->
                    val current = settingsRepository.settings.value.let { s ->
                        com.citigen.reader.data.repository.mergeRoutingConfig(
                            s.ai,
                            s.translation,
                            readerApp.aiSettingsStore.currentConfig(),
                        )
                    }
                    AiProviderRouter.generateCompletion(
                        config = current,
                        systemPrompt = "You are a helpful, general-purpose AI assistant. " +
                            "Answer clearly and concisely. You are not attached to any book or document.",
                        userMessage = question,
                        history = history,
                    )
                },
                onAskGeneralAiWithEngine = { question, history ->
                    val current = settingsRepository.settings.value.let { s ->
                        com.citigen.reader.data.repository.mergeRoutingConfig(
                            s.ai,
                            s.translation,
                            readerApp.aiSettingsStore.currentConfig(),
                        )
                    }
                    AiProviderRouter.generateCompletionWithEngine(
                        config = current,
                        systemPrompt = "You are a helpful, general-purpose AI assistant. " +
                            "Answer clearly and concisely. You are not attached to any book or document.",
                        userMessage = question,
                        history = history,
                    ).map { (engine, reply) ->
                        val label = if (engine == com.citigen.reader.data.repository.ActiveAiEngine.TINY_MODEL) {
                            current.localModelLabel.ifBlank { engine.displayName }
                        } else {
                            engine.displayName
                        }
                        label to reply
                    }
                },
                onOpenSettings = { navController.navigate(Route.SETTINGS) },
                onOpenApiKeysGuide = { navController.navigate(Route.API_KEYS_GUIDE) },
            )
        }

        composable(Route.NOTEBOOK) {
            val viewModel: NotebookViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { NotebookViewModel(readerApp.database.bookDao()) }
                },
            )
            NotebookScreen(
                viewModel = viewModel,
                onOpenBook = ::openBookById,
                onBack = navController::popBackStack,
            )
        }
        }
        if (deviceScanState.isScanning && !deviceScanState.pillHidden) {
            val progress = deviceScanState.progress
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xE60D1422),
                border = BorderStroke(1.dp, ModernTokens.AccentBlue.copy(alpha = 0.55f)),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 64.dp)
                    .zIndex(5f),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = ModernTokens.AccentBlue,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (progress.imported > 0) {
                            "Scanning · +${progress.imported} added"
                        } else {
                            "Scanning (${progress.found} found)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                    TextButton(onClick = { deviceScanViewModel.hideProgressPill() }) {
                        Text("Hide")
                    }
                    TextButton(onClick = { deviceScanViewModel.cancelScan() }) {
                        Text("Stop")
                    }
                }
            }
        }
        dictionaryRequest?.let { request ->
            DictionaryLookupBottomSheet(
                request = request,
                dictionaryRepository = dictionaryRepository,
                vocabularyRepository = vocabularyRepository,
                settingsRepository = settingsRepository,
                offlineDictionaryManager = readerApp.offlineDictionaryManager,
                onAskAi = { passage ->
                    val bookId = request.bookId ?: firstLibraryBookId
                    if (bookId != null) {
                        val encoded = Uri.encode("Explain: $passage")
                        navController.navigate("${Route.AI}/$bookId/0?passage=$encoded")
                    } else {
                        navigateTopLevel(Route.GENERAL_AI)
                    }
                },
                onTranslateWord = { word ->
                    val bookId = request.bookId ?: firstLibraryBookId
                    val target = settings.translation.targetLanguage.ifBlank { "English" }
                    if (bookId != null) {
                        val encoded = Uri.encode("Translate \"$word\" into $target with examples.")
                        navController.navigate("${Route.AI}/$bookId/0?passage=$encoded")
                    } else {
                        navigateTopLevel(Route.STANDALONE_DICTIONARY)
                    }
                },
                onManageDictionaries = { navController.navigate(Route.DICTIONARIES) },
                onDismiss = readerApp::clearDictionaryRequest,
            )
        }
        TtsMiniPlayer(
            controller = ttsController,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
    }
    }
}
