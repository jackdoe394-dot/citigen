package com.citigen.reader.data.repository

import com.citigen.reader.data.db.TranslationJobDao
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.TranslationJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * Durable state for whole-book translation jobs.
 *
 * The Room row tracks status and progress; the translated text itself lives in
 * an append-only JSONL checkpoint next to it. Each batch appends its segments,
 * so a provider outage (or "out of tokens") pauses the job without losing the
 * work already paid for, and a later run resumes exactly where it stopped.
 */
class TranslationJobRepository(
    private val dao: TranslationJobDao,
    private val storageDir: File,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val jobs: Flow<List<TranslationJob>> = dao.observeAll()

    suspend fun get(id: String): TranslationJob? = dao.get(id)

    fun checkpointFile(jobId: String): File = File(storageDir, "translation-$jobId.jsonl")

    fun fingerprint(
        book: Book,
        mode: String,
        targetLanguageCode: String,
        sourceLanguageCode: String = "",
    ): String {
        val source = File(book.filePath)
        return listOf(
            book.id,
            mode,
            sourceLanguageCode,
            targetLanguageCode,
            source.length().toString(),
            source.lastModified().toString(),
        ).joinToString("|")
    }

    suspend fun create(
        book: Book,
        mode: String,
        targetLanguageCode: String,
        targetLanguageName: String,
        sourceLanguageCode: String = "",
        sourceLanguageName: String = "",
        engineOverride: String = "",
        batchScale: Float = 1f,
    ): TranslationJob {
        val job = TranslationJob(
            id = UUID.randomUUID().toString(),
            bookId = book.id,
            bookTitle = book.title,
            targetLanguageCode = targetLanguageCode,
            targetLanguageName = targetLanguageName,
            sourceLanguageCode = sourceLanguageCode,
            sourceLanguageName = sourceLanguageName,
            engineOverride = engineOverride,
            batchScale = batchScale.coerceIn(0.25f, 3f),
            mode = mode,
        )
        dao.upsert(job)
        return job
    }

    suspend fun setStatus(id: String, status: String, message: String? = null) {
        dao.setStatus(id, status, message, System.currentTimeMillis())
    }

    suspend fun switchEngineAndQueue(id: String, engineOverride: String, message: String? = null) {
        dao.updateEngineAndStatus(
            id = id,
            engineOverride = engineOverride,
            status = TranslationJob.STATUS_QUEUED,
            message = message,
            now = System.currentTimeMillis(),
        )
    }

    suspend fun setProgress(id: String, total: Int, done: Int, message: String? = null) {
        dao.setProgress(id, total, done, message, System.currentTimeMillis())
    }

    suspend fun complete(id: String, epubPath: String?, savedBookId: String?, message: String?) {
        dao.setCompleted(id, epubPath, savedBookId, message, System.currentTimeMillis())
    }

    suspend fun resetRunning() {
        dao.resetRunning(System.currentTimeMillis())
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        dao.delete(id)
        runCatching { checkpointFile(id).delete() }
        Unit
    }

    /** Loads finished segments for this exact book/mode/language, if any. */
    suspend fun loadCheckpoint(jobId: String, fingerprint: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            val file = checkpointFile(jobId)
            if (!file.isFile) return@withContext emptyMap()
            val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
            val header = lines.firstOrNull()?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
            if (header?.get("fingerprint")?.jsonPrimitive?.contentOrNull != fingerprint) {
                runCatching { file.delete() }
                return@withContext emptyMap()
            }
            val result = LinkedHashMap<String, String>()
            lines.drop(1).forEach { line ->
                val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
                    ?: return@forEach
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val text = obj["t"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                result[id] = text
            }
            result
        }

    /** Appends one batch of translated segments. A crash loses at most this batch. */
    suspend fun appendCheckpoint(
        jobId: String,
        fingerprint: String,
        translations: Map<String, String>,
    ) = withContext(Dispatchers.IO) {
        if (translations.isEmpty()) return@withContext
        val file = checkpointFile(jobId)
        file.parentFile?.mkdirs()
        if (!file.isFile) {
            file.writeText(headerLine(fingerprint) + "\n")
        }
        val lines = translations.entries.joinToString("\n") { (id, text) ->
            buildJsonObject {
                put("id", id)
                put("t", text)
            }.toString()
        }
        file.appendText(lines + "\n")
    }

    private fun headerLine(fingerprint: String): String =
        buildJsonObject { put("fingerprint", fingerprint) }.toString()

    @Suppress("unused")
    private fun JsonObject.string(key: String): String? =
        get(key)?.jsonPrimitive?.contentOrNull
}
