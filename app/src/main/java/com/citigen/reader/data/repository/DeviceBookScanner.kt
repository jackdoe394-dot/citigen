package com.citigen.reader.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.citigen.reader.data.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.FileInputStream
import java.util.ArrayDeque

/** Live counters shown while the device-wide scan is running. */
data class DeviceScanProgress(
    val scanned: Int = 0,
    val found: Int = 0,
    val imported: Int = 0,
    val duplicates: Int = 0,
    val failed: Int = 0,
)

data class DeviceScanResult(
    val scanned: Int = 0,
    val found: Int = 0,
    val imported: Int = 0,
    val duplicates: Int = 0,
    val failed: Int = 0,
)

/**
 * User-initiated search of shared-storage locations with fast, low-RAM deduplication.
 * Uses local file size, normalized filename/title stems, and a 4 KB header comparison
 * on exact size collisions so books previously imported via content:// (Telegram, Share,
 * OpenDocument) are never re-imported as duplicates.
 */
class DeviceBookScanner(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
) {
    fun hasAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        @Suppress("DEPRECATION")
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun scan(
        onProgress: suspend (DeviceScanProgress) -> Unit,
    ): DeviceScanResult = withContext(Dispatchers.IO) {
        val existingBooks = libraryRepository.allBooks()
        val existingSourceUris = HashSet<String>(existingBooks.size * 2)
        val existingFilePaths = HashSet<String>(existingBooks.size * 2)
        val existingStems = HashSet<FormatSizeStem>(existingBooks.size * 2)
        val existingFilesByFormatSize = HashMap<FormatSizeKey, MutableList<File>>(existingBooks.size)

        for (book in existingBooks) {
            currentCoroutineContext().ensureActive()
            book.sourceUri?.let { uriStr ->
                existingSourceUris.add(uriStr)
                runCatching { Uri.parse(uriStr) }.getOrNull()
                    ?.takeIf { it.scheme.equals("file", ignoreCase = true) }
                    ?.path
                    ?.let { path -> runCatching { File(path).canonicalPath }.getOrNull() }
                    ?.let { existingFilePaths.add(it) }
            }

            val localFile = File(book.filePath)
            if (localFile.isFile) {
                runCatching { localFile.canonicalPath }.getOrNull()?.let { existingFilePaths.add(it) }
                val size = localFile.length()
                if (size > 0L) {
                    val key = FormatSizeKey(book.format, size)
                    existingFilesByFormatSize.getOrPut(key) { ArrayList(1) }.add(localFile)

                    val titleStem = normalizeStem(book.title)
                    if (titleStem.isNotEmpty()) {
                        existingStems.add(FormatSizeStem(book.format, size, titleStem))
                    }
                    val fileStem = normalizeStem(localFile.nameWithoutExtension)
                    if (fileStem.isNotEmpty()) {
                        existingStems.add(FormatSizeStem(book.format, size, fileStem))
                    }
                }
            }
        }

        var progress = DeviceScanProgress()
        var lastEmitMs = 0L
        suspend fun emitThrottled(force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            if (force || now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                lastEmitMs = now
                onProgress(progress)
            }
        }

        val pending = ArrayDeque<Pair<File, Int>>()
        scanRoots().forEach { pending.addLast(it to 0) }

        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (directory, depth) = pending.removeLast()
            val entries = runCatching { directory.listFiles() }.getOrNull() ?: continue

            for (file in entries) {
                currentCoroutineContext().ensureActive()
                progress = progress.copy(scanned = progress.scanned + 1)
                if (progress.scanned % 64 == 0) yield()

                if (file.name.startsWith(".")) continue
                if (file.isDirectory) {
                    if (depth < MAX_DEPTH && !isSkippedDirectory(file.name)) {
                        pending.addLast(file to depth + 1)
                    }
                    continue
                }

                val format = BookFormat.fromFileName(file.name)
                if (!file.isFile || format == BookFormat.UNKNOWN) {
                    emitThrottled()
                    continue
                }

                progress = progress.copy(found = progress.found + 1)
                val uri = Uri.fromFile(file)
                val uriStr = uri.toString()
                val canonicalPath = runCatching { file.canonicalPath }.getOrNull().orEmpty()
                val size = file.length()
                val stem = normalizeStem(file.nameWithoutExtension)
                val sizeKey = FormatSizeKey(format, size)

                val alreadyAdded = existingSourceUris.contains(uriStr) ||
                    (canonicalPath.isNotBlank() && existingFilePaths.contains(canonicalPath)) ||
                    (size > 0L && stem.isNotEmpty() && existingStems.contains(FormatSizeStem(format, size, stem))) ||
                    (size > 0L && matchesExistingHeader(file, existingFilesByFormatSize[sizeKey]))

                if (alreadyAdded) {
                    progress = progress.copy(duplicates = progress.duplicates + 1)
                    emitThrottled()
                    continue
                }

                val importResult = libraryRepository.import(uri)
                val importedBook = importResult.getOrNull()
                if (importedBook != null) {
                    progress = progress.copy(imported = progress.imported + 1)
                    existingSourceUris.add(uriStr)
                    if (canonicalPath.isNotBlank()) existingFilePaths.add(canonicalPath)
                    if (size > 0L) {
                        if (stem.isNotEmpty()) existingStems.add(FormatSizeStem(format, size, stem))
                        val storedFile = File(importedBook.filePath)
                        if (storedFile.isFile) {
                            existingFilesByFormatSize.getOrPut(sizeKey) { ArrayList(1) }.add(storedFile)
                        }
                    }
                } else {
                    progress = progress.copy(failed = progress.failed + 1)
                }
                emitThrottled(force = true)
                // Brief breather after each actual import keeps UI and audio smooth while scanning in background.
                delay(25)
            }
            emitThrottled()
        }

        emitThrottled(force = true)
        DeviceScanResult(
            scanned = progress.scanned,
            found = progress.found,
            imported = progress.imported,
            duplicates = progress.duplicates,
            failed = progress.failed,
        )
    }

    /**
     * Compares only the first 4 KB when a candidate file has the exact same BookFormat
     * and exact same byte size as an existing library book (handles EPUB/PDF files whose
     * internal title differs from their filename on disk).
     */
    private fun matchesExistingHeader(candidate: File, existingMatches: List<File>?): Boolean {
        if (existingMatches.isNullOrEmpty()) return false
        val candidateHeader = readHeaderBytes(candidate) ?: return false
        return existingMatches.any { existing ->
            val existingHeader = readHeaderBytes(existing)
            existingHeader != null && candidateHeader.contentEquals(existingHeader)
        }
    }

    private fun readHeaderBytes(file: File): ByteArray? = runCatching {
        val buf = ByteArray(HEADER_SAMPLE_BYTES)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < buf.size) {
                val read = input.read(buf, offset, buf.size - offset)
                if (read <= 0) break
                offset += read
            }
            if (offset == buf.size) buf else buf.copyOf(offset)
        }
    }.getOrNull()

    private fun normalizeStem(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun scanRoots(): List<File> {
        val roots = LinkedHashMap<String, File>()
        fun add(candidate: File?) {
            val file = candidate ?: return
            val resolved = runCatching { file.canonicalFile }.getOrNull() ?: return
            if (!resolved.exists() || !resolved.isDirectory) return
            if (resolved.path.startsWith(context.filesDir.absolutePath)) return
            roots.putIfAbsent(resolved.path, resolved)
        }

        add(Environment.getExternalStorageDirectory())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                storageManager?.storageVolumes?.forEach { volume ->
                    @Suppress("DEPRECATION")
                    add(volume.directory)
                }
            }
        }

        context.getExternalFilesDirs(null).forEach { externalDir ->
            val path = externalDir?.absolutePath.orEmpty()
            val marker = "/Android/data/"
            val markerIndex = path.indexOf(marker)
            if (markerIndex > 0) add(File(path.substring(0, markerIndex)))
        }

        return roots.values.toList()
    }

    private fun isSkippedDirectory(name: String): Boolean =
        name.lowercase() in SKIPPED_DIRECTORIES

    private data class FormatSizeKey(val format: BookFormat, val size: Long)
    private data class FormatSizeStem(val format: BookFormat, val size: Long, val stem: String)

    private companion object {
        const val MAX_DEPTH = 14
        const val HEADER_SAMPLE_BYTES = 4096
        const val PROGRESS_THROTTLE_MS = 150L
        val SKIPPED_DIRECTORIES = setOf(
            "android",
            "data",
            "obb",
            "cache",
            "tmp",
            "temp",
            "lost+found",
            ".git",
            ".trash",
            "node_modules",
            "__pycache__",
            "dcim",
            "pictures",
            "movies",
            "music",
            "alarms",
            "ringtones",
            "notifications",
            "podcasts",
            "recordings",
            "miui",
        )
    }
}
