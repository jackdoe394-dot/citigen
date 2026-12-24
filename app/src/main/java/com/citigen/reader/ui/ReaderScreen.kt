package com.citigen.reader.ui

import com.citigen.reader.data.repository.mergeRoutingConfig

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PointF
import android.util.Log
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import com.citigen.reader.data.dictionary.DocumentFormat
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.repository.AiProvider
import com.citigen.reader.data.repository.CustomModulesAndVaultStore
import com.citigen.reader.data.repository.DefinitionQuery
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.data.repository.FontRepository
import com.citigen.reader.data.repository.ReaderFont
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.TranslationSettings
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.jobs.enqueueDocumentEpub
import com.citigen.reader.jobs.enqueueDocumentOcrTxt
import com.citigen.reader.jobs.enqueueDocumentTranslation
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahmer.pdfviewer.PDFView
import com.ahmer.pdfviewer.listener.OnDrawListener
import com.ahmer.pdfviewer.listener.OnErrorListener
import com.ahmer.pdfviewer.listener.OnLoadCompleteListener
import com.ahmer.pdfviewer.listener.OnLongPressListener
import com.ahmer.pdfviewer.listener.OnPageChangeListener
import com.ahmer.pdfviewer.listener.OnPageScrollListener
import com.ahmer.pdfviewer.listener.OnTapListener
import com.ahmer.pdfviewer.util.FitPolicy
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.data.repository.displayLabel
import com.citigen.reader.data.repository.resolved
import com.citigen.reader.CrashLogger
import com.citigen.reader.CitigenApp
import com.citigen.reader.reader.PdfKiteRuntime
import com.citigen.reader.reader.PdfiumRuntime
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.SearchResult
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.reader.TextRenderMode
import com.citigen.reader.ui.components.ComicReaderView
import com.citigen.reader.ui.components.DjvuPageView
import com.citigen.reader.ui.components.DjvuSelectionController
import com.citigen.reader.ui.components.DjvuSelectionMenu
import com.citigen.reader.ui.components.EpubReaderView
import com.citigen.reader.ui.components.HtmlReaderView
import com.citigen.reader.ui.components.PageCurlDjvuReader
import com.citigen.reader.ui.components.PageCurlEpubReader
import com.citigen.reader.ui.components.PageCurlPdfReader
import com.citigen.reader.ui.components.PageThumbnailsSheet
import com.citigen.reader.ui.components.PdfPageView
import com.citigen.reader.ui.components.PdfSelectionMenu
import com.citigen.reader.ui.components.PdfTouchHost
import com.citigen.reader.ui.components.PdfViewerOverlay
import com.citigen.reader.ui.components.ReaderEdgeBall
import com.citigen.reader.ui.components.ReaderRadialItem
import com.citigen.reader.ui.components.ReaderRadialMenu
import com.citigen.reader.ui.components.ScannedBookConvertDialog
import com.citigen.reader.ui.components.ScannedOutputFormat
import com.citigen.reader.ui.components.observePinchZoom
import com.citigen.reader.ui.components.observeVerticalPageSwipes
import com.citigen.reader.ui.theme.CitigenTheme
import com.citigen.reader.ui.components.AllPlainTextReader
import com.citigen.reader.ui.components.PlainTextReader
import com.citigen.reader.ui.components.TextSelectionSheet
import com.citigen.reader.viewmodel.ReaderUiState
import com.citigen.reader.viewmodel.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.File
import androidx.compose.material.icons.filled.Description
import com.citigen.reader.ui.modern.ReaderAccentProfile
import com.citigen.reader.ui.reader.ReaderPageJumpDialog
import com.citigen.reader.ui.reader.ReaderScrubPreviewCard

/**
 * Coordinates continuous DjVu reading. Zoom is a layout scale shared by every
 * page pane; each view stays at fit internally so the parent list keeps both
 * vertical scrolling and touch gestures.
 */
private class DjvuViewRef {
    private var _zoom by mutableFloatStateOf(1f)
    var zoom: Float
        get() = _zoom
        set(value) { _zoom = value.coerceIn(1f, DJVU_MAX_ZOOM) }

    /** Document-wide selection shared by every page pane while DjVu is open. */
    var selectionController: DjvuSelectionController? = null

    private val views = mutableListOf<DjvuPageView>()

    fun attach(view: DjvuPageView) {
        if (views.any { it === view }) return
        views += view
    }

    fun detach(view: DjvuPageView) {
        views.removeAll { it === view }
    }

    fun zoomIn() {
        zoom = zoom * DJVU_ZOOM_STEP
    }

    fun zoomOut() {
        zoom = zoom / DJVU_ZOOM_STEP
    }

    fun fitPage() {
        zoom = 1f
    }

    fun reset() {
        zoom = 1f
    }

    fun reloadTextLayer() = views.toList().forEach { it.reloadTextLayer() }
}

private const val DJVU_ZOOM_STEP = 1.25f
private const val DJVU_MAX_ZOOM = 5f

/**
 * Coordinates PDF reading. Continuous mode delegates paging, pinch and
 * double-tap zoom to AhmerPdfium's PDFView; curl mode still uses PdfPageView.
 */
private class PdfViewRef {
    var zoom by mutableStateOf(1f)
    var rotation by mutableIntStateOf(0)
    private val views = mutableListOf<PdfPageView>()

    var pdfView: PDFView? = null
    var pdfPath: String? = null
    var overlay: PdfViewerOverlay? = null

    fun attach(view: PdfPageView) {
        if (views.any { it === view }) return
        views += view
    }

    fun detach(view: PdfPageView) {
        views.removeAll { it === view }
    }

    fun attachPdf(view: PDFView) { pdfView = view }

    fun detachPdf(view: PDFView) {
        if (pdfView !== view) return
        overlay?.dispose()
        overlay = null
        pdfView = null
        pdfPath = null
    }

    private fun zoomBy(factor: Float) {
        val view = pdfView
        if (view == null || view.isRecycled) {
            zoom = (zoom * factor).coerceIn(1f, PDF_MAX_ZOOM)
            return
        }
        view.zoomCenteredRelativeTo(factor, PointF(view.width / 2f, view.height / 2f))
        view.invalidate()
        zoom = view.zoom
    }

    /** Mirrors pinch/double-tap zoom without forcing a redraw from Compose. */
    fun syncZoom(value: Float) {
        if (abs(zoom - value) > 0.01f) zoom = value.coerceIn(1f, PDF_MAX_ZOOM)
    }

    fun zoomIn() = zoomBy(PDF_ZOOM_STEP)

    fun zoomOut() = zoomBy(1f / PDF_ZOOM_STEP)

    fun fitPage() {
        val view = pdfView
        if (view == null || view.isRecycled) {
            zoom = 1f
        } else {
            view.resetZoom()
            view.jumpTo(view.currentPage, false)
            view.invalidate()
            zoom = view.zoom
        }
    }

    fun rotate() = rotateRight()

    fun rotateLeft() {
        rotation = (rotation + 270) % 360
        views.toList().forEach { it.setRotation(rotation) }
    }

    fun rotateRight() {
        rotation = (rotation + 90) % 360
        views.toList().forEach { it.setRotation(rotation) }
    }

    fun reset() {
        fitPage()
        rotation = 0
        views.toList().forEach { it.resetTransform() }
    }

    fun refreshOcr() {
        views.toList().forEach { it.refreshOcrWords() }
        // The native PDFView uses its own overlay. Retry the visible page now
        // that OCR may have produced word boxes for a previously blank page.
        val current = pdfView?.currentPage
        if (current != null) overlay?.ensureWords(current)
    }
}

private const val PDF_ZOOM_STEP = 1.25f
private const val PDF_MAX_ZOOM = 5f
private val PDF_MENU_GREEN = Color(0xFF4CAF50)

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
    onOpenAi: (Int, String?) -> Unit,
    onOpenBook: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
) {
    val theme by remember(viewModel) {
        viewModel.uiState.map { it.theme }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.theme)
    // A reader is fully independent of the app-wide artwork theme. Its colors
    // come only from this book's saved theme or its format default.
    CitigenTheme(
        theme = theme,
        artworkAccent = null,
    ) {
        ReaderScreenContent(
            viewModel = viewModel,
            settingsRepository = settingsRepository,
            onBack = onBack,
            onOpenAi = onOpenAi,
            onOpenBook = onOpenBook,
            onDictionaryLookup = onDictionaryLookup,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderScreenContent(
    viewModel: ReaderViewModel,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
    onOpenAi: (Int, String?) -> Unit,
    onOpenBook: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var epubZoom by rememberSaveable { mutableStateOf(1f) }
    val djvuViewRef = remember { DjvuViewRef() }
    val pdfViewRef = remember { PdfViewRef() }
    var pdfOcrPageText by remember { mutableStateOf("") }
    var pdfOcrLoading by remember { mutableStateOf(false) }
    var pdfOcrFullScreenVisible by rememberSaveable { mutableStateOf(false) }
    var ocrTextResultVisible by rememberSaveable { mutableStateOf(false) }
    var selectionVisible by rememberSaveable { mutableStateOf(false) }
    var selectionText by remember { mutableStateOf<String?>(null) }
    var selectionLoading by remember { mutableStateOf(false) }
    var selectionFromInPage by remember { mutableStateOf(false) }
    var themeMenuExpanded by remember { mutableStateOf(false) }
    var readerMenuExpanded by remember { mutableStateOf(false) }
    var drawerBookmarksOnly by rememberSaveable { mutableStateOf(false) }
    var thumbnailsVisible by rememberSaveable { mutableStateOf(false) }
    var pageCurlMode by rememberSaveable { mutableStateOf(false) }
    var pdfOcrViewVisible by rememberSaveable { mutableStateOf(false) }
    var translationVisible by rememberSaveable { mutableStateOf(false) }
    var fontPickerVisible by rememberSaveable { mutableStateOf(false) }
    /** "translate" or "ocr" while the save confirmation is visible. */
    var documentExportMode by remember { mutableStateOf<String?>(null) }
    // Languages for one whole-book run only; they are not written back to Settings.
    var exportSourceLanguage by rememberSaveable { mutableStateOf("") }
    var exportTargetLanguage by rememberSaveable { mutableStateOf("") }
    var exportSourceMenuExpanded by remember { mutableStateOf(false) }
    var exportTargetMenuExpanded by remember { mutableStateOf(false) }
    var aiRequiredVisible by rememberSaveable { mutableStateOf(false) }
    var readerFonts by remember { mutableStateOf(emptyList<com.citigen.reader.data.repository.CustomFont>()) }
    val readerContext = LocalContext.current
    val readerFontRepository = remember {
        (readerContext.applicationContext as CitigenApp).fontRepository
    }
    var originalChapterText by remember { mutableStateOf("") }
    var radialMenuVisible by rememberSaveable { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    var djvuRotation by remember { mutableIntStateOf(0) }
    var curlZoom by remember { mutableFloatStateOf(1f) }

    // Side-by-side translations accumulate into a temporary TXT file. The file
    // only becomes permanent when the user taps Save; closing the panel deletes it.
    val translationTempFile = remember { mutableStateOf<File?>(null) }
    val lastAppendedTranslation = remember { mutableStateOf<String?>(null) }

    // Per-document translation languages: a book keeps its own source/target
    // pair without overwriting the global Settings defaults.
    val customModulesStore = remember {
        CustomModulesAndVaultStore(readerContext.applicationContext)
    }
    val translationBookId = state.book?.id
    var perBookSourceLanguage by remember(translationBookId) { mutableStateOf<String?>(null) }
    var perBookTargetLanguage by remember(translationBookId) { mutableStateOf<String?>(null) }
    LaunchedEffect(translationVisible, translationBookId) {
        if (translationVisible && translationBookId != null) {
            val langs = customModulesStore.getBookTranslationLangs(
                translationBookId,
                state.settings.translation.sourceLanguage,
                state.settings.translation.targetLanguage,
            )
            perBookSourceLanguage = langs.sourceLanguage
            perBookTargetLanguage = langs.targetLanguage
        }
    }
    val unifiedTranslationRouting = remember(state.settings.ai, state.settings.translation) {
        val app = readerContext.applicationContext as CitigenApp
        mergeRoutingConfig(state.settings.ai, state.settings.translation, app.aiSettingsStore.currentConfig())
    }
    val sideBySideTranslationSettings = state.settings.translation.copy(
        sourceLanguage = perBookSourceLanguage ?: state.settings.translation.sourceLanguage,
        targetLanguage = perBookTargetLanguage ?: state.settings.translation.targetLanguage,
        geminiApiKey = unifiedTranslationRouting.geminiApiKey.ifBlank { state.settings.translation.geminiApiKey },
        openRouterApiKey = unifiedTranslationRouting.openRouterApiKey.ifBlank { state.settings.translation.openRouterApiKey },
        groqApiKey = unifiedTranslationRouting.groqApiKey.ifBlank { state.settings.translation.groqApiKey },
        cloudflareAccountId = unifiedTranslationRouting.cloudflareAccountId.ifBlank { state.settings.translation.cloudflareAccountId },
        cloudflareApiToken = unifiedTranslationRouting.cloudflareApiToken.ifBlank { state.settings.translation.cloudflareApiToken },
        nvidiaApiKey = unifiedTranslationRouting.nvidiaApiKey.ifBlank { state.settings.translation.nvidiaApiKey },
    )

    fun translationTargetLabel(): String {
        val code = state.settings.translation.targetLanguage
        return if (code.isBlank()) "unspecified" else TranslationLanguages.label(code)
    }

    fun ensureTranslationTempFile() {
        if (translationTempFile.value != null) return
        val app = readerContext.applicationContext as CitigenApp
        val file = File(app.filesDir, "side_by_side_translation_${System.currentTimeMillis()}.txt")
        file.writeText(
            buildString {
                append("Side-by-side translation\n")
                append("Book: ").append(state.book?.title ?: "Book").append('\n')
                append("Target: ").append(translationTargetLabel()).append("\n\n")
            },
            Charsets.UTF_8,
        )
        translationTempFile.value = file
        lastAppendedTranslation.value = null
    }

    fun discardTranslationTempFile() {
        translationTempFile.value?.delete()
        translationTempFile.value = null
        lastAppendedTranslation.value = null
    }

    fun saveTranslationTempFile() {
        val file = translationTempFile.value ?: return
        // Detach first so closing the panel during the save cannot delete the file.
        translationTempFile.value = null
        lastAppendedTranslation.value = null
        scope.launch {
            runCatching {
                val app = readerContext.applicationContext as CitigenApp
                val title = buildString {
                    append(state.book?.title ?: "Book")
                    append(" (").append(translationTargetLabel()).append(" translation)")
                }
                app.libraryRepository.importGeneratedText(file, title).getOrThrow()
            }.fold(
                onSuccess = {
                    file.delete()
                    Toast.makeText(readerContext, com.citigen.reader.ui.AppStrings.tr(readerContext, "Translation saved to library"), Toast.LENGTH_SHORT).show()
                },
                onFailure = { error ->
                    translationTempFile.value = file
                    Toast.makeText(
                        readerContext,
                        com.citigen.reader.ui.AppStrings.tr(readerContext, "Could not save translation: ${error.message ?: "unknown error"}"),
                        Toast.LENGTH_LONG,
                    ).show()
                },
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { translationTempFile.value?.delete() }
    }

    // Immersive reading: hide system bars but keep every reader gesture alive.
    val localView = LocalView.current
    val darkReaderPage = state.theme.resolved(isSystemInDarkTheme()).isDarkPage
    LaunchedEffect(darkReaderPage) {
        val window = (localView.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, localView)
        // The app shell is always dark; a light reader page needs dark icons.
        controller.isAppearanceLightStatusBars = !darkReaderPage
        controller.isAppearanceLightNavigationBars = !darkReaderPage
    }
    LaunchedEffect(fullScreen) {
        val window = (localView.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, localView)
        if (fullScreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        val window = (localView.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, localView) }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        }
    }

    // One set of zoom actions is shared by the top and bottom control bars so
    // PDF, DjVu and EPUB behave exactly the same way.
    val hasReaderControls = supportsReaderControls(state.document)
    val currentZoom = when (state.document) {
        is ReaderDocument.Pdf -> pdfViewRef.zoom
        is ReaderDocument.Djvu -> djvuViewRef.zoom
        is ReaderDocument.Epub -> epubZoom
        else -> 1f
    }
    val onZoomOut: () -> Unit = {
        when (state.document) {
            is ReaderDocument.Pdf -> pdfViewRef.zoomOut()
            is ReaderDocument.Djvu -> djvuViewRef.zoomOut()
            is ReaderDocument.Epub -> epubZoom = (epubZoom / EPUB_ZOOM_STEP).coerceIn(1f, EPUB_MAX_ZOOM)
            else -> Unit
        }
    }
    val onZoomIn: () -> Unit = {
        when (state.document) {
            is ReaderDocument.Pdf -> pdfViewRef.zoomIn()
            is ReaderDocument.Djvu -> djvuViewRef.zoomIn()
            is ReaderDocument.Epub -> epubZoom = (epubZoom * EPUB_ZOOM_STEP).coerceIn(1f, EPUB_MAX_ZOOM)
            else -> Unit
        }
    }
    val onFit: () -> Unit = {
        curlZoom = 1f
        when (state.document) {
            is ReaderDocument.Pdf -> pdfViewRef.fitPage()
            is ReaderDocument.Djvu -> djvuViewRef.fitPage()
            is ReaderDocument.Epub -> epubZoom = 1f
            else -> Unit
        }
    }
    val isPdf = state.document is ReaderDocument.Pdf
    val isDjvu = state.document is ReaderDocument.Djvu
    val isPdfOrDjvu = isPdf || isDjvu
    val documentFormat = when (state.document) {
        is ReaderDocument.Pdf -> DocumentFormat.PDF
        is ReaderDocument.Djvu -> DocumentFormat.DJVU
        is ReaderDocument.Epub -> DocumentFormat.EPUB
        is ReaderDocument.Textual -> {
            val extension = state.book?.filePath?.substringAfterLast('.', "").orEmpty().lowercase()
            when (extension) {
                "doc", "docx", "txt", "rtf", "odt" -> DocumentFormat.DOC
                "mobi", "azw", "azw3", "prc" -> DocumentFormat.MOBI
                else -> DocumentFormat.OTHER
            }
        }
        else -> DocumentFormat.OTHER
    }
    // PDF and DjVu use the compact top/bottom bars: only Search, the top-right
    // menu, the page slider and the page counter remain visible.
    val minimalReaderBars = isPdfOrDjvu
    val wholeTranslationReady = when (state.settings.translation.module) {
        TranslationModule.GEMINI -> state.settings.translation.geminiKey.isNotBlank() ||
            state.settings.ai.apiKey.isNotBlank()
        TranslationModule.GROQ -> state.settings.translation.groqKey.isNotBlank()
        TranslationModule.CLOUDFLARE_WORKERS_AI ->
            state.settings.translation.cloudflareAccountId.isNotBlank() &&
                state.settings.translation.cloudflareToken.isNotBlank()
        TranslationModule.LOCAL_AI -> state.settings.ai.provider == AiProvider.TINY_MODEL &&
            state.settings.ai.localModelPath.isNotBlank()
        // OpenRouter's key lives in the AI Reading Companion card; the job
        // reports a missing key instead of hiding the action here.
        TranslationModule.OPENROUTER -> true
        // Automatic has the no-key on-device and online modules; OCR export needs no AI at all.
        else -> true
    }
    val onRotateLeft: () -> Unit = {
        when (state.document) {
            is ReaderDocument.Pdf -> pdfViewRef.rotateLeft()
            is ReaderDocument.Djvu -> djvuRotation = (djvuRotation + 270) % 360
            else -> Unit
        }
    }
    val onRotateRight: () -> Unit = {
        when (state.document) {
            is ReaderDocument.Pdf -> pdfViewRef.rotateRight()
            is ReaderDocument.Djvu -> djvuRotation = (djvuRotation + 90) % 360
            else -> Unit
        }
    }
    val onRotate: (() -> Unit)? = if (isPdfOrDjvu) onRotateRight else null
    val onCurlZoom: (Float) -> Unit = { factor ->
        curlZoom = (curlZoom * factor).coerceIn(1f, 4f)
    }
    val onReset: (() -> Unit)? = if (hasReaderControls) {
        {
            when (state.document) {
                is ReaderDocument.Pdf -> pdfViewRef.reset()
                is ReaderDocument.Djvu -> djvuViewRef.reset()
                is ReaderDocument.Epub -> epubZoom = 1f
                else -> Unit
            }
        }
    } else null

    LaunchedEffect(translationVisible, state.document, state.currentChapter, state.currentPage) {
        if (!translationVisible) return@LaunchedEffect
        val document = state.document ?: return@LaunchedEffect
        // A page turn must clear the previous translation before loading the
        // new page's text; otherwise the old result stays on screen forever.
        viewModel.clearChapterTranslation()
        when (document) {
            is ReaderDocument.Pdf, is ReaderDocument.Djvu -> {
                originalChapterText = withContext(Dispatchers.IO) {
                    TextExtractor.extract(document, 0, state.currentPage)
                }
                viewModel.loadPageTranslation(state.currentPage, originalChapterText)
            }
            else -> {
                originalChapterText = TextExtractor.extract(document, state.currentChapter, 0)
                viewModel.loadChapterTranslation(originalChapterText)
            }
        }
    }

    LaunchedEffect(
        translationVisible,
        state.chapterTranslation,
        state.currentPage,
        state.currentChapter,
    ) {
        val file = translationTempFile.value ?: return@LaunchedEffect
        val translated = state.chapterTranslation?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val paged = state.document is ReaderDocument.Pdf ||
            state.document is ReaderDocument.Djvu ||
            state.document is ReaderDocument.Comic
        val section = if (paged) {
            "Page ${state.currentPage + 1}"
        } else {
            "Chapter ${state.currentChapter + 1}"
        }
        val key = "$section\n${translated.trim()}"
        if (lastAppendedTranslation.value == key) return@LaunchedEffect
        lastAppendedTranslation.value = key
        withContext(Dispatchers.IO) {
            file.appendText("\n\n--- $section ---\n\n${translated.trim()}", Charsets.UTF_8)
        }
    }

    LaunchedEffect(searchVisible, state.document) {
        if (!searchVisible) return@LaunchedEffect
        viewModel.prepareSearchIndex()
        if (state.searchQuery.isNotBlank()) viewModel.search(state.searchQuery)
    }

    LaunchedEffect(state.searchIndexedPages, state.ocrPagesDone, state.currentPage) {
        if (state.searchIndexedPages <= 0 && state.ocrPagesDone <= 0) return@LaunchedEffect
        when (state.document) {
            is ReaderDocument.Djvu -> djvuViewRef.reloadTextLayer()
            is ReaderDocument.Pdf -> pdfViewRef.refreshOcr()
            else -> Unit
        }
    }

    LaunchedEffect(
        selectionVisible,
        pdfOcrFullScreenVisible,
        state.document,
        state.currentChapter,
        state.currentPage,
    ) {
        if (!selectionVisible && !pdfOcrFullScreenVisible) return@LaunchedEffect
        val document = state.document ?: return@LaunchedEffect
        pdfOcrLoading = true
        selectionLoading = true
        // Both PDF and DjVu resolve text by page index; Textual/EPUB use the
        // chapter index. One capped read feeds both the selection sheet and the
        // full-screen OCR view, including when the user turns pages there.
        pdfOcrPageText = withContext(Dispatchers.IO) {
            TextExtractor.extract(document, state.currentChapter, state.currentPage)
        }
        pdfOcrLoading = false
        selectionLoading = false
        if (!selectionFromInPage) {
            selectionText = pdfOcrPageText.takeIf { it.isNotBlank() } ?: ""
        }
    }

    val hasCurrentBookmark = state.bookmarks.any {
        it.chapterIndex == state.currentChapter && it.pageIndex == state.currentPage
    }

    fun openReaderDrawer(bookmarksOnly: Boolean = false) {
        drawerBookmarksOnly = bookmarksOnly
        scope.launch { drawerState.open() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Edge swipes are reserved for the reader (PDF scrolling/curl). The
        // contents panel is still reachable from the top-right overflow menu.
        gesturesEnabled = false,
        drawerContent = {
            ModalDrawerSheet {
                ReaderDrawer(
                    state = state,
                    onChapter = { index ->
                        viewModel.setChapter(index)
                        scope.launch { drawerState.close() }
                    },
                    onPage = { index ->
                        viewModel.setPage(index)
                        scope.launch { drawerState.close() }
                    },
                    onBookmark = { bookmark ->
                        if (isPaged(state.document)) {
                            viewModel.setPage(bookmark.pageIndex)
                        } else {
                            viewModel.setChapter(bookmark.chapterIndex)
                        }
                        scope.launch { drawerState.close() }
                    },
                    onClose = { scope.launch { drawerState.close() } },
                    bookmarksOnly = drawerBookmarksOnly,
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                if (!fullScreen) {
                Column {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    if (searchVisible) {
                                        searchVisible = false
                                        viewModel.search("")
                                    } else {
                                        onBack()
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (searchVisible) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = if (searchVisible) "Close search" else "Back",
                                )
                            }
                        },
                        title = {
                            Text(
                                text = state.book?.title ?: "Reader",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        actions = {
                            // Primary actions stay visible; secondary reader
                            // tools are grouped in the overflow menu so the top
                            // bar no longer crowds small screens.
                            if (!searchVisible) {
                                // PDF and DjVu keep only Search and the overflow
                                // menu in the top bar. Other top buttons move to
                                // the radial/overflow menus or disappear.
                                if (!minimalReaderBars) {
                                    IconButton(onClick = { openReaderDrawer(false) }) {
                                        Icon(Icons.Filled.List, contentDescription = "Contents and bookmarks")
                                    }
                                    IconButton(onClick = viewModel::toggleBookmark) {
                                        Icon(
                                            imageVector = if (hasCurrentBookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                            contentDescription = "Bookmark",
                                        )
                                    }
                                    Box {
                                        IconButton(onClick = { themeMenuExpanded = true }) {
                                            Icon(Icons.Filled.Palette, contentDescription = "Reading theme")
                                        }
                                        ThemeDropdownMenu(
                                            expanded = themeMenuExpanded,
                                            currentTheme = state.theme,
                                            onDismiss = { themeMenuExpanded = false },
                                            onSelect = {
                                                viewModel.setTheme(it)
                                                themeMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                                IconButton(onClick = { searchVisible = true }) {
                                    Icon(Icons.Filled.Search, contentDescription = "Search")
                                }
                                if (!minimalReaderBars) {
                                    IconButton(onClick = { onOpenAi(state.currentChapter, null) }) {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = "AI assistant")
                                    }
                                }
                                Box {
                                    IconButton(onClick = { readerMenuExpanded = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "More reader actions")
                                    }
                                    DropdownMenu(
                                        expanded = readerMenuExpanded,
                                        onDismissRequest = { readerMenuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Contents") },
                                            onClick = {
                                                openReaderDrawer(false)
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.List, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Bookmark") },
                                            onClick = {
                                                viewModel.toggleBookmark()
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.Bookmark, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Bookmarks") },
                                            onClick = {
                                                openReaderDrawer(true)
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.BookmarkBorder, contentDescription = null) },
                                        )
                                        if (isPdfOrDjvu || state.scannedDocument) {
                                            DropdownMenuItem(
                                                text = { Text("Build searchable text") },
                                                onClick = {
                                                    viewModel.startOcrBuild()
                                                    readerMenuExpanded = false
                                                },
                                                leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
                                            )
                                        }
                                        if (isPdfOrDjvu) {
                                            DropdownMenuItem(
                                                text = { Text("OCR text view") },
                                                onClick = {
                                                    pdfOcrViewVisible = true
                                                    readerMenuExpanded = false
                                                },
                                                leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Dictionary / Text sheet") },
                                            onClick = {
                                                selectionFromInPage = false
                                                selectionVisible = true
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Select page") },
                                            onClick = {
                                                readerMenuExpanded = false
                                                // Use the exact word boxes the
                                                // overlay highlights so the sheet
                                                // matches the page selection.
                                                val selectedByOverlay = when (state.document) {
                                                    is ReaderDocument.Pdf ->
                                                        pdfViewRef.overlay
                                                            ?.selectAllOnPage(state.currentPage) == true
                                                    is ReaderDocument.Djvu -> {
                                                        val controller = djvuViewRef.selectionController
                                                        if (controller?.selectAllOnPage(state.currentPage) == true) {
                                                            true
                                                        } else {
                                                            // Scanned page: OCR first, then
                                                            // the controller selects the page.
                                                            controller?.requestPageText(state.currentPage)
                                                            controller != null
                                                        }
                                                    }
                                                    else -> false
                                                }
                                                if (!selectedByOverlay) {
                                                    selectionFromInPage = false
                                                    selectionVisible = true
                                                }
                                            },
                                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                        )
                                        if (isPdfOrDjvu && !pageCurlMode) {
                                            DropdownMenuItem(
                                                text = { Text("Select all pages") },
                                                onClick = {
                                                    when (state.document) {
                                                        is ReaderDocument.Pdf ->
                                                            pdfViewRef.overlay?.selectAllPages()
                                                        is ReaderDocument.Djvu ->
                                                            djvuViewRef.selectionController?.selectAllPages()
                                                        else -> Unit
                                                    }
                                                    readerMenuExpanded = false
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Filled.ContentCopy,
                                                        contentDescription = null,
                                                    )
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Page thumbnails") },
                                            onClick = {
                                                thumbnailsVisible = true
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.GridView, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Side-by-side translation") },
                                            onClick = {
                                                translationVisible = !translationVisible
                                                if (!translationVisible) viewModel.clearChapterTranslation()
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.Translate, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Translate whole book") },
                                            onClick = {
                                                val translation = state.settings.translation
                                                exportSourceLanguage = translation.sourceLanguage
                                                    .takeIf { it.isNotBlank() && it != "auto" }
                                                    ?: "en"
                                                exportTargetLanguage = translation.targetLanguage
                                                    .takeIf { it.isNotBlank() }
                                                    ?: TranslationLanguages.codeForName(
                                                        state.settings.ai.targetLanguage,
                                                    )
                                                documentExportMode = "translate"
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Save a txt file") },
                                            onClick = {
                                                documentExportMode = "ocr"
                                                readerMenuExpanded = false
                                            },
                                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                        )
                                        if (state.book?.format != BookFormat.EPUB) {
                                            DropdownMenuItem(
                                                text = { Text("Convert to EPUB") },
                                                onClick = {
                                                    documentExportMode = "epub"
                                                    readerMenuExpanded = false
                                                },
                                                leadingIcon = {
                                                    Icon(Icons.Filled.Book, contentDescription = null)
                                                },
                                            )
                                        }
                                        if (state.settings.textToSpeechEnabled) {
                                            if (state.isSpeaking) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(if (state.isTtsPaused) "Resume read aloud" else "Pause read aloud")
                                                    },
                                                    onClick = {
                                                        viewModel.toggleTextToSpeechPause()
                                                        readerMenuExpanded = false
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = if (state.isTtsPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                                            contentDescription = null,
                                                        )
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Stop read aloud") },
                                                    onClick = {
                                                        viewModel.stopTextToSpeech()
                                                        readerMenuExpanded = false
                                                    },
                                                    leadingIcon = { Icon(Icons.Filled.Stop, contentDescription = null) },
                                                )
                                            } else {
                                                DropdownMenuItem(
                                                    text = { Text("Read aloud") },
                                                    onClick = {
                                                        viewModel.toggleTextToSpeech()
                                                        readerMenuExpanded = false
                                                    },
                                                    leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                    if (hasReaderControls && !minimalReaderBars) {
                        // The same page controls are mirrored at the top and in
                        // the bottom bar, so they are reachable in either hand.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            ReaderPageControls(
                                zoom = currentZoom,
                                onZoomOut = onZoomOut,
                                onZoomIn = onZoomIn,
                                onFit = onFit,
                                onRotate = onRotate,
                                onReset = onReset,
                            )
                        }
                    }
                    if (searchVisible) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::search,
                            placeholder = { Text("Search in book") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
                }
            },
            bottomBar = {
                if (!fullScreen) {
                ReaderBottomBar(
                    state = state,
                    viewModel = viewModel,
                    minimal = minimalReaderBars,
                    currentZoom = currentZoom,
                    pageCurlMode = pageCurlMode,
                    onTogglePageCurl = { pageCurlMode = !pageCurlMode },
                    onSelectText = {
                        val selectedByOverlay = when (state.document) {
                            is ReaderDocument.Pdf ->
                                pdfViewRef.overlay?.selectAllOnPage(state.currentPage) == true
                            is ReaderDocument.Djvu -> {
                                val controller = djvuViewRef.selectionController
                                if (controller?.selectAllOnPage(state.currentPage) == true) {
                                    true
                                } else {
                                    controller?.requestPageText(state.currentPage)
                                    controller != null
                                }
                            }
                            else -> false
                        }
                        if (!selectedByOverlay) {
                            selectionFromInPage = false
                            selectionVisible = true
                        }
                    },
                    onOpenOcrView = { pdfOcrViewVisible = true },
                    onZoomOut = onZoomOut,
                    onZoomIn = onZoomIn,
                    onFit = onFit,
                    onRotate = onRotate,
                    onReset = onReset,
                )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                val splitDoc = state.document?.takeIf { it is ReaderDocument.Pdf || it is ReaderDocument.Djvu }
                if (splitDoc == null || !pdfOcrViewVisible) {
                    ReaderContent(
                        state = state,
                        viewModel = viewModel,
                        djvuViewRef = djvuViewRef,
                        pdfViewRef = pdfViewRef,
                        onDjvuZoom = { djvuViewRef.zoom = it },
                        epubZoom = epubZoom,
                        pageCurlMode = pageCurlMode,
                        djvuRotation = djvuRotation,
                        curlZoom = curlZoom,
                        onCurlZoom = onCurlZoom,
                        onPageTextSelected = {
                            selectionText = it
                            selectionLoading = false
                            selectionFromInPage = true
                            selectionVisible = true
                        },
                        onDictionaryLookup = onDictionaryLookup,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    // The side-by-side view owns the only PDF view while open,
                    // so touches cannot fall through to the normal reader.
                    Box(Modifier.fillMaxSize())
                }
                if (searchVisible && (state.searchResults.isNotEmpty() || state.searchIndexing)) {
                    SearchResultsOverlay(
                        results = state.searchResults,
                        indexing = state.searchIndexing,
                        indexedPages = state.searchIndexedPages,
                        totalPages = state.searchTotalPages,
                        onResult = { result ->
                            if (result.pageIndex >= 0) {
                                viewModel.setPage(result.pageIndex)
                            } else {
                                viewModel.setChapter(result.chapterIndex)
                            }
                            // Keep the query so the found word stays highlighted
                            // on the page we just jumped to.
                            searchVisible = false
                        },
                        onDismiss = {
                            searchVisible = false
                            viewModel.search("")
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(16.dp),
                    )
                }
                if (pdfOcrViewVisible && splitDoc != null) {
                    PdfOcrSideBySideView(
                        document = splitDoc,
                        page = state.currentPage,
                        query = state.searchQuery,
                        theme = state.theme,
                        onPageChange = viewModel::setPage,
                        onClose = { pdfOcrViewVisible = false },
                        onUseText = { text ->
                            selectionText = text
                            selectionLoading = false
                            selectionFromInPage = true
                            selectionVisible = true
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (pdfOcrFullScreenVisible && isPdfOrDjvu) {
                    PdfOcrFullScreenView(
                        text = pdfOcrPageText,
                        loading = pdfOcrLoading,
                        onClose = { pdfOcrFullScreenVisible = false },
                        page = state.currentPage,
                        pageCount = when (val doc = state.document) {
                            is ReaderDocument.Pdf -> doc.pageCount
                            is ReaderDocument.Djvu -> doc.pageCount
                            else -> 0
                        },
                        onPageChange = viewModel::setPage,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (selectionVisible) {
                    TextSelectionSheet(
                        title = state.book?.title ?: state.document?.title ?: "Book",
                        text = selectionText,
                        loading = selectionLoading,
                        dictionaryMessage = state.dictionaryMessage,
                        onLookup = { word ->
                            onDictionaryLookup(
                                DictionaryLookupRequest(
                                    word = word,
                                    sentence = selectionText,
                                    bookId = state.book?.id,
                                    bookTitle = state.book?.title ?: state.document?.title,
                                    locator = "chapter:${state.currentChapter}/page:${state.currentPage}",
                                    format = documentFormat,
                                ),
                            )
                            selectionVisible = false
                            selectionFromInPage = false
                        },
                        onAi = { passage -> onOpenAi(state.currentChapter, passage) },
                        onClearMessage = viewModel::clearDictionaryMessage,
                        onDismiss = { selectionVisible = false; selectionFromInPage = false },
                        onOpenFullScreenOcr = if (isPdfOrDjvu) {
                            {
                                selectionVisible = false
                                selectionFromInPage = false
                                pdfOcrFullScreenVisible = true
                            }
                        } else null,
                        onUseOcrText = if (isPdfOrDjvu) {
                            {
                                selectionText = pdfOcrPageText
                                selectionLoading = false
                                selectionFromInPage = true
                            }
                        } else null,
                    )
                }
                if (thumbnailsVisible && state.book != null) {
                    PageThumbnailsSheet(
                        book = state.book!!,
                        currentPage = state.currentPage,
                        onPage = viewModel::setPage,
                        onDismiss = { thumbnailsVisible = false },
                    )
                }
                val pendingExportMode = documentExportMode
                if (pendingExportMode != null && state.book != null) {
                    AlertDialog(
                        onDismissRequest = { documentExportMode = null },
                        title = {
                            Text(
                                when (pendingExportMode) {
                                    "translate" -> "Translate whole book?"
                                    "epub" -> "Convert to EPUB?"
                                    else -> "Save a txt file?"
                                },
                            )
                        },
                        text = {
                            if (pendingExportMode == "translate") {
                                Column {
                                    Text(
                                        "Choose the languages for this translation. The whole readable " +
                                            "text is translated in the background and saved as a TXT copy " +
                                            "on your shelf. These choices apply to this run only.",
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            TextButton(
                                                onClick = { exportSourceMenuExpanded = true },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text("From: ${TranslationLanguages.label(exportSourceLanguage)}")
                                            }
                                            DropdownMenu(
                                                expanded = exportSourceMenuExpanded,
                                                onDismissRequest = { exportSourceMenuExpanded = false },
                                            ) {
                                                TranslationLanguages.options
                                                    .filter { it.code != "auto" }
                                                    .forEach { language ->
                                                        DropdownMenuItem(
                                                            text = { Text(language.label) },
                                                            onClick = {
                                                                exportSourceLanguage = language.code
                                                                exportSourceMenuExpanded = false
                                                            },
                                                        )
                                                    }
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                val swap = exportSourceLanguage
                                                exportSourceLanguage = exportTargetLanguage
                                                exportTargetLanguage = swap
                                            },
                                            enabled = exportSourceLanguage != exportTargetLanguage,
                                        ) {
                                            Icon(
                                                Icons.Filled.SwapHoriz,
                                                contentDescription = "Swap languages",
                                            )
                                        }
                                        Box(modifier = Modifier.weight(1f)) {
                                            TextButton(
                                                onClick = { exportTargetMenuExpanded = true },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text("To: ${TranslationLanguages.label(exportTargetLanguage)}")
                                            }
                                            DropdownMenu(
                                                expanded = exportTargetMenuExpanded,
                                                onDismissRequest = { exportTargetMenuExpanded = false },
                                            ) {
                                                TranslationLanguages.options
                                                    .filter { it.code != "auto" }
                                                    .forEach { language ->
                                                        DropdownMenuItem(
                                                            text = { Text(language.label) },
                                                            onClick = {
                                                                exportTargetLanguage = language.code
                                                                exportTargetMenuExpanded = false
                                                            },
                                                        )
                                                    }
                                            }
                                        }
                                    }
                                    if (exportSourceLanguage == exportTargetLanguage) {
                                        Text(
                                            "Choose two different languages.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            } else if (pendingExportMode == "epub") {
                                Text(
                                    "The readable text will be collected in the background and saved as a " +
                                        "reflowable EPUB on your shelf. Images and page layout are not kept, " +
                                        "and scanned pages are recognized once and reused.",
                                )
                            } else {
                                Text(
                                    "The readable text will be collected in the background and saved as a TXT copy " +
                                        "on your shelf with the generated file name.",
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = pendingExportMode != "translate" ||
                                    exportSourceLanguage != exportTargetLanguage,
                                onClick = {
                                    documentExportMode = null
                                    if (pendingExportMode == "translate") {
                                        if (!wholeTranslationReady) {
                                            aiRequiredVisible = true
                                        } else {
                                            enqueueDocumentTranslation(
                                                readerContext,
                                                state.book!!.id,
                                                exportTargetLanguage,
                                                exportSourceLanguage,
                                            )
                                        }
                                    } else if (pendingExportMode == "epub") {
                                        enqueueDocumentEpub(readerContext, state.book!!.id)
                                    } else {
                                        // Saving the readable text layer needs no translation provider.
                                        enqueueDocumentOcrTxt(
                                            readerContext,
                                            state.book!!.id,
                                            state.settings.translation.targetLanguage
                                                .ifBlank { state.settings.ai.targetLanguage },
                                        )
                                    }
                                },
                            ) { Text("Start") }
                        },
                        dismissButton = {
                            TextButton(onClick = { documentExportMode = null }) { Text("Not now") }
                        },
                    )
                }
                if (aiRequiredVisible) {
                    AlertDialog(
                        onDismissRequest = { aiRequiredVisible = false },
                        title = { Text("Translation provider required") },
                        text = {
                            Text("Add a Gemini key or choose an installed TinyModel in Settings → Translation. The no-key TXT export remains available.")
                        },
                        confirmButton = {
                            TextButton(onClick = { aiRequiredVisible = false }) { Text("OK") }
                        },
                    )
                }
                if (translationVisible) {
                    SideBySideTranslationView(
                        original = originalChapterText,
                        translation = state.chapterTranslation,
                        loading = state.translationLoading,
                        message = state.translationMessage,
                        onClose = {
                            discardTranslationTempFile()
                            translationVisible = false
                            viewModel.clearChapterTranslation()
                        },
                        page = if (isPdfOrDjvu) state.currentPage else null,
                        pageCount = when (state.document) {
                            is ReaderDocument.Pdf -> (state.document as ReaderDocument.Pdf).pageCount
                            is ReaderDocument.Djvu -> (state.document as ReaderDocument.Djvu).pageCount
                            else -> 0
                        },
                        onPageChange = if (isPdfOrDjvu) {
                            { target ->
                                viewModel.setPage(target)
                                viewModel.clearChapterTranslation()
                            }
                        } else null,
                        onTranslate = {
                            ensureTranslationTempFile()
                            if (isPdfOrDjvu) {
                                viewModel.loadPageTranslation(state.currentPage, originalChapterText)
                            } else {
                                viewModel.loadChapterTranslation(originalChapterText)
                            }
                        },
                        onSave = ::saveTranslationTempFile,
                        translationSettings = sideBySideTranslationSettings,
                        onTranslationSettings = { transform ->
                            val current = sideBySideTranslationSettings
                            val next = transform(current)
                            val bookId = translationBookId
                            if (bookId != null &&
                                (next.sourceLanguage != current.sourceLanguage ||
                                    next.targetLanguage != current.targetLanguage)
                            ) {
                                customModulesStore.setBookTranslationLangs(
                                    bookId,
                                    next.sourceLanguage,
                                    next.targetLanguage,
                                )
                                perBookSourceLanguage = next.sourceLanguage
                                perBookTargetLanguage = next.targetLanguage
                            }
                            if (next.module != current.module ||
                                next.geminiKey != current.geminiKey ||
                                next.geminiModel != current.geminiModel ||
                                next.groqKey != current.groqKey ||
                                next.groqModel != current.groqModel ||
                                next.cloudflareAccountId != current.cloudflareAccountId ||
                                next.cloudflareToken != current.cloudflareToken ||
                                next.cloudflareModel != current.cloudflareModel
                            ) {
                                settingsRepository.updateTranslation { global ->
                                    val applied = transform(global)
                                    global.copy(
                                        module = applied.module,
                                        geminiKey = applied.geminiKey,
                                        geminiModel = applied.geminiModel,
                                        groqKey = applied.groqKey,
                                        groqModel = applied.groqModel,
                                        cloudflareAccountId = applied.cloudflareAccountId,
                                        cloudflareToken = applied.cloudflareToken,
                                        cloudflareModel = applied.cloudflareModel,
                                    )
                                }
                            }
                        },
                        moduleUsed = state.translationModuleUsed,
                        attempts = state.translationAttempts,
                        offlineAiReady = state.settings.ai.enabled &&
                            state.settings.ai.provider == AiProvider.TINY_MODEL &&
                            state.settings.ai.localModelPath.isNotBlank(),
                    )
                }
                if (state.scannedPrompt) {
                    // First-open choice for a scanned PDF/DjVu. Dismissing keeps
                    // the original page images and suppresses the prompt.
                    ScannedBookConvertDialog(
                        bookTitle = state.book?.title ?: "Scanned book",
                        initialIncludeImages = true,
                        onBuildSearchableText = { viewModel.startOcrBuild() },
                        onDismiss = { viewModel.declineOcrBuild(true) },
                        onConfirm = { config ->
                            viewModel.declineOcrBuild(true)
                            val bookId = state.book?.id
                            if (bookId != null) {
                                when (config.format) {
                                    ScannedOutputFormat.EPUB -> enqueueDocumentEpub(
                                        readerContext,
                                        bookId,
                                        includeImages = config.includeImages,
                                    )

                                    ScannedOutputFormat.TXT -> enqueueDocumentOcrTxt(
                                        readerContext,
                                        bookId,
                                        state.settings.translation.targetLanguage
                                            .ifBlank { state.settings.ai.targetLanguage },
                                    )
                                }
                            }
                        },
                    )
                }
                // Deliberately no OCR progress window: recognition continues in
                // the background and the reader stays completely usable.
                if (state.ocrCompletionVisible) {
                    val docxBookId = state.ocrResultBookId
                    val txtBookId = state.ocrResultTxtBookId
                    AlertDialog(
                        onDismissRequest = viewModel::dismissOcrCompletion,
                        title = { Text("OCR finished") },
                        text = {
                            Text(
                                buildString {
                                    append("Recognized text from ${state.ocrResultPages} pages. ")
                                    if (docxBookId != null && txtBookId != null) {
                                        append("DOCX and TXT copies were saved to your library. ")
                                    } else {
                                        append("Some exported copies could not be saved. ")
                                    }
                                    append("Would you like to open one now?")
                                },
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                ocrTextResultVisible = true
                                viewModel.hideOcrCompletion()
                            }) { Text("View OCR text") }
                        },
                        dismissButton = {
                            Column(horizontalAlignment = Alignment.End) {
                                if (docxBookId != null) {
                                    TextButton(onClick = {
                                        viewModel.hideOcrCompletion()
                                        onOpenBook(docxBookId)
                                    }) { Text("Open DOCX") }
                                }
                                if (txtBookId != null) {
                                    TextButton(onClick = {
                                        viewModel.hideOcrCompletion()
                                        onOpenBook(txtBookId)
                                    }) { Text("Open TXT") }
                                }
                                TextButton(onClick = viewModel::dismissOcrCompletion) {
                                    Text("Not now")
                                }
                            }
                        },
                    )
                }
                if (ocrTextResultVisible && state.ocrResultText != null) {
                    PdfOcrFullScreenView(
                        text = state.ocrResultText.orEmpty(),
                        loading = false,
                        onClose = { ocrTextResultVisible = false },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Left and right edge handles plus the semicircular tool menu.
                // They live inside the content box so they stay reachable in
                // full-screen mode and never swallow page gestures.
                val showRadialControls = isPdfOrDjvu || state.document is ReaderDocument.Textual
                if (showRadialControls) {
                    val radialAccent = when {
                        isPdf -> ReaderAccentProfile.PDF.color
                        isPdfOrDjvu -> ReaderAccentProfile.DJVU.color
                        else -> ReaderAccentProfile.TEXT.color
                    }
                    val cycleTheme: () -> Unit = {
                        val themes = ReaderTheme.entries
                        val next = themes[(themes.indexOf(state.theme) + 1) % themes.size]
                        viewModel.setTheme(next)
                    }
                    val radialItems = buildList {
                        if (isPdfOrDjvu) {
                            add(ReaderRadialItem("Z+") { onZoomIn() })
                            add(ReaderRadialItem("Z−") { onZoomOut() })
                            add(ReaderRadialItem("↶") { onRotateLeft() })
                            add(ReaderRadialItem("↷") { onRotateRight() })
                            if (!isPdf) add(ReaderRadialItem("Fit") { onFit() })
                            add(ReaderRadialItem("Full") { fullScreen = !fullScreen })
                            add(ReaderRadialItem(if (pageCurlMode) "Scroll" else "Curl") { pageCurlMode = !pageCurlMode })
                            add(ReaderRadialItem("Theme", cycleTheme))
                        } else {
                            add(ReaderRadialItem("Prev") { viewModel.previous() })
                            add(ReaderRadialItem("Next") { viewModel.next() })
                            add(ReaderRadialItem("Theme", cycleTheme))
                            add(ReaderRadialItem("Fonts") {
                                readerFonts = readerFontRepository.listFonts()
                                fontPickerVisible = true
                            })
                            add(ReaderRadialItem(if (pageCurlMode) "Scroll" else "Curl") { pageCurlMode = !pageCurlMode })
                            add(ReaderRadialItem("Full") { fullScreen = !fullScreen })
                        }
                    }
                    if (radialMenuVisible) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(width = 240.dp, height = 460.dp),
                        ) {
                            ReaderRadialMenu(
                                items = radialItems,
                                onItemSelected = { radialMenuVisible = false },
                                contentColor = radialAccent,
                                buttonColor = Color.Black,
                                borderColor = radialAccent.copy(alpha = 0.8f),
                            )
                        }
                    }
                    ReaderEdgeBall(
                        label = "☰",
                        onClick = { radialMenuVisible = !radialMenuVisible },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 3.dp),
                        contentColor = radialAccent,
                        ballColor = Color.Black,
                        borderColor = radialAccent.copy(alpha = 0.55f),
                    )
                    ReaderEdgeBall(
                        label = "AI",
                        onClick = {
                            radialMenuVisible = false
                            onOpenAi(state.currentChapter, null)
                        },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 3.dp),
                        ai = true,
                        contentColor = radialAccent,
                        ballColor = Color.Black,
                        borderColor = radialAccent.copy(alpha = 0.55f),
                    )
                }
                if (fontPickerVisible) {
                    AlertDialog(
                        onDismissRequest = { fontPickerVisible = false },
                        title = { Text("Fonts") },
                        text = {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                TextButton(onClick = {
                                    settingsRepository.update {
                                        it.copy(fontFamily = ReaderFont.SERIF, customFontPath = null)
                                    }
                                    fontPickerVisible = false
                                }) {
                                    Text("Serif (standard)")
                                }
                                TextButton(onClick = {
                                    settingsRepository.update {
                                        it.copy(fontFamily = ReaderFont.SANS_SERIF, customFontPath = null)
                                    }
                                    fontPickerVisible = false
                                }) {
                                    Text("Sans serif (standard)")
                                }
                                Text(
                                    "Custom / downloaded fonts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                                if (readerFonts.isEmpty()) {
                                    Text(
                                        "Download fonts in Settings → Fonts, or add a TTF/OTF from your device.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                    )
                                }
                                readerFonts.forEach { font ->
                                    TextButton(onClick = {
                                        settingsRepository.update {
                                            it.copy(fontFamily = ReaderFont.CUSTOM, customFontPath = font.path)
                                        }
                                        fontPickerVisible = false
                                    }) {
                                        Text(font.name)
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { fontPickerVisible = false }) { Text("Close") }
                        },
                    )
                }

            }
        }
    }
}

/** Shared page-theme menu for both the full-size and compact top bars. */
@Composable
private fun ThemeDropdownMenu(
    expanded: Boolean,
    currentTheme: ReaderTheme,
    onDismiss: () -> Unit,
    onSelect: (ReaderTheme) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        Text(
            "Page theme",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        ReaderTheme.entries.forEach { theme ->
            DropdownMenuItem(
                text = { Text(theme.displayLabel) },
                onClick = { onSelect(theme) },
                leadingIcon = {
                    if (theme == currentTheme) {
                        Icon(Icons.Filled.Check, contentDescription = "Selected")
                    }
                },
            )
        }
    }
}

@Composable
private fun ReaderContent(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    djvuViewRef: DjvuViewRef,
    pdfViewRef: PdfViewRef,
    onDjvuZoom: (Float) -> Unit,
    epubZoom: Float,
    pageCurlMode: Boolean,
    djvuRotation: Int,
    curlZoom: Float,
    onCurlZoom: (Float) -> Unit,
    onPageTextSelected: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val document = state.document
    val readerSettings = remember(state.settings, state.theme) {
        state.settings.copy(theme = state.theme)
    }
    var dragOffset by remember { mutableStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val turnPage: (Boolean) -> Unit = { forward ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (forward) viewModel.next() else viewModel.previous()
    }
    // Curl pages have no native zoom/pan, so observe pinch and vertical swipes
    // without consuming them. Normal DjVu keeps its own pinch/pan; the observer
    // only adds deliberate up/down page turns.
    val curlModifier = modifier
        .graphicsLayer(scaleX = curlZoom, scaleY = curlZoom)
        .observePinchZoom(onCurlZoom)
        .observeVerticalPageSwipes { dy -> turnPage(dy < 0f) }
    // Normal DjVu is a continuous scroller now: vertical drags scroll pages
    // instead of turning them. Pinch is handled inside the page panes.
    val djvuModifier = modifier.graphicsLayer(rotationZ = djvuRotation.toFloat())
    // Djvu/PDF views and EPUB's WebView/curl pages handle their own touches.
    // Doubling up parent taps made EPUB taps feel unreliable.
    val modifier = when (document) {
        is ReaderDocument.Djvu, is ReaderDocument.Pdf, is ReaderDocument.Epub -> modifier
        is ReaderDocument.Textual -> modifier.pointerInput(viewModel) {
            detectTapGestures(
                onTap = { offset ->
                    if (size.width > 0) {
                        when {
                            offset.x < size.width * 0.3f -> turnPage(false)
                            offset.x > size.width * 0.7f -> turnPage(true)
                        }
                    }
                },
            )
        }
        else -> modifier
            .pointerInput(viewModel) {
                detectHorizontalDragGestures(
                    onDragStart = { dragOffset = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragOffset += dragAmount },
                    onDragEnd = {
                        if (dragOffset < -120f) turnPage(true)
                        else if (dragOffset > 120f) turnPage(false)
                    },
                )
            }
            .pointerInput(viewModel) {
                detectTapGestures(
                    onTap = { offset ->
                        if (size.width > 0) {
                            when {
                                offset.x < size.width * 0.3f -> turnPage(false)
                                offset.x > size.width * 0.7f -> turnPage(true)
                            }
                        }
                    },
                )
            }
    }
    when {
        state.isLoading -> Box(modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        state.error != null -> Message(state.error ?: "Error", modifier)

        document is ReaderDocument.Unsupported -> Message(document.reason, modifier)

        document is ReaderDocument.Pdf -> {
            if (pageCurlMode) {
                PageCurlPdfReader(
                    document = document,
                    currentPage = state.currentPage,
                    theme = state.theme,
                    viewModel = viewModel,
                    modifier = curlModifier,
                )
            } else {
                PdfContinuousReader(
                    document = document,
                    currentPage = state.currentPage,
                    query = state.searchQuery,
                    theme = state.theme,
                    viewModel = viewModel,
                    pdfViewRef = pdfViewRef,
                    bookId = state.book?.id,
                    bookTitle = state.book?.title ?: document.title,
                    onPageTextSelected = onPageTextSelected,
                    onDictionaryLookup = onDictionaryLookup,
                    modifier = modifier,
                )
            }
        }

        document is ReaderDocument.Djvu -> {
            if (pageCurlMode) {
                PageCurlDjvuReader(
                    document = document,
                    currentPage = state.currentPage,
                    theme = state.theme,
                    viewModel = viewModel,
                    modifier = curlModifier,
                )
            } else {
                DjvuContinuousReader(
                    document = document,
                    currentPage = state.currentPage,
                    query = state.searchQuery,
                    theme = state.theme,
                    viewModel = viewModel,
                    zoom = djvuViewRef.zoom,
                    onZoom = onDjvuZoom,
                    djvuViewRef = djvuViewRef,
                    bookId = state.book?.id,
                    bookTitle = state.book?.title ?: document.title,
                    onPageTextSelected = onPageTextSelected,
                    onDictionaryLookup = onDictionaryLookup,
                    modifier = djvuModifier,
                )
            }
        }

        document is ReaderDocument.Comic -> ComicReaderView(
            imagePaths = document.imagePaths,
            currentPage = state.currentPage,
            onPageChanged = viewModel::setPage,
            theme = state.theme,
            modifier = modifier,
        )

        document is ReaderDocument.Epub -> {
            if (pageCurlMode) {
                PageCurlEpubReader(
                    extractedDir = document.extractedDir,
                    spine = document.spine,
                    currentChapter = state.currentChapter,
                    theme = state.theme,
                    textScale = epubZoom,
                    onChapterChange = viewModel::setChapter,
                    modifier = modifier,
                )
            } else {
                EpubReaderView(
                    extractedDir = document.extractedDir,
                    relativePath = document.spine.getOrElse(state.currentChapter) { document.spine.firstOrNull().orEmpty() },
                    query = state.searchQuery,
                    theme = state.theme,
                    zoom = epubZoom,
                    onPrevious = viewModel::previous,
                    onNext = viewModel::next,
                    modifier = modifier,
                )
            }
        }

        document is ReaderDocument.Textual -> {
            val chapter = document.chapters.getOrNull(state.currentChapter)
            if (document.renderMode == TextRenderMode.HTML) {
                val combined = if (document.chapters.size > 1) {
                    document.chapters.joinToString(separator = "\n") { chapterItem ->
                        "<section id='chapter-${chapterItem.index}' class='chapter'><h2>${android.text.Html.escapeHtml(chapterItem.title)}</h2>${chapterItem.content}</section><hr/>"
                    }
                } else null
                HtmlReaderView(
                    html = combined ?: chapter?.content.orEmpty(),
                    readerSettings = readerSettings,
                    targetAnchor = if (combined != null) "chapter-${state.currentChapter}" else null,
                    query = state.searchQuery,
                    modifier = modifier,
                )
            } else if (document.chapters.size > 1) {
                AllPlainTextReader(
                    chapters = document.chapters,
                    settings = readerSettings,
                    query = state.searchQuery,
                    currentChapter = state.currentChapter,
                    modifier = modifier,
                )
            } else {
                PlainTextReader(
                    chapter = chapter,
                    settings = readerSettings,
                    query = state.searchQuery,
                    modifier = modifier,
                )
            }
        }

        else -> Message("Nothing to display", modifier)
    }
}

@Composable
private fun Message(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderBottomBar(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    minimal: Boolean = false,
    currentZoom: Float,
    pageCurlMode: Boolean,
    onTogglePageCurl: () -> Unit,
    onSelectText: () -> Unit,
    onOpenOcrView: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onFit: () -> Unit,
    onRotate: (() -> Unit)?,
    onReset: (() -> Unit)?,
) {
    val document = state.document
    var showJumpDialog by remember { mutableStateOf(false) }
    var scrubbingPage by remember { mutableStateOf<Int?>(null) }

    val activeBook = state.book
    val pageBasedTotal = when (document) {
        is ReaderDocument.Pdf -> document.pageCount
        is ReaderDocument.Djvu -> document.pageCount
        is ReaderDocument.Comic -> document.pageCount
        else -> 0
    }
    val chapterBasedTotal = when (document) {
        is ReaderDocument.Textual -> document.chapterCount
        is ReaderDocument.Epub -> document.chapterCount
        else -> 0
    }

    if (showJumpDialog) {
        if (pageBasedTotal > 0) {
            ReaderPageJumpDialog(
                currentPageOneBased = state.currentPage + 1,
                totalPages = pageBasedTotal,
                unitLabel = "Page",
                onJump = viewModel::setPage,
                onDismiss = { showJumpDialog = false },
            )
        } else if (chapterBasedTotal > 0) {
            ReaderPageJumpDialog(
                currentPageOneBased = state.currentChapter + 1,
                totalPages = chapterBasedTotal,
                unitLabel = "Chapter",
                onJump = viewModel::setChapter,
                onDismiss = { showJumpDialog = false },
            )
        }
    }

    Surface(
        color = Color(0xEE0B0E13),
        contentColor = Color(0xFFF3F4F6),
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Live thumbnail preview while scrubbing PDF / DjVu / Comic
            val previewIdx = scrubbingPage
            if (previewIdx != null && activeBook != null && pageBasedTotal > 1) {
                ReaderScrubPreviewCard(
                    book = activeBook,
                    pageIndex = previewIdx,
                    totalPages = pageBasedTotal,
                    accent = if (document is ReaderDocument.Djvu) {
                        ReaderAccentProfile.DJVU.color
                    } else {
                        ReaderAccentProfile.PDF.color
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            // Always-visible clickable Page Badge (tap to jump to any page)
            val badgeText = if (previewIdx != null && pageBasedTotal > 0) {
                "Page ${previewIdx + 1} / $pageBasedTotal"
            } else {
                positionLabel(state).ifBlank { "Page ${state.currentPage + 1}" }
            }
            Surface(
                onClick = { showJumpDialog = true },
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFF1A1F26),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2B3340)),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF3F4F6),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }

            when (document) {
                is ReaderDocument.Textual, is ReaderDocument.Epub -> {
                    if (document.chapterCount > 1) {
                        Slider(
                            value = state.currentChapter.toFloat(),
                            valueRange = 0f..(document.chapterCount - 1).toFloat(),
                            steps = (document.chapterCount - 2).coerceAtLeast(0),
                            onValueChange = { viewModel.setChapter(it.roundToInt()) },
                        )
                    }
                }

                is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic -> {
                    if (document.pageCount > 1) {
                        Slider(
                            value = (scrubbingPage ?: state.currentPage).toFloat(),
                            valueRange = 0f..(document.pageCount - 1).toFloat(),
                            steps = (document.pageCount - 2).coerceAtLeast(0),
                            onValueChange = { scrubbingPage = it.roundToInt() },
                            onValueChangeFinished = {
                                scrubbingPage?.let { viewModel.setPage(it) }
                                scrubbingPage = null
                            },
                        )
                    }
                }

                else -> Unit
            }

            if (minimal) {
                // Compact PDF/DjVu bar: only the slider above and the page
                // counter below. Every button lives in the edge or overflow
                // menus so the page area stays uncluttered.
                Text(
                    text = positionLabel(state),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                )
            } else {
                if (supportsReaderControls(document)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TextButton(onClick = onTogglePageCurl) {
                            Text(
                                text = if (pageCurlMode) "Continuous mode" else "Page curl",
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        ReaderPageControls(
                            zoom = currentZoom,
                            onZoomOut = onZoomOut,
                            onZoomIn = onZoomIn,
                            onFit = onFit,
                            onRotate = onRotate,
                            onReset = onReset,
                        )
                    }
                }

                if (document is ReaderDocument.Pdf || document is ReaderDocument.Djvu) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        TextButton(onClick = onSelectText) { Text("Select page") }
                        TextButton(onClick = onOpenOcrView) { Text("Page+text OCR") }
                    }
                }

                if (state.scannedDocument &&
                    (document is ReaderDocument.Pdf || document is ReaderDocument.Djvu)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TextButton(
                            onClick = viewModel::showOcrPrompt,
                            enabled = !state.ocrBuilding,
                        ) { Text("Start OCR") }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = viewModel::previous,
                        enabled = canGoPrevious(state),
                    ) { Text("Previous") }
                    Text(positionLabel(state), style = MaterialTheme.typography.labelMedium)
                    TextButton(
                        onClick = viewModel::next,
                        enabled = canGoNext(state),
                    ) { Text("Next") }
                }
            }
        }
    }
}

private fun supportsReaderControls(document: ReaderDocument?): Boolean =
    document is ReaderDocument.Pdf ||
        document is ReaderDocument.Djvu ||
        document is ReaderDocument.Epub

/** Compact, identical page controls used at the top and bottom of the reader. */
@Composable
private fun ReaderPageControls(
    zoom: Float,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onFit: () -> Unit,
    onRotate: (() -> Unit)?,
    onReset: (() -> Unit)?,
) {
    val language = LocalAppLanguage.current
    fun label(value: String) = AppStrings.translate(value, language)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        IconButton(onClick = onZoomOut) {
            Icon(Icons.Filled.ZoomOut, contentDescription = label("Zoom out"))
        }
        Text(
            text = if (zoom <= 1.01f) label("Fit") else "${(zoom * 100).toInt()}%",
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(64.dp),
        )
        IconButton(onClick = onZoomIn) {
            Icon(Icons.Filled.ZoomIn, contentDescription = label("Zoom in"))
        }
        IconButton(onClick = onFit) {
            Icon(Icons.Filled.FitScreen, contentDescription = label("Fit page"))
        }
        if (onRotate != null) {
            IconButton(onClick = onRotate) {
                Icon(Icons.Filled.RotateRight, contentDescription = label("Rotate"))
            }
        }
        if (onReset != null) {
            IconButton(onClick = onReset) {
                Icon(Icons.Filled.RestartAlt, contentDescription = label("Reset"))
            }
        }
    }
}

private const val EPUB_ZOOM_STEP = 1.15f
private const val EPUB_MAX_ZOOM = 3f

private fun isPaged(document: ReaderDocument?): Boolean =
    document is ReaderDocument.Pdf ||
        document is ReaderDocument.Djvu ||
        document is ReaderDocument.Comic

private fun canGoPrevious(state: ReaderUiState): Boolean = when (state.document) {
    is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic -> state.currentPage > 0
    is ReaderDocument.Textual, is ReaderDocument.Epub -> state.currentChapter > 0
    else -> false
}

private fun canGoNext(state: ReaderUiState): Boolean = when (val document = state.document) {
    is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic ->
        state.currentPage < document.pageCount - 1
    is ReaderDocument.Textual, is ReaderDocument.Epub ->
        state.currentChapter < document.chapterCount - 1
    else -> false
}

private fun positionLabel(state: ReaderUiState): String = when (val document = state.document) {
    is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic ->
        "Page ${state.currentPage + 1} / ${document.pageCount}"
    is ReaderDocument.Textual, is ReaderDocument.Epub -> buildString {
        if (document.chapterCount > 1) {
            append("Chapter ${state.currentChapter + 1} / ${document.chapterCount}")
        } else {
            append("Chapter 1")
        }
        if (document is ReaderDocument.Epub && document.pageCount > 0) {
            append(" • ~${document.pageCount} pages")
        }
    }
    else -> ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderDrawer(
    state: ReaderUiState,
    onChapter: (Int) -> Unit,
    onPage: (Int) -> Unit,
    onBookmark: (com.citigen.reader.data.model.Bookmark) -> Unit,
    onClose: () -> Unit,
    bookmarksOnly: Boolean = false,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (bookmarksOnly) "Bookmarks" else "Contents",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close")
            }
        }
        Spacer(Modifier.height(8.dp))

        if (!bookmarksOnly) {
            when (val document = state.document) {
                is ReaderDocument.Textual -> document.chapters.forEach { chapter ->
                    DrawerRow(
                        title = chapter.title,
                        subtitle = "Chapter ${chapter.index + 1}",
                        selected = chapter.index == state.currentChapter,
                        onClick = { onChapter(chapter.index) },
                    )
                }

                is ReaderDocument.Pdf, is ReaderDocument.Djvu, is ReaderDocument.Comic ->
                    (0 until document.pageCount).forEach { page ->
                        DrawerRow(
                            title = "Page ${page + 1}",
                            subtitle = null,
                            selected = page == state.currentPage,
                            onClick = { onPage(page) },
                        )
                    }

                else -> Unit
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
        }
        Text("Bookmarks", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (state.bookmarks.isEmpty()) {
            Text(
                text = "No bookmarks yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.bookmarks
            .sortedWith(compareBy({ it.chapterIndex }, { it.pageIndex }))
            .forEach { bookmark ->
                val isPaged = isPaged(state.document)
                DrawerRow(
                    title = bookmark.label ?: "Bookmark",
                    subtitle = buildString {
                        append("Chapter ${bookmark.chapterIndex + 1}")
                        if (isPaged) append(" • Page ${bookmark.pageIndex + 1}")
                    },
                    selected = bookmark.chapterIndex == state.currentChapter &&
                        bookmark.pageIndex == state.currentPage,
                    onClick = { onBookmark(bookmark) },
                )
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrawerRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = if (selected) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            CardDefaults.cardColors()
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchResultsOverlay(
    results: List<SearchResult>,
    indexing: Boolean,
    indexedPages: Int,
    totalPages: Int,
    onResult: (SearchResult) -> Unit,
    onDismiss: () -> Unit,
    onCancelOcr: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth().heightIn(max = 280.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Results (${results.size})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss")
                }
            }
            HorizontalDivider()
            if (indexing && totalPages > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text(
                        text = "Building searchable text… $indexedPages/$totalPages pages",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    if (onCancelOcr != null) {
                        TextButton(onClick = onCancelOcr) {
                            Text("Cancel")
                        }
                    }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(results) { result ->
                    TextButton(
                        onClick = { onResult(result) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text(result.chapterTitle, style = MaterialTheme.typography.labelLarge)
                            Text(
                                result.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SideBySideTranslationView(
    original: String,
    translation: String?,
    loading: Boolean,
    message: String?,
    onClose: () -> Unit,
    page: Int? = null,
    pageCount: Int = 0,
    onPageChange: ((Int) -> Unit)? = null,
    onTranslate: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    translationSettings: TranslationSettings,
    onTranslationSettings: ((TranslationSettings) -> TranslationSettings) -> Unit,
    moduleUsed: TranslationModule? = null,
    attempts: String? = null,
    offlineAiReady: Boolean = false,
    onRunOcr: (() -> Unit)? = null,
) {
    var moduleMenuExpanded by remember { mutableStateOf(false) }
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var targetMenuExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Card(
        modifier = Modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        // A full-screen elevated Card allocates a large graphics layer, which
        // is expensive on low-memory devices when this panel opens.
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Side-by-side translation",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                ApplyApiKeysInfoButton()
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close translation")
                }
            }
            // Translation module picker. The first two options need no API key;
            // Gemini is an explicit fallback for unsupported language pairs.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box {
                    TextButton(onClick = { moduleMenuExpanded = true }) {
                        Text("Module: ${moduleLabel(translationSettings.module)}")
                    }
                    DropdownMenu(
                        expanded = moduleMenuExpanded,
                        onDismissRequest = { moduleMenuExpanded = false },
                    ) {
                        TranslationModule.entries.forEach { module ->
                            DropdownMenuItem(
                                text = { Text(moduleLabel(module)) },
                                onClick = {
                                    onTranslationSettings { it.copy(module = module) }
                                    moduleMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { onTranslationSettings { it.copy(module = TranslationModule.LOCAL_AI) } },
                ) {
                    Text(if (offlineAiReady) "Use offline AI" else "Set up offline AI")
                }
                Box {
                    TextButton(onClick = { sourceMenuExpanded = true }) {
                        Text(
                            if (translationSettings.sourceLanguage.isBlank()) {
                                "Choose source"
                            } else {
                                "From: ${TranslationLanguages.label(translationSettings.sourceLanguage)}"
                            },
                        )
                    }
                    DropdownMenu(
                        expanded = sourceMenuExpanded,
                        onDismissRequest = { sourceMenuExpanded = false },
                    ) {
                        val sourceOptions = listOf(
                            com.citigen.reader.data.translation.TranslationLanguage("", "Choose source"),
                        ) + TranslationLanguages.options
                        sourceOptions.forEach { language ->
                            DropdownMenuItem(
                                text = { Text(language.label) },
                                onClick = {
                                    onTranslationSettings { it.copy(sourceLanguage = language.code) }
                                    sourceMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                Box {
                    TextButton(onClick = { targetMenuExpanded = true }) {
                        Text(
                            if (translationSettings.targetLanguage.isBlank()) {
                                "Choose target"
                            } else {
                                "To: ${TranslationLanguages.label(translationSettings.targetLanguage)}"
                            },
                        )
                    }
                    DropdownMenu(
                        expanded = targetMenuExpanded,
                        onDismissRequest = { targetMenuExpanded = false },
                    ) {
                        TranslationLanguages.options.filter { it.code != "auto" }.forEach { language ->
                            DropdownMenuItem(
                                text = { Text("To: ${language.label}") },
                                onClick = {
                                    onTranslationSettings { it.copy(targetLanguage = language.code) }
                                    targetMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }
            if (translationSettings.module == TranslationModule.GEMINI) {
                OutlinedTextField(
                    value = translationSettings.geminiKey,
                    onValueChange = { value -> onTranslationSettings { it.copy(geminiKey = value.trim()) } },
                    label = { Text("Gemini API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    visualTransformation = SecretFieldVisualTransformation,
                )
            }
            if (translationSettings.module == TranslationModule.GROQ) {
                OutlinedTextField(
                    value = translationSettings.groqKey,
                    onValueChange = { value -> onTranslationSettings { it.copy(groqKey = value.trim()) } },
                    label = { Text("Groq API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    visualTransformation = SecretFieldVisualTransformation,
                )
            }
            if (translationSettings.module == TranslationModule.CLOUDFLARE_WORKERS_AI) {
                OutlinedTextField(
                    value = translationSettings.cloudflareAccountId,
                    onValueChange = { value ->
                        onTranslationSettings { it.copy(cloudflareAccountId = value.trim()) }
                    },
                    label = { Text("Cloudflare account ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                )
                OutlinedTextField(
                    value = translationSettings.cloudflareToken,
                    onValueChange = { value ->
                        onTranslationSettings { it.copy(cloudflareToken = value.trim()) }
                    },
                    label = { Text("Cloudflare API token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    visualTransformation = SecretFieldVisualTransformation,
                )
            }
            if (translationSettings.module == TranslationModule.OPENROUTER ||
                translationSettings.module == TranslationModule.NVIDIA_NIM ||
                translationSettings.module == TranslationModule.KILO_FREE
            ) {
                Text(
                    text = "Uses the credentials and model rotation saved in Settings → " +
                        "AI Reading Companion. Kilo Auto Free works with no API key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (translationSettings.module == TranslationModule.LOCAL_AI && !offlineAiReady) {
                Text(
                    text = "Download a TinyModel in Settings → AI assistant, then tap Use there. " +
                        "Translation then works with no network or API key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (translationSettings.module == TranslationModule.AUTOMATIC) {
                Text(
                    text = "Automatic: NVIDIA NIM → Gemini → Cloudflare → Groq → OpenRouter → Kilo Free → MyMemory, " +
                        "skipping modules whose key is not set. Whole-book translation " +
                        "follows the same order and prefers a chat module for long books.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (page != null && onPageChange != null || onTranslate != null || onSave != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (page != null && onPageChange != null) {
                        TextButton(onClick = { onPageChange(page - 1) }, enabled = page > 0) {
                            Text("Prev")
                        }
                        Text(
                            text = "${page + 1} / ${pageCount}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        TextButton(
                            onClick = { onPageChange(page + 1) },
                            enabled = page < pageCount - 1,
                        ) { Text("Next") }
                    }
                    // News articles have no pages, but still need a way to run
                    // translation after the source/target languages are chosen.
                    if (onTranslate != null) {
                        TextButton(
                            onClick = { onTranslate.invoke() },
                            enabled = original.isNotBlank() && !loading,
                        ) { Text("Translate") }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(translation.orEmpty()))
                                Toast.makeText(context, com.citigen.reader.ui.AppStrings.tr(context, "Translation copied"), Toast.LENGTH_SHORT).show()
                            },
                            enabled = !translation.isNullOrBlank(),
                        ) { Text("Copy") }
                    }
                    if (onSave != null) {
                        TextButton(
                            onClick = onSave,
                            enabled = !translation.isNullOrBlank(),
                        ) { Text("Save") }
                    }
                }
            }
            if (onSave != null) {
                Text(
                    text = "Translations are kept in a temporary TXT file until you tap Save. Closing this panel discards it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider()
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            if (original.isBlank() && onRunOcr != null) {
                OutlinedButton(
                    onClick = onRunOcr,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Run OCR on this page")
                }
            }
            if (moduleUsed != null) {
                Text(
                    text = "Used ${moduleLabel(moduleUsed)}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (!attempts.isNullOrBlank()) {
                Text(
                    text = attempts,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            val originalParagraphs = splitAlignedParagraphs(original).ifEmpty {
                listOf(
                    if (page != null) {
                        "No selectable text on this page."
                    } else {
                        "No selectable text in this chapter."
                    },
                )
            }
            val translatedParagraphs = splitAlignedParagraphs(translation.orEmpty()).let { paragraphs ->
                if (paragraphs.size == 1 && originalParagraphs.size > 1) {
                    splitAlignedSentences(paragraphs.first())
                } else {
                    paragraphs
                }
            }
            val rowCount = maxOf(originalParagraphs.size, translatedParagraphs.size).coerceAtLeast(1)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Original",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Translation",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                repeat(rowCount) { index ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(
                                text = originalParagraphs.getOrNull(index).orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(
                                text = translatedParagraphs.getOrNull(index).orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (translation == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (translation == null) {
                    Text(
                        "No translation has been generated yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Blank-line separated blocks; single newlines stay inside a block. */
private fun splitAlignedParagraphs(text: String): List<String> = text.trim()
    .split(Regex("\\n\\s*\\n"))
    .map { it.trim() }
    .filter { it.isNotBlank() }

/** Used when a provider collapses paragraphs so both columns still line up. */
private fun splitAlignedSentences(text: String): List<String> = text
    .split(Regex("(?<=[.!?…。！？])\\s+"))
    .map { it.trim() }
    .filter { it.isNotBlank() }

private fun moduleLabel(module: TranslationModule): String = when (module) {
    TranslationModule.AUTOMATIC -> "Automatic"
    TranslationModule.MY_MEMORY -> "MyMemory"
    TranslationModule.GEMINI -> "Gemini"
    TranslationModule.OPENROUTER -> "OpenRouter"
    TranslationModule.GROQ -> "Groq"
    TranslationModule.CLOUDFLARE_WORKERS_AI -> "Cloudflare AI"
    TranslationModule.NVIDIA_NIM -> "NVIDIA NIM"
    TranslationModule.KILO_FREE -> "Kilo Auto Free"
    TranslationModule.LOCAL_AI -> "Offline AI"
}

/**
 * PDF-only view: the untouched page on the left and the page's extracted/OCR
 * text on the right. The text pane is a normal Compose selection surface, so
 * scanned pages can be selected exactly like any other text. Search terms are
 * highlighted both on the page and in this text.
 */
@Composable
private fun PdfOcrSideBySideView(
    document: ReaderDocument,
    page: Int,
    query: String,
    theme: ReaderTheme,
    onPageChange: (Int) -> Unit,
    onClose: () -> Unit,
    onUseText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalPages = when (document) {
        is ReaderDocument.Pdf -> document.pageCount
        is ReaderDocument.Djvu -> document.pageCount
        else -> 0
    }
    var extractedText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }

    val docKey = (document as? ReaderDocument.Pdf)?.filePath ?: (document as? ReaderDocument.Djvu)?.filePath ?: document.title; LaunchedEffect(docKey, page) {
        loading = true
        extractedText = withContext(Dispatchers.IO) {
            TextExtractor.extract(document, 0, page)
        }
        loading = false
    }

    // Keep the OCR pane's paragraph rhythm close to the printed page. Pages
    // that are mostly images or tables do not have reliable reading order, so
    // they keep the raw extraction instead of being forced into paragraphs.
    val ocrBlocks = remember(extractedText) {
        if (looksLikePictureOrTable(extractedText)) {
            listOf(extractedText.trim())
        } else {
            splitAlignedParagraphs(extractedText)
        }
    }

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Page + extracted text",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onPageChange(page - 1) },
                    enabled = page > 0,
                ) { Text("Prev") }
                Text(
                    text = "${page + 1} / $totalPages",
                    style = MaterialTheme.typography.labelMedium,
                )
                TextButton(
                    onClick = { onPageChange(page + 1) },
                    enabled = page < totalPages - 1,
                ) { Text("Next") }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close page and text view")
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Original page", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        when (document) {
                            is ReaderDocument.Pdf -> {
                                AndroidView(
                                    modifier = Modifier.fillMaxSize(),
                                    factory = { context -> PdfPageView(context) },
                                    update = { view ->
                                        view.setPreviewMode(true)
                                        view.setOcrEnabled(false)
                                        view.setReaderTheme(theme)
                                        view.setSearchQuery(query)
                                        view.setPage(File(document.filePath), page)
                                    },
                                )
                            }
                            is ReaderDocument.Djvu -> {
                                AndroidView(
                                    modifier = Modifier.fillMaxSize(),
                                    factory = { context -> DjvuPageView(context) },
                                    update = { view ->
                                        view.setPreviewMode(true)
                                        view.setReaderTheme(theme)
                                        view.setSearchQuery(query)
                                        view.setPage(File(document.filePath), page)
                                    },
                                )
                            }
                            else -> Unit
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("OCR / extracted text", style = MaterialTheme.typography.titleSmall)
                    if (query.isNotBlank()) {
                        Text(
                            text = "Highlighting \"${query.trim()}\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (loading) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            if (extractedText.isBlank()) {
                                Text(
                                    text = "No text could be extracted from this page.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                SelectionContainer {
                                    Column {
                                        ocrBlocks.forEach { block ->
                                            Text(
                                                text = highlightQuery(block, query),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                            Spacer(Modifier.height(10.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                TextButton(
                                    onClick = { onUseText(extractedText) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Open in text tools")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Image-only and tabular pages have no dependable reading order to align. */
private fun looksLikePictureOrTable(text: String): Boolean {
    val lines = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
    if (lines.size < 3) return true
    val spaced = lines.count { line ->
        line.contains('\t') || Regex("""\s{3,}""").containsMatchIn(line) ||
            line.contains('|') || Regex("""^\d+(\.\d+)?$""").matches(line)
    }
    val fragments = lines.count { it.length <= 3 }
    return spaced >= maxOf(2, lines.size / 3) || fragments > lines.size / 2
}

private fun highlightQuery(text: String, query: String): AnnotatedString {
    val needle = query.trim()
    if (needle.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var cursor = 0
        while (cursor <= text.length) {
            val found = text.indexOf(needle, cursor, ignoreCase = true)
            if (found < 0) {
                append(text.substring(cursor))
                break
            }
            append(text.substring(cursor, found))
            pushStyle(SpanStyle(background = Color(0xFFFFD54F), color = Color.Black))
            append(text.substring(found, found + needle.length))
            pop()
            cursor = found + needle.length
        }
    }
}

private const val DEFAULT_DJVU_ASPECT = 0.707f // A4 portrait; refined after each page renders

/** Continuous vertical DjVu reading: pages flow instead of being turned. */
@Composable
private fun DjvuContinuousReader(
    document: ReaderDocument.Djvu,
    currentPage: Int,
    query: String,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    zoom: Float,
    onZoom: (Float) -> Unit,
    djvuViewRef: DjvuViewRef,
    bookId: String?,
    bookTitle: String?,
    onPageTextSelected: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectionMenu by remember(document.filePath) { mutableStateOf<DjvuSelectionMenu?>(null) }
    val currentOnPageTextSelected by rememberUpdatedState(onPageTextSelected)
    val selectionController = remember(document.filePath, document.pageCount) {
        DjvuSelectionController(context, document.filePath, document.pageCount).also { controller ->
            controller.onSelectionMenu = { selectionMenu = it }
            controller.onTextSelected = { text -> currentOnPageTextSelected(text) }
            // Pages without a native text layer (scanned books) get one OCR
            // pass on demand, then the waiting gesture selects its word.
            controller.onRequestWords = { page ->
                Toast.makeText(
                    context,
                    com.citigen.reader.ui.AppStrings.tr(context, "Recognizing page text…"),
                    Toast.LENGTH_SHORT,
                ).show()
                scope.launch {
                    // Force OCR even when the page has a native text layer but
                    // no usable word rectangles; that layer is useless for
                    // selection. The result is cached for later pages/gestures.
                    val words = TextExtractor.ensureOcrWords(document, page)
                    if (words.isNotEmpty()) controller.registerWords(page, words)
                    controller.onWordsReady(page)
                }
            }
            djvuViewRef.selectionController = controller
        }
    }
    DisposableEffect(selectionController) {
        onDispose {
            if (djvuViewRef.selectionController === selectionController) {
                djvuViewRef.selectionController = null
            }
            selectionController.dispose()
        }
    }
    LaunchedEffect(currentPage) {
        // A new page clears the previous selection so stale highlights do not
        // follow the reader, exactly like the PDF overlay.
        selectionMenu = null
        selectionController.clearSelection()
    }
    val aspects = remember(document.filePath, document.pageCount) {
        mutableStateListOf<Float>().apply {
            repeat(document.pageCount) { add(DEFAULT_DJVU_ASPECT) }
        }
    }
    val listState = rememberLazyListState()
    var restoring by remember { mutableStateOf(true) }

    LaunchedEffect(document.filePath) {
        restoring = true
        listState.scrollToItem(currentPage)
        restoring = false
    }
    LaunchedEffect(listState.firstVisibleItemIndex, restoring) {
        if (!restoring) viewModel.setPageFromScroll(listState.firstVisibleItemIndex)
    }
    LaunchedEffect(currentPage, restoring) {
        if (restoring) return@LaunchedEffect
        if (listState.firstVisibleItemIndex != currentPage && !listState.isScrollInProgress) {
            listState.scrollToItem(currentPage)
        }
    }
    LaunchedEffect(listState.isScrollInProgress, restoring) {
        if (!restoring && !listState.isScrollInProgress) viewModel.commitScrollPosition()
    }

    BoxWithConstraints(modifier = modifier) {
        val availableWidth = (maxWidth - 24.dp).coerceAtLeast(1.dp)
        val availableHeight = (maxHeight - 56.dp).coerceAtLeast(1.dp)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count = document.pageCount, key = { it }) { page ->
                val rawAspect = aspects.getOrElse(page) { DEFAULT_DJVU_ASPECT }
                    .takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(0.2f, 5f) ?: DEFAULT_DJVU_ASPECT
                val fitWidth = minOf(availableWidth, availableHeight * rawAspect)
                val pageWidth = (fitWidth * zoom).coerceAtLeast(1.dp)
                val pageHeight = (pageWidth / rawAspect).coerceAtLeast(1.dp)

                Column(
                    modifier = Modifier.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Page ${page + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(pageWidth)
                            .height(pageHeight),
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { context ->
                                DjvuPageView(context).also { djvuViewRef.attach(it) }
                            },
                            update = { view ->
                                view.setPreviewMode(true)
                                view.setPageInfoListener { index, width, height ->
                                    if (index in aspects.indices && width > 0 && height > 0) {
                                        val next = (width.toFloat() / height.toFloat()).coerceIn(0.2f, 5f)
                                        if (abs(aspects[index] - next) > 0.001f) aspects[index] = next
                                    }
                                }
                                view.setSelectionController(selectionController)
                                // Panes stay at fit internally; the parent scales
                                // their boxes from the shared preview zoom.
                                view.setPreviewScale(zoom)
                                view.setPreviewScaleListener(onZoom)
                                view.setSearchQuery(query)
                                view.setReaderTheme(theme)
                                view.setPage(File(document.filePath), page)
                            },
                            onRelease = { view ->
                                view.setPageInfoListener(null)
                                view.setSelectionController(null)
                                djvuViewRef.detach(view)
                            },
                        )
                        selectionMenu?.let { menu ->
                            if (menu.page == page) {
                                Popup(
                                    alignment = Alignment.TopStart,
                                    offset = IntOffset(menu.x, menu.y),
                                    onDismissRequest = { selectionMenu = null },
                                ) {
                                    Surface(shadowElevation = 8.dp) {
                                        Column(modifier = Modifier.padding(4.dp)) {
                                            TextButton(
                                                onClick = {
                                                    onPageTextSelected(menu.text)
                                                    selectionMenu = null
                                                },
                                                enabled = menu.text.isNotBlank(),
                                            ) {
                                                Text("Text tools")
                                            }
                                            TextButton(
                                                onClick = {
                                                    // Scanned pages have no boxes until OCR runs;
                                                    // request it and select the page when ready.
                                                    if (!selectionController.selectAllOnPage(menu.page)) {
                                                        selectionController.requestPageText(menu.page)
                                                    }
                                                    selectionMenu = null
                                                },
                                            ) {
                                                Text("Select page")
                                            }
                                            TextButton(
                                                onClick = {
                                                    selectionController.selectAllPages()
                                                    selectionMenu = null
                                                },
                                            ) {
                                                Text("Select all pages")
                                            }
                                            TextButton(
                                                onClick = {
                                                    // The controller refreshes the
                                                    // menu text after a drag, so this
                                                    // uses the whole selected range.
                                                    val word = DefinitionQuery.firstWord(menu.text.trim())
                                                    if (word.isNotBlank()) {
                                                        onDictionaryLookup(
                                                            DictionaryLookupRequest(
                                                                word = word,
                                                                sentence = menu.text,
                                                                bookId = bookId,
                                                                bookTitle = bookTitle,
                                                                locator = "page:${menu.page}",
                                                                format = DocumentFormat.DJVU,
                                                            ),
                                                        )
                                                    }
                                                    selectionMenu = null
                                                },
                                                enabled = menu.text.isNotBlank(),
                                            ) {
                                                Text("Dictionary")
                                            }
                                            TextButton(
                                                onClick = {
                                                    selectionController.copySelection()
                                                    selectionMenu = null
                                                },
                                                enabled = menu.text.isNotBlank(),
                                            ) {
                                                Text("Copy")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val DEFAULT_PDF_ASPECT = 0.707f // A4 portrait; avoids a relayout on most scans

private fun pdfNightMode(theme: ReaderTheme, context: Context): Boolean = when (theme) {
    ReaderTheme.DARK, ReaderTheme.BLACK, ReaderTheme.AMBER,
    ReaderTheme.NIGHT_RED, ReaderTheme.CHARCOAL,
    -> true
    ReaderTheme.LIGHT, ReaderTheme.SEPIA -> false
    ReaderTheme.SYSTEM ->
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
}

private fun pdfBackgroundColor(theme: ReaderTheme, context: Context): Int = when (theme) {
    ReaderTheme.SYSTEM ->
        if (pdfNightMode(theme, context)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    else -> theme.pageBackground
}

/**
 * Ahmer's PDFView only has a boolean night mode; its page paint is the hook it
 * uses to draw every rendered page. Applying the same sepia colour matrix as
 * the Compose PDF renderer makes the SEPIA theme affect the actual pages.
 */
private fun applyPdfThemeFilter(view: PDFView, theme: ReaderTheme) {
    val filter = when (theme) {
        ReaderTheme.SEPIA -> ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        ReaderTheme.DARK, ReaderTheme.BLACK -> ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        else -> null
    }
    runCatching {
        val field = PDFView::class.java.getDeclaredField("_paint")
        field.isAccessible = true
        val paint = field.get(view) as? Paint ?: return
        paint.colorFilter = filter
    }
}

/**
 * Continuous PDF reading. The fast native PDFView owns paging and zoom; the
 * older Compose renderer stays as a safety net if the native viewer cannot open
 * a particular file.
 */
@Composable
private fun PdfContinuousReader(
    document: ReaderDocument.Pdf,
    currentPage: Int,
    query: String,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    pdfViewRef: PdfViewRef,
    bookId: String?,
    bookTitle: String?,
    onPageTextSelected: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(document.filePath) {
        CrashLogger.note(context, "PDF reader opened: ${document.filePath}")
        CitigenApp.instanceOrNull()?.setReaderDiagnostics(
            "PDF continuous reader opened\nPath: ${document.filePath}\nPages: ${document.pageCount}\nRequested page: $currentPage",
        )
    }
    var useFallback by remember(document.filePath) { mutableStateOf(false) }
    DisposableEffect(document.filePath) {
        onDispose {
            // Release the secondary native document used for OCR/curl pages.
            // PDFView owns and closes its own document separately.
            PdfiumRuntime.invalidate(document.filePath)
        }
    }
    if (useFallback) {
        PdfKiteContinuousReader(
            document = document,
            currentPage = currentPage,
            query = query,
            theme = theme,
            viewModel = viewModel,
            pdfViewRef = pdfViewRef,
            onPageTextSelected = onPageTextSelected,
            modifier = modifier,
        )
    } else {
        PdfiumContinuousReader(
            document = document,
            currentPage = currentPage,
            query = query,
            theme = theme,
            viewModel = viewModel,
            pdfViewRef = pdfViewRef,
            bookId = bookId,
            bookTitle = bookTitle,
            onPageTextSelected = onPageTextSelected,
            onDictionaryLookup = onDictionaryLookup,
            onFail = { useFallback = true },
            modifier = modifier,
        )
    }
}

/**
 * Keeps the native PDFView created by the [AndroidView] factory reachable from
 * `update`, which now receives the [PdfTouchHost] wrapper instead of the view.
 */
private class PdfViewHolder {
    var view: PDFView? = null
}

/** AhmerPdfium's PDFView: native paging plus built-in pinch/double-tap zoom. */
@Composable
private fun PdfiumContinuousReader(
    document: ReaderDocument.Pdf,
    currentPage: Int,
    query: String,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    pdfViewRef: PdfViewRef,
    bookId: String?,
    bookTitle: String?,
    onPageTextSelected: (String) -> Unit,
    onDictionaryLookup: (DictionaryLookupRequest) -> Unit,
    onFail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var loadedPath by remember(document.filePath) { mutableStateOf<String?>(null) }
    var viewGeneration by remember(document.filePath) { mutableIntStateOf(0) }
    var loadFailed by remember(document.filePath) { mutableStateOf(false) }
    var selectionMenu by remember(document.filePath) { mutableStateOf<PdfSelectionMenu?>(null) }

    DisposableEffect(document.filePath) {
        onDispose {
            // PDFView.onDetachedFromWindow() already recycles the view. Doing it
            // here as well double-frees native pages when curl mode is toggled.
            pdfViewRef.pdfView?.let(pdfViewRef::detachPdf)
        }
    }

    LaunchedEffect(currentPage, viewGeneration) {
        val view = pdfViewRef.pdfView ?: return@LaunchedEffect
        if (!view.isRecycled && view.currentPage != currentPage) {
            view.jumpTo(currentPage, false)
        }
        // Search result taps jump without a scroll, so make sure the selected
        // page has its word boxes/highlights loaded afterwards.
        pdfViewRef.overlay?.ensureWords(currentPage)
        // A new page clears the in-page selection so stale highlights don't
        // follow the reader around.
        pdfViewRef.overlay?.clearSelection()
    }
    LaunchedEffect(query, viewGeneration) {
        pdfViewRef.overlay?.setQuery(query)
    }
    LaunchedEffect(theme, viewGeneration) {
        val view = pdfViewRef.pdfView ?: return@LaunchedEffect
        if (view.isRecycled) return@LaunchedEffect
        view.setBackgroundColor(pdfBackgroundColor(theme, context))
        // Ahmer renders the night-mode filter into each cached page bitmap.
        // loadPages() alone would reuse those old bitmaps, so clear the native
        // cache first and let PDFView render every visible page again.
        view.setNightMode(pdfNightMode(theme, context))
        applyPdfThemeFilter(view, theme)
        view.cacheManager?.clearAll()
        view.loadPages()
        view.invalidate()
    }

    val pdfHolder = remember { PdfViewHolder() }
    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val host = PdfTouchHost(ctx)
                val pdf = PDFView(ctx, null).apply {
                    setBackgroundColor(pdfBackgroundColor(theme, context))
                }
                pdfHolder.view = pdf
                host.addView(
                    pdf,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                host
            },
            update = { host ->
                val view = pdfHolder.view ?: return@AndroidView
                host.selectionProvider = { pdfViewRef.overlay }
                applyPdfThemeFilter(view, theme)
                if (loadedPath != document.filePath) {
                    loadedPath = document.filePath
                    pdfViewRef.pdfView?.let { previous ->
                        if (previous !== view) pdfViewRef.detachPdf(previous)
                    }
                    // PDFView applies its own defaults when loading, but these
                    // three are not part of the configurator.
                    view.setMinZoom(1f)
                    view.setMidZoom(1.75f)
                    view.setMaxZoom(PDF_MAX_ZOOM)
                    view.fromFile(File(document.filePath))
                        .defaultPage(currentPage.coerceAtLeast(0))
                        .swipeHorizontal(false)
                        .enableSwipe(true)
                        .enableDoubleTap(true)
                        .pageSnap(false)
                        .pageFling(false)
                        // Scanned books often contain mixed page sizes. Fitting
                        // each page to the view width keeps every page visually
                        // the same size instead of leaving some pages small.
                        .fitEachPage(true)
                        .spacing(0)
                        .pageFitPolicy(FitPolicy.WIDTH)
                        .enableAntialiasing(true)
                        .nightMode(pdfNightMode(theme, context))
                        .onLoad(object : OnLoadCompleteListener {
                            override fun loadComplete(totalPages: Int) {
                                // Search highlights, OCR boxes and tap-to-select
                                // live in the overlay, not in PDFView itself.
                                val overlay = PdfViewerOverlay(
                                    pdfView = view,
                                    path = document.filePath,
                                    onTextSelected = onPageTextSelected,
                                    onSelectionMenu = { selectionMenu = it },
                                )
                                pdfViewRef.attachPdf(view)
                                pdfViewRef.pdfPath = document.filePath
                                pdfViewRef.overlay = overlay
                                // Drag-to-extend is observed by PdfTouchHost,
                                // which wraps this PDFView. Touching the PDFView
                                // directly would replace DragPinchManager and
                                // break zoom, pan, tap and long-press.
                                overlay.setQuery(query)
                                overlay.ensureWords(view.currentPage)
                                pdfViewRef.syncZoom(view.zoom)
                                viewGeneration++
                                CrashLogger.note(context, "PDFView loaded: ${document.filePath} ($totalPages pages)")
                                CitigenApp.instanceOrNull()?.setReaderDiagnostics(
                                    buildString {
                                        append("PDF continuous reader: native PDFView active\n")
                                        append("Path: ${document.filePath}\n")
                                        append("Pages: $totalPages / ${document.pageCount}\n")
                                        append("Current page: ${view.currentPage}\n")
                                        append("Zoom: ${view.zoom}\n")
                                        append("Recycled: ${view.isRecycled}\n")
                                        append("Text-layer safety: ${if (CrashLogger.textLayerDisabled(context)) "disabled" else "enabled"}\n")
                                        append("Overlay cached words: ${overlay.cachedWordCount()}\n")
                                    },
                                )
                            }
                        })
                        .onPageChange(object : OnPageChangeListener {
                            override fun onPageChanged(page: Int, totalPages: Int) {
                                if (page in 0 until totalPages) {
                                    viewModel.setPageFromScroll(page)
                                    viewModel.commitScrollPosition()
                                    pdfViewRef.overlay?.ensureWords(page)
                                }
                                pdfViewRef.syncZoom(view.zoom)
                                CitigenApp.instanceOrNull()?.setReaderDiagnostics(
                                    "PDF continuous reader: native PDFView active\n" +
                                        "Path: ${document.filePath}\n" +
                                        "Current page: ${view.currentPage}\n" +
                                        "Zoom: ${view.zoom}\n" +
                                        "Recycled: ${view.isRecycled}\n" +
                                        "Overlay cached words: ${pdfViewRef.overlay?.cachedWordCount() ?: 0}\n",
                                )
                            }
                        })
                        .onPageScroll(object : OnPageScrollListener {
                            override fun onPageScrolled(page: Int, positionOffset: Float) {
                                if (page in 0 until document.pageCount) viewModel.setPageFromScroll(page)
                                pdfViewRef.syncZoom(view.zoom)
                            }
                        })
                        .onDrawAll(object : OnDrawListener {
                            override fun onLayerDrawn(
                                canvas: Canvas?,
                                pageWidth: Float,
                                pageHeight: Float,
                                currentPage: Int,
                            ) {
                                if (canvas != null) {
                                    pdfViewRef.overlay?.drawLayer(canvas, pageWidth, pageHeight, currentPage)
                                }
                                pdfViewRef.syncZoom(view.zoom)
                            }
                        })
                        .onTap(object : OnTapListener {
                            override fun onTap(e: MotionEvent?): Boolean {
                                val event = e ?: return false
                                return pdfViewRef.overlay?.handleTap(event) == true
                            }
                        })
                        .onLongPress(object : OnLongPressListener {
                            override fun onLongPress(e: MotionEvent?) {
                                val event = e ?: return
                                pdfViewRef.overlay?.handleLongPress(event)
                            }
                        })
                        .onError(object : OnErrorListener {
                            override fun onError(t: Throwable?) {
                                Log.e("ReaderScreen", "Native PDF viewer failed for ${document.filePath}", t)
                                CrashLogger.note(context, "PDFView failed: ${document.filePath} - ${t?.message}")
                                pdfViewRef.detachPdf(view)
                                loadFailed = true
                                onFail()
                            }
                        })
                        .load()
                }
            },
        )
        // No Compose pointer layer is placed above AndroidView: an overlay
        // sibling would win Compose hit-testing and block PDFView's own
        // scroll/zoom/tap/long-press gestures. Drag-to-select is handled from
        // PDFView's touch stream in onLoad instead.
        selectionMenu?.let { menu ->
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(menu.x, menu.y),
                onDismissRequest = { selectionMenu = null },
            ) {
                Surface(shadowElevation = 8.dp) {
                    Column(modifier = Modifier.padding(4.dp)) {
                        TextButton(
                            onClick = {
                                // Open the sheet with the current selection.
                                // Do not collapse a dragged range back to one
                                // word: that made the sheet show different text
                                // than the words highlighted on the page.
                                onPageTextSelected(menu.selectedText)
                                selectionMenu = null
                            },
                            enabled = menu.selectedText.isNotBlank(),
                        ) {
                            Text("Text tools")
                        }
                        TextButton(
                            onClick = {
                                pdfViewRef.overlay?.selectAllOnPage(menu.page)
                                selectionMenu = null
                            },
                            enabled = menu.hasText,
                        ) {
                            Text("Select page")
                        }
                        TextButton(
                            onClick = {
                                pdfViewRef.overlay?.selectAllPages()
                                selectionMenu = null
                            },
                        ) {
                            Text("Select all pages")
                        }
                        TextButton(
                            onClick = {
                                val selected = menu.selectedText.trim()
                                val word = DefinitionQuery.firstWord(selected)
                                if (word.isNotBlank()) {
                                    onDictionaryLookup(
                                        DictionaryLookupRequest(
                                            word = word,
                                            sentence = selected,
                                            bookId = bookId,
                                            bookTitle = bookTitle,
                                            locator = "page:${menu.page}",
                                            format = DocumentFormat.PDF,
                                        ),
                                    )
                                }
                                selectionMenu = null
                            },
                            enabled = menu.selectedText.isNotBlank(),
                        ) {
                            Text("Dictionary")
                        }
                        TextButton(
                            onClick = {
                                pdfViewRef.overlay?.copySelection()
                                selectionMenu = null
                            },
                            enabled = menu.selectedText.isNotBlank(),
                        ) {
                            Text("Copy")
                        }
                    }
                }
            }
        }
        if (loadFailed) {
            Text(
                text = "Opening with the standard PDF renderer…",
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** Fallback Compose renderer used only if PDFView cannot open the document. */
@Composable
private fun PdfKiteContinuousReader(
    document: ReaderDocument.Pdf,
    currentPage: Int,
    query: String,
    theme: ReaderTheme,
    viewModel: ReaderViewModel,
    pdfViewRef: PdfViewRef,
    onPageTextSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val aspects = remember(document.filePath, document.pageCount) {
        mutableStateListOf<Float>().apply {
            repeat(document.pageCount) { add(DEFAULT_PDF_ASPECT) }
        }
    }
    LaunchedEffect(document.filePath, document.pageCount) {
        for (page in 0 until document.pageCount) {
            val aspect = withContext(Dispatchers.IO) {
                PdfKiteRuntime.pageAspect(document.filePath, page)
            } ?: DEFAULT_PDF_ASPECT
            aspects[page] = aspect
                .takeIf { it.isFinite() && it > 0f }
                ?.coerceIn(0.2f, 5f) ?: DEFAULT_PDF_ASPECT
            yield()
        }
    }

    val listState = rememberLazyListState()
    var restoring by remember { mutableStateOf(true) }
    var pinching by remember { mutableStateOf(false) }

    LaunchedEffect(document.filePath) {
        restoring = true
        listState.scrollToItem(currentPage)
        restoring = false
    }
    LaunchedEffect(listState.firstVisibleItemIndex, restoring) {
        if (!restoring) viewModel.setPageFromScroll(listState.firstVisibleItemIndex)
    }
    LaunchedEffect(currentPage, restoring) {
        if (restoring) return@LaunchedEffect
        if (listState.firstVisibleItemIndex != currentPage && !listState.isScrollInProgress) {
            listState.scrollToItem(currentPage)
        }
    }
    LaunchedEffect(listState.isScrollInProgress, restoring) {
        if (!restoring && !listState.isScrollInProgress) viewModel.commitScrollPosition()
    }

    DisposableEffect(document.filePath) {
        onDispose { PdfPageView.clearSharedCache(document.filePath) }
    }

    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val availableWidth = (maxWidth - 24.dp).coerceAtLeast(1.dp)
        val availableHeight = (maxHeight - 56.dp).coerceAtLeast(1.dp)
        val firstVisible = listState.firstVisibleItemIndex
        val firstAspect = aspects.getOrElse(firstVisible) { DEFAULT_PDF_ASPECT }
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(0.2f, 5f) ?: DEFAULT_PDF_ASPECT

        // Warm the shared frame cache around the visible range so the page is
        // already rasterized by the time the user scrolls to it. Rendering runs
        // on a dedicated thread and duplicates are coalesced inside the cache.
        LaunchedEffect(
            document.filePath,
            firstVisible,
            firstAspect,
            pdfViewRef.zoom,
            pdfViewRef.rotation,
            query,
        ) {
            PdfPageView.beginPreloadBatch()
            // Small documents fit entirely in the shared LRU; warm every page.
            // Larger ones use a rolling window around the visible position.
            val from = if (document.pageCount <= 10) 0 else (firstVisible - 2).coerceAtLeast(0)
            val to = if (document.pageCount <= 10) {
                document.pageCount - 1
            } else {
                (firstVisible + 7).coerceAtMost(document.pageCount - 1)
            }
            val rot = pdfViewRef.rotation
            val rotated = rot == 90 || rot == 270
            // The fallback reader supports in-page selection, so its pages need
            // the embedded text layer even when no search query is active.
            val withText = true

            // Centre-out order: the page in view and the next one render before
            // pages further away, so a fast scroll never waits on distant work.
            val ordered = mutableListOf<Int>()
            var offset = 0
            while (true) {
                var added = false
                val next = firstVisible + offset
                if (next in from..to) { ordered += next; added = true }
                if (offset > 0) {
                    val prev = firstVisible - offset
                    if (prev in from..to) { ordered += prev; added = true }
                }
                if (!added) break
                offset++
            }
            for (page in ordered) {
                val raw = aspects.getOrElse(page) { DEFAULT_PDF_ASPECT }
                    .takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(0.2f, 5f) ?: DEFAULT_PDF_ASPECT
                val aspect = if (rotated) 1f / raw else raw
                val fitWidth = minOf(availableWidth, availableHeight * aspect)
                val pageWidth = (fitWidth * pdfViewRef.zoom).coerceAtLeast(1.dp)
                val pageHeight = (pageWidth / aspect).coerceAtLeast(1.dp)
                val pxPerDp = density.density
                val wPx = (pageWidth.value * pxPerDp).roundToInt()
                val hPx = (pageHeight.value * pxPerDp).roundToInt()
                PdfPageView.preloadPage(document.filePath, page, wPx, hPx, rot, withText)
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // While a two-finger pinch is active the page view owns zoom; the
            // list must not also interpret the movement as a vertical scroll.
            userScrollEnabled = !pinching,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count = document.pageCount, key = { it }) { page ->
                val rawAspect = aspects.getOrElse(page) { DEFAULT_PDF_ASPECT }
                    .takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(0.2f, 5f) ?: DEFAULT_PDF_ASPECT
                val rotated = pdfViewRef.rotation == 90 || pdfViewRef.rotation == 270
                val aspect = if (rotated) 1f / rawAspect else rawAspect
                // Zoom resizes the page box so the whole page stays visible and
                // neighbouring pages can never overlap. The view itself stays
                // at fit zoom and therefore keeps scrolling and taps working.
                val fitWidth = minOf(availableWidth, availableHeight * aspect)
                val pageWidth = (fitWidth * pdfViewRef.zoom).coerceAtLeast(1.dp)
                val pageHeight = (pageWidth / aspect).coerceAtLeast(1.dp)

                Column(
                    modifier = Modifier.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Page ${page + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    AndroidView(
                        modifier = Modifier
                            .width(pageWidth)
                            .height(pageHeight),
                        factory = { context ->
                            PdfPageView(context).also { pdfViewRef.attach(it) }
                        },
                        update = { view ->
                            view.setPreviewMode(true)
                            view.setTextSelectionListener(onPageTextSelected)
                            view.setPreviewScale(pdfViewRef.zoom)
                            view.setPreviewScaleListener { value -> pdfViewRef.zoom = value }
                            view.setPinchStateListener { pinching = it }
                            view.setRotation(pdfViewRef.rotation)
                            view.setReaderTheme(theme)
                            view.setTextSelectionEnabled(true)
                            // Scanned fallback pages need OCR boxes for selection
                            // even when no search query is active.
                            view.setOcrEnabled(true)
                            view.setSearchQuery(query)
                            view.setNavigationCallbacks(
                                { viewModel.previous() },
                                { viewModel.next() },
                            )
                            view.setPage(File(document.filePath), page)
                        },
                        onRelease = { view ->
                            view.setPinchStateListener(null)
                            pinching = false
                            pdfViewRef.detach(view)
                        },
                    )
                }
            }
        }
    }
}

/** Temporary, editable full-screen view of the current page's OCR text. */
@Composable
private fun PdfOcrFullScreenView(
    text: String,
    loading: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    page: Int? = null,
    pageCount: Int = 0,
    onPageChange: ((Int) -> Unit)? = null,
) {
    var editableText by remember(text) { mutableStateOf(text) }
    // Reset the editable copy when a different page's text arrives.
    LaunchedEffect(text) { editableText = text }
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Full-screen OCR text", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Edits are temporary and are discarded when you close this view.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close full-screen OCR text")
                }
            }
            if (page != null && onPageChange != null && pageCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(onClick = { onPageChange(page - 1) }, enabled = page > 0) {
                        Text("Prev")
                    }
                    Text(
                        text = "${page + 1} / $pageCount",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    TextButton(
                        onClick = { onPageChange(page + 1) },
                        enabled = page < pageCount - 1,
                    ) { Text("Next") }
                }
            }
            HorizontalDivider()
            if (loading && text.isBlank()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                OutlinedTextField(
                    value = editableText,
                    onValueChange = { editableText = it },
                    label = { Text("OCR text") },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}
