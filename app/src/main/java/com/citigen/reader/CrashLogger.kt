package com.citigen.reader

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Writes crash diagnostics to a user-accessible text file.
 *
 * Java/Kotlin exceptions are captured with a stack trace. Native crashes cannot
 * be caught in-process, so a running-session marker plus recent breadcrumbs are
 * used to produce an "abrupt restart" report on the next launch.
 */
object CrashLogger {
    private const val FILE_NAME = "citigen-crash.txt"
    const val DIAGNOSTICS_FILE = "citigen-diagnostics.txt"
    private const val SESSION_FILE = "citigen-session.txt"
    private const val BREADCRUMB_FILE = "citigen-breadcrumb.txt"
    private const val AI_ERROR_FILE = "citigen-ai-errors.txt"
    private const val AI_ERROR_HISTORY_FILE = "citigen-ai-error-history.txt"
    private const val MAX_AI_ERROR_HISTORY_CHARS = 30_000
    private const val TEXT_LAYER_DISABLED_FILE = "citigen-disable-text-layer.txt"
    private const val TEXT_LAYER_RESET_MARKER = "citigen-text-layer-reset-3.txt"
    private const val MAX_TOMBSTONE_CHARS = 12000
    private const val MAX_PROCESS_SUMMARY_BYTES = 500
    private const val LEGACY_AI_ERROR_HEADING = "Recent local AI / TinyModel errors"

    /** Unique per OS process, so activity resumes cannot look like a new session. */
    private val processToken = "${Process.myPid()}:${Instant.now()}"

    private val breadcrumbExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "citigen-breadcrumbs").apply { isDaemon = true }
    }

    internal fun runAsync(task: () -> Unit) {
        runCatching { breadcrumbExecutor.execute(task) }
    }

    private data class AiErrorEntry(
        val raw: String,
        val timestamp: String,
        val tag: String,
        val identity: String,
    )

    fun install(context: Context) {
        resetTextLayerOnce(context)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        detectAbruptRestart(context)
        markRunning(context)
        migrateLegacyCrashReport(context)
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val report = buildString {
                append("CITIGEN crash report\n")
                append(deviceHeader())
                append("Time: ").append(Instant.now()).append('\n')
                append("Thread: ").append(thread.name).append("\n\n")
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                append(sw.toString())
                append("\nLast actions before crash:\n")
                append(readBreadcrumbs(context).ifBlank { "(none)" })
                append('\n')
                append(readAiErrorSummary(context))
            }
            persist(context, report)
            if (previous != null) previous.uncaughtException(thread, throwable)
            else Runtime.getRuntime().exit(1)
        }
    }

    /**
     * Opens or updates the current session. Activity resumes in the same OS
     * process must not rewrite "Started" or reset the exit summary to
     * "session started", otherwise a foreground kill looks like a background
     * process that never opened a screen.
     */
    fun markRunning(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val session = File(dir, SESSION_FILE)
            val existing = if (session.isFile) session.readText() else ""
            val isActivity = context is Activity
            val source = if (isActivity) context.javaClass.simpleName else "application"
            val sameProcess = existing.contains("Process token: $processToken") &&
                !existing.contains("Ended:")
            val now = Instant.now()
            val text = if (sameProcess) {
                buildString {
                    existing.lineSequence()
                        .filterNot { line ->
                            line.startsWith("Last resumed:") ||
                                (isActivity && line.startsWith("First activity:"))
                        }
                        .forEach { line -> append(line).append('\n') }
                    if (isActivity && !existing.contains("First activity:")) {
                        append("First activity: ").append(source).append('\n')
                    }
                    append("Last resumed: ").append(now).append(" (").append(source).append(")\n")
                }
            } else {
                val identity = "${Build.VERSION.SDK_INT}:${deviceModel()}:${processToken}"
                buildString {
                    append("Started: ").append(now).append('\n')
                    append("Session id: ").append(identity.hashCode().toUInt().toString(16)).append('\n')
                    append("Process token: ").append(processToken).append('\n')
                    append("Started by: ").append(source).append('\n')
                    if (isActivity) append("First activity: ").append(source).append('\n')
                    append(deviceHeader())
                }
            }
            session.writeText(text)
            // A new process must not inherit breadcrumbs from an earlier run.
            if (!sameProcess) File(dir, BREADCRUMB_FILE).delete()
            setProcessStateSummary(
                context,
                if (isActivity) "$source resumed" else "process started",
            )
        }
    }

    /** Records a clean UI pause so a later MIUI cleanup is not called a crash. */
    fun markCleanPause(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val session = File(dir, SESSION_FILE)
            if (!session.isFile) return
            val text = session.readText()
            if (text.contains("Ended:")) return
            session.writeText(text + "Ended: " + Instant.now() + "\n")
            setProcessStateSummary(context, "activity paused cleanly")
        }
    }

    /** Keeps a short rolling trail so a native crash still has useful context. */
    fun note(context: Context, message: String) {
        val appContext = context.applicationContext
        val timestamp = Instant.now()
        runAsync {
            val stamped = "$timestamp [${sessionTag(appContext)}] $message"
            runCatching {
                val dir = appContext.getExternalFilesDir(null) ?: return@runCatching
                val file = File(dir, BREADCRUMB_FILE)
                val previous = if (file.exists()) {
                    file.readText().lineSequence().toList().takeLast(49).joinToString("\n", postfix = "\n")
                } else {
                    ""
                }
                file.writeText(previous + stamped + "\n")
            }
            setProcessStateSummary(appContext, message)
        }
    }

    /**
     * Persists AI failures separately from one-shot breadcrumbs. Model loading
     * errors often happen minutes before a crash (or without any crash at all),
     * so diagnostics and the next crash report must be able to recover them.
     */
    fun noteAiError(context: Context, source: String, error: Throwable) {
        // Include the cause chain (for example an HTTP 401 wrapped in an
        // IllegalStateException) so the report explains why, not just where.
        val details = buildString {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 4) {
                if (depth > 0) append("Caused by: ")
                append(current.javaClass.name).append(": ")
                    .append(current.message.orEmpty()).append('\n')
                current.stackTrace?.take(12)?.forEach { frame ->
                    append("    at ").append(frame).append('\n')
                }
                current = current.cause?.takeIf { cause -> cause !== current }
                depth++
            }
        }.trimEnd()
        val entry = buildString {
            append(Instant.now()).append(" [").append(sessionTag(context)).append("] ")
                .append(source).append('\n')
            append(details).append("\n\n")
        }
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val file = File(dir, AI_ERROR_FILE)
            val previous = if (file.isFile) file.readText() else ""
            // Cap by characters, not lines: an entry now contains a cause
            // chain, and a partial entry would corrupt the next parse.
            val combined = previous + entry
            val capped = if (combined.length > 16_000) {
                val tail = combined.takeLast(16_000)
                val nextEntry = tail.indexOf("\n\n")
                if (nextEntry >= 0) tail.substring(nextEntry + 2) else tail
            } else {
                combined
            }
            file.writeText(capped)
        }
        // Keep a separate, capped log so older failures can be reviewed without
        // presenting them as the error that belongs to the current crash/session.
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val history = File(dir, AI_ERROR_HISTORY_FILE)
            val combined = if (history.isFile) history.readText() + entry else entry
            history.writeText(combined.takeLast(MAX_AI_ERROR_HISTORY_CHARS))
        }
        note(context, "AI error in $source: ${error.message?.take(160).orEmpty()}")
    }

    fun readAiErrors(context: Context): String = readReport(context, AI_ERROR_FILE).orEmpty()

    fun readAiErrorHistory(context: Context): String =
        readReport(context, AI_ERROR_HISTORY_FILE).orEmpty()

    /** One-time migration of the old single error log into the new history log. */
    private fun ensureAiErrorHistory(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val history = File(dir, AI_ERROR_HISTORY_FILE)
            if (history.isFile) return
            val legacy = File(dir, AI_ERROR_FILE)
            if (legacy.isFile) {
                history.writeText(legacy.readText().takeLast(MAX_AI_ERROR_HISTORY_CHARS))
            }
        }
    }

    /** Current-session errors only; older occurrences are grouped in a history log. */
    fun readAiErrorSummary(context: Context): String {
        ensureAiErrorHistory(context)
        val session = sessionTag(context)
        val current = parseAiErrors(readAiErrors(context))
            .filter { session == "unknown" || it.tag == session }
            .takeLast(3)
        val history = parseAiErrors(readAiErrorHistory(context))
            .filterNot { it.tag == session }
        return buildString {
            append("=== LAST ERROR(S) ===\n")
            if (current.isEmpty()) {
                append("(none in this session)\n")
            } else {
                current.forEach { error -> append(error.raw.trimEnd()).append('\n') }
            }
            append('\n')
            append("=== ERROR HISTORY (older sessions/builds) ===\n")
            if (history.isEmpty()) {
                append("(none)\n")
            } else {
                summarizeAiHistory(history).forEach { line -> append(line).append('\n') }
            }
        }
    }

    private fun parseAiErrors(text: String): List<AiErrorEntry> {
        if (text.isBlank()) return emptyList()
        return text.trim()
            .split(Regex("\\n\\s*\\n"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { raw ->
                val lines = raw.lines()
                val header = lines.firstOrNull().orEmpty()
                val timestamp = header.substringBefore(' ')
                val tag = header.substringAfter('[', "").substringBefore(']')
                val source = header.substringAfter("] ", header)
                val detail = lines.getOrNull(1).orEmpty()
                if (timestamp.isBlank()) return@mapNotNull null
                AiErrorEntry(
                    raw = raw,
                    timestamp = timestamp,
                    tag = tag,
                    identity = "$source | $detail",
                )
            }
    }

    private fun summarizeAiHistory(entries: List<AiErrorEntry>): List<String> {
        val groups = LinkedHashMap<String, MutableList<AiErrorEntry>>()
        entries.forEach { entry ->
            groups.getOrPut(entry.identity) { mutableListOf() }.add(entry)
        }
        return groups.values.map { group ->
            val last = group.last()
            "- ${last.identity.take(220)} (x${group.size}; last ${last.timestamp} [${last.tag}])"
        }.takeLast(24)
    }

    fun clearAiErrors(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            File(dir, AI_ERROR_FILE).delete()
            File(dir, AI_ERROR_HISTORY_FILE).delete()
        }
    }

    fun readLastCrash(context: Context): String? {
        migrateLegacyCrashReport(context)
        val report = readReport(context, FILE_NAME) ?: return null
        // Older builds wrote an "abrupt exit" report when the system killed the
        // process for an APK install/update. Hide and delete those false alarms
        // instead of showing a crash dialog on every launch after an install.
        if (isExpectedExitReport(report)) {
            runCatching { File(context.getExternalFilesDir(null), FILE_NAME).delete() }
            return null
        }
        return report
    }

    /** Replaces the old "Recent local AI errors" dump with current + history sections. */
    private fun migrateLegacyCrashReport(context: Context) {
        val report = readReport(context, FILE_NAME) ?: return
        if (!report.contains(LEGACY_AI_ERROR_HEADING, ignoreCase = true)) return
        val kept = report.substringBefore(LEGACY_AI_ERROR_HEADING).trimEnd()
        val migrated = buildString {
            append(kept).append("\n\n")
            append("Legacy report migrated: only current-session errors are shown first;\n")
            append("older occurrences are grouped in the history log.\n\n")
            append(readAiErrorSummary(context))
        }
        persist(context, migrated)
    }

    fun readReport(context: Context, fileName: String): String? = runCatching {
        File(context.getExternalFilesDir(null), fileName)
            .takeIf(File::exists)?.readText()
    }.getOrNull()

    fun writeReport(context: Context, fileName: String, report: String) {
        runCatching { writeToAppFiles(context, fileName, report) }
        runCatching { writeToDownloads(context, fileName, report) }
    }

    fun textLayerDisabled(context: Context): Boolean = runCatching {
        val dir = context.getExternalFilesDir(null) ?: return false
        File(dir, TEXT_LAYER_DISABLED_FILE).exists()
    }.getOrDefault(false)

    fun disableTextLayer(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            File(dir, TEXT_LAYER_DISABLED_FILE).writeText(
                "Disabled after a native crash in the PDFium text-layer path.\n${Instant.now()}\n",
            )
        }
    }

    fun enableTextLayer(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            File(dir, TEXT_LAYER_DISABLED_FILE).delete()
        }
    }

    /** Clears the old crash safety flag once after the native fixes shipped. */
    private fun resetTextLayerOnce(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            val marker = File(dir, TEXT_LAYER_RESET_MARKER)
            if (marker.exists()) return
            File(dir, TEXT_LAYER_DISABLED_FILE).delete()
            marker.writeText("PDF text layer re-enabled on ${Instant.now()}\n")
        }
    }

    fun clear(context: Context) {
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: return
            File(dir, FILE_NAME).delete()
            File(dir, BREADCRUMB_FILE).delete()
        }
    }

    private fun detectAbruptRestart(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: return
        val session = File(dir, SESSION_FILE)
        if (!session.exists()) return

        // A Java crash report written after the session marker is more useful;
        // do not overwrite it with a generic abrupt-restart report.
        val sessionModified = session.lastModified()
        val crashModified = File(dir, FILE_NAME).takeIf(File::exists)?.lastModified() ?: 0L
        if (crashModified > sessionModified) return

        val sessionText = runCatching { session.readText() }.getOrDefault("(unreadable)")
        // A clean onPause means the user left the app normally. A later MIUI
        // cleanup is not an abrupt app crash and must not generate a report.
        if (sessionText.contains("Ended:")) {
            runCatching { session.delete() }
            return
        }
        val tag = sessionTag(context)
        val breadcrumbs = readBreadcrumbs(context, tag)
        val hasUi = sessionText.contains("First activity:")
        val onlyCreated = breadcrumbs.lineSequence().filter { it.isNotBlank() }.all { it.contains("App process created") }
        if (!hasUi && onlyCreated) {
            runCatching { session.delete() }
            runCatching { File(dir, BREADCRUMB_FILE).delete() }
            return
        }
        val exitRecord = latestExitRecord(context, sessionModified)
        // An APK install/update or permission change kills the old process with
        // REASON_PACKAGE_UPDATED / REASON_PACKAGE_STATE_CHANGE (or an
        // "installPackageLI" description). That is not an app crash and must not
        // raise the "previous crash" dialog on every launch after an install.
        if (exitRecord != null && isExpectedExit(exitRecord)) {
            runCatching { session.delete() }
            runCatching { File(dir, BREADCRUMB_FILE).delete() }
            val staleReport = File(dir, FILE_NAME)
            if (staleReport.isFile &&
                runCatching { isExpectedExitReport(staleReport.readText()) }.getOrDefault(false)
            ) {
                runCatching { staleReport.delete() }
            }
            return
        }
        val exitInfo = exitInfoText(exitRecord)
        val report = buildString {
            append("CITIGEN abrupt process exit report\n")
            append("Android exit diagnostics identify the real reason; older builds guessed PDFium.\n")
            append("A 'SwipeUpClean' description means Xiaomi cleared the cached app from Recents,\n")
            append("not an in-app crash. Only this session's errors are shown first; older\n")
            append("occurrences are grouped in the history log below.\n\n")
            append(deviceHeader())
            append("Detected: ").append(Instant.now()).append('\n')
            append("Previous session:\n").append(sessionText).append('\n')
            append(exitInfo)
            append("Last actions in this session before exit:\n")
            append(breadcrumbs.ifBlank { "(none captured)" })
            append('\n')
            append(readAiErrorSummary(context))
        }
        persist(context, report)
        runCatching { File(dir, BREADCRUMB_FILE).delete() }
    }

    fun readBreadcrumbs(context: Context, onlySession: Boolean = false): String = runCatching {
        val dir = context.getExternalFilesDir(null) ?: return ""
        val file = File(dir, BREADCRUMB_FILE).takeIf(File::exists) ?: return ""
        val lines = file.readText().lineSequence().filter { it.isNotBlank() }.toList()
        if (!onlySession) return lines.joinToString("\n", postfix = "\n")
        val tag = sessionTag(context)
        if (tag == "unknown") return ""
        val current = lines.filter { it.contains("[$tag]") }
        (current.ifEmpty { lines.takeLast(8) }).joinToString("\n", postfix = "\n")
    }.getOrDefault("")

    private fun readBreadcrumbs(context: Context, tag: String): String = runCatching {
        val dir = context.getExternalFilesDir(null) ?: return ""
        val file = File(dir, BREADCRUMB_FILE).takeIf(File::exists) ?: return ""
        file.readText().lineSequence().filter { it.contains("[$tag]") }
            .joinToString("\n", postfix = "\n")
    }.getOrDefault("")

    private fun sessionTag(context: Context): String = runCatching {
        val dir = context.getExternalFilesDir(null) ?: return "unknown"
        val text = File(dir, SESSION_FILE).takeIf(File::exists)?.readText().orEmpty()
        text.lineSequence().firstOrNull { it.startsWith("Session id:") }
            ?.removePrefix("Session id:")?.trim()
            ?: text.lineSequence().firstOrNull { it.startsWith("Started:") }
                ?.removePrefix("Started:")?.trim()?.take(19)
            ?: "unknown"
    }.getOrDefault("unknown")

    private fun setProcessStateSummary(context: Context, message: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val bytes = message.toByteArray().take(MAX_PROCESS_SUMMARY_BYTES).toByteArray()
            manager?.setProcessStateSummary(bytes)
        }
    }

    /**
     * Exit reasons that mean Android replaced or stopped the process rather than
     * the app crashing. API 34 reports a normal APK update as
     * REASON_PACKAGE_UPDATED (previously surfaced as "Unknown (16)").
     *
     * Literal values keep this object safe to load before API 30, where
     * ApplicationExitInfo does not exist.
     */
    private val expectedExitReasonCodes = setOf(
        8,  // REASON_PERMISSION_CHANGE
        11, // REASON_USER_STOPPED
        15, // REASON_PACKAGE_STATE_CHANGE (API 33)
        16, // REASON_PACKAGE_UPDATED (API 34)
    )

    private fun isExpectedExit(record: ApplicationExitInfo): Boolean {
        if (record.reason in expectedExitReasonCodes) return true
        val description = runCatching { record.description }.getOrNull().orEmpty()
            .lowercase(Locale.ROOT)
        return description.contains("installpackageli") ||
            description.contains("due to install") ||
            description.contains("package updated") ||
            description.contains("package state change") ||
            description.contains("screenoffcpucheckkill") ||
            description.contains("swipeupclean")
    }

    /** True when a stored abrupt-exit report only describes an install/update. */
    private fun isExpectedExitReport(report: String): Boolean {
        if (!report.startsWith("CITIGEN abrupt process exit report")) return false
        val code = Regex("""Exit reason:.*\((\d+)\)""")
            .find(report)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (code != null && code in expectedExitReasonCodes) return true
        val lower = report.lowercase(Locale.ROOT)
        return lower.contains("installpackageli") || lower.contains("due to install") || lower.contains("screenoffcpucheckkill") || lower.contains("swipeupclean")
    }

    private fun latestExitRecord(
        context: Context,
        sessionModified: Long,
    ): ApplicationExitInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return null
        val records = runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 12)
        }.getOrDefault(emptyList())
        if (records.isEmpty()) return null
        // Prefer the exit belonging to this session. The marker can be rewritten
        // on activity resume, so also accept a process that started before it.
        return records.firstOrNull { info ->
            info.timestamp >= sessionModified - 10_000L
        } ?: records.first()
    }

    private fun exitInfoText(record: ApplicationExitInfo?): String = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R ->
            "Android process exit info: unavailable before API 30\n"
        record != null -> formatExitInfo(record)
        else -> "Android process exit info: no history available\n"
    }

    private fun formatExitInfo(record: ApplicationExitInfo): String {
        val summary = runCatching { record.processStateSummary?.let(::String) }.getOrNull().orEmpty()
        val description = runCatching { record.description }.getOrNull().orEmpty()
        val trace = runCatching { readTrace(record.traceInputStream) }.getOrNull().orEmpty()
        return buildString {
            append("=== ANDROID PROCESS EXIT INFO ===\n")
            append("Exit reason: ").append(exitReason(record.reason)).append(" (")
                .append(record.reason).append(")\n")
            append("Process: ").append(record.processName.orEmpty()).append(" pid=")
                .append(record.pid).append('\n')
            append("Exit time: ").append(Instant.ofEpochMilli(record.timestamp)).append('\n')
            append("Importance: ").append(record.importance).append('\n')
            append("PSS: ").append(record.pss / 1024).append(" KiB; RSS: ")
                .append(record.rss / 1024).append(" KiB\n")
            if (summary.isNotBlank()) append("Last process state: ").append(summary).append('\n')
            if (description.isNotBlank()) append("Description: ").append(description).append('\n')
            append(exitInterpretation(record.reason, description, summary))
            append("Native heap at install: ")
                .append(Debug.getNativeHeapAllocatedSize() / 1024).append(" KiB\n")
            append("Native tombstone / trace (may be empty):\n")
            append(trace.ifBlank { "(none exposed to this app)" })
            append('\n')
        }
    }

    private fun exitInterpretation(reason: Int, description: String, summary: String): String {
        val lower = description.lowercase(Locale.ROOT)
        return when {
            reason == ApplicationExitInfo.REASON_PACKAGE_UPDATED ||
                reason == ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE ||
                lower.contains("installpackageli") ||
                lower.contains("due to install") -> {
                "Interpretation: Android stopped this process because the app package was\n" +
                    "installed, updated or replaced. This is a normal install/update restart,\n" +
                    "not an in-app crash.\n"
            }
            lower.contains("swipeupclean") || lower.contains("swipe up clean") -> {
                "Interpretation: Xiaomi/MIUI cleaned this background process through Swipe-up Clean.\n" +
                    "Importance 400 and zero PSS/RSS confirm it was already backgrounded. This is a\n" +
                    "routine cleanup, not a crash; PDFium, Compose and TinyModel are not implicated.\n"
            }
            reason == ApplicationExitInfo.REASON_OTHER && summary.contains("session started") -> {
                "Interpretation: Android ended a process that had only just started and had no\n" +
                    "captured actions. Treat it as an external/system cleanup unless a native\n" +
                    "tombstone or Java stack trace appears above.\n"
            }
            else -> ""
        }
    }

    private fun exitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory kill"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "User requested"
        ApplicationExitInfo.REASON_USER_STOPPED -> "User stopped"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "Dependency died"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Initialization failure"
        ApplicationExitInfo.REASON_FREEZER -> "Frozen by system"
        ApplicationExitInfo.REASON_SIGNALED -> "Signaled"
        ApplicationExitInfo.REASON_OTHER -> "Other"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "Package state change"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "Package updated"
        else -> "Unknown"
    }

    private fun readTrace(input: InputStream?): String {
        if (input == null) return ""
        return BufferedReader(InputStreamReader(input)).useLines { lines ->
            val text = StringBuilder()
            lines.forEach { line ->
                if (text.length >= MAX_TOMBSTONE_CHARS) return@forEach
                text.append(line).append('\n')
            }
            text.toString()
        }
    }

    private fun deviceHeader(): String = buildString {
        append("Device: ").append(Build.MANUFACTURER).append(' ')
            .append(Build.MODEL).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
    }

    private fun deviceModel(): String = "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun persist(context: Context, report: String) = writeReport(context, FILE_NAME, report)

    private fun writeToAppFiles(context: Context, fileName: String, report: String) {
        val dir = context.getExternalFilesDir(null) ?: return
        File(dir, fileName).writeText(report)
    }

    private fun writeToDownloads(context: Context, fileName: String, report: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return
            context.contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray()) }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            File(dir, fileName).writeText(report)
        }
    }
}

/**
 * Breadcrumb with the current native heap and system free RAM.
 *
 * ApplicationExitInfo records memory only after the kernel reclaimed the
 * process, so an lmkd kill shows tiny numbers. Logging this right before heavy
 * work (artwork decode, activity resume) tells us whether the device was
 * already short on RAM or a decoder spiked.
 */
fun recordMemoryBreadcrumb(context: Context, stage: String) {
    val appContext = context.applicationContext
    CrashLogger.runAsync {
        runCatching {
            val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
            val activityManager =
                appContext.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val info = android.app.ActivityManager.MemoryInfo().also {
                activityManager.getMemoryInfo(it)
            }
            val availMb = info.availMem / (1024 * 1024)
            CrashLogger.note(appContext, "$stage (native=${nativeMb}MB, sysFree=${availMb}MB)")
        }
    }
}
