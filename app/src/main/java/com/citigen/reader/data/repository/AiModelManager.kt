package com.citigen.reader.data.repository

import android.content.Context
import com.citigen.reader.CrashLogger
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.ensureActive

@Serializable
data class InstalledAiModel(
    val id: String,
    val label: String,
    val fileName: String,
    val path: String,
    val sizeBytes: Long,
    val installedAt: Long,
)

data class AiModelDownloadProgress(
    val id: String,
    val label: String,
    val stage: String,
    val fraction: Float,
)

/** Downloads and tracks the local text-generation models listed in Settings > AI. */
class AiModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "ai_models").apply { mkdirs() }
    private val modelsDir = File(root, "installed").apply { mkdirs() }
    private val metadataFile = File(root, "installed.json")
    private val json = Json { ignoreUnknownKeys = true }

    private val _installed = MutableStateFlow(readMetadata())
    val installed: StateFlow<List<InstalledAiModel>> = _installed.asStateFlow()

    private val _busyIds = MutableStateFlow<Set<String>>(emptySet())
    val busyIds: StateFlow<Set<String>> = _busyIds.asStateFlow()

    private val _progress = MutableStateFlow<AiModelDownloadProgress?>(null)
    val progress: StateFlow<AiModelDownloadProgress?> = _progress.asStateFlow()

    private val _partialProgress = MutableStateFlow(refreshPartialProgress())
    val partialProgress: StateFlow<Map<String, Float>> = _partialProgress.asStateFlow()

    init {
        // A metadata entry whose file is missing or truncated is not installed.
        writeMetadata(_installed.value)
    }

    fun isInstalled(id: String): Boolean = _installed.value.any { it.id == id }

    suspend fun install(entry: AiModelCatalogEntry): Result<InstalledAiModel> =
        withContext(Dispatchers.IO) {
            val existing = _installed.value.firstOrNull { it.id == entry.id }
            val target = File(modelsDir, entry.fileName)
            if (existing != null && target.isFile && target.length() == entry.sizeBytes &&
                sha256Matches(target, entry.expectedSha256)
            ) {
                return@withContext Result.success(existing.copy(path = target.absolutePath))
            }
            if (existing != null) {
                // A changed or corrupted checkpoint is not trusted: remove it and
                // download a fresh, verified copy.
                target.delete()
                _installed.value = _installed.value.filterNot { it.id == entry.id }
                writeMetadata(_installed.value)
            }
            _busyIds.update { it + entry.id }
            val resumedFraction = partialFraction(entry)
            _progress.value = AiModelDownloadProgress(
                entry.id,
                entry.label,
                if (resumedFraction > 0f) "Resuming download" else "Downloading model",
                resumedFraction,
            )
            try {
                PublicBookHttp.download(
                    url = entry.downloadUrl,
                    target = target,
                    onProgress = { fraction ->
                        _progress.value = AiModelDownloadProgress(
                            entry.id,
                            entry.label,
                            if (fraction > 0f && resumedFraction > 0f) {
                                "Resuming download"
                            } else {
                                "Downloading model"
                            },
                            fraction,
                        )
                    },
                    expectedBytes = entry.sizeBytes,
                )
                if (target.length() != entry.sizeBytes) {
                    error("The model is incomplete (${target.length()} of ${entry.sizeBytes} bytes).")
                }
                _progress.value = AiModelDownloadProgress(
                    entry.id,
                    entry.label,
                    "Verifying checksum",
                    1f,
                )
                if (!sha256Matches(target, entry.expectedSha256)) {
                    target.delete()
                    error("The downloaded model failed checksum verification.")
                }
                val installed = InstalledAiModel(
                    id = entry.id,
                    label = entry.label,
                    fileName = entry.fileName,
                    path = target.absolutePath,
                    sizeBytes = target.length(),
                    installedAt = System.currentTimeMillis(),
                )
                _installed.value = (_installed.value.filterNot { it.id == entry.id } + installed)
                    .sortedBy { it.label }
                writeMetadata(_installed.value)
                _partialProgress.value = refreshPartialProgress()
                _progress.value = AiModelDownloadProgress(entry.id, entry.label, "Installed", 1f)
                Result.success(installed)
            } catch (error: Throwable) {
                coroutineContext.ensureActive()
                CrashLogger.noteAiError(appContext, "Download ${entry.id}", error)
                val fraction = refreshPartialProgress()[entry.id] ?: 0f
                val percent = (fraction * 100).toInt()
                val stage = if (percent > 0) {
                    "Paused at $percent% — tap Download to resume"
                } else {
                    "Failed: ${error.message ?: "could not download the model"}"
                }
                _progress.value = AiModelDownloadProgress(entry.id, entry.label, stage, fraction)
                Result.failure(error)
            } finally {
                _busyIds.update { it - entry.id }
            }
        }

    suspend fun remove(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val removed = _installed.value.firstOrNull { it.id == id } ?: return@runCatching
            File(removed.path).delete()
            File(removed.path + ".part").delete()
            _installed.value = _installed.value.filterNot { it.id == id }
            writeMetadata(_installed.value)
            _partialProgress.value = refreshPartialProgress()
        }
    }

    private fun sha256Matches(file: File, expected: String): Boolean {
        if (expected.isBlank() || !file.isFile) return false
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(file.inputStream()).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return actual.equals(expected, ignoreCase = true)
    }

    private fun partialFraction(entry: AiModelCatalogEntry): Float {
        val partial = File(modelsDir, entry.fileName + ".part")
        val legacyPartial = File(modelsDir, entry.fileName + ".tmp")
        if (!partial.isFile && legacyPartial.isFile) {
            runCatching { legacyPartial.renameTo(partial) }
        }
        if (!partial.isFile || entry.sizeBytes <= 0L) return 0f
        return (partial.length().toFloat() / entry.sizeBytes).coerceIn(0f, 1f)
    }

    private fun refreshPartialProgress(): Map<String, Float> =
        AiModelCatalog.entries.associate { entry ->
            entry.id to partialFraction(entry)
        }.filterValues { it > 0f }

    /** Rebuilds installation state from real files, so old metadata cannot claim a missing model. */
    private fun readMetadata(): List<InstalledAiModel> {
        val stored = runCatching {
            if (!metadataFile.isFile) emptyList()
            else json.decodeFromString<List<InstalledAiModel>>(metadataFile.readText())
        }.getOrDefault(emptyList())

        return AiModelCatalog.entries.mapNotNull { entry ->
            val file = File(modelsDir, entry.fileName)
            if (!file.isFile || file.length() != entry.sizeBytes) return@mapNotNull null
            val old = stored.firstOrNull { it.id == entry.id }
            InstalledAiModel(
                id = entry.id,
                label = entry.label,
                fileName = entry.fileName,
                path = file.absolutePath,
                sizeBytes = file.length(),
                installedAt = old?.installedAt?.takeIf { it > 0L } ?: file.lastModified(),
            )
        }.sortedBy { it.label }
    }

    private fun writeMetadata(models: List<InstalledAiModel>) {
        runCatching { metadataFile.writeText(json.encodeToString(models)) }
    }
}
