package com.citigen.reader

import com.citigen.reader.data.repository.mergeRoutingConfig

import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Editable
import android.text.TextWatcher
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.ArrayAdapter
import android.widget.Button as AndroidButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.GravityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.FragmentActivity
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.Highlight
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.data.repository.AiProvider
import com.citigen.reader.data.repository.DefinitionQuery
import com.citigen.reader.data.repository.ReadingStatsRepository
import com.citigen.reader.data.repository.ReaderFont
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.displayLabel
import com.citigen.reader.data.repository.resolved
import com.citigen.reader.data.repository.ttsLanguageTag
import com.citigen.reader.reader.EpubDocumentParser
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.reader.HorizontalSwipeInterceptor
import com.citigen.reader.reader.TouchObservingFrameLayout
import com.citigen.reader.ui.BookCompanionScreen
import com.citigen.reader.ui.SideBySideTranslationView
import com.citigen.reader.ui.components.DictionaryLookupBottomSheet
import com.citigen.reader.data.dictionary.DocumentFormat
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.jobs.enqueueTranslationJob
import com.citigen.reader.ui.AppStrings
import com.citigen.reader.ui.components.PageCurlEpubReader
import com.citigen.reader.ui.theme.ArtworkAppTheme
import com.citigen.reader.ui.theme.CitigenTheme
import com.citigen.reader.ui.theme.rememberArtworkAccentConfig
import com.citigen.reader.viewmodel.BookCompanionViewModel
import eu.wewox.pagecurl.ExperimentalPageCurlApi
import eu.wewox.pagecurl.config.rememberPageCurlConfig
import eu.wewox.pagecurl.page.Edge
import eu.wewox.pagecurl.page.PageCurl
import eu.wewox.pagecurl.page.PageCurlState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.Selection
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily as ReadiumFontFamily
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.PositionsService
import org.readium.r2.shared.publication.services.WebPositionsService
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.SearchIterator
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.StringSearchService
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import java.io.File
import com.citigen.reader.reader.OcrEngine
import com.citigen.reader.ui.components.ReaderRadialItem
import com.citigen.reader.ui.components.ReaderRadialMenu
import com.citigen.reader.ui.modern.ModernTokens

@OptIn(
    org.readium.r2.shared.ExperimentalReadiumApi::class,
    org.readium.r2.shared.InternalReadiumApi::class,
    ExperimentalPageCurlApi::class,
)
class EpubReaderActivity : FragmentActivity(), EpubNavigatorFragment.Listener {

    companion object {
        const val EXTRA_PATH = "epub_path"
        const val EXTRA_OPEN_AI = "com.citigen.reader.EXTRA_OPEN_AI"
        /** Optional exact Readium locator, used when reopening a history entry. */
        const val EXTRA_LOCATOR = "epub_locator"
        private const val KEY_PROGRESS = "progress"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_CURL_THEME = "curl_theme"
        private const val KEY_CURL_SCALE = "curl_scale"
        private const val ANNOTATION_GROUP = "annotations"
        private const val MAX_SEARCH_RESULTS = 80
        private const val EPUB_MENU_CONTENTS = Menu.FIRST + 1
        private const val EPUB_MENU_BOOKMARK = Menu.FIRST + 2
        private const val EPUB_MENU_BOOKMARKS = Menu.FIRST + 3
        private const val EPUB_MENU_DICTIONARY = Menu.FIRST + 4
        private const val EPUB_MENU_TRANSLATE_BOOK = Menu.FIRST + 5
        private const val EPUB_ACTION_DICTIONARY = Menu.FIRST + 20
        private const val MAX_EPUB_TRANSLATION_CHARS = 6_000
        // Saved theme indices stay compatible: 0=Light, 1=Sepia, 2=Dark.
        // The four extra palettes extend the same cycle.
        private val pageThemes = listOf(
            ReaderTheme.LIGHT,
            ReaderTheme.SEPIA,
            ReaderTheme.DARK,
            ReaderTheme.BLACK,
            ReaderTheme.AMBER,
            ReaderTheme.NIGHT_RED,
            ReaderTheme.CHARCOAL,
        )

        private fun ReaderTheme.readiumTheme(): Theme = when (this) {
            ReaderTheme.SEPIA -> Theme.SEPIA
            ReaderTheme.LIGHT, ReaderTheme.SYSTEM -> Theme.LIGHT
            else -> Theme.DARK
        }
        private val highlightColors = linkedMapOf(
            "YELLOW" to "#FFEB3B",
            "GREEN" to "#66BB6A",
            "BLUE" to "#4DD0E1",
            "PINK" to "#F06292",
            "ORANGE" to "#FFB74D",
        )
    }

    override fun onResume() {
        super.onResume()
        CrashLogger.markRunning(this)
        (application as CitigenApp).onForegroundActivityResumed("EpubReaderActivity")
        CrashLogger.note(this, "EPUB reader resumed: $currentPath")
        currentBookId?.let { id -> scope.launch { statsRepository().startSession(id, "epub") } }
        (application as CitigenApp).readingStatsRepository.refresh()
        if (::readerPrefs.isInitialized) applyPreferences(save = false)
    }

    override fun onPause() {
        CrashLogger.markCleanPause(this)
        currentLocator?.let { persistLibraryProgress(it, force = true) }
        scope.launch { statsRepository().endSession() }
        super.onPause()
    }

    private lateinit var readerPrefs: android.content.SharedPreferences
    private var currentLocator: Locator? = null
    private var fontSize: Float = 1f
    private var themeIndex: Int = 0
    private var publication: Publication? = null
    private var totalPages = 0
    private var currentPage = 1
    private var pagesInCurrentChapter = 0
    private var currentPath = ""
    private var currentBookId: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastLibraryProgressWrite = 0L
    private var lastLibraryProgress = -1f

    // Search and annotations live outside the curl path: native dialogs are
    // shown from the top telemetry strip, so no full-screen Compose gesture
    // detector is ever placed over Readium's WebView.
    private var searchJob: Job? = null
    private var searchIterator: SearchIterator? = null
    private var activeSearchDialog: AlertDialog? = null
    private var pendingSelection: Selection? = null
    private var dictionaryActionMode: ActionMode? = null
    private val dictionarySheetRequest = mutableStateOf<DictionaryLookupRequest?>(null)
    private var curlView: ComposeView? = null
    private var curlMode = false
    private var curlChapter = 0

    // oleksandrbalan/PageCurl stays the renderer. Liseur only supplies the
    // snapshot/freeze/commit behaviour: Readium turns underneath while an
    // exact PixelCopy is held flat, then the library curls that snapshot.
    private val curlState = PageCurlState(initialMax = 2, initialCurrent = 0)
    private val curlFreeze = mutableStateOf<ImageBitmap?>(null)
    private val curlFlip = mutableStateOf<CurlFlip?>(null)
    private var curlSession: CurlSession? = null
    private var curlJob: Job? = null
    private var curlSequence = 0L

    private val themeLabel = mutableStateOf("Light")
    private val readerThemeState = mutableStateOf(ReaderTheme.LIGHT)
    private val curlModeState = mutableStateOf(false)
    private val curlThemeState = mutableStateOf(ReaderTheme.LIGHT)
    private val curlScaleState = mutableStateOf(1f)
    private val aiBookId = mutableStateOf<String?>(null)
    private var aiSheetInitialized = false
    private var aiDrawerWanted = false
    private var navHiddenState by mutableStateOf(false)
    private val aiBookTitle = mutableStateOf("")
    private val aiBookAuthor = mutableStateOf<String?>(null)

    private var epubDocument: ReaderDocument.Epub? = null
    private val translationVisible = mutableStateOf(false)
    private val translationOriginal = mutableStateOf("")
    private val translationText = mutableStateOf<String?>(null)
    private val translationLoading = mutableStateOf(false)
    private val translationMessage = mutableStateOf<String?>(null)
    private val translationModuleUsed = mutableStateOf<TranslationModule?>(null)
    private val translationAttempts = mutableStateOf<String?>(null)
    private val translationPageState = mutableStateOf(1)

    private val paginationListener = object : EpubNavigatorFragment.PaginationListener {
        override fun onPageChanged(pageIndex: Int, pageCount: Int, locator: Locator) {
            currentPage = pageIndex + 1
            translationPageState.value = currentPage
            pagesInCurrentChapter = pageCount
            currentLocator = locator
            saveProgress(locator)
            updatePageInfo()
            if (translationVisible.value) refreshEpubTranslation()
        }

        override fun onPageLoaded() {
            navigator()?.currentLocator?.value?.let { currentLocator = it }
            updatePageInfo()
            refreshAnnotations()
            injectCustomFontCss()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path.isNullOrBlank()) {
            super.onCreate(savedInstanceState)
            Toast.makeText(this, tr("Missing EPUB path"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val file = File(path)
        if (!file.exists()) {
            super.onCreate(savedInstanceState)
            Toast.makeText(this, tr("EPUB file not found: $path"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        currentPath = path
        scope.launch {
            currentBookId = libraryRepository().allBooks()
                .firstOrNull { it.filePath == currentPath }?.id
            currentBookId?.let { statsRepository().startSession(it, "epub") }
            val app = application as CitigenApp
            val resolvedBookId = currentBookId
            val pathKey = "epub:${currentPath.orEmpty()}"
            if (resolvedBookId != null && app.settingsRepository.themeForBook(resolvedBookId) == null) {
                app.settingsRepository.themeForBook(pathKey)?.let { earlyTheme ->
                    app.settingsRepository.setThemeForBook(resolvedBookId, earlyTheme)
                    app.settingsRepository.clearThemeForBook(pathKey)
                }
            }
            val resolvedIndex = initialThemeIndex()
            if (::readerPrefs.isInitialized && resolvedIndex != themeIndex) {
                themeIndex = resolvedIndex
                applyPreferences(save = false)
            }
        }

        readerPrefs = getSharedPreferences("epub_reader_${path.hashCode()}", MODE_PRIVATE)
        fontSize = readerPrefs.getFloat(KEY_FONT_SIZE, 1f)
        themeIndex = initialThemeIndex()
        curlThemeState.value = runCatching {
            ReaderTheme.valueOf(readerPrefs.getString(KEY_CURL_THEME, ReaderTheme.LIGHT.name)!!)
        }.getOrDefault(ReaderTheme.LIGHT)
        curlScaleState.value = readerPrefs.getFloat(KEY_CURL_SCALE, 1f).coerceIn(0.55f, 2.5f)
        // A history entry may ask for an exact locator; otherwise fall back to
        // the last saved position. This only chooses the navigator's start
        // locator and never changes curl or WebView input handling.
        val initialLocator = intent.getStringExtra(EXTRA_LOCATOR)?.let { json ->
            runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()
        } ?: readerPrefs.getString(KEY_PROGRESS, null)?.let { json ->
            runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()
        }

        val httpClient = DefaultHttpClient()
        val retriever = AssetRetriever(contentResolver, httpClient)
        val assetResult = runBlocking(Dispatchers.IO) {
            retriever.retrieve(file, MediaType.EPUB)
        }
        val asset = assetResult.getOrNull()
        if (asset == null) {
            super.onCreate(savedInstanceState)
            Toast.makeText(this, tr("Could not read this EPUB file"), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val opener = PublicationOpener(EpubParser(), emptyList()) {
            servicesBuilder.set(
                PositionsService::class,
                WebPositionsService.createFactory(httpClient),
            )
            // Readium 3.0.0 does not attach a search service by default. Adding
            // it here keeps Publication.search available without touching the
            // navigator, curl, or WebView configuration.
            servicesBuilder.set(
                SearchService::class,
                StringSearchService.createDefaultFactory(),
            )
        }
        val result = runBlocking(Dispatchers.IO) {
            opener.open(asset, null, false, {}, null)
        }
        val pub = result.getOrNull()
        if (pub == null) {
            super.onCreate(savedInstanceState)
            Toast.makeText(this, tr("Could not parse this EPUB file"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        publication = pub

        // Extract the Readium cover as soon as the Publication is available.
        // This is asynchronous and never delays opening the reader.
        scope.launch {
            val book = withContext(Dispatchers.IO) {
                libraryRepository().allBooks().firstOrNull { it.filePath == currentPath }
            } ?: return@launch
            (application as CitigenApp).bookCoverFetcher.enqueueForBook(book, pub)
        }

        totalPages = pub.metadata.numberOfPages ?: 0
        if (totalPages <= 0) {
            totalPages = runBlocking(Dispatchers.IO) {
                runCatching { pub.positions().size }.getOrDefault(0)
            }
        }
        if (totalPages <= 0) {
            val parsed = runBlocking(Dispatchers.IO) {
                runCatching {
                    EpubDocumentParser.parse(file, file.name) as? ReaderDocument.Epub
                }.getOrNull()
            }
            epubDocument = parsed
            totalPages = parsed?.pageCount ?: 0
        }

        val factory = EpubNavigatorFactory(
            publication = pub,
            configuration = EpubNavigatorFactory.Configuration(),
        )
        supportFragmentManager.fragmentFactory = factory.createFragmentFactory(
            initialLocator = initialLocator,
            listener = this,
            paginationListener = paginationListener,
        )

        super.onCreate(savedInstanceState)
        // The AI assistant is a full-height end drawer with a text field.
        // Resize for the keyboard so it is never clipped or stuck half-screen.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContentView(R.layout.activity_epub_reader)

        val drawerLayout = findViewById<DrawerLayout>(R.id.epubDrawerLayout)
        drawerLayout.setScrimColor(android.graphics.Color.parseColor("#33000000"))
        drawerLayout.addDrawerListener(object : DrawerLayout.DrawerListener {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) = Unit

            override fun onDrawerOpened(drawerView: View) = Unit

            override fun onDrawerClosed(drawerView: View) {
                if (drawerView.id == R.id.aiDrawer) {
                    lockDrawerClosed(GravityCompat.END)
                }
            }

            override fun onDrawerStateChanged(newState: Int) = Unit
        })
        lockDrawerClosed(GravityCompat.END)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().add(
                R.id.container,
                EpubNavigatorFragment::class.java,
                Bundle(),
                "epub",
            ).commitNow()
        }

        // Native wrapper steals only clear horizontal drags; taps, links and
        // long-press text selection still go straight to Readium's WebView.
        // Once claimed, finger positions drive PageCurl's edge directly.
        findViewById<HorizontalSwipeInterceptor>(R.id.curlTouchWrapper).apply {
            onSwipeStart = { forward, x, y -> startCurlDrag(forward, x, y) }
            onSwipeMove = { travel, dy, x, y -> handleCurlMove(travel, dy, x, y) }
            onSwipeEnd = { velocity -> handleCurlRelease(velocity) }
            onSwipeCancel = { handleCurlCancel() }
            swipeEnabled = false
        }

        applyPreferences()
        observeDictionaryRequests()
        observeTranslationOverlay()
        updatePageInfo()
        navigator()?.currentLocator?.value?.let { currentLocator = it }
        scope.launch {
            navigator()?.currentLocator?.collect { locator ->
                currentLocator = locator
                saveProgress(locator)
            }
        }

        findViewById<AndroidButton>(R.id.toolsHandle).setOnClickListener {
            if (findViewById<View>(R.id.radialMenu).visibility == View.VISIBLE) {
                hideRadialMenu()
            } else {
                showRadialMenu()
            }
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val aiPanel = findViewById<View>(R.id.aiDrawer)
                if (aiPanel != null && aiPanel.visibility == View.VISIBLE) {
                    closeDrawer(GravityCompat.END)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        setupEpubBottomNavBar()
        findViewById<AndroidButton>(R.id.aiHandle).setOnClickListener {
            val aiPanel = findViewById<View>(R.id.aiDrawer)
            if (aiPanel.visibility == View.VISIBLE) {
                closeDrawer(GravityCompat.END)
            } else {
                requestAi()
            }
        }

        findViewById<View>(R.id.epubSearchButton).setOnClickListener { showEpubSearch() }
        findViewById<View>(R.id.epubOverflowButton).apply {
            // Preserve the WebView selection before the popup steals focus.
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) captureSelection()
                false
            }
            setOnClickListener(::showEpubOverflow)
        }
        findViewById<View>(R.id.epubTtsButton).setOnClickListener { toggleEpubReadAloud() }
        // Quotes/notes editing is no longer part of the reader. Keep the
        // toolbar slot hidden so the remaining buttons stay balanced.
        findViewById<View>(R.id.epubAnnotateButton).visibility = View.GONE

        // Readium only pinch-zooms fixed-layout EPUBs. For reflowable books we
        // map pinch scale to font size, without consuming any touch events.
        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    // Readium is visible in both modes, so pinch always changes
                    // its font size. No snapshot re-render is involved.
                    val next = (fontSize * detector.scaleFactor).coerceIn(0.55f, 3.2f)
                    if (abs(next - fontSize) > 0.004f) {
                        fontSize = next
                        applyPreferences(save = false)
                    }
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    // Persist once at the end; writing prefs on every pinch
                    // frame made zoom stutter badly.
                    readerPrefs.edit().putFloat(KEY_FONT_SIZE, fontSize).apply()
                }
            },
        )
        findViewById<TouchObservingFrameLayout>(R.id.readerRoot).onObservedTouch = { event: MotionEvent ->
            scaleDetector.onTouchEvent(event)
        }

        findViewById<ComposeView>(R.id.radialMenuCompose).setContent {
            // The EPUB reader is independent: menu accents never inherit the
            // Home/Library artwork palette.
            MaterialTheme(colorScheme = epubDarkColorScheme()) {
                ReaderRadialMenu(
                    items = listOf(
                        ReaderRadialItem("Prev") {
                            if (curlMode) requestProgrammaticFlip(-1) else navigator()?.goBackward(true)
                        },
                        ReaderRadialItem("Next") {
                            if (curlMode) requestProgrammaticFlip(1) else navigator()?.goForward(true)
                        },
                        ReaderRadialItem("Theme") { cycleReaderTheme() },
                        ReaderRadialItem("A−") { changeReaderFontSize(-0.1f) },
                        ReaderRadialItem("A+") { changeReaderFontSize(0.1f) },
                        ReaderRadialItem(if (curlModeState.value) "Text" else "Curl") { toggleCurl() },
                        ReaderRadialItem("Translate") { showSideBySideTranslation() },
                        ReaderRadialItem("Fonts") { showFontPicker() },
                    ),
                    onItemSelected = { hideRadialMenu() },
                    contentColor = ModernTokens.AccentIndigo,
                    borderColor = ModernTokens.AccentIndigo.copy(alpha = 0.8f),
                )
            }
        }
        updateAiSheet()
    }

    private fun epubDarkColorScheme() = darkColorScheme(
        primary = Color(0xFF9AB8D8),
        onPrimary = Color(0xFF101318),
        surface = Color(0xFF202226),
        onSurface = Color(0xFFF2F3F5),
        background = Color(0xFF141518),
        onBackground = Color(0xFFF2F3F5),
    )

    private fun showRadialMenu() {
        findViewById<View>(R.id.radialMenu).visibility = View.VISIBLE
    }

    private fun hideRadialMenu() {
        findViewById<View>(R.id.radialMenu).visibility = View.GONE
    }

    private fun lockDrawerClosed(gravity: Int) {
        findViewById<DrawerLayout>(R.id.epubDrawerLayout)
            .setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, gravity)
    }

    private fun openDrawer(gravity: Int) {
        if (gravity == GravityCompat.END) aiDrawerWanted = true
        if (gravity == GravityCompat.END) {
            findViewById<View>(R.id.aiDrawer).visibility = View.VISIBLE
            return
        }
        val layout = findViewById<DrawerLayout>(R.id.epubDrawerLayout)
        layout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, gravity)
        layout.openDrawer(gravity)
    }

    private fun closeDrawer(gravity: Int) {
        if (gravity == GravityCompat.END) aiDrawerWanted = false
        if (gravity == GravityCompat.END) {
            findViewById<View>(R.id.aiDrawer).visibility = View.GONE
            return
        }
        val layout = findViewById<DrawerLayout>(R.id.epubDrawerLayout)
        layout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, gravity)
        layout.closeDrawer(gravity)
    }

    private fun navigator(): EpubNavigatorFragment? =
        supportFragmentManager.findFragmentByTag("epub") as? EpubNavigatorFragment

    private fun saveProgress(locator: Locator) {
        currentLocator = locator
        readerPrefs.edit()
            .putString(KEY_PROGRESS, locator.toJSON().toString())
            .apply()
        recordReadingPosition(locator)
        persistLibraryProgress(locator)
    }

    private fun statsRepository(): ReadingStatsRepository =
        (application as CitigenApp).readingStatsRepository

    /** Reads the current EPUB spine item aloud without touching WebView input. */
    private fun toggleEpubReadAloud() {
        val app = application as CitigenApp
        val controller = app.ttsController
        if (controller.isSpeaking.value) {
            controller.stop()
            return
        }
        val locator = currentLocator ?: navigator()?.currentLocator?.value
        if (locator == null) {
            Toast.makeText(this, tr("Open a page first"), Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val file = File(currentPath)
            val document = runCatching {
                withContext(Dispatchers.IO) { EpubDocumentParser.parse(file, file.name) }
            }.getOrNull()
            if (document !is ReaderDocument.Epub) {
                Toast.makeText(this@EpubReaderActivity, tr("This book cannot be read aloud"), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val text = TextExtractor.extractEpubChapter(document, chapterIndexFor(locator))
            if (text.isBlank()) {
                Toast.makeText(this@EpubReaderActivity, tr("No text on this page"), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val settings = app.settingsRepository.settings.value
            controller.speak(
                text = text,
                title = locator.title ?: file.nameWithoutExtension,
                rate = settings.ttsRate,
                pitch = settings.ttsPitch,
                languageTag = settings.ttsLanguageTag(),
                sleepMinutes = settings.ttsSleepMinutes,
            )
        }
    }

    /** Position history is recorded before the throttled library progress write. */
    private fun recordReadingPosition(locator: Locator) {
        val bookId = currentBookId ?: return
        scope.launch {
            statsRepository().recordPosition(
                bookId = bookId,
                chapterIndex = chapterIndexFor(locator),
                pageIndex = 0,
                progress = locator.locations.totalProgression?.toFloat()?.coerceIn(0f, 1f) ?: 0f,
                locatorJson = locator.toJSON().toString(),
                source = "epub",
            )
        }
    }

    /**
     * Readium stores its locator in per-book prefs. Mirror whole-book progress
     * into Room so Home's Continue Reading and library sort/filter see EPUBs
     * too. Throttled so curling or scrolling does not hammer the database.
     */
    private fun persistLibraryProgress(locator: Locator, force: Boolean = false) {
        val fraction = locator.locations.totalProgression?.toFloat()?.coerceIn(0f, 1f) ?: return
        val now = System.currentTimeMillis()
        if (!force && abs(fraction - lastLibraryProgress) < 0.01f &&
            now - lastLibraryProgressWrite < 30_000L
        ) {
            return
        }
        lastLibraryProgress = fraction
        lastLibraryProgressWrite = now

        val repository = (application as CitigenApp).libraryRepository
        scope.launch {
            runCatching {
                val book = repository.allBooks().firstOrNull { it.filePath == currentPath } ?: return@runCatching
                repository.updateProgress(book.id, fraction, now)
            }
        }
    }

    /**
     * Readium's WebView owns the floating selection toolbar. Attach our own
     * Dictionary action to that toolbar so a lookup can be opened directly from
     * the selected words, without leaving the page.
     */
    override fun onActionModeStarted(mode: ActionMode?) {
        super.onActionModeStarted(mode)
        if (mode == null) return
        dictionaryActionMode = mode
        // Capture before the ActionMode can dismiss the WebView selection.
        captureSelection()
        mode.menu.removeItem(EPUB_ACTION_DICTIONARY)
        val item = mode.menu.add(
            Menu.NONE,
            EPUB_ACTION_DICTIONARY,
            Menu.NONE,
            tr("Dictionary"),
        )
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        item.setOnMenuItemClickListener {
            scope.launch {
                if (pendingSelection == null) {
                    pendingSelection = (navigator() as? SelectableNavigator)?.currentSelection()
                }
                // Leave no floating selection toolbar behind before the
                // definition sheet (and a possible browser) takes over.
                dictionaryActionMode?.finish()
                requestDictionary()
            }
            true
        }
    }

    override fun onActionModeFinished(mode: ActionMode?) {
        if (dictionaryActionMode === mode) dictionaryActionMode = null
        super.onActionModeFinished(mode)
    }

    private fun applyPreferences(save: Boolean = true) {
        val palette = pageThemes[themeIndex]
        // The action strip band sits above the page; paint it like the page so
        // the reserved space reads as part of the sheet instead of a gap.
        findViewById<View>(R.id.readerColumn)?.setBackgroundColor(palette.pageBackground)
        navigator()?.submitPreferences(
            EpubPreferences(
                fontSize = fontSize.toDouble(),
                theme = palette.readiumTheme(),
                backgroundColor = ReadiumColor(palette.pageBackground),
                textColor = ReadiumColor(palette.pageForeground),
                publisherStyles = false,
                fontFamily = epubFontFamily(),
            ),
        )
        if (save) {
            readerPrefs.edit()
                .putFloat(KEY_FONT_SIZE, fontSize)
                .apply()
        }
        themeLabel.value = palette.displayLabel
        readerThemeState.value = palette
        injectCustomFontCss()
    }

    /** Injects @font-face CSS into Readium's WebView when a downloaded TTF/OTF font is selected. */
    private fun injectCustomFontCss() {
        val settings = (application as CitigenApp).settingsRepository.settings.value
        val fontFile = settings.customFontPath
            ?.takeIf { settings.fontFamily == ReaderFont.CUSTOM && it.isNotBlank() }
            ?.let { java.io.File(it) }
            ?.takeIf { it.isFile }

        val webViews = mutableListOf<WebView>()
        findViewById<View>(R.id.container)?.let { collectWebViews(it, webViews) }
        if (webViews.isEmpty()) return

        val script = if (fontFile == null) {
            """
            (function() {
                var el = document.getElementById('citigen-custom-font');
                if (el) el.remove();
            })();
            """.trimIndent()
        } else {
            val b64 = android.util.Base64.encodeToString(fontFile.readBytes(), android.util.Base64.NO_WRAP)
            val mime = if (fontFile.extension.equals("otf", ignoreCase = true)) "font/otf" else "font/ttf"
            """
            (function() {
                var existing = document.getElementById('citigen-custom-font');
                if (existing) existing.remove();
                var style = document.createElement('style');
                style.id = 'citigen-custom-font';
                style.textContent = "@font-face { font-family: 'CitigenCustom'; src: url('data:$mime;base64,$b64'); } " +
                    "body, p, div, span, li, blockquote, h1, h2, h3, h4 { font-family: 'CitigenCustom', serif !important; }";
                document.head.appendChild(style);
            })();
            """.trimIndent()
        }
        webViews.forEach { wv -> wv.evaluateJavascript(script, null) }
    }

    /** Left-edge Fonts action: standard fonts plus fonts downloaded in Settings. */
    private fun showFontPicker() {
        val app = application as CitigenApp
        val downloaded = app.fontRepository.listFonts()
        val labels = buildList {
            add("Serif (standard)")
            add("Sans serif (standard)")
            if (downloaded.isEmpty()) {
                add("Download fonts in Settings → Fonts")
            } else {
                addAll(downloaded.map { it.name })
            }
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Fonts"))
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which == 0 -> app.settingsRepository.update {
                        it.copy(fontFamily = ReaderFont.SERIF, customFontPath = null)
                    }
                    which == 1 -> app.settingsRepository.update {
                        it.copy(fontFamily = ReaderFont.SANS_SERIF, customFontPath = null)
                    }
                    downloaded.isEmpty() -> android.widget.Toast.makeText(
                        this,
                        tr("Download a TTF/OTF font in Settings → Fonts first."),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    else -> {
                        val font = downloaded[which - 2]
                        app.settingsRepository.update {
                            it.copy(fontFamily = ReaderFont.CUSTOM, customFontPath = font.path)
                        }
                    }
                }
                applyPreferences()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** Readium accepts generic families; map the selected file to the closest one. */
    private fun epubFontFamily(): ReadiumFontFamily {
        val settings = (application as CitigenApp).settingsRepository.settings.value
        if (settings.fontFamily == ReaderFont.SANS_SERIF) return ReadiumFontFamily.SANS_SERIF
        if (settings.fontFamily == ReaderFont.CUSTOM) {
            val name = settings.customFontPath?.substringAfterLast('/').orEmpty().lowercase()
            return when {
                name.contains("caveat") || name.contains("hand") ||
                    name.contains("script") -> ReadiumFontFamily.CURSIVE
                name.contains("mono") || name.contains("courier") ||
                    name.contains("code") -> ReadiumFontFamily.MONOSPACE
                name.contains("serif") || name.contains("merriweather") ||
                    name.contains("baskerville") || name.contains("caudex") ||
                    name.contains("langar") || name.contains("lora") -> ReadiumFontFamily.SERIF
                else -> ReadiumFontFamily.SANS_SERIF
            }
        }
        return ReadiumFontFamily.SERIF
    }

    private fun cycleReaderTheme() {
        themeIndex = (themeIndex + 1) % pageThemes.size
        applyPreferences()
        (application as CitigenApp).settingsRepository.setThemeForBook(
            epubBookKey(),
            pageThemes[themeIndex],
        )
    }

    /** The library book id, or a path-stable key before the lookup finishes. */
    private fun epubBookKey(): String = currentBookId ?: "epub:${currentPath.orEmpty()}"

    private fun initialThemeIndex(): Int {
        val app = application as CitigenApp
        val theme = app.settingsRepository.resolvedTheme(epubBookKey(), BookFormat.EPUB)
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val concrete = theme.resolved(night)
        return pageThemes.indexOf(concrete).takeIf { it >= 0 }
            ?: pageThemes.indexOf(ReaderTheme.LIGHT).coerceAtLeast(0)
    }

    private fun changeReaderFontSize(delta: Float) {
        fontSize = (fontSize + delta).coerceIn(0.55f, 3.2f)
        applyPreferences()
    }

    private fun requestAi() {
        hideRadialMenu()
        openDrawer(GravityCompat.END)
        scope.launch {
            val app = application as CitigenApp
            val book = app.libraryRepository.allBooks()
                .firstOrNull { it.filePath == currentPath }
            aiBookId.value = book?.id
            aiBookTitle.value = book?.title.orEmpty()
            aiBookAuthor.value = book?.author
            updateAiSheet()
        }
    }

    /** Opens the shared definition card for the exact word selected in Readium. */
    private fun requestDictionary() {
        hideRadialMenu()
        val selected = pendingSelection?.locator?.text?.highlight?.trim()
        val word = selected?.let(DefinitionQuery::firstWord)
        if (word.isNullOrBlank()) {
            Toast.makeText(this, tr("Select a word first"), Toast.LENGTH_SHORT).show()
            return
        }
        val app = application as CitigenApp
        app.onDefineWord(
            selectedWord = word,
            format = DocumentFormat.EPUB,
            sentence = selected,
            bookId = currentBookId,
            bookTitle = File(currentPath).nameWithoutExtension,
            locator = currentLocator?.toJSON()?.toString(),
        )
    }

    private fun observeDictionaryRequests() {
        val app = application as CitigenApp
        // Compose the overlay once. Re-calling setContent on every flow emission
        // (including after returning from the browser) used to leave a stale
        // ModalBottomSheet window behind, which then swallowed every tap.
        findViewById<ComposeView>(R.id.dictionaryOverlayCompose).setContent {
            val request by dictionarySheetRequest
            if (request != null) {
                CitigenTheme(
                    settings = app.settingsRepository.settings.value.copy(
                        theme = readerThemeState.value,
                    ),
                    artworkAccent = null,
                ) {
                    DictionaryLookupBottomSheet(
                        request = request!!,
                        dictionaryRepository = app.dictionaryRepository,
                        vocabularyRepository = app.vocabularyRepository,
                        settingsRepository = app.settingsRepository,
                        offlineDictionaryManager = app.offlineDictionaryManager,
                        onDismiss = { app.clearDictionaryRequest() },
                    )
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.dictionaryRequests.collect { request ->
                    dictionarySheetRequest.value = request
                    findViewById<View>(R.id.dictionaryOverlay).visibility =
                        if (request == null) View.GONE else View.VISIBLE
                }
            }
        }
    }

    private fun observeTranslationOverlay() {
        val app = application as CitigenApp
        // Compose once; toggling the parent FrameLayout keeps this panel from
        // ever stealing taps while the reader is visible.
        findViewById<ComposeView>(R.id.translationOverlayCompose).setContent {
            val settings by app.settingsRepository.settings.collectAsStateWithLifecycle()
            if (translationVisible.value) {
                CitigenTheme(settings = settings) {
                    SideBySideTranslationView(
                        original = translationOriginal.value,
                        translation = translationText.value,
                        loading = translationLoading.value,
                        message = translationMessage.value,
                        onClose = ::hideSideBySideTranslation,
                        page = translationPageState.value - 1,
                        pageCount = totalPages,
                        onPageChange = { target -> navigateTranslationPage(target - (translationPageState.value - 1)) },
                        onTranslate = { refreshEpubTranslation() },
                        translationSettings = run {
                            val u = mergeRoutingConfig(settings.ai, settings.translation, app.aiSettingsStore.currentConfig())
                            settings.translation.copy(
                                geminiKey = u.geminiApiKey.ifBlank { settings.translation.geminiKey },
                                groqKey = u.groqApiKey.ifBlank { settings.translation.groqKey },
                                cloudflareAccountId = u.cloudflareAccountId.ifBlank { settings.translation.cloudflareAccountId },
                                cloudflareToken = u.cloudflareApiToken.ifBlank { settings.translation.cloudflareToken },
                            )
                        },
                        onTranslationSettings = { transform ->
                            app.settingsRepository.updateTranslation(transform)
                        },
                        moduleUsed = translationModuleUsed.value,
                        attempts = translationAttempts.value,
                        offlineAiReady = settings.ai.enabled &&
                            settings.ai.provider == AiProvider.TINY_MODEL &&
                            settings.ai.localModelPath.isNotBlank(),
                        onRunOcr = {
                            val pageLocator = currentLocator ?: navigator()?.currentLocator?.value
                            if (pageLocator != null) runEpubPageOcrForTranslation(pageLocator)
                        },
                    )
                }
            }
        }
    }

    private fun showSideBySideTranslation() {
        hideRadialMenu()
        translationVisible.value = true
        findViewById<View>(R.id.translationOverlay).visibility = View.VISIBLE
        refreshEpubTranslation()
    }

    private fun hideSideBySideTranslation() {
        translationVisible.value = false
        translationLoading.value = false
        findViewById<View>(R.id.translationOverlay).visibility = View.GONE
    }

    /** Move the underlying Readium page while the side-by-side panel stays open. */
    private fun navigateTranslationPage(delta: Int) {
        if (delta == 0 || totalPages <= 0) return
        val steps = abs(delta).coerceAtMost(20)
        val direction = if (delta > 0) 1 else -1
        repeat(steps) {
            if (curlMode) {
                requestProgrammaticFlip(direction)
            } else {
                navigateReadium(direction, animated = false)
            }
        }
    }

    private suspend fun currentEpubTranslationText(locator: Locator): String = withContext(Dispatchers.IO) {
        val file = File(currentPath)
        val document = epubDocument ?: runCatching {
            EpubDocumentParser.parse(file, file.name) as? ReaderDocument.Epub
        }.getOrNull().also { epubDocument = it }
        val chapter = document?.let { TextExtractor.extractEpubChapter(it, chapterIndexFor(locator)) }
            .orEmpty()
        val paged = if (pagesInCurrentChapter > 1 && chapter.isNotBlank()) {
            pageSlice(chapter, currentPage - 1, pagesInCurrentChapter)
        } else chapter
        paged.take(MAX_EPUB_TRANSLATION_CHARS)
    }

    /**
     * One-tap OCR fallback for scanned EPUB pages: takes the first image in the
     * current spine file, recognises its text, then translates the result.
     */
    private fun runEpubPageOcrForTranslation(locator: Locator) {
        val app = application as CitigenApp
        val settingsSnapshot = app.settingsRepository.settings.value.translation
        translationVisible.value = true
        translationLoading.value = true
        translationText.value = null
        translationModuleUsed.value = null
        translationAttempts.value = null
        translationMessage.value = tr("Running OCR on this page...")
        scope.launch {
            val text = runCatching { ocrCurrentEpubPage(locator) }.getOrElse { error ->
                translationLoading.value = false
                translationMessage.value = error.message ?: tr("OCR failed")
                return@launch
            }
            translationOriginal.value = text
            if (text.isBlank()) {
                translationLoading.value = false
                translationMessage.value = tr("OCR found no text on this page.")
                return@launch
            }
            if (settingsSnapshot.sourceLanguage.isBlank() ||
                settingsSnapshot.targetLanguage.isBlank()
            ) {
                translationLoading.value = false
                translationMessage.value =
                    tr("OCR text ready. Choose source and target languages, then tap Translate.")
                return@launch
            }
            translationMessage.value = tr("Translating recognized text...")
            val result = runCatching {
                app.translationRouter.translate(
                    text = text,
                    sourceLanguage = settingsSnapshot.sourceLanguage,
                    targetLanguage = settingsSnapshot.targetLanguage,
                )
            }.getOrElse { Result.failure(it) }
            result.fold(
                onSuccess = { output ->
                    translationText.value = output.text
                    translationModuleUsed.value = output.module
                    translationAttempts.value = output.attempts.joinToString("\n").ifBlank { null }
                    translationMessage.value = null
                },
                onFailure = { error ->
                    translationText.value = null
                    translationMessage.value = error.message ?: tr("Translation failed")
                    translationAttempts.value = null
                },
            )
            translationLoading.value = false
        }
    }

    private suspend fun ocrCurrentEpubPage(locator: Locator): String = withContext(Dispatchers.IO) {
        val document = epubDocument ?: runCatching {
            val file = File(currentPath)
            EpubDocumentParser.parse(file, file.name) as? ReaderDocument.Epub
        }.getOrNull().also { epubDocument = it } ?: return@withContext ""
        val index = chapterIndexFor(locator).coerceIn(0, document.spine.lastIndex.coerceAtLeast(0))
        val chapterPath = document.spine.getOrNull(index) ?: return@withContext ""
        val chapterFile = File(document.extractedDir, chapterPath)
        if (!chapterFile.isFile) return@withContext ""
        val html = runCatching { chapterFile.readText() }.getOrNull().orEmpty()
        val rawSrc = Regex(
            """<img[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        ).find(html)?.groupValues?.getOrNull(1) ?: return@withContext ""
        val decodedSrc = android.net.Uri.decode(rawSrc)
        val imageFile = File(chapterFile.parentFile, decodedSrc)
        if (!imageFile.isFile) return@withContext ""
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext ""
        var sample = 1
        while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > 4_000_000L) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap: Bitmap = BitmapFactory.decodeFile(imageFile.absolutePath, decodeOpts)
            ?: return@withContext ""
        try {
            OcrEngine.recognize(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /** Keeps each side-by-side page distinct while respecting paragraph boundaries. */
    private fun pageSlice(text: String, pageIndex: Int, pageCount: Int): String {
        val count = pageCount.coerceAtLeast(1)
        val index = pageIndex.coerceIn(0, count - 1)
        var start = text.length * index / count
        var end = text.length * (index + 1) / count
        if (index > 0) {
            val boundary = text.indexOf("\n\n", start)
            if (boundary in start..end) start = boundary + 2
        }
        if (index < count - 1) {
            val boundary = text.lastIndexOf("\n\n", end)
            if (boundary in start..end) end = boundary
        }
        return text.substring(start.coerceIn(0, text.length), end.coerceIn(start, text.length)).trim()
    }

    private fun refreshEpubTranslation() {
        val locator = currentLocator ?: navigator()?.currentLocator?.value
        if (locator == null) {
            translationMessage.value = tr("Open a page first")
            return
        }
        val app = application as CitigenApp
        val settingsSnapshot = app.settingsRepository.settings.value.translation
        translationVisible.value = true
        findViewById<View>(R.id.translationOverlay).visibility = View.VISIBLE
        translationLoading.value = true
        translationText.value = null
        translationModuleUsed.value = null
        translationAttempts.value = null
        translationMessage.value = tr("Reading the current page...")

        scope.launch {
            val original = currentEpubTranslationText(locator)
            translationOriginal.value = original
            if (original.isBlank()) {
                translationLoading.value = false
                translationMessage.value = tr("No selectable text on this page. Scanned pages need OCR conversion first.")
                return@launch
            }
            if (settingsSnapshot.sourceLanguage.isBlank() || settingsSnapshot.targetLanguage.isBlank()) {
                translationLoading.value = false
                translationMessage.value = tr("Choose source and target languages, then tap Translate.")
                return@launch
            }
            translationMessage.value = if (original.length >= MAX_EPUB_TRANSLATION_CHARS) {
                tr("Translating the first $MAX_EPUB_TRANSLATION_CHARS characters of this page...")
            } else {
                tr("Translating this page...")
            }
            val result = runCatching {
                app.translationRouter.translate(
                    text = original,
                    sourceLanguage = settingsSnapshot.sourceLanguage,
                    targetLanguage = settingsSnapshot.targetLanguage,
                )
            }.getOrElse { Result.failure(it) }
            result.fold(
                onSuccess = { output ->
                    translationText.value = output.text
                    translationModuleUsed.value = output.module
                    translationAttempts.value = output.attempts.joinToString("\n").ifBlank { null }
                    translationMessage.value = null
                },
                onFailure = { error ->
                    translationText.value = null
                    translationMessage.value = error.message ?: tr("Translation failed")
                    translationAttempts.value = null
                },
            )
            translationLoading.value = false
        }
    }

    private fun setupEpubBottomNavBar() {
        val navCompose = findViewById<ComposeView>(R.id.epubBottomNavCompose) ?: return
        val contentRoot = findViewById<ViewGroup>(android.R.id.content)
        val topLeftPill = ComposeView(this).apply {
            visibility = View.GONE
            elevation = 24f
        }
        val pillLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.TOP or android.view.Gravity.START,
        ).apply {
            topMargin = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP,
                36f,
                resources.displayMetrics,
            ).toInt()
        }
        contentRoot?.addView(topLeftPill, pillLp)

        topLeftPill.setContent {
            if (navHiddenState) {
                androidx.compose.material3.Surface(
                    onClick = { navHiddenState = false },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
                    color = Color(0xE60D1422),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xBF38BDF8)),
                    shadowElevation = 12.dp,
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "›",
                            color = Color(0xFF38BDF8),
                            fontSize = 18.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        )
                    }
                }
            }
        }

        navCompose.setContent {
            val app = application as CitigenApp
            val artColorsEnabled by app.artWallpaperStore.accentEnabledFlow
                .collectAsStateWithLifecycle(false)
            val artworkAccent = rememberArtworkAccentConfig(
                enabled = artColorsEnabled,
                store = app.artWallpaperStore,
                cache = app.artImageCache,
            )
            val navHidden = navHiddenState
            ArtworkAppTheme(artworkAccent = artworkAccent) {
                com.citigen.reader.ui.ProvideCitigenAdaptiveMetrics {
                    val metrics = com.citigen.reader.ui.LocalAdaptiveMetrics.current
                    LaunchedEffect(navHidden) {
                        topLeftPill.visibility = if (navHidden) View.VISIBLE else View.GONE
                        navCompose.visibility = if (navHidden) View.GONE else View.VISIBLE
                        navCompose.layoutParams = navCompose.layoutParams.apply {
                            height = if (navHidden) 0 else android.util.TypedValue.applyDimension(
                                android.util.TypedValue.COMPLEX_UNIT_DIP,
                                68f,
                                resources.displayMetrics,
                            ).toInt()
                        }
                        navCompose.requestLayout()
                    }
                    if (!navHidden) {
                        com.citigen.reader.ui.ScrollablePhoneBottomDock(
                            tabs = com.citigen.reader.ui.BottomNavTab.entries,
                            selectedIndex = com.citigen.reader.ui.BottomNavTab.LIBRARY.ordinal,
                            metrics = metrics,
                            onSelect = { tab ->
                                val intent = android.content.Intent(this@EpubReaderActivity, MainActivity::class.java).apply {
                                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra("extra_nav_route", tab.navRoute)
                                }
                                startActivity(intent)
                                finish()
                            },
                            onHideNav = { navHiddenState = true },
                        )
                    }
                }
            }
        }
    }

    private fun updateAiSheet() {
        if (aiSheetInitialized) return
        aiSheetInitialized = true
        findViewById<ComposeView>(R.id.aiDrawerCompose).setContent {
            val app = application as CitigenApp
            // Same shell theme as the PDF/DjVu companion route, so the EPUB
            // panel looks identical instead of a translucent side sheet.
            val artColorsEnabled by app.artWallpaperStore.accentEnabledFlow
                .collectAsStateWithLifecycle(false)
            val artworkAccent = rememberArtworkAccentConfig(
                enabled = artColorsEnabled,
                store = app.artWallpaperStore,
                cache = app.artImageCache,
            )
            ArtworkAppTheme(artworkAccent = artworkAccent) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    com.citigen.reader.ui.ProvideCitigenAdaptiveMetrics {
                        val dockMetrics = com.citigen.reader.ui.LocalAdaptiveMetrics.current
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                    val bookId = aiBookId.value
                    if (bookId != null) {
                        val viewModel = remember(bookId) {
                            BookCompanionViewModel(app.bookCompanionSessionManager)
                        }
                        LaunchedEffect(bookId, curlChapter) {
                            viewModel.openForBook(
                                bookId = bookId,
                                bookTitle = aiBookTitle.value,
                                bookAuthor = aiBookAuthor.value,
                                currentPageZeroBased = curlChapter,
                            )
                        }
                        val state by viewModel.uiState.collectAsStateWithLifecycle()
                        val targetLanguageName = app.settingsRepository.settings.value
                            .translation.targetLanguage.ifBlank { "English" }
                        BookCompanionScreen(
                            state = state,
                            defaultTargetLangCode = TranslationLanguages.codeForName(targetLanguageName),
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
                                lifecycleScope.launch {
                                    val resolvedBookId = aiBookId.value ?: currentBookId
                                    val allBooks = app.libraryRepository.allBooks()
                                    val book = (resolvedBookId?.let { id -> allBooks.firstOrNull { it.id == id } })
                                        ?: allBooks.firstOrNull { it.filePath == currentPath }
                                        ?: allBooks.firstOrNull { File(it.filePath).name == File(currentPath).name }
                                        ?: run {
                                            val newBook = com.citigen.reader.data.model.Book(
                                                id = resolvedBookId ?: java.util.UUID.randomUUID().toString(),
                                                title = aiBookTitle.value.ifBlank { File(currentPath).nameWithoutExtension },
                                                author = aiBookAuthor.value,
                                                filePath = currentPath,
                                                format = BookFormat.EPUB,
                                                fileSize = File(currentPath).length(),
                                                dateAdded = System.currentTimeMillis()
                                            )
                                            app.libraryRepository.upsertBook(newBook)
                                            newBook
                                        }
                                    val job = runCatching {
                                        app.translationJobRepository.create(
                                            book = book,
                                            mode = options.mode,
                                            targetLanguageCode = options.targetLanguageCode,
                                            targetLanguageName = options.targetLanguageName,
                                            sourceLanguageCode = options.sourceLanguageCode,
                                            sourceLanguageName = options.sourceLanguageName,
                                            engineOverride = options.engineOverride,
                                            batchScale = options.batchScale,
                                        )
                                    }.getOrElse { err ->
                                        Toast.makeText(
                                            this@EpubReaderActivity,
                                            tr("Failed to create translation job: ${err.message ?: "Unknown error"}"),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                        return@launch
                                    }
                                    enqueueTranslationJob(this@EpubReaderActivity, job.id)
                                    closeDrawer(GravityCompat.END)
                                    Toast.makeText(
                                        this@EpubReaderActivity,
                                        tr("Translating ${book.title}… Track in Settings → Translation progress or AI Hub."),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            },
                            onExportWholeBook = viewModel::exportWholeBookText,
                            onClearExportedText = viewModel::clearExportedText,
                            onDismissError = viewModel::dismissError,
                            onSaveNote = { note ->
                                lifecycleScope.launch {
                                    app.libraryRepository.addBookmark(
                                        Bookmark(
                                            bookId = bookId,
                                            chapterIndex = curlChapter,
                                            label = note.take(500),
                                        ),
                                    )
                                }
                            },
                            onJumpToPage = { closeDrawer(GravityCompat.END) },
                            onOpenWebUrl = { url ->
                                runCatching {
                                    startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(url),
                                        ),
                                    )
                                }
                            },
                            onBack = { closeDrawer(GravityCompat.END) },
                            onOpenSettings = {
                                val intent = android.content.Intent(this@EpubReaderActivity, MainActivity::class.java).apply {
                                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra("extra_nav_route", com.citigen.reader.ui.Route.SETTINGS)
                                }
                                startActivity(intent); finish()
                            },
                            onOpenApiKeysGuide = {
                                val intent = android.content.Intent(this@EpubReaderActivity, MainActivity::class.java).apply {
                                    flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra("extra_nav_route", com.citigen.reader.ui.Route.API_KEYS_GUIDE)
                                }
                                startActivity(intent); finish()
                            },
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                tr("Import this EPUB into the library before using AI."),
                                color = Color(0xFFDDDDDD),
                                fontSize = 14.sp,
                            )
                        }
                    }
                            }
                            if (!navHiddenState) {
                                com.citigen.reader.ui.ScrollablePhoneBottomDock(
                                    tabs = com.citigen.reader.ui.BottomNavTab.entries,
                                    selectedIndex = com.citigen.reader.ui.BottomNavTab.LIBRARY.ordinal,
                                    metrics = dockMetrics,
                                    onSelect = { tab ->
                                        val intent = android.content.Intent(this@EpubReaderActivity, MainActivity::class.java).apply {
                                            flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                                            putExtra("extra_nav_route", tab.navRoute)
                                        }
                                        startActivity(intent); finish()
                                    },
                                    onHideNav = { navHiddenState = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun saveCurlScale() {
        readerPrefs.edit().putFloat(KEY_CURL_SCALE, curlScaleState.value).apply()
    }

    private fun changeCurlScale(factor: Float) {
        val next = (curlScaleState.value * factor).coerceIn(0.55f, 2.5f)
        if (abs(next - curlScaleState.value) > 0.001f) {
            curlScaleState.value = next
            saveCurlScale()
        }
    }

    private fun curlThemeLabel(): String =
        if (curlThemeState.value == ReaderTheme.DARK) "Dark" else "Light"

    private fun toggleCurlTheme() {
        curlThemeState.value = if (curlThemeState.value == ReaderTheme.DARK) {
            ReaderTheme.LIGHT
        } else {
            ReaderTheme.DARK
        }
        readerPrefs.edit()
            .putString(KEY_CURL_THEME, curlThemeState.value.name)
            .apply()
    }

    private fun toggleCurl() {
        val wrapper = findViewById<HorizontalSwipeInterceptor>(R.id.curlTouchWrapper)
        if (curlMode) {
            curlJob?.cancel()
            curlJob = null
            curlSession?.finish?.cancel()
            curlSession = null
            curlFreeze.value = null
            curlFlip.value = null
            curlView?.visibility = View.GONE
            curlMode = false
            curlModeState.value = false
            wrapper.swipeEnabled = false
            return
        }
        curlMode = true
        curlModeState.value = true
        curlSession = null
        curlFreeze.value = null
        curlFlip.value = null
        wrapper.swipeEnabled = true
        // Readium stays visible underneath; the overlay only draws the page
        // being turned and never consumes taps or text selection.
        findViewById<View>(R.id.container).visibility = View.VISIBLE
        renderCurl()
        CrashLogger.note(this, "EPUB PageCurl overlay enabled")
    }

    /** A finger drag claims the page; PageCurl renders the fold from its edge API. */
    private fun startCurlDrag(forward: Boolean, x: Float, y: Float) {
        if (!curlMode || curlSession != null) return
        prepareCurlSession(forward, x, y, programmatic = false)
    }

    /** Radial Prev/Next uses the same snapshot path with an automatic release. */
    private fun requestProgrammaticFlip(delta: Int) {
        if (!curlMode) {
            navigateReadium(delta, animated = true)
            return
        }
        if (curlSession != null) return
        prepareCurlSession(
            forward = delta > 0,
            x = containerWidth() / 2f,
            y = containerHeight() / 2f,
            programmatic = true,
        )
    }

    private fun prepareCurlSession(
        forward: Boolean,
        x: Float,
        y: Float,
        programmatic: Boolean,
    ) {
        curlJob?.cancel()
        curlSession?.finish?.cancel()
        val id = ++curlSequence
        val session = CurlSession(
            id = id,
            forward = forward,
            programmatic = programmatic,
            from = navigator()?.currentLocator?.value,
            startX = x,
            startY = y,
            currentX = x,
            currentY = y,
        )
        curlSession = session

        curlJob = scope.launch {
            // Capture exactly what Readium is rendering before navigation.
            val snapshot = captureCurrentPageBitmap()?.asImageBitmap()
            if (snapshot == null) {
                if (curlSession?.id == id) clearCurlOverlay(session)
                navigateReadium(if (forward) 1 else -1, animated = true)
                return@launch
            }
            if (curlSession?.id != id) return@launch

            session.snapshot = snapshot
            // Freeze the exact frame while Readium turns underneath.
            curlFreeze.value = snapshot
            delay(16)

            val originalCurrent = if (forward) 0 else 1
            curlState.snapTo(originalCurrent)
            val moved = navigateReadium(if (forward) 1 else -1, animated = false)
            if (!moved) {
                if (curlSession?.id == id) clearCurlOverlay(session)
                return@launch
            }
            // No locator or page-number gating here. Readium can publish its
            // locator only after the scroller stops, which made the curl start
            // late. PageCurl itself holds the captured page flat until its edge
            // starts moving — the same two-frame trick Liseur uses.
            curlFlip.value = CurlFlip(id, snapshot, forward, originalCurrent, curlBackPageColor())
            // One frame for the WebView to paint, one for PageCurl to compose
            // and initialize its edge Animatable before we drive it. The
            // Activity scope has no Compose MonotonicFrameClock, so use delays.
            repeat(3) { delay(16) }
            if (curlSession?.id != id) return@launch
            curlFreeze.value = null
            if (curlSession?.id != id) return@launch
            session.ready = true
            session.updates.trySend(Offset(session.currentX, session.currentY))
            if (programmatic) {
                session.finish.complete(true)
            } else if (session.canceled || session.released) {
                finishCurlSession(session, forcedCommit = false)
            }
            runLibraryFlip(session)
        }
    }

    /** PageCurl still draws the bend; its edge follows the native touch points. */
    private suspend fun runLibraryFlip(session: CurlSession) {
        val forward = session.forward
        val originalCurrent = if (forward) 0 else 1
        val startY = session.startY
        val updates = session.updates
        val finish = session.finish

        val block: suspend Animatable<Edge, AnimationVector4D>.(Size) -> Unit = { size ->
            val startEdge = if (forward) pageCurlRightEdge(size) else pageCurlLeftEdge(size)
            val endEdge = if (forward) pageCurlLeftEdge(size) else pageCurlRightEdge(size)
            snapTo(startEdge)
            snapTo(pageCurlEdge(size, startY, Offset(session.currentX, session.currentY)))

            if (session.programmatic) {
                animateEdgeTo(endEdge, 320L)
            } else {
                while (true) {
                    if (finish.isCompleted) break
                    val position = updates.receiveCatching().getOrNull()
                        ?: Offset(session.currentX, session.currentY)
                    snapTo(pageCurlEdge(size, startY, position))
                }
                val commit = finish.await()
                animateEdgeTo(if (commit) endEdge else startEdge, 200L)
            }
        }

        if (forward) curlState.next(block) else curlState.prev(block)

        val committed = if (session.programmatic) true else finish.await()
        if (!committed) {
            session.from?.let { from -> navigator()?.go(from, false) }
            curlState.snapTo(originalCurrent)
        }
        if (curlSession?.id == session.id) clearCurlOverlay(session)
    }

    private fun finishCurlSession(session: CurlSession, forcedCommit: Boolean? = null) {
        if (session.settled) return
        session.settled = true
        val commit = forcedCommit ?: if (session.programmatic) {
            true
        } else {
            !session.canceled && curlCommits(
                travel = session.travel,
                velocity = session.velocity,
                width = containerWidth(),
                density = resources.displayMetrics.density,
            )
        }
        session.finish.complete(commit)
    }

    private fun handleCurlMove(travel: Float, dy: Float, x: Float, y: Float) {
        val session = curlSession ?: return
        session.travel = travel
        session.currentX = x
        session.currentY = y
        if (session.ready && !session.released && !session.canceled && !session.programmatic) {
            session.updates.trySend(Offset(x, y))
        }
    }

    private fun handleCurlRelease(velocity: Float) {
        val session = curlSession ?: return
        session.velocity = velocity
        session.released = true
        session.updates.trySend(Offset(session.currentX, session.currentY))
        if (session.ready) finishCurlSession(session)
    }

    private fun handleCurlCancel() {
        val session = curlSession ?: return
        session.canceled = true
        session.released = true
        session.velocity = 0f
        session.updates.trySend(Offset(session.currentX, session.currentY))
        if (session.ready) finishCurlSession(session, forcedCommit = false)
    }

    private fun clearCurlOverlay(session: CurlSession) {
        curlFlip.value = null
        curlFreeze.value = null
        if (curlSession?.id == session.id) curlSession = null
    }

    private fun navigateReadium(delta: Int, animated: Boolean): Boolean {
        val nav = navigator() ?: return false
        return if (delta < 0) nav.goBackward(animated) else nav.goForward(animated)
    }

    private fun containerWidth(): Float =
        findViewById<View>(R.id.container).width.toFloat().coerceAtLeast(1f)

    private fun containerHeight(): Float =
        findViewById<View>(R.id.container).height.toFloat().coerceAtLeast(1f)

    /** Liseur-style commit rule: 40% across, or a deliberate fling. */
    private fun curlCommits(travel: Float, velocity: Float, width: Float, density: Float): Boolean {
        val fling = 300f * density
        if (velocity <= -fling) return false
        if (velocity >= fling && travel >= 48f * density) return true
        return travel >= 0.4f * width
    }

    private fun pageCurlLeftEdge(size: Size): Edge =
        Edge(Offset(0f, 0f), Offset(0f, size.height))

    private fun pageCurlRightEdge(size: Size): Edge =
        Edge(Offset(size.width, 0f), Offset(size.width, size.height))

    /** Same fold geometry PageCurl uses for its own drag gesture. */
    private fun pageCurlEdge(size: Size, startY: Float, position: Offset): Edge {
        val vector = Offset(size.width - position.x, startY - position.y)
        val rotated = Offset(-vector.y, vector.x)
        return Edge(position - rotated, position + rotated)
    }

    /**
     * Animatable.animateTo() needs Compose's MonotonicFrameClock, which this
     * Activity coroutine does not have. Stepping snapTo() ourselves keeps the
     * same visual easing without needing a Compose-owned scope.
     */
    private suspend fun Animatable<Edge, AnimationVector4D>.animateEdgeTo(
        target: Edge,
        durationMs: Long,
    ) {
        val from = value
        val started = System.nanoTime()
        while (true) {
            val elapsed = (System.nanoTime() - started) / 1_000_000f
            val t = (elapsed / durationMs).coerceIn(0f, 1f)
            val eased = t * t * (3f - 2f * t)
            snapTo(lerpEdge(from, target, eased))
            if (t >= 1f) break
            delay(16)
        }
        snapTo(target)
    }

    private fun lerpEdge(a: Edge, b: Edge, t: Float): Edge = Edge(
        Offset(
            a.top.x + (b.top.x - a.top.x) * t,
            a.top.y + (b.top.y - a.top.y) * t,
        ),
        Offset(
            a.bottom.x + (b.bottom.x - a.bottom.x) * t,
            a.bottom.y + (b.bottom.y - a.bottom.y) * t,
        ),
    )

    /** PixelCopy the Readium container at its exact physical pixel size. */
    private suspend fun captureCurrentPageBitmap(): Bitmap? {
        val container = findViewById<View>(R.id.container)
        if (container.width > 0 && container.height > 0) {
            // Small overlays sit above the page; hide them only for the copy.
            val hidden = listOf(R.id.pageActions, R.id.toolsHandle, R.id.aiHandle, R.id.radialMenu)
                .mapNotNull { id -> runCatching { findViewById<View>(id) }.getOrNull() }
                .filter { it.visibility == View.VISIBLE }
            hidden.forEach { it.visibility = View.INVISIBLE }
            try {
                CrashLogger.note(
                    this,
                    "EPUB PixelCopy request ${container.width}x${container.height}, " +
                        "nativeHeap=${Debug.getNativeHeapAllocatedSize() / 1024} KiB",
                )
                val bitmap = Bitmap.createBitmap(
                    container.width,
                    container.height,
                    Bitmap.Config.RGB_565,
                )
                val location = IntArray(2)
                container.getLocationInWindow(location)
                val rect = Rect(
                    location[0],
                    location[1],
                    location[0] + container.width,
                    location[1] + container.height,
                )
                if (copyWindowRegion(bitmap, rect) && !bitmapLooksBlank(bitmap)) {
                    CrashLogger.note(this, "EPUB PixelCopy snapshot ${bitmap.byteCount / 1024} KiB acquired")
                    return bitmap
                }
                if (!bitmap.isRecycled) bitmap.recycle()
            } finally {
                hidden.forEach { it.visibility = View.VISIBLE }
            }
        }
        // Hardware WebViews sometimes reject PixelCopy; direct draw is fallback.
        return captureWebViewDirect()
    }

    private suspend fun copyWindowRegion(bitmap: Bitmap, rect: Rect): Boolean =
        suspendCancellableCoroutine<Boolean> { continuation ->
            val listener = PixelCopy.OnPixelCopyFinishedListener { result ->
                if (continuation.isActive) continuation.resume(result == PixelCopy.SUCCESS)
            }
            try {
                PixelCopy.request(
                    window,
                    rect,
                    bitmap,
                    listener,
                    Handler(Looper.getMainLooper()),
                )
            } catch (t: Throwable) {
                if (continuation.isActive) continuation.resume(false)
            }
        }

    /** Try a direct draw if PixelCopy could not read the hardware WebView. */
    private fun captureWebViewDirect(): Bitmap? {
        val webView = visibleWebView() ?: return null
        if (webView.width <= 0 || webView.height <= 0) return null
        CrashLogger.note(this, "EPUB WebView direct-draw snapshot fallback")
        val previousLayer = webView.layerType
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        return try {
            val bitmap = Bitmap.createBitmap(
                webView.width,
                webView.height,
                Bitmap.Config.RGB_565,
            )
            webView.draw(Canvas(bitmap))
            if (bitmapLooksBlank(bitmap)) {
                if (!bitmap.isRecycled) bitmap.recycle()
                null
            } else {
                bitmap
            }
        } finally {
            webView.setLayerType(previousLayer, null)
        }
    }

    /** Readium's ViewPager keeps neighbours attached; pick the visible page. */
    private fun visibleWebView(): WebView? {
        val candidates = mutableListOf<WebView>()
        collectWebViews(findViewById<View>(R.id.container), candidates)
        val rect = Rect()
        var best: WebView? = null
        var bestArea = 0
        for (candidate in candidates) {
            if (!candidate.getGlobalVisibleRect(rect)) continue
            val area = rect.width() * rect.height()
            if (area > bestArea) {
                bestArea = area
                best = candidate
            }
        }
        return best
    }

    private fun collectWebViews(view: View, output: MutableList<WebView>) {
        if (view is WebView) {
            output += view
            return
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectWebViews(view.getChildAt(index), output)
            }
        }
    }

    private fun bitmapLooksBlank(bitmap: Bitmap): Boolean {
        val first = bitmap.getPixel(0, 0)
        val stepX = maxOf(1, bitmap.width / 12)
        val stepY = maxOf(1, bitmap.height / 18)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                if (bitmap.getPixel(x, y) != first) return false
            }
        }
        return true
    }

    private fun ensureCurlView(): ComposeView {
        val root = findViewById<FrameLayout>(R.id.readerRoot)
        val view = curlView ?: ComposeView(this).also { curlView = it }
        view.isFocusable = false
        if (view.parent == null) {
            root.addView(
                view,
                1, // above the Readium container, below page info and edge buttons
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        return view
    }

    private fun currentPageTheme(): ReaderTheme = pageThemes[themeIndex]

    /** Paper color for the back of the turning sheet, matched to the page palette. */
    private fun curlBackPageColor(): Color = Color(currentPageTheme().pageBackground)

    private fun renderCurl() {
        val view = ensureCurlView()
        view.setContent {
            Box(Modifier.fillMaxSize()) {
                val frozen = curlFreeze.value
                val flip = curlFlip.value
                if (frozen != null) {
                    Image(
                        bitmap = frozen,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Both can be present briefly: the overlay draws the same flat
                // snapshot on top while PageCurl composes its edge state.
                if (flip != null) {
                    EpubPageCurlOverlay(flip = flip, state = curlState)
                }
            }
        }
        view.visibility = View.VISIBLE
    }

    private fun showTableOfContents(publication: Publication) {
        val links = flattenToc(publication.tableOfContents)
        if (links.isEmpty()) {
            Toast.makeText(this, tr("No table of contents in this EPUB"), Toast.LENGTH_SHORT).show()
            return
        }
        val titles = links.map { it.title?.takeIf { title -> title.isNotBlank() } ?: it.href.toString() }
        AlertDialog.Builder(this)
            .setTitle(tr("Contents"))
            .setItems(titles.toTypedArray()) { _, which ->
                publication.locatorFromLink(links[which])?.let { locator ->
                    navigator()?.go(locator, false)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun toggleBookmark() {
        val locator = currentLocator ?: navigator()?.currentLocator?.value
        if (locator == null) {
            Toast.makeText(this, tr("Open a page first"), Toast.LENGTH_SHORT).show()
            return
        }
        val json = locator.toJSON().toString()
        val array = JSONArray(readerPrefs.getString(KEY_BOOKMARKS, "[]").orEmpty())
        var removed = false
        for (index in 0 until array.length()) {
            if (array.optString(index) == json) {
                array.remove(index)
                removed = true
                break
            }
        }
        if (!removed) array.put(json)
        readerPrefs.edit().putString(KEY_BOOKMARKS, array.toString()).apply()
        Toast.makeText(
            this,
            tr(if (removed) "Bookmark removed" else "Bookmark added"),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun showBookmarks() {
        val array = JSONArray(readerPrefs.getString(KEY_BOOKMARKS, "[]").orEmpty())
        val locators = (0 until array.length()).mapNotNull { index ->
            runCatching { Locator.fromJSON(JSONObject(array.getString(index))) }.getOrNull()
        }
        if (locators.isEmpty()) {
            Toast.makeText(this, tr("No bookmarks yet"), Toast.LENGTH_SHORT).show()
            return
        }
        val titles = locators.map { it.title?.takeIf { title -> title.isNotBlank() } ?: it.href.toString() }
        AlertDialog.Builder(this)
            .setTitle(tr("Bookmarks"))
            .setItems(titles.toTypedArray()) { _, which ->
                navigator()?.go(locators[which], false)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun tr(source: String): String {
        val language = (application as CitigenApp).settingsRepository.settings.value.language
        return AppStrings.translate(source, language)
    }

    private fun libraryRepository() = (application as CitigenApp).libraryRepository

    private fun captureSelection() {
        scope.launch {
            pendingSelection = (navigator() as? SelectableNavigator)?.currentSelection()
        }
    }

    private fun searchLabel(locator: Locator): String {
        val passage = locator.text?.highlight?.trim().takeUnless { it.isNullOrBlank() }
            ?: locator.title?.takeUnless { it.isNullOrBlank() }
            ?: locator.href.toString()
        val progress = locator.locations.totalProgression
            ?.let { " • ${(it * 100).toInt()}%" }
            .orEmpty()
        return passage.take(160) + progress
    }

    /** Mirrors the PDF/DjVu top-right overflow with EPUB-appropriate actions. */
    private fun showEpubOverflow(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val menu = popup.menu
        menu.add(Menu.NONE, EPUB_MENU_CONTENTS, Menu.NONE, tr("Contents"))
        menu.add(Menu.NONE, EPUB_MENU_BOOKMARK, Menu.NONE, tr("Bookmark"))
        menu.add(Menu.NONE, EPUB_MENU_BOOKMARKS, Menu.NONE, tr("Bookmarks"))
        menu.add(Menu.NONE, EPUB_MENU_DICTIONARY, Menu.NONE, tr("Dictionary"))
        menu.add(Menu.NONE, EPUB_MENU_TRANSLATE_BOOK, Menu.NONE, tr("Translate whole book"))

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                EPUB_MENU_CONTENTS -> {
                    val pub = publication
                    if (pub == null) {
                        Toast.makeText(this, tr("Book is not ready yet"), Toast.LENGTH_SHORT).show()
                    } else {
                        showTableOfContents(pub)
                    }
                }
                EPUB_MENU_BOOKMARK -> toggleBookmark()
                EPUB_MENU_BOOKMARKS -> showBookmarks()
                EPUB_MENU_DICTIONARY -> requestDictionary()
                EPUB_MENU_TRANSLATE_BOOK -> promptTranslateWholeBook()
            }
            true
        }
        popup.show()
    }

    private fun promptTranslateWholeBook() {
        val app = application as CitigenApp
        val settings = app.settingsRepository.settings.value
        val langs = com.citigen.reader.data.translation.TranslationLanguages.options.filter { it.code != "auto" }
        val defaultSrc = settings.translation.sourceLanguage
            .takeIf { it.isNotBlank() && it != "auto" } ?: "en"
        val defaultDst = settings.translation.targetLanguage
            .takeIf { it.isNotBlank() }
            ?: com.citigen.reader.data.translation.TranslationLanguages.codeForName(settings.ai.targetLanguage)

        val labels = langs.map { it.label }
        val srcSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@EpubReaderActivity, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(langs.indexOfFirst { it.code == defaultSrc }.coerceAtLeast(0))
        }
        val dstSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@EpubReaderActivity, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(langs.indexOfFirst { it.code == defaultDst }.coerceAtLeast(0))
        }

        val info = TextView(this).apply {
            text = tr("Choose the languages for this translation. The whole readable text is translated in the background and saved as an EPUB copy on your shelf.")
            textSize = 13f
            setPadding(0, 0, 0, 16)
        }
        val fromLabel = TextView(this).apply { text = tr("From:"); textSize = 12f }
        val toLabel = TextView(this).apply { text = tr("To:"); textSize = 12f; setPadding(0, 12, 0, 0) }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
            addView(info)
            addView(fromLabel)
            addView(srcSpinner)
            addView(toLabel)
            addView(dstSpinner)
        }

        AlertDialog.Builder(this)
            .setTitle(tr("Translate whole book?"))
            .setView(container)
            .setNegativeButton(tr("Cancel"), null)
            .setPositiveButton(tr("Translate")) { _, _ ->
                val srcLang = langs.getOrNull(srcSpinner.selectedItemPosition) ?: return@setPositiveButton
                val dstLang = langs.getOrNull(dstSpinner.selectedItemPosition) ?: return@setPositiveButton
                if (srcLang.code == dstLang.code) {
                    Toast.makeText(this, tr("Choose two different languages."), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    val resolvedBookId = aiBookId.value ?: currentBookId
                    val allBooks = app.libraryRepository.allBooks()
                    val book = (resolvedBookId?.let { id -> allBooks.firstOrNull { it.id == id } })
                        ?: allBooks.firstOrNull { it.filePath == currentPath }
                        ?: allBooks.firstOrNull { File(it.filePath).name == File(currentPath).name }
                        ?: run {
                            val newBook = com.citigen.reader.data.model.Book(
                                id = resolvedBookId ?: java.util.UUID.randomUUID().toString(),
                                title = aiBookTitle.value.ifBlank { File(currentPath).nameWithoutExtension },
                                author = aiBookAuthor.value,
                                filePath = currentPath,
                                format = BookFormat.EPUB,
                                fileSize = File(currentPath).length(),
                                dateAdded = System.currentTimeMillis()
                            )
                            app.libraryRepository.upsertBook(newBook)
                            newBook
                        }
                    val job = runCatching {
                        app.translationJobRepository.create(
                            book = book,
                            mode = com.citigen.reader.data.model.TranslationJob.MODE_BILINGUAL,
                            targetLanguageCode = dstLang.code,
                            targetLanguageName = dstLang.label,
                            sourceLanguageCode = srcLang.code,
                            sourceLanguageName = srcLang.label,
                            engineOverride = "",
                            batchScale = 1f,
                        )
                    }.getOrElse { err ->
                        Toast.makeText(
                            this@EpubReaderActivity,
                            tr("Failed to create translation job: ${err.message ?: "Unknown error"}"),
                            Toast.LENGTH_LONG,
                        ).show()
                        return@launch
                    }
                    enqueueTranslationJob(this@EpubReaderActivity, job.id)
                    Toast.makeText(
                        this@EpubReaderActivity,
                        tr("Translating ${book.title}… Track in Settings → Translation progress or AI Hub."),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            .show()
    }

    private fun showEpubSearch() {
        activeSearchDialog?.dismiss()
        val results = mutableListOf<Locator>()
        val adapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        val queryEdit = EditText(this).apply { hint = tr("Search in book"); isSingleLine = true }
        val status = TextView(this).apply {
            text = tr("Type at least 2 characters")
            textSize = 12f
            setPadding(0, 8, 0, 4)
        }
        val resultList = ListView(this).apply { this.adapter = adapter }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 8)
            addView(queryEdit)
            addView(status)
            addView(resultList, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                340,
            ))
        }

        queryEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = runEpubSearch(s?.toString().orEmpty(), adapter, results, status)
        })

        resultList.setOnItemClickListener { _, _, position, _ ->
            val locator = results.getOrNull(position) ?: return@setOnItemClickListener
            if (curlMode) toggleCurl()
            navigator()?.go(locator, false)
            activeSearchDialog?.dismiss()
        }

        activeSearchDialog = AlertDialog.Builder(this)
            .setTitle(tr("Search in book"))
            .setView(container)
            .setNegativeButton(tr("Close"), null)
            .create()
            .also { dialog ->
                dialog.setOnDismissListener {
                    searchJob?.cancel()
                    searchIterator?.close()
                    searchIterator = null
                    activeSearchDialog = null
                }
                dialog.show()
            }
    }

    private fun runEpubSearch(
        query: String,
        adapter: ArrayAdapter<String>,
        results: MutableList<Locator>,
        status: TextView,
    ) {
        searchJob?.cancel()
        searchIterator?.close()
        searchIterator = null
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            results.clear()
            adapter.clear()
            adapter.notifyDataSetChanged()
            status.text = tr("Type at least 2 characters")
            return
        }
        status.text = tr("Searching…")
        searchJob = scope.launch {
            delay(320)
            if (!isActive) return@launch
            val pub = publication ?: return@launch
            val iterator = withContext(Dispatchers.IO) {
                runCatching { pub.search(trimmed) }.getOrNull()
            }
            if (iterator == null) {
                status.text = tr("Search is unavailable for this book")
                return@launch
            }
            searchIterator = iterator
            val collected = mutableListOf<Locator>()
            repeat(20) {
                if (!isActive) return@repeat
                val page = withContext(Dispatchers.IO) { iterator.next() }
                val locators = page.getOrNull()?.locators.orEmpty()
                collected.addAll(locators)
                if (collected.size >= MAX_SEARCH_RESULTS) return@repeat
            }
            if (!isActive) return@launch
            results.clear()
            results.addAll(collected.take(MAX_SEARCH_RESULTS))
            adapter.clear()
            adapter.addAll(results.map(::searchLabel))
            adapter.notifyDataSetChanged()
            status.text = tr("Results (${results.size})")
        }
    }

    private fun chapterIndexFor(locator: Locator): Int {
        val href = locator.href.toString()
        val index = publication?.readingOrder?.indexOfFirst { it.href.toString() == href } ?: -1
        return if (index >= 0) index else 0
    }

    private fun highlightTint(name: String): Int =
        android.graphics.Color.parseColor(highlightColors[name] ?: highlightColors.values.first())

    private fun refreshAnnotations() {
        scope.launch {
            val navigator = navigator() as? DecorableNavigator ?: return@launch
            if (!navigator.supportsDecorationStyle(Decoration.Style.Highlight::class)) return@launch
            val book = libraryRepository().allBooks().firstOrNull { it.filePath == currentPath }
                ?: return@launch
            val highlights = libraryRepository().observeHighlights(book.id).first()
            val decorations = highlights.mapNotNull { item ->
                val locator = item.locatorJson?.let { json ->
                    runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()
                } ?: return@mapNotNull null
                Decoration(
                    id = "annotation-${item.id}",
                    locator = locator,
                    style = Decoration.Style.Highlight(highlightTint(item.color), isActive = true),
                    extras = mapOf("highlightId" to item.id.toString()),
                )
            }
            navigator.applyDecorations(decorations, ANNOTATION_GROUP)
        }
    }

    private fun flattenToc(links: List<Link>): List<Link> = buildList {
        links.forEach { link ->
            add(link)
            addAll(flattenToc(link.children))
        }
    }

    private fun updatePageInfo() {
        val pct = ((currentLocator?.locations?.totalProgression ?: 0.0) * 100.0)
            .toInt().coerceIn(0, 100)
        val text = when {
            totalPages > 0 -> "Page $currentPage of $totalPages ($pct%)"
            pagesInCurrentChapter > 0 -> "Page $currentPage / $pagesInCurrentChapter ($pct%)"
            else -> "Page $currentPage ($pct%)"
        }
        findViewById<TextView>(R.id.pageInfo)?.text = text
        findViewById<TextView>(R.id.epubBottomPageBadge)?.text = text
        findViewById<android.widget.ProgressBar>(R.id.epubProgressBar)?.progress = pct * 10
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (translationVisible.value) {
            hideSideBySideTranslation()
            return
        }
        if (findViewById<FrameLayout>(R.id.dictionaryOverlay).visibility == View.VISIBLE) {
            (application as CitigenApp).clearDictionaryRequest()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("citigen_ai_open", aiDrawerWanted)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        if (savedInstanceState.getBoolean("citigen_ai_open", false)) {
            aiDrawerWanted = true
            findViewById<ComposeView>(R.id.aiDrawerCompose)?.post { requestAi() }
        }
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_OPEN_AI, false)) {
            intent.removeExtra(EXTRA_OPEN_AI)
            aiDrawerWanted = true
            findViewById<ComposeView>(R.id.aiDrawerCompose)?.post { requestAi() }
        }
    }

    override fun onDestroy() {
        searchJob?.cancel()
        searchIterator?.close()
        searchIterator = null
        activeSearchDialog?.dismiss()
        activeSearchDialog = null
        (application as CitigenApp).clearDictionaryRequest()
        curlJob?.cancel()
        curlJob = null
        curlSession?.finish?.cancel()
        curlSession = null
        curlFreeze.value = null
        curlFlip.value = null
        epubDocument = null
        pendingSelection = null
        dictionaryActionMode = null
        runCatching { publication?.close() }
        publication = null
        val endScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        endScope.launch {
            try {
                statsRepository().endSession()
            } finally {
                endScope.cancel()
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onResourceLoadFailed(url: Url, error: ReadError) {}

    override fun onJumpToLocator(locator: Locator) {}

    override fun shouldJumpToLink(link: Link): Boolean = true

    override fun onTap(point: PointF): Boolean = false

    override fun onDragStart(start: PointF, end: PointF): Boolean = false

    override fun onDragMove(start: PointF, end: PointF): Boolean = false

    override fun onDragEnd(start: PointF, end: PointF): Boolean = false

    override fun onExternalLinkActivated(url: AbsoluteUrl) {}
}


/** One page turn in progress, including drag samples buffered while PixelCopy runs. */
private class CurlSession(
    val id: Long,
    val forward: Boolean,
    val programmatic: Boolean,
    val from: Locator?,
    val startX: Float,
    val startY: Float,
    var currentX: Float,
    var currentY: Float,
    val updates: Channel<Offset> = Channel(Channel.CONFLATED),
    val finish: CompletableDeferred<Boolean> = CompletableDeferred(),
) {
    var snapshot: ImageBitmap? = null
    var travel: Float = 0f
    var velocity: Float = 0f
    var ready: Boolean = false
    var released: Boolean = false
    var canceled: Boolean = false
    var settled: Boolean = false
}

private data class CurlFlip(
    val id: Long,
    val bitmap: ImageBitmap,
    val forward: Boolean,
    val originalCurrent: Int,
    val paper: Color,
)


/**
 * PageCurl remains the renderer. Readium stays at the exact WebView size
 * underneath; page 0 is the frozen snapshot, page 1 is transparent so the
 * already-navigated live page shows through. This is true for both directions,
 * which fixes the backward curl that used to show the wrong sheet.
 */
@OptIn(ExperimentalPageCurlApi::class)
@Composable
private fun EpubPageCurlOverlay(flip: CurlFlip?, state: PageCurlState) {
    val active = flip ?: return
    val config = rememberPageCurlConfig(
        // Not Color.Transparent: PageCurl copies alpha to 1f, which would turn
        // transparent black into a solid black back page. Paper + alpha keeps
        // the mirrored text visible, like the PDF/DjVu curl.
        backPageColor = active.paper,
        backPageContentAlpha = 0.7f,
        shadowAlpha = 0.16f,
        dragForwardEnabled = false,
        dragBackwardEnabled = false,
        tapForwardEnabled = false,
        tapBackwardEnabled = false,
        tapCustomEnabled = false,
    )

    key(active.id) {
        PageCurl(
            count = 2,
            state = state,
            config = config,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            if (page == 0) {
                // 1:1 with the captured WebView pixels; no Fit letterboxing.
                Image(
                    bitmap = active.bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // Transparent destination page: live Readium shows through.
                Box(Modifier.fillMaxSize())
            }
        }
    }
}

/** Page curl surface with a tiny light/dark switch that does not cover reading. */
@Composable
private fun EpubCurlSurface(
    document: ReaderDocument.Epub,
    chapter: Int,
    theme: ReaderTheme,
    textScale: Float,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onChapterChange: (Int) -> Unit,
    onThemeChange: (ReaderTheme) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        PageCurlEpubReader(
            extractedDir = document.extractedDir,
            spine = document.spine,
            currentChapter = chapter,
            theme = theme,
            textScale = textScale,
            onChapterChange = onChapterChange,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EpubCurlThemeButton(
                label = "Light",
                selected = theme != ReaderTheme.DARK,
                onClick = { onThemeChange(ReaderTheme.LIGHT) },
            )
            EpubCurlThemeButton(
                label = "Dark",
                selected = theme == ReaderTheme.DARK,
                onClick = { onThemeChange(ReaderTheme.DARK) },
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 42.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EpubCurlZoomButton(label = "−", onClick = onZoomOut)
            Text(
                "${(textScale * 100).toInt()}%",
                color = Color(0xAAFFFFFF),
                fontSize = 11.sp,
            )
            EpubCurlZoomButton(label = "+", onClick = onZoomIn)
        }
    }
}

@Composable
private fun EpubCurlZoomButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(36.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0x55111318),
            contentColor = Color.White,
        ),
        contentPadding = PaddingValues(0.dp),
        elevation = null,
    ) {
        Text(label, fontSize = 16.sp)
    }
}

@Composable
private fun EpubCurlThemeButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 54.dp, height = 30.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Color(0xAA111318) else Color(0x55FFFFFF),
            contentColor = if (selected) Color.White else Color(0xFF202124),
        ),
        contentPadding = PaddingValues(0.dp),
        elevation = null,
    ) {
        Text(label, fontSize = 11.sp)
    }
}
