package com.citigen.reader

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import com.citigen.reader.data.repository.AiModelCatalog
import com.citigen.reader.data.repository.ReaderSettings
import com.citigen.reader.data.repository.TinyModelEngine
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Builds a self-contained report that explains what the app is doing and which
 * native components are involved. It is intentionally verbose: native crashes
 * have no Java stack trace, so surrounding state is the next best evidence.
 */
object DiagnosticsReport {
    suspend fun build(context: Context): String {
        val app = CitigenApp.instanceOrNull()
        val breadcrumbs = CrashLogger.readBreadcrumbs(context)
        val crash = CrashLogger.readLastCrash(context)
        val books = runCatching { app?.libraryRepository?.allBooks().orEmpty() }.getOrDefault(emptyList())
        val settings = runCatching { app?.settingsRepository?.settings?.first() }.getOrNull()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memory = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
        val packageInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()

        val mappedLibraries = runCatching {
            File("/proc/self/maps").readLines()
                .filter { line ->
                    listOf("libpdfium", "libpdfium_jni", "libc++_shared", "tesseract", "leptonica")
                        .any { it in line }
                }
                .map { it.substringAfterLast('/').trim() }
                .distinct()
                .sorted()
        }.getOrDefault(emptyList())

        val threads = Thread.getAllStackTraces().map { (thread, stack) ->
            buildString {
                append(thread.name).append(" [state=").append(thread.state)
                    .append(", priority=").append(thread.priority)
                    .append(", daemon=").append(thread.isDaemon).append("]\n")
                stack.take(4).forEach { frame -> append("    ").append(frame).append('\n') }
            }
        }.sorted()

        val report = buildString {
            append("CITIGEN full diagnostics\n")
            append("API keys are redacted in this report.\n")
            append("Generated: ").append(Instant.now()).append('\n')
            append("Package: ").append(context.packageName).append('\n')
            append("Version: ").append(packageInfo?.versionName ?: "unknown").append('\n')
            append("Device: ").append(Build.MANUFACTURER).append(' ')
                .append(Build.MODEL).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("ABIs: ").append(Build.SUPPORTED_ABIS.joinToString()).append('\n')
            append('\n')

            append("=== MEMORY ===\n")
            append("Native heap allocated: ").append(Debug.getNativeHeapAllocatedSize() / 1024).append(" KiB\n")
            append("Native heap free: ").append(Debug.getNativeHeapFreeSize() / 1024).append(" KiB\n")
            append("System avail: ").append(memory.availMem / (1024 * 1024)).append(" MiB\n")
            append("System total: ").append(memory.totalMem / (1024 * 1024)).append(" MiB\n")
            append("Low memory: ").append(memory.lowMemory).append('\n')
            append('\n')

            append("=== NATIVE LIBRARIES MAPPED IN THIS PROCESS ===\n")
            if (mappedLibraries.isEmpty()) append("(none detected)\n")
            else mappedLibraries.forEach { append(it).append('\n') }
            append("Text-layer safety disabled: ").append(CrashLogger.textLayerDisabled(context)).append('\n')
            append('\n')

            append("=== LAST READER STATE ===\n")
            append(app?.lastReaderDiagnostics ?: "Application instance unavailable").append('\n')
            append('\n')

            append("=== LIBRARY (first 25 books) ===\n")
            append("Book count: ").append(books.size).append('\n')
            books.take(25).forEach { book ->
                append("- ").append(book.title).append(" | ").append(book.format)
                    .append(" | pages=").append(book.pageCount)
                    .append(" | ").append(book.filePath).append('\n')
            }
            append('\n')

            append("=== SETTINGS (API keys redacted) ===\n")
            append(redactSettings(settings)?.toString() ?: "unavailable").append('\n')
            append('\n')

            append("=== LOCAL AI / TINYMODELS ===\n")
            val ai = settings?.ai
            append("Provider: ").append(ai?.provider?.name ?: "unavailable")
                .append("; enabled=").append(ai?.enabled ?: false)
                .append("; localModelPath=").append(ai?.localModelPath.orEmpty()).append('\n')
            append("Engine: ").append(TinyModelEngine.describe()).append('\n')
            val modelsDir = File(context.filesDir, "ai_models/installed")
            AiModelCatalog.entries.forEach { entry ->
                val installed = File(modelsDir, entry.fileName)
                val partial = File(installed.absolutePath + ".part")
                val legacy = File(installed.absolutePath + ".tmp")
                append("- ").append(entry.label).append(" [").append(entry.id).append("]\n")
                append("    expected=").append(entry.sizeBytes)
                    .append("; installed=").append(if (installed.isFile) installed.length() else "missing")
                    .append("; partial=").append(if (partial.isFile) partial.length() else "none")
                    .append("; legacyPartial=").append(if (legacy.isFile) legacy.length() else "none")
                    .append('\n')
                append("    url=").append(entry.downloadUrl).append('\n')
            }
            append('\n')
            append("=== TRANSLATION / SUMMARY PROVIDERS (secrets never printed) ===\n")
            val translation = settings?.translation
            append("Module: ").append(translation?.module?.name ?: "unavailable").append('\n')
            append("Summary provider: ")
                .append(settings?.ai?.summaryProvider?.name ?: "follows AI provider")
                .append("; AI provider=").append(settings?.ai?.provider?.name ?: "unavailable")
                .append('\n')
            append("Groq key: ").append(present(translation?.groqKey))
                .append("; model=").append(translation?.groqModel.orEmpty()).append('\n')
            append("Gemini key: ").append(present(translation?.geminiKey))
                .append("; model=").append(translation?.geminiModel.orEmpty()).append('\n')
            append("Cloudflare account ID: ").append(present(translation?.cloudflareAccountId))
                .append("; 32-hex=")
                .append(com.citigen.reader.data.translation.CloudflareCredentials.isValid(
                    translation?.cloudflareAccountId.orEmpty(),
                ))
                .append('\n')
            append("Cloudflare token: ").append(present(translation?.cloudflareToken))
                .append("; model=").append(translation?.cloudflareModel.orEmpty()).append('\n')
            append("AI key: ").append(present(settings?.ai?.apiKey))
                .append("; per-provider keys stored=")
                .append(settings?.ai?.providerKeys?.count { it.value.isNotBlank() } ?: 0)
                .append('\n')
            append(CrashLogger.readAiErrorSummary(context)).append('\n')
            append('\n')
            append("=== FULL ERROR LOG (with causes and stack frames) ===\n")
            append(
                CrashLogger.readAiErrorHistory(context)
                    .ifBlank { "(none recorded)" },
            ).append('\n')
            append('\n')

            append("=== RECENT BREADCRUMBS ===\n")
            append(breadcrumbs.ifBlank { "(none)" }).append('\n')
            append('\n')

            append("=== LAST CRASH REPORT ===\n")
            append(crash?.take(8000) ?: "(none)").append('\n')
            append('\n')

            append("=== THREADS (top 4 frames each) ===\n")
            threads.take(60).forEach { append(it).append('\n') }
            append('\n')

            append("=== LOGCAT TAIL (errors only, may be denied) ===\n")
            append(readLogcat())
            append('\n')

            append(architectureAnalysis())
            append('\n')
            append(likelyCause(breadcrumbs, crash))
        }

        CrashLogger.writeReport(context, CrashLogger.DIAGNOSTICS_FILE, report)
        return report
    }

    private fun readLogcat(): String = runCatching {
        val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "150", "*:E"))
        val output = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
            reader.readLines().joinToString("\n")
        }
        if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
        output.ifBlank { "(logcat returned no lines)" }
    }.getOrDefault("(logcat unavailable to a normal app)")

    private fun architectureAnalysis(): String = """
        === HOW THIS APP WORKS ===
        EPUB: Opened by EpubReaderActivity using the official Readium Kotlin Toolkit
        3.0.0 and its WebView navigator. Kite EPUB was removed. Tap to turn pages,
        pinch to zoom, text selection, and a separate page-curl Compose view are
        handled inside that activity. Its left radial menu keeps Prev/Next/A-/A+/
        Theme/Curl-Text only.

        PDF and DjVu: Both use one Compose ReaderScreen. Continuous PDF delegates
        paging, pinch zoom and double-tap zoom to Ahmer PDFView 2.0.1, which is
        backed by native AhmerPdfium 1.9.2 (PDFium). If PDFView cannot open a file,
        the older KitePDF renderer is used as a fallback. Curl mode always uses
        the Compose PdfPageView renderer.

        Overlay: PdfViewerOverlay paints OCR boxes, search highlights and word
        selection on top of PDFView by drawing into PDFView.onDrawAll. Word boxes
        are normalised 0..1 page coordinates. For scanned pages it reads OCR
        sidecars. For text PDFs it asks PDFium for a text page and character boxes.
        Check ApplicationExitInfo before attributing any exit to this path; a
        mapped libpdfium.so by itself is not evidence of a crash.

        OCR: Tesseract with eng+ron fallback; results are cached as sidecars and
        exported to DOCX and TXT copies in the library.

        Extras: AI chat with device speech-to-text mic (RECORD_AUDIO + speech
        queries), settings/themes, bookmarks, Romanian localization, SAF import
        and Open-with/share intents.

        Crash reporting: a Java uncaught-exception handler writes Java crashes.
        For native deaths and system kills, Android ApplicationExitInfo is read on
        the next launch and records the actual reason (native crash, low memory,
        ANR, and so on), a short process-state summary set at each breadcrumb, and
        any tombstone the system exposes. Session-tagged breadcrumbs prevent an
        old action from being blamed for a new restart. This Settings screen reads
        those files directly, so no external Files app is needed.
    """.trimIndent()

    private fun redact(value: String): String =
        if (value.isBlank()) "" else "*".repeat(value.length.coerceAtMost(32))

    /** "set (len=…)" or "missing", without ever printing the value. */
    private fun present(value: String?): String =
        if (value.isNullOrBlank()) "missing" else "set (length=${value.length})"

    /**
     * The report promises that API keys are redacted, so every secret field
     * must go through [redact] — including per-provider AI keys and tokens.
     */
    private fun redactSettings(settings: ReaderSettings?): ReaderSettings? = settings?.copy(
        ai = settings.ai.copy(
            apiKey = redact(settings.ai.apiKey),
            externalSummaryApiKey = redact(settings.ai.externalSummaryApiKey),
            providerKeys = settings.ai.providerKeys.mapValues { (_, key) -> redact(key) },
        ),
        translation = settings.translation.copy(
            geminiKey = redact(settings.translation.geminiKey),
            groqKey = redact(settings.translation.groqKey),
            cloudflareToken = redact(settings.translation.cloudflareToken),
        ),
        scientific = settings.scientific.copy(
            openAlexApiKey = redact(settings.scientific.openAlexApiKey),
            europeanaApiKey = redact(settings.scientific.europeanaApiKey),
            semanticScholarApiKey = redact(settings.scientific.semanticScholarApiKey),
            coreApiKey = redact(settings.scientific.coreApiKey),
            dplaApiKey = redact(settings.scientific.dplaApiKey),
            googleBooksApiKey = redact(settings.scientific.googleBooksApiKey),
            nasaAdsToken = redact(settings.scientific.nasaAdsToken),
            troveApiKey = redact(settings.scientific.troveApiKey),
            scopusApiKey = redact(settings.scientific.scopusApiKey),
            lensApiToken = redact(settings.scientific.lensApiToken),
            webSearchApiKey = redact(settings.scientific.webSearchApiKey),
            crawl4aiApiToken = redact(settings.scientific.crawl4aiApiToken),
        ),
        art = settings.art.copy(
            rijksmuseumApiKey = redact(settings.art.rijksmuseumApiKey),
            smithsonianApiKey = redact(settings.art.smithsonianApiKey),
        ),
    )

    private fun likelyCause(breadcrumbs: String, crash: String?): String = buildString {
        append("=== LIKELY CAUSE BASED ON THIS REPORT ===\n")
        when {
            crash?.contains("SwipeUpClean", ignoreCase = true) == true -> {
                append("Xiaomi cleaned the background app from Recents with Swipe-up Clean. This is\n")
                append("normal MIUI process cleanup, not a crash. Importance 400 and zero PSS/RSS\n")
                append("agree; the process-state summary now names the last UI action. Do not blame PDFium,\n")
                append("Compose or TinyModel for this exit.\n")
                append("Only current-session AI errors are listed first; older ones are in the history log.\n")
            }
            crash?.contains("Exit reason: Package updated", ignoreCase = true) == true ||
                crash?.contains("Exit reason: Package state change", ignoreCase = true) == true ||
                crash?.contains("installPackageLI", ignoreCase = true) == true -> {
                append("Android stopped the old process because the app package was installed or\n")
                append("updated. This is a normal install/update restart, not an in-app crash.\n")
                append("No reader, PDFium, Compose or AI code is implicated.\n")
            }
            crash?.contains("Exit reason: Native crash", ignoreCase = true) == true -> {
                append("Android reports a native crash. The tombstone and 'Last process state'\n")
                append("lines above are decisive; match the faulting library to the final action.\n")
                append("Do not blame PDFium just because the reader was previously opened.\n")
            }
            crash?.contains("Exit reason: Low memory kill", ignoreCase = true) == true -> {
                append("Android killed the process for memory. Reduce large reader snapshots and\n")
                append("background readers; the latest breadcrumb and PSS/RSS values identify the\n")
                append("operation that was active when memory ran out.\n")
            }
            crash?.contains("Exit reason: ANR", ignoreCase = true) == true -> {
                append("The app stopped responding. The final breadcrumb shows the blocked work;\n")
                append("native PDF/WebView code can also block the main thread.\n")
            }
            breadcrumbs.contains("Reading PDF text layer", ignoreCase = true) ||
                breadcrumbs.contains("Text page", ignoreCase = true) -> {
                append("The last action was PDFium text-layer extraction. This is a native\n")
                append("crash inside AhmerPdfium, not a Compose/Java exception. If it repeats,\n")
                append("keep text-layer extraction disabled; OCR sidecar selection and search\n")
                append("overlays still work.\n")
            }
            breadcrumbs.contains("EPUB PageCurl", ignoreCase = true) ||
                breadcrumbs.contains("EPUB PixelCopy", ignoreCase = true) -> {
                append("The final action was the EPUB PageCurl snapshot path. Readium's WebView\n")
                append("and PixelCopy both use native graphics memory; check the reported exit\n")
                append("reason before assuming PDFium is involved.\n")
            }
            breadcrumbs.contains("PDFView loaded", ignoreCase = true) -> {
                append("PDFView loaded the document, then died before text extraction. This\n")
                append("points to native rendering/page-cache state rather than document import.\n")
            }
            crash?.contains("Exception", ignoreCase = true) == true -> {
                append("A Java/Kotlin exception stack trace is present above; that is the\n")
                append("primary cause and should be fixed directly.\n")
            }
            else -> {
                append("No decisive breadcrumb was captured by this build. Reproduce once with\n")
                append("the updated diagnostics; ApplicationExitInfo should now name the reason.\n")
            }
        }
    }
}
