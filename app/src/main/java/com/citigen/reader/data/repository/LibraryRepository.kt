package com.citigen.reader.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.citigen.reader.covers.BookCoverFetcher
import com.citigen.reader.data.db.BookDao
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.model.Highlight
import com.citigen.reader.reader.DocumentMetadataReader
import com.citigen.reader.reader.DocumentParserRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class FolderScanResult(
    val found: Int,
    val imported: Int,
    val duplicates: Int,
    val failed: Int,
)

/** Identity confirmed by the user before an external book search. */
data class BookIdentity(
    val title: String,
    val author: String?,
)

class LibraryRepository(
    private val context: Context,
    private val dao: BookDao,
    private val parsers: DocumentParserRegistry,
    private val coverFetcher: BookCoverFetcher,
) {
    private val importDirectory = File(context.filesDir, "books").apply { mkdirs() }

    fun observeBooks(): Flow<List<Book>> = dao.observeBooks()

    suspend fun import(sourceUri: Uri, mimeType: String? = null): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = displayName(sourceUri)
            val format = BookFormat.fromFileName(displayName)
                .takeUnless { it == BookFormat.UNKNOWN }
                ?: BookFormat.fromMimeType(mimeType)
            require(format != BookFormat.UNKNOWN) {
                "Unsupported file type: $displayName"
            }
            val target = uniqueFile(displayName)

            val input = context.contentResolver.openInputStream(sourceUri)
                ?: error("Cannot open the selected file")
            val document = try {
                input.use { s -> FileOutputStream(target).use { s.copyTo(it) } }
                check(target.length() > 0L) { "Selected file is empty" }
                parsers.get(format).parse(target, displayName)
            } catch (t: Throwable) { target.delete(); throw t }
            val book = Book(
                title = document.title.ifBlank { displayName.substringBeforeLast('.') },
                author = document.author,
                format = format,
                filePath = target.absolutePath,
                sourceUri = sourceUri.toString(),
                pageCount = document.pageCount,
                chapterCount = document.chapterCount,
            )
            try { dao.upsert(book) } catch (t: Throwable) { target.delete(); throw t }
            coverFetcher.enqueueForBook(book)
            book
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    /** Imports supported documents from a SAF folder as a permission fallback. */
    suspend fun scanFolder(treeUri: Uri): Result<FolderScanResult> = withContext(Dispatchers.IO) {
        runCatching {
            val root = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("Could not open the selected folder")
            val candidates = mutableListOf<Uri>()
            collectSupportedFiles(root, candidates)

            val existingUris = dao.allBooks().mapNotNull { it.sourceUri }.toHashSet()
            var imported = 0
            var duplicates = 0
            var failed = 0
            for (uri in candidates) {
                if (existingUris.contains(uri.toString())) {
                    duplicates++
                    continue
                }
                if (import(uri).isSuccess) {
                    imported++
                    existingUris.add(uri.toString())
                } else {
                    failed++
                }
            }
            FolderScanResult(candidates.size, imported, duplicates, failed)
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun collectSupportedFiles(directory: DocumentFile, output: MutableList<Uri>, depth: Int = 0) {
        if (depth > 12) return
        for (file in runCatching { directory.listFiles() }.getOrNull() ?: return) {
            val name = runCatching { file.name }.getOrNull().orEmpty()
            if (name.startsWith(".")) continue
            if (runCatching { file.isDirectory }.getOrDefault(false)) {
                if (name.lowercase() !in setOf("android", "data", "obb", "cache", "tmp", "temp"))
                    collectSupportedFiles(file, output, depth + 1)
            } else if (runCatching { file.isFile }.getOrDefault(false) &&
                BookFormat.fromFileName(name) != BookFormat.UNKNOWN) output.add(file.uri)
        }
    }

    /**
     * Adds a file downloaded from an in-app catalog to the library.
     *
     * The downloader keeps files in the cache until parsing succeeds; this
     * method performs the same validation and app-private copy as SAF imports.
     */
    suspend fun importDownloadedFile(
        source: File,
        displayName: String,
        sourceUrl: String? = null,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val format = BookFormat.fromFileName(displayName)
            require(format != BookFormat.UNKNOWN) {
                "Unsupported file type: $displayName"
            }
            val target = uniqueFile(displayName)
            source.inputStream().use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
            val document = parsers.get(format).parse(target, displayName)
            val book = Book(
                title = document.title.ifBlank { displayName.substringBeforeLast('.') },
                author = document.author,
                format = format,
                filePath = target.absolutePath,
                sourceUri = sourceUrl ?: target.toURI().toString(),
                pageCount = document.pageCount,
                chapterCount = document.chapterCount,
            )
            dao.upsert(book)
            coverFetcher.enqueueForBook(book)
            book
        }
    }

    /** Adds an app-generated file (for example the OCR .docx) to the library. */
    suspend fun importGeneratedDocx(source: File, title: String): Result<Book> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = uniqueFile("$title.docx")
                source.copyTo(target, overwrite = true)
                val document = parsers.get(BookFormat.DOCX).parse(target, target.name)
                val book = Book(
                    title = document.title.ifBlank { title },
                    author = document.author,
                    format = BookFormat.DOCX,
                    filePath = target.absolutePath,
                    pageCount = document.pageCount,
                    chapterCount = document.chapterCount,
                )
                dao.upsert(book)
                book
            }
        }

    /** Adds an app-generated plain-text export (the OCR .txt copy) to the library. */
    suspend fun importGeneratedText(
        source: File,
        title: String,
        replaceBookId: String? = null,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val previous = replaceBookId?.let { dao.getBook(it) }
            val target = previous?.filePath?.let(::File) ?: uniqueFile("$title.txt")
            source.copyTo(target, overwrite = true)
            val document = parsers.get(BookFormat.TXT).parse(target, target.name)
            val resolvedTitle = document.title.ifBlank { title }
            val book = if (previous != null) {
                previous.copy(
                    title = resolvedTitle,
                    filePath = target.absolutePath,
                    pageCount = document.pageCount,
                    chapterCount = document.chapterCount,
                )
            } else {
                Book(
                    title = resolvedTitle,
                    author = document.author,
                    format = BookFormat.TXT,
                    filePath = target.absolutePath,
                    pageCount = document.pageCount,
                    chapterCount = document.chapterCount,
                )
            }
            dao.upsert(book)
            book
        }
    }

    /** Adds an app-generated EPUB (the document export) to the library. */
    suspend fun importGeneratedEpub(
        source: File,
        title: String,
        replaceBookId: String? = null,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val previous = replaceBookId?.let { dao.getBook(it) }
            val target = previous?.filePath?.let(::File) ?: uniqueFile("$title.epub")
            source.copyTo(target, overwrite = true)
            val document = parsers.get(BookFormat.EPUB).parse(target, target.name)
            val resolvedTitle = document.title.ifBlank { title }
            val book = if (previous != null) {
                previous.copy(
                    title = resolvedTitle,
                    filePath = target.absolutePath,
                    pageCount = document.pageCount,
                    chapterCount = document.chapterCount,
                )
            } else {
                Book(
                    title = resolvedTitle,
                    author = document.author,
                    format = BookFormat.EPUB,
                    filePath = target.absolutePath,
                    pageCount = document.pageCount,
                    chapterCount = document.chapterCount,
                )
            }
            dao.upsert(book)
            book
        }
    }

    /**
     * Registers an already-downloaded PDF in place (used by scientific papers).
     * Keeping the file in its own folder lets the papers manager delete the
     * download and its library row together without duplicating the PDF.
     */
    suspend fun importPaperInPlace(
        source: File,
        id: String? = null,
        title: String,
        author: String? = null,
        sourceUrl: String? = null,
    ): Result<Book> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = dao.allBooks().firstOrNull { it.filePath == source.absolutePath }
            if (existing != null) return@runCatching existing

            val document = parsers.get(BookFormat.PDF).parse(source, source.name)
            val fallbackTitle = title.ifBlank { source.nameWithoutExtension }
            val resolvedTitle = document.title.takeIf {
                it.isNotBlank() && !it.equals(source.nameWithoutExtension, ignoreCase = true)
            } ?: fallbackTitle
            val book = Book(
                id = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                title = resolvedTitle,
                author = author?.takeIf { it.isNotBlank() } ?: document.author,
                format = BookFormat.PDF,
                filePath = source.absolutePath,
                sourceUri = sourceUrl,
                pageCount = document.pageCount,
                chapterCount = document.chapterCount,
            )
            dao.upsert(book)
            coverFetcher.enqueueForBook(book)
            book
        }
    }

    suspend fun getBook(id: String): Book? = withContext(Dispatchers.IO) { dao.getBook(id) }

    suspend fun upsertBook(book: Book) = withContext(Dispatchers.IO) { dao.upsert(book) }

    /** Title and author offered in the web-summary confirmation dialog. */
    suspend fun bookIdentity(id: String): BookIdentity? = withContext(Dispatchers.IO) {
        val book = dao.getBook(id) ?: return@withContext null
        val metadata = DocumentMetadataReader.read(File(book.filePath), book.format)
        BookIdentity(
            title = metadata.title?.takeIf { it.isNotBlank() } ?: book.title,
            author = metadata.author?.takeIf { it.isNotBlank() } ?: book.author,
        )
    }

    /** Persists a user-confirmed identity without touching the book's files or progress. */
    suspend fun updateBookIdentity(id: String, title: String, author: String?) =
        withContext(Dispatchers.IO) { dao.updateIdentity(id, title, author) }

    suspend fun allBooks(): List<Book> = withContext(Dispatchers.IO) { dao.allBooks() }

    /** Backfills estimated page counts for EPUBs imported before page counts existed. */
    suspend fun refreshMissingPageCounts() = withContext(Dispatchers.IO) {
        dao.allBooks()
            .filter { it.format == BookFormat.EPUB && it.pageCount <= 0 }
            .forEach { book ->
                val file = File(book.filePath)
                if (!file.exists()) return@forEach
                runCatching { parsers.get(BookFormat.EPUB).parse(file, file.name) }
                    .getOrNull()
                    ?.takeIf { it.pageCount > 0 }
                    ?.let { document ->
                        dao.upsert(
                            book.copy(
                                pageCount = document.pageCount,
                                chapterCount = document.chapterCount,
                            ),
                        )
                    }
            }
    }

    suspend fun updateProgress(id: String, progress: Float, lastOpenedAt: Long) =
        withContext(Dispatchers.IO) { dao.updateProgress(id, progress.coerceIn(0f, 1f), lastOpenedAt) }

    suspend fun delete(book: Book) = withContext(Dispatchers.IO) {
        dao.delete(book)
        File(book.filePath).delete()
    }

    fun observeBookmarks(bookId: String): Flow<List<Bookmark>> = dao.observeBookmarks(bookId)

    suspend fun addBookmark(bookmark: Bookmark) = withContext(Dispatchers.IO) {
        dao.upsertBookmark(bookmark)
    }

    suspend fun deleteBookmark(bookmark: Bookmark) = withContext(Dispatchers.IO) {
        dao.deleteBookmark(bookmark)
    }

    fun observeAllBookmarks(): Flow<List<Bookmark>> = dao.observeAllBookmarks()

    fun observeHighlights(bookId: String): Flow<List<Highlight>> = dao.observeHighlights(bookId)

    fun observeAllHighlights(): Flow<List<Highlight>> = dao.observeAllHighlights()

    suspend fun allHighlights(): List<Highlight> = withContext(Dispatchers.IO) {
        dao.allHighlights()
    }

    suspend fun addHighlight(highlight: Highlight) = withContext(Dispatchers.IO) {
        dao.upsertHighlight(highlight)
    }

    suspend fun deleteHighlight(highlight: Highlight) = withContext(Dispatchers.IO) {
        dao.deleteHighlight(highlight)
    }

    fun observeDictionary(): Flow<List<DictionaryEntry>> = dao.observeDictionary()

    suspend fun dictionaryEntry(word: String): DictionaryEntry? = withContext(Dispatchers.IO) {
        dao.dictionaryEntry(word)
    }

    suspend fun addDictionaryEntry(entry: DictionaryEntry) = withContext(Dispatchers.IO) {
        dao.upsertDictionaryEntry(entry)
    }

    suspend fun deleteDictionaryEntry(entry: DictionaryEntry) = withContext(Dispatchers.IO) {
        dao.deleteDictionaryEntry(entry)
    }

    fun observeAiInteractions(bookId: String): Flow<List<AiInteraction>> =
        dao.observeAiInteractions(bookId)

    fun observeAllAiInteractions(): Flow<List<AiInteraction>> = dao.observeAllAiInteractions()

    suspend fun latestAiInteraction(bookId: String, kind: String, chapterIndex: Int): AiInteraction? =
        withContext(Dispatchers.IO) { dao.latestAiInteraction(bookId, kind, chapterIndex) }

    suspend fun recentAiInteractions(bookId: String, kind: String, limit: Int): List<AiInteraction> =
        withContext(Dispatchers.IO) { dao.recentAiInteractions(bookId, kind, limit) }

    suspend fun addAiInteraction(interaction: AiInteraction) = withContext(Dispatchers.IO) {
        dao.upsertAiInteraction(interaction)
    }

    suspend fun deleteAiInteraction(interaction: AiInteraction) = withContext(Dispatchers.IO) {
        dao.deleteAiInteraction(interaction)
    }

    suspend fun clearAiInteractions(bookId: String) = withContext(Dispatchers.IO) {
        dao.clearAiInteractions(bookId)
    }

    private fun displayName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) c.getString(i)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
        if (name != null) return name
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "document"
    }

    private fun uniqueFile(displayName: String): File {
        val safe = displayName.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim().ifBlank { "import" }
        val rawExt = safe.substringAfterLast('.', "")
        val ext = if (rawExt.length in 1..16 && rawExt.none { it.isWhitespace() }) ".$rawExt" else ""
        val rawBase = if (ext.isEmpty()) safe else safe.substringBeforeLast('.')
        var bytes = 0
        val base = rawBase.takeWhile { c ->
            bytes += c.toString().toByteArray(Charsets.UTF_8).size; bytes <= 120
        }.ifBlank { "import" }
        var f = File(importDirectory, "$base$ext")
        var n = 1
        while (f.exists()) f = File(importDirectory, "${base}_${n++}$ext")
        return f
    }
}
