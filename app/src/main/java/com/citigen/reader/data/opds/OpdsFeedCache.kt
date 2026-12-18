package com.citigen.reader.data.opds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

class CachedFeed(
    val url: String,
    val finalUrl: String,
    val contentType: String?,
    val etag: String?,
    val lastModified: String?,
    val savedAtMs: Long,
    val body: ByteArray,
)

class OpdsFeedCache(
    baseCacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val dir = File(baseCacheDir, "opds_feeds").apply { mkdirs() }
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class CacheMeta(
        val url: String,
        val finalUrl: String,
        val contentType: String? = null,
        val etag: String? = null,
        val lastModified: String? = null,
        val savedAtMs: Long = 0L,
        val lastAccessMs: Long = 0L,
        val byteSize: Long = 0L,
    )

    fun shouldCache(url: String, isSearch: Boolean, hasAuth: Boolean): Boolean {
        if (isSearch || hasAuth || url.isBlank()) return false
        val q = url.substringAfter('?', "").lowercase()
        if (q.isEmpty()) return true
        return q.split('&').none { part ->
            val k = part.substringBefore('=')
            k in NON_CACHEABLE_PARAMS
        }
    }

    suspend fun get(url: String): CachedFeed? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = sha256(url.trim())
            val metaFile = File(dir, "$key.meta")
            val bodyFile = File(dir, "$key.body")
            if (!metaFile.isFile || !bodyFile.isFile) return@withLock null
            runCatching {
                val meta = json.decodeFromString<CacheMeta>(metaFile.readText())
                val bytes = bodyFile.readBytes()
                val updated = meta.copy(lastAccessMs = System.currentTimeMillis())
                writeAtomic(metaFile, json.encodeToString(updated).toByteArray())
                CachedFeed(meta.url, meta.finalUrl, meta.contentType, meta.etag, meta.lastModified, meta.savedAtMs, bytes)
            }.getOrNull()
        }
    }

    suspend fun put(
        url: String,
        finalUrl: String,
        contentType: String?,
        etag: String?,
        lastModified: String?,
        body: ByteArray,
    ) = withContext(Dispatchers.IO) {
        if (body.isEmpty() || body.size.toLong() > maxBytes / 2) return@withContext
        mutex.withLock {
            runCatching {
                val key = sha256(url.trim())
                val now = System.currentTimeMillis()
                val metaFile = File(dir, "$key.meta")
                val bodyFile = File(dir, "$key.body")
                writeAtomic(bodyFile, body)
                val meta = CacheMeta(url, finalUrl, contentType, etag, lastModified, now, now, body.size.toLong())
                writeAtomic(metaFile, json.encodeToString(meta).toByteArray())
                trimIfNeeded()
            }
        }
    }

    suspend fun touch(url: String, etag: String?, lastModified: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val metaFile = File(dir, "${sha256(url.trim())}.meta")
            if (!metaFile.isFile) return@withLock
            runCatching {
                val meta = json.decodeFromString<CacheMeta>(metaFile.readText())
                val now = System.currentTimeMillis()
                val next = meta.copy(
                    etag = etag ?: meta.etag,
                    lastModified = lastModified ?: meta.lastModified,
                    savedAtMs = now,
                    lastAccessMs = now,
                )
                writeAtomic(metaFile, json.encodeToString(next).toByteArray())
            }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun trimIfNeeded() {
        val entries = dir.listFiles { f -> f.extension == "meta" }.orEmpty().mapNotNull { mf ->
            runCatching { mf to json.decodeFromString<CacheMeta>(mf.readText()) }.getOrNull()
        }.sortedBy { it.second.lastAccessMs }
        var total = entries.sumOf { it.second.byteSize }
        for ((mf, meta) in entries) {
            if (total <= maxBytes) break
            File(dir, "${mf.nameWithoutExtension}.body").delete()
            mf.delete()
            total -= meta.byteSize
        }
    }

    private fun writeAtomic(target: File, data: ByteArray) {
        val tmp = File(dir, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            target.writeBytes(data)
            tmp.delete()
        }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val DEFAULT_MAX_BYTES = 25L * 1024L * 1024L
        private val NON_CACHEABLE_PARAMS = setOf("q", "query", "search", "searchterms", "token", "key", "api_key")
    }
}
