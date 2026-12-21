package com.citigen.reader

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.citigen.reader.art.ArtImportViewModel
import com.citigen.reader.data.dictionary.DocumentFormat
import com.citigen.reader.data.model.isEpub
import com.citigen.reader.data.repository.DefinitionQuery
import com.citigen.reader.ui.AppStrings
import com.citigen.reader.ui.ProvideCitigenAdaptiveMetrics
import com.citigen.reader.ui.ReaderApp
import com.citigen.reader.ui.theme.ArtworkAppTheme
import com.citigen.reader.ui.theme.rememberArtworkAccentConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        private const val SELECTION_DICTIONARY_ITEM = 20_260_001
        const val EXTRA_OPEN_BOOK_ID = "com.citigen.reader.EXTRA_OPEN_BOOK_ID"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val artImportViewModel: ArtImportViewModel by viewModels()
    private var crashDialog: android.app.AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as CitigenApp
        AppAutoUpdater.checkOnLaunch(this)

        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        // Allow edge-to-edge drawing into display cutout areas (Android 15/16 standard);
        // Compose WindowInsets keep interactive chrome clear of notches.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        setContent {
            val artColorsEnabled by app.artWallpaperStore.accentEnabledFlow.collectAsStateWithLifecycle(false)
            val artworkAccent = rememberArtworkAccentConfig(
                enabled = artColorsEnabled,
                store = app.artWallpaperStore,
                cache = app.artImageCache,
            )
            // Keep system density untouched (no double-scaling) while clamping fontScale to 1f
            // so News and UI typography stay stable regardless of OEM system font zoom.
            val systemDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = systemDensity.density, fontScale = 1f),
            ) {
                ArtworkAppTheme(artworkAccent = artworkAccent) {
                    ProvideCitigenAdaptiveMetrics {
                        AppUpdatePromptHost()
                        ReaderApp(
                            libraryRepository = app.libraryRepository,
                            settingsRepository = app.settingsRepository,
                            fontRepository = app.fontRepository,
                            dictionaryRepository = app.dictionaryRepository,
                            vocabularyRepository = app.vocabularyRepository,
                            bookCompanionRepository = app.bookCompanionRepository,
                            readingStatsRepository = app.readingStatsRepository,
                            ttsController = app.ttsController,
                            newspaperRepository = app.newspaperRepository,
                            parsers = app.parserRegistry,
                            openBookRequests = app.openBookRequests,
                            openAiRequests = app.openAiRequests,
                            externalImportError = app.externalImportError,
                            onClearExternalImportError = { app.reportExternalImportError(null) },
                            artImportViewModel = artImportViewModel,
                        )
                    }
                }
            }
        }

        // Auto-cancels cleanly if MainActivity finishes or rotates before 5 seconds.
        lifecycleScope.launch {
            delay(5_000L)
            SafeModeGuard.markBootHealthy(this@MainActivity)
        }

        app.lastCrashText?.let { report ->
            crashDialog = android.app.AlertDialog.Builder(this)
                .setTitle(com.citigen.reader.ui.AppStrings.tr(this, "Previous crash report"))
                .setMessage(report.take(4000))
                .setNeutralButton(com.citigen.reader.ui.AppStrings.tr(this, "Copy")) { _, _ ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("CITIGEN crash", report))
                }
                .setPositiveButton(com.citigen.reader.ui.AppStrings.tr(this, "Close")) { _, _ -> app.clearCrashLog() }
                .show()
        }

        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onDestroy() {
        crashDialog?.dismiss()
        crashDialog = null
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onActionModeStarted(mode: ActionMode?) {
        super.onActionModeStarted(mode)
        if (mode == null) return
        val app = application as CitigenApp
        val label = AppStrings.translate(
            "Dictionary",
            app.settingsRepository.settings.value.language,
        )
        mode.menu.removeItem(SELECTION_DICTIONARY_ITEM)
        val item = mode.menu.add(Menu.NONE, SELECTION_DICTIONARY_ITEM, Menu.NONE, label)
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        item.setOnMenuItemClickListener {
            val focused = currentFocus
            if (focused is WebView) {
                var resolved = false
                focused.evaluateJavascript("window.getSelection().toString()") { raw ->
                    resolved = true
                    val selected = runCatching {
                        org.json.JSONTokener(raw).nextValue() as? String
                    }.getOrNull().orEmpty()
                    if (selected.isNotBlank()) {
                        requestDictionaryForSelection(selected)
                    } else {
                        copyAndLookup(mode)
                    }
                }
                mainHandler.postDelayed({
                    if (!resolved) copyAndLookup(mode)
                }, 250L)
            } else {
                copyAndLookup(mode)
            }
            true
        }
    }

    private fun copyAndLookup(mode: ActionMode) {
        mode.menu.performIdentifierAction(android.R.id.copy, 0)
        mainHandler.post {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val selected = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (selected.isNotBlank()) requestDictionaryForSelection(selected)
        }
    }

    private fun requestDictionaryForSelection(selected: String) {
        val word = DefinitionQuery.firstWord(selected)
        if (word.isBlank()) return
        (application as CitigenApp).onDefineWord(
            selectedWord = word,
            format = DocumentFormat.DOC,
            sentence = selected.trim(),
        )
    }

    override fun onResume() {
        super.onResume()
        recordMemoryBreadcrumb(this, "MainActivity.onResume")
        CrashLogger.markRunning(this)
        (application as CitigenApp).onForegroundActivityResumed("MainActivity")
    }

    override fun onPause() {
        CrashLogger.markCleanPause(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val app = application as CitigenApp

        val requestedRoute = intent.getStringExtra("extra_nav_route")?.takeIf { it.isNotBlank() }
        if (requestedRoute != null) {
            intent.removeExtra("extra_nav_route")
            app.pendingNavRoute.value = requestedRoute
            return
        }

        val requestedAiBookId = intent.getStringExtra(com.citigen.reader.data.repository.CompanionTaskForegroundService.EXTRA_OPEN_AI_BOOK_ID)?.takeIf { it.isNotBlank() }
        if (requestedAiBookId != null) {
            intent.removeExtra(com.citigen.reader.data.repository.CompanionTaskForegroundService.EXTRA_OPEN_AI_BOOK_ID)
            lifecycleScope.launch {
                val book = app.libraryRepository.getBook(requestedAiBookId) ?: return@launch
                if (book.isEpub) {
                    startActivity(Intent(this@MainActivity, EpubReaderActivity::class.java).apply {
                        putExtra(EpubReaderActivity.EXTRA_PATH, book.filePath)
                        putExtra(EpubReaderActivity.EXTRA_OPEN_AI, true)
                    })
                } else {
                    app.openAiRequests.send(book.id to 0)
                }
            }
            return
        }

        // 1. Direct open from a download/export completion notification.
        val requestedBookId = intent.getStringExtra(EXTRA_OPEN_BOOK_ID)?.takeIf { it.isNotBlank() }
        if (requestedBookId != null) {
            intent.removeExtra(EXTRA_OPEN_BOOK_ID)
            lifecycleScope.launch {
                openImportedBook(app, requestedBookId)
            }
            return
        }

        if (handleArtShare(intent)) return

        val uris = try {
            extractUris(intent)
        } catch (error: Throwable) {
            app.reportExternalImportError(
                error.message ?: "Could not read the document shared by the other app.",
            )
            return
        }
        if (uris.isEmpty()) return

        // Clear consumed URI data so configuration changes never re-import the same intent.
        intent.data = null
        intent.clipData = null
        app.reportExternalImportError(null)

        lifecycleScope.launch {
            var openedDocument = false
            for (uri in uris) {
                val result = try {
                    app.libraryRepository.import(uri, intent.type)
                } catch (error: Throwable) {
                    app.reportExternalImportError(
                        error.message ?: "Could not import this document.",
                    )
                    continue
                }

                result.fold(
                    onSuccess = { book ->
                        if (!openedDocument) {
                            openedDocument = true
                            openImportedBook(app, book.id, knownEpubPath = book.filePath.takeIf { book.isEpub })
                        }
                    },
                    onFailure = { error ->
                        app.reportExternalImportError(
                            error.message ?: "Could not open this document.",
                        )
                    },
                )
            }
        }
    }

    private suspend fun openImportedBook(
        app: CitigenApp,
        bookId: String,
        knownEpubPath: String? = null,
    ) {
        val epubPath = knownEpubPath ?: app.libraryRepository.getBook(bookId)
            ?.takeIf { it.isEpub }
            ?.filePath
        if (epubPath != null) {
            startActivity(
                Intent(this@MainActivity, EpubReaderActivity::class.java).apply {
                    putExtra(EpubReaderActivity.EXTRA_PATH, epubPath)
                },
            )
        } else {
            // Suspending send guarantees cold-launch opens wait until ReaderApp starts collecting.
            app.openBookRequests.send(bookId)
        }
    }

    private fun handleArtShare(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_SEND) return false
        if (intent.type?.startsWith("text/") != true) return false
        if (IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) != null) {
            return false
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (sharedText.isBlank()) return false
        val url = Regex("""https?://\S+""").find(sharedText)?.value ?: return false
        val isArkivism = url.contains("arkivism", ignoreCase = true)
        val isDirectImage = Regex("""(?i).*\.(jpg|jpeg|png|webp|gif)(\?.*)?$""").matches(url)
        if (!isArkivism && !isDirectImage) return false

        artImportViewModel.onSharedTextReceived(sharedText)
        intent.action = null
        return true
    }

    private fun extractUris(intent: Intent): List<Uri> {
        val uris = LinkedHashSet<Uri>()
        intent.data?.let { addIfFileUri(uris, it) }

        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index)?.uri?.let { addIfFileUri(uris, it) }
            }
        }

        when (intent.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { addIfFileUri(uris, it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.forEach { uri -> uri?.let { addIfFileUri(uris, it) } }
            }
        }
        return uris.toList()
    }

    private fun addIfFileUri(target: MutableSet<Uri>, uri: Uri) {
        if (uri.scheme.equals("content", ignoreCase = true) ||
            uri.scheme.equals("file", ignoreCase = true)
        ) {
            target.add(uri)
        }
    }
}
