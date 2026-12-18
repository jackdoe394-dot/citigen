package com.citigen.reader.covers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.citigen.reader.data.db.BookDao
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.publicbooks.PublicBookHttp
import com.citigen.reader.reader.PageThumbnails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

@Serializable
private data class OpenLibrarySearchResponse(
    val docs: List<OpenLibraryDoc> = emptyList(),
)

@Serializable
private data class OpenLibraryDoc(
    @SerialName("cover_i")
    val coverId: Long? = null,
    val title: String? = null,
)

/**
 * Resolves a local cover for every imported book.
 *
 * Lookup order:
 * 1. Valid cached JPEG in `filesDir/book_covers`.
 * 2. Embedded Readium cover, or a locally rendered first page for PDF/DjVu.
 * 3. Open Library search/cover API, with `default=false` so missing covers
 *    return a clean error instead of a 1x1 placeholder.
 *
 * Cover failures never fail an import; the shelf keeps its generated cover.
 */
class BookCoverFetcher(
    context: Context,
    private val bookDao: BookDao? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val appContext = context.applicationContext

    private val coversDir: File by lazy {
        File(appContext.filesDir, "book_covers").apply { mkdirs() }
    }

    fun getCoverFile(bookId: String): File {
        val safeName = bookId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(160)
        return File(coversDir, "$safeName.jpg")
    }

    fun hasCachedCover(bookId: String): Boolean {
        val file = getCoverFile(bookId)
        return file.isFile && file.length() > MIN_CACHE_BYTES
    }

    /** Fire-and-forget hook used directly after an import or when a Publication opens. */
    fun enqueueForBook(
        book: Book,
        publication: Publication? = null,
        forceRefresh: Boolean = false,
    ) {
        scope.launch {
            runCatching { fetchForBook(book, publication, forceRefresh) }
        }
    }

    /** Resolves and caches a cover, returning the local JPEG path or null. */
    suspend fun resolveAndCacheCover(
        bookId: String,
        title: String,
        authors: List<String> = emptyList(),
        isbnOrOlid: String? = null,
        publication: Publication? = null,
        localCoverFactory: (suspend () -> Bitmap?)? = null,
        forceRefresh: Boolean = false,
    ): String? = withContext(Dispatchers.IO) {
        val outFile = getCoverFile(bookId)
        if (forceRefresh && outFile.exists()) outFile.delete()

        if (!forceRefresh && outFile.isFile && outFile.length() > MIN_CACHE_BYTES) {
            updateBookCoverPathIfNeeded(bookId, outFile.absolutePath)
            return@withContext outFile.absolutePath
        }

        // 2. Embedded cover from Readium, then local first-page/image extraction.
        val embedded = runCatching { publication?.cover() }.getOrNull()
        if (embedded != null && !embedded.isRecycled) {
            val saved = writeBitmapAsJpeg(embedded, outFile)
            embedded.recycle()
            if (saved) {
                updateBookCoverPathIfNeeded(bookId, outFile.absolutePath)
                return@withContext outFile.absolutePath
            }
        }
        if (outFile.exists()) outFile.delete()

        val localBitmap = runCatching { localCoverFactory?.invoke() }.getOrNull()
        if (localBitmap != null && !localBitmap.isRecycled) {
            val saved = writeBitmapAsJpeg(localBitmap, outFile)
            localBitmap.recycle()
            if (saved) {
                updateBookCoverPathIfNeeded(bookId, outFile.absolutePath)
                return@withContext outFile.absolutePath
            }
        }
        if (outFile.exists()) outFile.delete()

        // 3. Open Library. Direct ISBN/OLID lookup first, then title/author search.
        directCoverUrl(isbnOrOlid)?.let { url ->
            if (downloadAndValidateImage(url, outFile)) {
                updateBookCoverPathIfNeeded(bookId, outFile.absolutePath)
                return@withContext outFile.absolutePath
            }
        }
        val searchUrl = findOpenLibraryCoverUrl(title, authors) ?: return@withContext null
        if (!downloadAndValidateImage(searchUrl, outFile)) {
            if (outFile.exists()) outFile.delete()
            return@withContext null
        }

        updateBookCoverPathIfNeeded(bookId, outFile.absolutePath)
        outFile.absolutePath
    }

    /** CITIGEN adaptation of the sample `fetchForBookEntity` convenience method. */
    suspend fun fetchForBook(
        book: Book,
        publication: Publication? = null,
        forceRefresh: Boolean = false,
    ): Book = withContext(Dispatchers.IO) {
        val authorList = book.author
            ?.split(",", ";")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals("Unknown author", ignoreCase = true) }
            .orEmpty()

        val identifier = identifierHint(book.sourceUri)
        val resolvedPath = resolveAndCacheCover(
            bookId = book.id,
            title = book.title.ifBlank { book.displayTitleFallback() },
            authors = authorList,
            isbnOrOlid = identifier,
            publication = publication,
            localCoverFactory = { PageThumbnails.cover(book) },
            forceRefresh = forceRefresh,
        )

        if (resolvedPath != null && resolvedPath != book.coverPath) {
            val updated = book.copy(coverPath = resolvedPath)
            bookDao?.updateCoverPath(book.id, resolvedPath)
            updated
        } else {
            book
        }
    }

    /**
     * Backfills existing Room books. Existing valid files are promoted into the
     * database without another network call; only genuinely missing covers are
     * resolved.
     */
    suspend fun backfillMissingCovers(books: List<Book>) = withContext(Dispatchers.IO) {
        for (book in books) {
            if (!File(book.filePath).isFile) continue
            val cached = book.coverPath?.let(::File)
            if (!forceNeeded(cached) && book.coverPath != null) {
                // Keep the database path if the cached file is still usable.
                continue
            }
            if (hasCachedCover(book.id)) {
                bookDao?.updateCoverPath(book.id, getCoverFile(book.id).absolutePath)
                continue
            }
            runCatching { fetchForBook(book) }
        }
    }

    private fun forceNeeded(file: File?): Boolean =
        file == null || !file.isFile || file.length() <= MIN_CACHE_BYTES

    private fun Book.displayTitleFallback(): String =
        runCatching { File(filePath).nameWithoutExtension }.getOrDefault(title)

    private fun directCoverUrl(identifier: String?): String? {
        val clean = identifier?.trim().takeUnless { it.isNullOrBlank() }
            ?.replace(Regex("[\\s-]"), "") ?: return null
        if (clean.startsWith("OL", ignoreCase = true) && clean.endsWith("M", ignoreCase = true)) {
            return "https://covers.openlibrary.org/b/olid/${clean.uppercase()}-L.jpg?default=false"
        }
        val isbn = clean.filter { it.isDigit() || it.equals('X', ignoreCase = true) }
        if (isbn.length == 10 || isbn.length == 13) {
            return "https://covers.openlibrary.org/b/isbn/$isbn-L.jpg?default=false"
        }
        return null
    }

    private suspend fun findOpenLibraryCoverUrl(
        title: String,
        authors: List<String>,
    ): String? {
        val cleanTitle = cleanSearchTitle(title).takeIf { it.isNotBlank() } ?: return null
        val primaryAuthor = authors.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val url = buildString {
            append("https://openlibrary.org/search.json?title=")
            append(encode(cleanTitle))
            if (primaryAuthor != null) {
                append("&author=")
                append(encode(primaryAuthor))
            }
            append("&fields=cover_i,title,author_name&limit=5")
        }
        val body = runCatching {
            PublicBookHttp.get(url, mapOf("Accept" to "application/json"))
        }.getOrNull() ?: return null
        val parsed = runCatching {
            json.decodeFromString<OpenLibrarySearchResponse>(body)
        }.getOrNull() ?: return null
        val coverId = parsed.docs.firstNotNullOfOrNull { it.coverId } ?: return null
        return "https://covers.openlibrary.org/b/id/$coverId-L.jpg?default=false"
    }

    private fun cleanSearchTitle(rawTitle: String): String = rawTitle
        .replace(Regex("\\([^)]*\\)"), " ")
        .replace(Regex("\\[[^]]*]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun writeBitmapAsJpeg(bitmap: Bitmap, outFile: File): Boolean {
        val tmpFile = File(coversDir, "${outFile.name}.tmp")
        return try {
            if (tmpFile.exists()) tmpFile.delete()
            java.io.FileOutputStream(tmpFile).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) {
                    return false
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmpFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                tmpFile.delete()
                return false
            }
            if (outFile.exists() && !outFile.delete()) {
                tmpFile.delete()
                return false
            }
            tmpFile.renameTo(outFile)
        } catch (_: Exception) {
            tmpFile.delete()
            false
        }
    }

    private suspend fun downloadAndValidateImage(url: String, outFile: File): Boolean {
        val downloaded = runCatching {
            PublicBookHttp.download(url, outFile) {}
        }.getOrNull() ?: return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(downloaded.absolutePath, bounds) }
        val valid = bounds.outWidth > 1 && bounds.outHeight > 1 && downloaded.length() > MIN_CACHE_BYTES
        if (!valid) {
            downloaded.delete()
        }
        return valid
    }

    private suspend fun updateBookCoverPathIfNeeded(bookId: String, coverPath: String) {
        bookDao?.updateCoverPath(bookId, coverPath)
    }

    private fun identifierHint(sourceUri: String?): String? {
        if (sourceUri.isNullOrBlank()) return null
        val olid = Regex("OL\\d+M", RegexOption.IGNORE_CASE).find(sourceUri)?.value
        if (!olid.isNullOrBlank()) return olid
        val isbn = Regex("""(?:isbn(?:[/_:=-]|%3D)?)\s*([0-9Xx-]{9,17})""", RegexOption.IGNORE_CASE)
            .find(sourceUri)?.groupValues?.getOrNull(1)
            ?.replace("-", "")
            ?.trim()
        return isbn?.takeIf { it.length == 10 || it.length == 13 }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    companion object {
        private const val MIN_CACHE_BYTES = 512L

        /** Decodes a cached cover with bounded memory use for shelf thumbnails. */
        fun decodeCoverFile(file: File, maxDimension: Int = 512): Bitmap? {
            if (!file.isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = max(
                1,
                max(bounds.outWidth, bounds.outHeight) / maxDimension.coerceAtLeast(1),
            )
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val scale = min(
                maxDimension.toFloat() / decoded.width,
                maxDimension.toFloat() / decoded.height,
            ).coerceAtMost(1f)
            if (scale >= 0.99f) return decoded
            val scaled = Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
            if (scaled !== decoded) decoded.recycle()
            return scaled
        }
    }
}
