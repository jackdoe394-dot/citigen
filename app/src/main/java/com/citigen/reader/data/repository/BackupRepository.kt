package com.citigen.reader.data.repository

import android.content.Context
import com.citigen.reader.CitigenApp
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import com.citigen.reader.data.db.BookDao
import com.citigen.reader.data.db.CitigenDatabase
import com.citigen.reader.data.db.ReadingStatsDao
import com.citigen.reader.data.db.ResearchResourceNoteDao
import com.citigen.reader.data.db.VocabularyDao
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.model.Highlight
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.data.model.ReadingSession
import com.citigen.reader.data.model.ResearchResourceNote
import com.citigen.reader.data.model.VocabularyOccurrence
import com.citigen.reader.data.model.VocabularyReview
import com.citigen.reader.data.model.VocabularyWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Local, offline backup and restore.
 *
 * The archive contains a small manifest, JSON snapshots of every Room table,
 * the reader settings, and the imported document files. It can be written as
 * a password-encrypted stream (AES-GCM, key from PBKDF2) because it includes
 * API keys; an unencrypted ZIP is still accepted on restore for older files.
 * Absolute paths are never trusted on restore - they are rewritten relative to
 * the current install's filesDir.
 */
class BackupRepository(
    context: Context,
    private val dao: BookDao,
    private val statsDao: ReadingStatsDao,
    private val vocabularyDao: VocabularyDao,
    private val researchNoteDao: ResearchResourceNoteDao,
    private val settingsRepository: SettingsRepository,
    private val offlineDictionaryManager: OfflineDictionaryManager,
) {
    private val appContext = context.applicationContext
    private val booksDir = File(appContext.filesDir, "books").apply { mkdirs() }
    private val fontsDir = File(appContext.filesDir, "fonts").apply { mkdirs() }
    private val coversDir = File(appContext.filesDir, "book_covers").apply { mkdirs() }

    suspend fun exportBackup(
        targetUri: android.net.Uri,
        password: String = "",
        onProgress: (Long, Long) -> Unit,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanPassword = password.trim()
            runCatching {
                val books = dao.allBooksSnapshot()
                val bookmarks = dao.allBookmarksSnapshot()
                val highlights = dao.allHighlightsSnapshot()
                val dictionary = dao.allDictionarySnapshot()
                val ai = dao.allAiSnapshot()
                val sessions = statsDao.allSessions()
                val events = statsDao.allEvents()
                val vocabularyWords = vocabularyDao.allWordsSnapshot()
                val vocabularyOccurrences = vocabularyDao.allOccurrencesSnapshot()
                val vocabularyReviews = vocabularyDao.allReviewsSnapshot()
                val researchNotes = researchNoteDao.allSnapshot()
                val settings = settingsRepository.settings.value

                val bookFiles = books.mapNotNull { book ->
                    File(book.filePath).takeIf { it.isFile }
                }.distinctBy { it.canonicalPath }

                val fontFile = settings.customFontPath
                    ?.takeIf { it.isNotBlank() }
                    ?.let { File(it) }
                    ?.takeIf { it.isFile }

                val coversRoot = coversDir.canonicalPath
                val coverFiles = books.mapNotNull { book ->
                    val path = book.coverPath ?: return@mapNotNull null
                    val file = File(path)
                    file.takeIf {
                        it.isFile &&
                            runCatching { it.parentFile?.canonicalPath == coversRoot }.getOrDefault(false)
                    }
                }.distinctBy { it.name }

                val dictionaryFiles = offlineDictionaryManager.backupFiles()
                val files = buildList {
                    bookFiles.forEach { add("books/${it.name}" to it) }
                    coverFiles.forEach { add("book_covers/${it.name}" to it) }
                    if (fontFile != null) add("fonts/${fontFile.name}" to fontFile)
                    dictionaryFiles.forEach { (relative, file) -> add("dictionaries/$relative" to file) }
                }
                val totalBytes = files.sumOf { it.second.length() }.coerceAtLeast(1L)

                val manifest = JSONObject().apply {
                    put("formatVersion", FORMAT_VERSION)
                    put("databaseVersion", CitigenDatabase.BACKUP_DATABASE_VERSION)
                    put("appVersion", appVersion())
                    put("createdAt", System.currentTimeMillis())
                    put("fileCount", files.size)
                }
                val database = JSONObject().apply {
                    put("books", JSONArray(books.map { bookToJson(it) }))
                    put("bookmarks", JSONArray(bookmarks.map { bookmarkToJson(it) }))
                    put("highlights", JSONArray(highlights.map { highlightToJson(it) }))
                    put("dictionary_entries", JSONArray(dictionary.map { dictionaryToJson(it) }))
                    put("ai_interactions", JSONArray(ai.map { aiToJson(it) }))
                    put("reading_sessions", JSONArray(sessions.map { sessionToJson(it) }))
                    put("page_history", JSONArray(events.map { eventToJson(it) }))
                    put("vocabulary_words", JSONArray(vocabularyWords.map { vocabularyWordToJson(it) }))
                    put("vocabulary_occurrences", JSONArray(vocabularyOccurrences.map { vocabularyOccurrenceToJson(it) }))
                    put("vocabulary_reviews", JSONArray(vocabularyReviews.map { vocabularyReviewToJson(it) }))
                    put("research_notes", JSONArray(researchNotes.map { researchNoteToJson(it) }))
                }
                database.putJson("settings", settingsToJson(settings))

                var done = 0L
                val output = appContext.contentResolver.openOutputStream(targetUri)
                    ?: error("System could not open the backup destination")
                output.use { raw ->
                    val sink: OutputStream = if (cleanPassword.isBlank()) {
                        BufferedOutputStream(raw)
                    } else {
                        ChunkedGcmOutputStream(BufferedOutputStream(raw), cleanPassword)
                    }
                    ZipOutputStream(sink).use { zip ->
                        zip.putNextEntry(ZipEntry("manifest.json"))
                        zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                        zip.closeEntry()

                        zip.putNextEntry(ZipEntry("database.json"))
                        zip.write(database.toString().toByteArray(Charsets.UTF_8))
                        zip.closeEntry()

                        zip.putNextEntry(ZipEntry("settings.json"))
                        zip.write(settingsToJson(settings).toString().toByteArray(Charsets.UTF_8))
                        zip.closeEntry()

                        val radioFavoritesJson = appContext
                            .getSharedPreferences("radio_favorites", Context.MODE_PRIVATE)
                            .getString("saved_json", null)
                        if (!radioFavoritesJson.isNullOrBlank()) {
                            zip.putNextEntry(ZipEntry("radio_favorites.json"))
                            zip.write(radioFavoritesJson.toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }

                        zip.putNextEntry(ZipEntry("custom_modules_vault.json"))
                        zip.write(
                            CustomModulesAndVaultStore(appContext)
                                .exportSnapshotJson()
                                .toByteArray(Charsets.UTF_8),
                        )
                        zip.closeEntry()

                        files.forEach { (relative, file) ->
                            zip.putNextEntry(ZipEntry("files/$relative"))
                            FileInputStream(file).use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count <= 0) break
                                    zip.write(buffer, 0, count)
                                }
                            }
                            zip.closeEntry()
                            done += file.length()
                            onProgress(done, totalBytes)
                        }
                    }
                }
                onProgress(totalBytes, totalBytes)
            }
        }

    suspend fun restoreBackup(
        sourceUri: android.net.Uri,
        password: String = "",
        onProgress: (Long, Long) -> Unit,
    ): Result<RestoreSummary> =
        withContext(Dispatchers.IO) {
            val tempDir = File(appContext.filesDir, "restore_tmp_${UUID.randomUUID()}")
            runCatching {
                var manifestText: String? = null
                var databaseText: String? = null
                var settingsText: String? = null
                var stagedBytes = 0L

                val raw = appContext.contentResolver.openInputStream(sourceUri)
                    ?: error("System could not open the backup file")
                val first = readFully(raw, CRYPTO_MAGIC.size) ?: error("Backup is empty")
                val cleanPassword = password.trim()
                val encryptedV2 = first.contentEquals(CRYPTO_MAGIC_V2)
                val encryptedV1 = first.contentEquals(CRYPTO_MAGIC)
                val encrypted = encryptedV2 || encryptedV1
                if (encrypted && cleanPassword.isBlank()) {
                    raw.close()
                    error("This backup is encrypted. Enter its password to restore it.")
                }
                val input: InputStream = when {
                    encryptedV2 -> ChunkedGcmInputStream(BufferedInputStream(raw), cleanPassword)
                    encryptedV1 -> decryptingStream(raw, cleanPassword)
                    else -> SequenceInputStream(ByteArrayInputStream(first), raw)
                }
                var radioFavoritesJson: String? = null
                var customModulesVaultJson: String? = null
                try {
                    ZipInputStream(BufferedInputStream(input)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        when (entry.name) {
                            "manifest.json" -> manifestText = zip.readEntryText()
                            "database.json" -> databaseText = zip.readEntryText()
                            "settings.json" -> settingsText = zip.readEntryText()
                            "radio_favorites.json" -> radioFavoritesJson = zip.readEntryText()
                            "custom_modules_vault.json" -> customModulesVaultJson = zip.readEntryText()
                            else -> {
                                val relative = safeRelativeEntry(entry.name)
                                    ?: error("Backup contains an unsafe path: ${entry.name}")
                                val target = File(tempDir, relative)
                                target.parentFile?.mkdirs()
                                FileOutputStream(target).use { out ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val count = zip.read(buffer)
                                        if (count <= 0) break
                                        stagedBytes += count
                                        if (stagedBytes > MAX_ARCHIVE_BYTES) error("Backup is too large")
                                        out.write(buffer, 0, count)
                                    }
                                }
                                onProgress(stagedBytes, stagedBytes.coerceAtLeast(1L))
                            }
                        }
                        zip.closeEntry()
                    }
                }
                } catch (failure: Throwable) {
                    if (encrypted && (failure.isBadTag() || failure is ZipException)) {
                        error("Wrong password, or the backup file is damaged.")
                    }
                    throw failure
                }

                val manifest = manifestText?.let { runCatching { JSONObject(it) }.getOrNull() }
                    ?: error("Backup manifest is missing or invalid")
                if (manifest.optInt("formatVersion", -1) != FORMAT_VERSION) {
                    error("This backup format is not supported")
                }
                val backupDbVersion = manifest.optInt("databaseVersion", -1)
                if (backupDbVersion <= 0 || backupDbVersion > CitigenDatabase.BACKUP_DATABASE_VERSION) {
                    error("This backup was made by a newer app version")
                }
                val database = databaseText?.let { runCatching { JSONObject(it) }.getOrNull() }
                    ?: error("Backup database snapshot is missing")
                val settingsJson = settingsText?.let { runCatching { JSONObject(it) }.getOrNull() }

                // Only keep books whose file was actually restored. Annotations
                // are filtered to those books so no orphan rows survive.
                val books = database.optJSONArray("books").orEmpty().mapNotNull { obj ->
                    val relative = stringOrNull(obj, "file") ?: return@mapNotNull null
                    val staged = File(tempDir, "books/$relative")
                    if (!staged.isFile) return@mapNotNull null
                    val stagedCover = stringOrNull(obj, "coverName")
                        ?.let { File(tempDir, "book_covers/$it") }
                        ?.takeIf { it.isFile }
                    Book(
                        id = obj.optString("id"),
                        title = obj.optString("title", "Untitled"),
                        author = stringOrNull(obj, "author"),
                        format = runCatching { BookFormat.valueOf(obj.optString("format")) }
                            .getOrDefault(BookFormat.UNKNOWN),
                        filePath = File(booksDir, relative).absolutePath,
                        sourceUri = stringOrNull(obj, "sourceUri"),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                        lastOpenedAt = obj.optLongOrNull("lastOpenedAt"),
                        progress = obj.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
                        pageCount = obj.optInt("pageCount", 0).coerceAtLeast(0),
                        chapterCount = obj.optInt("chapterCount", 0).coerceAtLeast(0),
                        coverPath = stagedCover?.name?.let { File(coversDir, it).absolutePath },
                    )
                }
                val bookIds = books.map { it.id }.toSet()
                val bookmarks = database.optJSONArray("bookmarks").orEmpty().mapNotNull { obj ->
                    val bookId = obj.optString("bookId")
                    if (bookId !in bookIds) return@mapNotNull null
                    Bookmark(
                        id = obj.optLong("id", 0),
                        bookId = bookId,
                        chapterIndex = obj.optInt("chapterIndex", 0),
                        pageIndex = obj.optInt("pageIndex", 0),
                        label = stringOrNull(obj, "label"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    )
                }
                val highlights = database.optJSONArray("highlights").orEmpty().mapNotNull { obj ->
                    val bookId = obj.optString("bookId")
                    if (bookId !in bookIds) return@mapNotNull null
                    Highlight(
                        id = obj.optLong("id", 0),
                        bookId = bookId,
                        chapterIndex = obj.optInt("chapterIndex", 0),
                        pageIndex = obj.optInt("pageIndex", 0),
                        text = obj.optString("text"),
                        note = stringOrNull(obj, "note"),
                        color = obj.optString("color", "YELLOW"),
                        category = obj.optString("category", Highlight.CATEGORY_QUOTE),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                        locatorJson = stringOrNull(obj, "locatorJson"),
                    )
                }
                val dictionary = database.optJSONArray("dictionary_entries").orEmpty().mapNotNull { obj ->
                    DictionaryEntry(
                        id = obj.optLong("id", 0),
                        word = obj.optString("word"),
                        definition = obj.optString("definition"),
                        phonetic = stringOrNull(obj, "phonetic"),
                        bookId = stringOrNull(obj, "bookId")?.takeIf { it in bookIds },
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    )
                }
                val ai = database.optJSONArray("ai_interactions").orEmpty().mapNotNull { obj ->
                    val bookId = obj.optString("bookId")
                    if (bookId !in bookIds) return@mapNotNull null
                    AiInteraction(
                        id = obj.optLong("id", 0),
                        bookId = bookId,
                        chapterIndex = obj.optInt("chapterIndex", -1),
                        kind = obj.optString("kind"),
                        title = stringOrNull(obj, "title"),
                        prompt = obj.optString("prompt"),
                        response = obj.optString("response"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    )
                }

                val sessions = database.optJSONArray("reading_sessions").orEmpty().mapNotNull { obj ->
                    val bookId = obj.optString("bookId")
                    if (bookId !in bookIds) return@mapNotNull null
                    ReadingSession(
                        id = obj.optLong("id", 0),
                        bookId = bookId,
                        startedAt = obj.optLong("startedAt", System.currentTimeMillis()),
                        endedAt = obj.optLongOrNull("endedAt"),
                        lastEventAt = obj.optLong("lastEventAt", System.currentTimeMillis()),
                        pagesRead = obj.optInt("pagesRead", 0).coerceAtLeast(0),
                        source = obj.optString("source", "compose"),
                    )
                }
                val sessionIds = sessions.map { it.id }.toSet()
                val events = database.optJSONArray("page_history").orEmpty().mapNotNull { obj ->
                    val bookId = obj.optString("bookId")
                    if (bookId !in bookIds) return@mapNotNull null
                    PageHistoryEvent(
                        id = obj.optLong("id", 0),
                        bookId = bookId,
                        sessionId = obj.optLongOrNull("sessionId")?.takeIf { it in sessionIds },
                        chapterIndex = obj.optInt("chapterIndex", 0),
                        pageIndex = obj.optInt("pageIndex", 0),
                        progress = obj.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
                        locatorJson = stringOrNull(obj, "locatorJson"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    )
                }

                val vocabularyWords = database.optJSONArray("vocabulary_words").orEmpty().mapNotNull { obj ->
                    runCatching {
                        VocabularyWord(
                            id = obj.optLong("id", 0),
                            word = obj.optString("word"),
                            normalized = obj.optString("normalized"),
                            language = obj.optString("language", "en"),
                            definition = stringOrNull(obj, "definition"),
                            translationLanguage = stringOrNull(obj, "translationLanguage"),
                            notes = obj.optString("notes"),
                            contextSentence = stringOrNull(obj, "contextSentence"),
                            bookId = stringOrNull(obj, "bookId")?.takeIf { it in bookIds },
                            locator = stringOrNull(obj, "locator"),
                            addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                            dueAt = obj.optLong("dueAt", System.currentTimeMillis()),
                            reviewedAt = obj.optLongOrNull("reviewedAt"),
                            streak = obj.optInt("streak").coerceIn(0, 14),
                            intervalMinutes = obj.optInt("intervalMinutes").coerceIn(0, 2_764_800),
                            repetitions = obj.optInt("repetitions").coerceAtLeast(0),
                            definitionEdited = obj.optBoolean("definitionEdited"),
                            searchText = obj.optString("searchText"),
                        )
                    }.getOrNull()
                }
                val wordIds = vocabularyWords.map { it.id }.toSet()
                val vocabularyOccurrences = database.optJSONArray("vocabulary_occurrences").orEmpty().mapNotNull { obj ->
                    val wordId = obj.optLong("wordId")
                    if (wordId !in wordIds) return@mapNotNull null
                    runCatching {
                        VocabularyOccurrence(
                            id = obj.optLong("id", 0),
                            wordId = wordId,
                            bookId = stringOrNull(obj, "bookId")?.takeIf { it in bookIds }.orEmpty(),
                            bookTitle = obj.optString("bookTitle").take(4_000),
                            locationKey = obj.optString("locationKey").take(32_000),
                            locator = stringOrNull(obj, "locator"),
                            sentence = stringOrNull(obj, "sentence"),
                            lastSeenAt = obj.optLong("lastSeenAt", System.currentTimeMillis()),
                            encounters = obj.optInt("encounters", 1).coerceAtLeast(1),
                            occurrenceKey = obj.optString("occurrenceKey").take(128),
                        )
                    }.getOrNull()
                }
                val vocabularyReviews = database.optJSONArray("vocabulary_reviews").orEmpty().mapNotNull { obj ->
                    val wordId = obj.optLong("wordId")
                    if (wordId !in wordIds) return@mapNotNull null
                    runCatching {
                        VocabularyReview(
                            id = obj.optLong("id", 0),
                            wordId = wordId,
                            rating = obj.optString("rating").ifBlank { "GOOD" },
                            reviewedAt = obj.optLong("reviewedAt", System.currentTimeMillis()),
                            intervalMinutes = obj.optInt("intervalMinutes").coerceAtLeast(0),
                            dueAt = obj.optLong("dueAt", System.currentTimeMillis()),
                            firstReview = obj.optBoolean("firstReview"),
                        )
                    }.getOrNull()
                }
                val researchNotes = database.optJSONArray("research_notes").orEmpty().mapNotNull { obj ->
                    val resourceId = obj.optString("resourceId")
                    if (resourceId.isBlank()) return@mapNotNull null
                    ResearchResourceNote(
                        resourceId = resourceId,
                        favorite = obj.optBoolean("favorite"),
                        note = obj.optString("note"),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    )
                }

                copyStagedFiles(tempDir)
                offlineDictionaryManager.restoreBackupFiles(File(tempDir, "dictionaries"))
                dao.replaceAll(books, bookmarks, highlights, dictionary, ai)
                statsDao.replaceAll(sessions, events)
                vocabularyDao.replaceAll(vocabularyWords, vocabularyOccurrences, vocabularyReviews)
                researchNoteDao.clear()
                researchNoteDao.restoreAll(researchNotes)
                (appContext.applicationContext as? CitigenApp)?.readingStatsRepository?.refresh()

                if (settingsJson != null) {
                    settingsRepository.replace(settingsFromJson(settingsJson))
                }
                if (!radioFavoritesJson.isNullOrBlank()) {
                    appContext.getSharedPreferences("radio_favorites", Context.MODE_PRIVATE)
                        .edit()
                        .putString("saved_json", radioFavoritesJson)
                        .apply()
                }
                if (!customModulesVaultJson.isNullOrBlank()) {
                    CustomModulesAndVaultStore(appContext)
                        .restoreSnapshotJson(customModulesVaultJson!!)
                }
                onProgress(1L, 1L)
                RestoreSummary(books.size, bookFilesCount(tempDir))
            }.also {
                tempDir.deleteRecursively()
            }
        }

    private fun copyStagedFiles(tempDir: File) {
        listOf(
            "books" to booksDir,
            "book_covers" to coversDir,
            "fonts" to fontsDir,
        ).forEach { (folder, destination) ->
            val source = File(tempDir, folder)
            if (!source.isDirectory) return@forEach
            source.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(source).path
                val target = File(destination, relative)
                target.parentFile?.mkdirs()
                file.copyTo(target, overwrite = true)
            }
        }
    }

    private fun bookFilesCount(tempDir: File): Int =
        File(tempDir, "books").takeIf { it.isDirectory }
            ?.walkTopDown()
            ?.count { it.isFile }
            ?: 0

    private fun appVersion(): String = runCatching {
        @Suppress("DEPRECATION")
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "debug"
    }.getOrDefault("unknown")

    private fun bookToJson(book: Book): JSONObject = JSONObject().apply {
        put("id", book.id)
        put("title", book.title)
        putNullable("author", book.author)
        put("format", book.format.name)
        put("file", File(book.filePath).name)
        putNullable("sourceUri", book.sourceUri)
        put("addedAt", book.addedAt)
        putNullable("lastOpenedAt", book.lastOpenedAt)
        put("progress", book.progress.toDouble())
        put("pageCount", book.pageCount)
        put("chapterCount", book.chapterCount)
        putNullable("coverName", book.coverPath?.let { relativeFile(it, "book_covers") })
    }

    private fun bookmarkToJson(item: Bookmark): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("bookId", item.bookId)
        put("chapterIndex", item.chapterIndex)
        put("pageIndex", item.pageIndex)
        putNullable("label", item.label)
        put("createdAt", item.createdAt)
    }

    private fun highlightToJson(item: Highlight): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("bookId", item.bookId)
        put("chapterIndex", item.chapterIndex)
        put("pageIndex", item.pageIndex)
        put("text", item.text)
        putNullable("note", item.note)
        put("color", item.color)
        put("category", item.category)
        put("createdAt", item.createdAt)
        putNullable("locatorJson", item.locatorJson)
    }

    private fun dictionaryToJson(item: DictionaryEntry): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("word", item.word)
        put("definition", item.definition)
        putNullable("phonetic", item.phonetic)
        putNullable("bookId", item.bookId)
        put("createdAt", item.createdAt)
    }

    private fun aiToJson(item: AiInteraction): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("bookId", item.bookId)
        put("chapterIndex", item.chapterIndex)
        put("kind", item.kind)
        putNullable("title", item.title)
        put("prompt", item.prompt)
        put("response", item.response)
        put("createdAt", item.createdAt)
    }

    private fun vocabularyWordToJson(item: VocabularyWord): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("word", item.word)
        put("normalized", item.normalized)
        put("language", item.language)
        putNullable("definition", item.definition)
        putNullable("translationLanguage", item.translationLanguage)
        put("notes", item.notes)
        putNullable("contextSentence", item.contextSentence)
        putNullable("bookId", item.bookId)
        putNullable("locator", item.locator)
        put("addedAt", item.addedAt)
        put("dueAt", item.dueAt)
        putNullable("reviewedAt", item.reviewedAt)
        put("streak", item.streak)
        put("intervalMinutes", item.intervalMinutes)
        put("repetitions", item.repetitions)
        put("definitionEdited", item.definitionEdited)
        put("searchText", item.searchText)
    }

    private fun vocabularyOccurrenceToJson(item: VocabularyOccurrence): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("wordId", item.wordId)
        put("bookId", item.bookId)
        put("bookTitle", item.bookTitle)
        put("locationKey", item.locationKey)
        putNullable("locator", item.locator)
        putNullable("sentence", item.sentence)
        put("lastSeenAt", item.lastSeenAt)
        put("encounters", item.encounters)
        put("occurrenceKey", item.occurrenceKey)
    }

    private fun vocabularyReviewToJson(item: VocabularyReview): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("wordId", item.wordId)
        put("rating", item.rating)
        put("reviewedAt", item.reviewedAt)
        put("intervalMinutes", item.intervalMinutes)
        put("dueAt", item.dueAt)
        put("firstReview", item.firstReview)
    }

    private fun researchNoteToJson(item: ResearchResourceNote): JSONObject = JSONObject().apply {
        put("resourceId", item.resourceId)
        put("favorite", item.favorite)
        put("note", item.note)
        put("updatedAt", item.updatedAt)
    }

    private fun sessionToJson(item: ReadingSession): JSONObject = JSONObject().apply {        put("id", item.id)
        put("bookId", item.bookId)
        put("startedAt", item.startedAt)
        putNullable("endedAt", item.endedAt)
        put("lastEventAt", item.lastEventAt)
        put("pagesRead", item.pagesRead)
        put("source", item.source)
    }

    private fun eventToJson(item: PageHistoryEvent): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("bookId", item.bookId)
        putNullable("sessionId", item.sessionId)
        put("chapterIndex", item.chapterIndex)
        put("pageIndex", item.pageIndex)
        put("progress", item.progress.toDouble())
        putNullable("locatorJson", item.locatorJson)
        put("createdAt", item.createdAt)
    }

    private fun settingsToJson(settings: ReaderSettings): JSONObject = JSONObject().apply {
        put("theme", settings.theme.name)
        put(
            "formatThemes",
            JSONObject().apply {
                settings.formatThemes.forEach { (format, theme) ->
                    put(format.name, theme.name)
                }
            },
        )
        put("fontSizeSp", settings.fontSizeSp)
        put("newsArticleTheme", settings.newsArticleTheme.name)
        put("lineHeightMultiplier", settings.lineHeightMultiplier.toDouble())
        put("fontFamily", settings.fontFamily.name)
        put("volumeKeysTurnPages", settings.volumeKeysTurnPages)
        put("textToSpeechEnabled", settings.textToSpeechEnabled)
        put("libraryLayout", settings.libraryLayout.name)
        putNullable("customFont", settings.customFontPath?.let { relativeFile(it, "fonts") })
        put("defaultHighlightColor", settings.defaultHighlightColor)
        put("language", settings.language.name)
        put("appThemePresetId", settings.appThemePresetId)
        put("customAppThemeAccentArgb", settings.customAppThemeAccentArgb)
        put("customAppThemeSurfaceArgb", settings.customAppThemeSurfaceArgb)
        put("ttsRate", settings.ttsRate.toDouble())
        put("ttsPitch", settings.ttsPitch.toDouble())
        put("ttsSleepMinutes", settings.ttsSleepMinutes)
        put("ttsLanguage", settings.ttsLanguage.name)
        put("dailyPageGoal", settings.dailyPageGoal)
        put("weeklyPageGoal", settings.weeklyPageGoal)
        putJson(
            "ai",
            JSONObject().apply {
                put("enabled", settings.ai.enabled)
                put("provider", settings.ai.provider.name)
                put("baseUrl", settings.ai.baseUrl)
                put("apiKey", settings.ai.apiKey)
                put("model", settings.ai.model)
                put("targetLanguage", settings.ai.targetLanguage)
                put("maxContextChars", settings.ai.maxContextChars)
                put("externalSummaryProvider", settings.ai.externalSummaryProvider.name)
                put("externalSummaryName", settings.ai.externalSummaryName)
                put("externalSummaryBaseUrl", settings.ai.externalSummaryBaseUrl)
                put("externalSummaryModel", settings.ai.externalSummaryModel)
                put("externalSummaryApiKey", settings.ai.externalSummaryApiKey)
                put("summaryProvider", settings.ai.summaryProvider?.name.orEmpty())
                put(
                    "providerKeys",
                    JSONObject().apply {
                        settings.ai.providerKeys.forEach { (name, key) -> put(name, key) }
                    },
                )
            },
        )
        putJson(
            "dictionary",
            JSONObject().apply {
                put("lookupEnabled", settings.dictionary.lookupEnabled)
                put("onLongPress", settings.dictionary.onLongPress)
                put(
                    "baseUrl",
                    DictionaryUrl.normalise(settings.dictionary.baseUrl) ?: DictionaryUrl.DEFAULT_BASE_URL,
                )
                put("altLanguage", settings.dictionary.altLanguage)
                put("target", settings.dictionary.target)
                put("autoSaveVocabulary", settings.dictionary.autoSaveVocabulary)
                put("saveContext", settings.dictionary.saveContext)
                put("newWordLimit", settings.dictionary.newWordLimit)
                put("reviewLimit", settings.dictionary.reviewLimit)
            },
        )
        putJson(
            "translation",
            JSONObject().apply {
                put("module", settings.translation.module.name)
                put("sourceLanguage", settings.translation.sourceLanguage)
                put("targetLanguage", settings.translation.targetLanguage)
                put("geminiKey", settings.translation.geminiKey)
                put("geminiModel", settings.translation.geminiModel)
                put("groqKey", settings.translation.groqKey)
                put("groqModel", settings.translation.groqModel)
                put("cloudflareAccountId", settings.translation.cloudflareAccountId)
                put("cloudflareToken", settings.translation.cloudflareToken)
                put("cloudflareModel", settings.translation.cloudflareModel)
            },
        )
        putJson(
            "art",
            JSONObject().apply {
                put("rijksmuseumApiKey", settings.art.rijksmuseumApiKey)
                put("smithsonianApiKey", settings.art.smithsonianApiKey)
            },
        )
        putJson(
            "scientific",
            JSONObject().apply {
                put("openAlexApiKey", settings.scientific.openAlexApiKey)
                put("europeanaApiKey", settings.scientific.europeanaApiKey)
                put("semanticScholarApiKey", settings.scientific.semanticScholarApiKey)
                put("coreApiKey", settings.scientific.coreApiKey)
                put("dplaApiKey", settings.scientific.dplaApiKey)
                put("googleBooksApiKey", settings.scientific.googleBooksApiKey)
                put("nasaAdsToken", settings.scientific.nasaAdsToken)
                put("troveApiKey", settings.scientific.troveApiKey)
                put("scopusApiKey", settings.scientific.scopusApiKey)
                put("lensApiToken", settings.scientific.lensApiToken)
                put("webSearchApiKey", settings.scientific.webSearchApiKey)
                put("webSearchEndpoint", settings.scientific.webSearchEndpoint)
                put("crawl4aiEndpoint", settings.scientific.crawl4aiEndpoint)
                put("crawl4aiApiToken", settings.scientific.crawl4aiApiToken)
                put("curatedOnly", settings.scientific.curatedOnly)
            },
        )
    }

    private fun settingsFromJson(json: JSONObject): ReaderSettings {
        val defaults = ReaderSettings()
        // Restore never deletes a key that the backup does not contain: an
        // older backup must not wipe keys added since it was made.
        val current = settingsRepository.settings.value
        fun JSONObject.keyOrCurrent(name: String, existing: String): String =
            optString(name).takeIf { it.isNotBlank() && it != "null" } ?: existing

        val aiJson = optJson(json, "ai") ?: JSONObject()
        val dictionaryJson = optJson(json, "dictionary") ?: JSONObject()
        val translationJson = optJson(json, "translation") ?: JSONObject()
        val scientificJson = optJson(json, "scientific") ?: JSONObject()
        val artJson = optJson(json, "art") ?: JSONObject()
        val customFontRel = stringOrNull(json, "customFont")
        val aiProvider = enumValue(aiJson.optString("provider"), defaults.ai.provider)
        val backupProviderKeys = aiJson.optJSONObject("providerKeys")?.let { keys ->
            buildMap {
                val names = keys.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    if (AiProvider.entries.any { it.name == name }) {
                        put(name, keys.optString(name))
                    }
                }
            }
        }.orEmpty().filterValues { it.isNotBlank() && it != "null" }
        val mergedProviderKeys = current.ai.providerKeys + backupProviderKeys
        val aiActiveKey = mergedProviderKeys[aiProvider.name]?.takeIf { it.isNotBlank() }
            ?: aiJson.optString("apiKey").takeIf { it.isNotBlank() && it != "null" }
            ?: current.ai.apiKey
        val aiProviderKeys = if (aiActiveKey.isNotBlank()) {
            mergedProviderKeys + (aiProvider.name to aiActiveKey)
        } else {
            mergedProviderKeys
        }
        return ReaderSettings(
            theme = enumValue(json.optString("theme"), defaults.theme),
            formatThemes = optJson(json, "formatThemes")?.let { themesJson ->
                buildMap {
                    themesJson.keys().forEach { formatName ->
                        val format = runCatching { BookFormat.valueOf(formatName) }.getOrNull()
                            ?: return@forEach
                        val theme = enumValue<ReaderTheme>(
                            themesJson.optString(formatName),
                            ReaderTheme.SYSTEM,
                        )
                        put(format, theme)
                    }
                }
            } ?: defaults.formatThemes,
            fontSizeSp = json.optInt("fontSizeSp", defaults.fontSizeSp).coerceIn(12, 32),
            newsArticleTheme = enumValue(
                json.optString("newsArticleTheme"),
                defaults.newsArticleTheme,
            ),
            lineHeightMultiplier = json.optDouble("lineHeightMultiplier", defaults.lineHeightMultiplier.toDouble())
                .toFloat().coerceIn(1f, 2.2f),
            fontFamily = enumValue(json.optString("fontFamily"), defaults.fontFamily),
            volumeKeysTurnPages = json.optBoolean("volumeKeysTurnPages", defaults.volumeKeysTurnPages),
            textToSpeechEnabled = json.optBoolean("textToSpeechEnabled", defaults.textToSpeechEnabled),
            ttsRate = json.optDouble("ttsRate", defaults.ttsRate.toDouble()).toFloat().coerceIn(0.5f, 2f),
            ttsPitch = json.optDouble("ttsPitch", defaults.ttsPitch.toDouble()).toFloat().coerceIn(0.5f, 2f),
            ttsSleepMinutes = json.optInt("ttsSleepMinutes", defaults.ttsSleepMinutes).coerceIn(0, 120),
            ttsLanguage = enumValue(json.optString("ttsLanguage"), defaults.ttsLanguage),
            dailyPageGoal = json.optInt("dailyPageGoal", defaults.dailyPageGoal).coerceIn(1, 500),
            weeklyPageGoal = json.optInt("weeklyPageGoal", defaults.weeklyPageGoal).coerceIn(1, 5_000),
            libraryLayout = enumValue(json.optString("libraryLayout"), defaults.libraryLayout),
            customFontPath = customFontRel?.let { File(fontsDir, it).absolutePath }?.takeIf { File(it).isFile },
            defaultHighlightColor = json.optString("defaultHighlightColor", defaults.defaultHighlightColor),
            language = enumValue(json.optString("language"), defaults.language),
            appThemePresetId = json.optString("appThemePresetId")
                .takeIf { it.isNotBlank() }
                ?: defaults.appThemePresetId,
            customAppThemeAccentArgb = json.optLong(
                "customAppThemeAccentArgb",
                defaults.customAppThemeAccentArgb,
            ),
            customAppThemeSurfaceArgb = json.optLong(
                "customAppThemeSurfaceArgb",
                defaults.customAppThemeSurfaceArgb,
            ),
            ai = AiSettings(
                enabled = aiJson.optBoolean("enabled", defaults.ai.enabled),
                provider = aiProvider,
                baseUrl = aiJson.optString("baseUrl", defaults.ai.baseUrl),
                apiKey = aiActiveKey,
                model = aiJson.optString("model", defaults.ai.model),
                targetLanguage = aiJson.optString("targetLanguage", defaults.ai.targetLanguage),
                maxContextChars = aiJson.optInt("maxContextChars", defaults.ai.maxContextChars)
                    .coerceIn(2_000, 40_000),
                externalSummaryProvider = enumValue(
                    aiJson.optString("externalSummaryProvider"),
                    defaults.ai.externalSummaryProvider,
                ),
                externalSummaryName = aiJson.optString(
                    "externalSummaryName",
                    defaults.ai.externalSummaryName,
                ).take(80),
                externalSummaryBaseUrl = aiJson.optString(
                    "externalSummaryBaseUrl",
                    defaults.ai.externalSummaryBaseUrl,
                ).take(300).ifBlank { defaults.ai.externalSummaryBaseUrl },
                externalSummaryModel = aiJson.optString(
                    "externalSummaryModel",
                    defaults.ai.externalSummaryModel,
                ).take(120).ifBlank { defaults.ai.externalSummaryModel },
                externalSummaryApiKey = aiJson.keyOrCurrent(
                    "externalSummaryApiKey",
                    current.ai.externalSummaryApiKey,
                ),
                summaryProvider = aiJson.optString("summaryProvider").takeIf { it.isNotBlank() }
                    ?.let { runCatching { SummaryProvider.valueOf(it) }.getOrNull() }
                    ?: defaults.ai.summaryProvider,
                providerKeys = aiProviderKeys,
            ),
            dictionary = DictionarySettings(
                lookupEnabled = dictionaryJson.optBoolean("lookupEnabled", defaults.dictionary.lookupEnabled),
                onLongPress = dictionaryJson.optBoolean("onLongPress", defaults.dictionary.onLongPress),
                baseUrl = DictionaryUrl.normalise(
                    dictionaryJson.optString("baseUrl", defaults.dictionary.baseUrl),
                ) ?: DictionaryUrl.DEFAULT_BASE_URL,
                altLanguage = dictionaryJson.optString("altLanguage", defaults.dictionary.altLanguage)
                    .takeIf { it == "none" || it.length <= 35 } ?: "none",
                target = dictionaryJson.optString("target", defaults.dictionary.target)
                    .takeIf { it in setOf("BUILT_IN", "EXTERNAL_APP") } ?: "BUILT_IN",
                autoSaveVocabulary = dictionaryJson.optBoolean(
                    "autoSaveVocabulary", defaults.dictionary.autoSaveVocabulary,
                ),
                saveContext = dictionaryJson.optBoolean("saveContext", defaults.dictionary.saveContext),
                newWordLimit = dictionaryJson.optInt("newWordLimit", defaults.dictionary.newWordLimit)
                    .coerceIn(0, 9999),
                reviewLimit = dictionaryJson.optInt("reviewLimit", defaults.dictionary.reviewLimit)
                    .coerceIn(0, 9999),
            ),
            translation = TranslationSettings(
                module = enumValue(
                    translationJson.optString("module"),
                    defaults.translation.module,
                ),
                sourceLanguage = translationJson.optString(
                    "sourceLanguage",
                    defaults.translation.sourceLanguage,
                ).take(35),
                targetLanguage = translationJson.optString(
                    "targetLanguage",
                    defaults.translation.targetLanguage,
                ).take(35).ifBlank { defaults.translation.targetLanguage },
                geminiKey = translationJson.keyOrCurrent("geminiKey", current.translation.geminiKey),
                geminiModel = translationJson.optString(
                    "geminiModel",
                    defaults.translation.geminiModel,
                ).take(120).ifBlank { defaults.translation.geminiModel },
                groqKey = translationJson.keyOrCurrent("groqKey", current.translation.groqKey),
                groqModel = translationJson.optString(
                    "groqModel",
                    defaults.translation.groqModel,
                ).take(120).ifBlank { defaults.translation.groqModel },
                cloudflareAccountId = translationJson.optString(
                    "cloudflareAccountId",
                    defaults.translation.cloudflareAccountId,
                ).take(120).ifBlank { current.translation.cloudflareAccountId },
                cloudflareToken = translationJson.keyOrCurrent(
                    "cloudflareToken",
                    current.translation.cloudflareToken,
                ),
                cloudflareModel = translationJson.optString(
                    "cloudflareModel",
                    defaults.translation.cloudflareModel,
                ).take(120).ifBlank { defaults.translation.cloudflareModel },
            ),
            scientific = ScientificSettings(
                openAlexApiKey = scientificJson.keyOrCurrent(
                    "openAlexApiKey",
                    current.scientific.openAlexApiKey,
                ),
                europeanaApiKey = scientificJson.keyOrCurrent(
                    "europeanaApiKey",
                    current.scientific.europeanaApiKey,
                ),
                semanticScholarApiKey = scientificJson.keyOrCurrent(
                    "semanticScholarApiKey",
                    current.scientific.semanticScholarApiKey,
                ),
                coreApiKey = scientificJson.keyOrCurrent(
                    "coreApiKey",
                    current.scientific.coreApiKey,
                ),
                dplaApiKey = scientificJson.keyOrCurrent(
                    "dplaApiKey",
                    current.scientific.dplaApiKey,
                ),
                googleBooksApiKey = scientificJson.keyOrCurrent(
                    "googleBooksApiKey",
                    current.scientific.googleBooksApiKey,
                ),
                nasaAdsToken = scientificJson.keyOrCurrent(
                    "nasaAdsToken",
                    current.scientific.nasaAdsToken,
                ),
                troveApiKey = scientificJson.keyOrCurrent(
                    "troveApiKey",
                    current.scientific.troveApiKey,
                ),
                scopusApiKey = scientificJson.keyOrCurrent(
                    "scopusApiKey",
                    current.scientific.scopusApiKey,
                ),
                lensApiToken = scientificJson.keyOrCurrent(
                    "lensApiToken",
                    current.scientific.lensApiToken,
                ),
                webSearchApiKey = scientificJson.keyOrCurrent(
                    "webSearchApiKey",
                    current.scientific.webSearchApiKey,
                ),
                webSearchEndpoint = scientificJson.optString(
                    "webSearchEndpoint",
                    defaults.scientific.webSearchEndpoint,
                ),
                crawl4aiEndpoint = scientificJson.optString(
                    "crawl4aiEndpoint",
                    defaults.scientific.crawl4aiEndpoint,
                ),
                crawl4aiApiToken = scientificJson.keyOrCurrent(
                    "crawl4aiApiToken",
                    current.scientific.crawl4aiApiToken,
                ),
                curatedOnly = scientificJson.optBoolean(
                    "curatedOnly",
                    defaults.scientific.curatedOnly,
                ),
            ),
            art = ArtSettings(
                rijksmuseumApiKey = artJson.keyOrCurrent(
                    "rijksmuseumApiKey",
                    current.art.rijksmuseumApiKey,
                ),
                smithsonianApiKey = artJson.keyOrCurrent(
                    "smithsonianApiKey",
                    current.art.smithsonianApiKey,
                ),
            ),
        )
    }

    private fun relativeFile(path: String, folder: String): String? {
        val file = File(path)
        val root = File(appContext.filesDir, folder)
        return file.takeIf { it.isFile && it.absolutePath.startsWith(root.absolutePath) }?.name
    }

    private fun safeRelativeEntry(name: String): String? {
        if (name.startsWith("/") || name.contains('\\') || name.contains("..")) return null
        if (!name.startsWith("files/books/") &&
            !name.startsWith("files/book_covers/") &&
            !name.startsWith("files/fonts/") &&
            !name.startsWith("files/dictionaries/")
        ) return null
        return name.removePrefix("files/").takeIf { it.isNotBlank() }
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.putJson(key: String, value: JSONObject) = put(key, value)

    private fun optJson(json: JSONObject, key: String): JSONObject? =
        json.opt(key)?.takeIf { it !is String || it != "null" }?.let { runCatching { JSONObject(it.toString()) }.getOrNull() }

    private fun stringOrNull(json: JSONObject, key: String): String? {
        val value = json.opt(key) ?: return null
        if (value === JSONObject.NULL) return null
        return value.toString().takeIf { it.isNotBlank() }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        val value = opt(key) ?: return null
        if (value === JSONObject.NULL) return null
        return runCatching { value.toString().toLong() }.getOrNull()
    }

    private fun JSONArray?.orEmpty(): List<JSONObject> = this?.let { array ->
        (0 until array.length()).mapNotNull { index ->
            runCatching { array.getJSONObject(index) }.getOrNull()
        }
    } ?: emptyList()

    private fun ZipInputStream.readEntryText(): String = readBytes().toString(Charsets.UTF_8)

    private inline fun <reified T : Enum<T>> enumValue(name: String, default: T): T =
        runCatching { enumValueOf<T>(name) }.getOrDefault(default)

    // -----------------------------------------------------------------------
    // Optional backup encryption (AES-GCM + PBKDF2-HMAC-SHA256)
    // -----------------------------------------------------------------------

    /**
     * True when [uri] starts with the encrypted-backup header. A plain ZIP
     * backup from an older version returns false and still restores.
     */
    suspend fun isBackupEncrypted(uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                val header = readFully(input, CRYPTO_MAGIC.size) ?: return@runCatching false
                header.contentEquals(CRYPTO_MAGIC) || header.contentEquals(CRYPTO_MAGIC_V2)
            } ?: false
        }.getOrDefault(false)
    }

    /** Writes the header, then returns a stream that encrypts the ZIP as it is written. */
    private fun encryptingStream(raw: OutputStream, password: String): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt, PBKDF2_ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        raw.write(CRYPTO_MAGIC)
        raw.write(CRYPTO_VERSION)
        raw.write(intBytes(PBKDF2_ITERATIONS))
        raw.write(salt)
        raw.write(iv)
        raw.flush()
        return CipherOutputStream(raw, cipher)
    }

    /** [raw] is already positioned after the magic header. */
    private fun decryptingStream(raw: InputStream, password: String): InputStream {
        val version = readFully(raw, 1)?.first()?.toInt()
            ?: error("Encrypted backup header is truncated")
        if (version != CRYPTO_VERSION.toInt()) {
            error("This encrypted backup was made by a newer app version")
        }
        val iterations = readFully(raw, 4)?.let(::bytesInt)
            ?: error("Encrypted backup header is truncated")
        val salt = readFully(raw, SALT_BYTES)
            ?: error("Encrypted backup header is truncated")
        val iv = readFully(raw, IV_BYTES)
            ?: error("Encrypted backup header is truncated")
        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        return CipherInputStream(raw, cipher)
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec =
        deriveKey(password, salt, PBKDF2_ITERATIONS)

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec)
            .encoded
        return SecretKeySpec(bytes, "AES")
    }

    private inner class ChunkedGcmOutputStream(
        private val raw: OutputStream,
        password: String,
    ) : OutputStream() {
        private val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        private val baseNonce = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        private val key = deriveKey(password, salt)
        private val plainBuf = ByteArray(CHUNK_SIZE)
        private var plainCount = 0
        private var chunkIndex = 0L
        private var closed = false

        init {
            raw.write(CRYPTO_MAGIC_V2)
            raw.write(salt)
            raw.write(baseNonce)
            raw.write(intBytes(CHUNK_SIZE))
            raw.flush()
        }

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            check(!closed) { "Stream closed" }
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val toCopy = minOf(remaining, CHUNK_SIZE - plainCount)
                System.arraycopy(b, offset, plainBuf, plainCount, toCopy)
                plainCount += toCopy
                offset += toCopy
                remaining -= toCopy
                if (plainCount == CHUNK_SIZE) {
                    flushChunk(finalChunk = false)
                }
            }
        }

        override fun flush() {
            raw.flush()
        }

        override fun close() {
            if (closed) return
            closed = true
            // Always emit a final chunk, even when empty.
            flushChunk(finalChunk = true)
            raw.flush()
            raw.close()
        }

        private fun flushChunk(finalChunk: Boolean) {
            val finalFlag: Byte = if (finalChunk) 1 else 0
            val nonce = nonceFor(chunkIndex)
            val aad = aadFor(chunkIndex, finalFlag)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            val cipherBytes = cipher.doFinal(plainBuf, 0, plainCount)
            raw.write(intBytes(cipherBytes.size))
            raw.write(finalFlag.toInt())
            raw.write(cipherBytes)
            chunkIndex++
            plainCount = 0
        }

        private fun nonceFor(index: Long): ByteArray {
            val nonce = baseNonce.copyOf()
            val idxBytes = longBytes(index)
            for (i in 0 until 8) {
                nonce[4 + i] = (nonce[4 + i].toInt() xor (idxBytes[i].toInt() and 0xff)).toByte()
            }
            return nonce
        }

        private fun aadFor(index: Long, finalFlag: Byte): ByteArray {
            val aad = ByteArray(9)
            val idx = longBytes(index)
            System.arraycopy(idx, 0, aad, 0, 8)
            aad[8] = finalFlag
            return aad
        }
    }

    private inner class ChunkedGcmInputStream(
        private val raw: InputStream,
        password: String,
    ) : InputStream() {
        private val salt = readFully(raw, SALT_BYTES)
            ?: throw javax.crypto.AEADBadTagException("Encrypted backup header is truncated")
        private val baseNonce = readFully(raw, IV_BYTES)
            ?: throw javax.crypto.AEADBadTagException("Encrypted backup header is truncated")
        private val chunkSize = readFully(raw, 4)?.let(::bytesInt)
            ?: throw javax.crypto.AEADBadTagException("Encrypted backup header is truncated")
        private val key = deriveKey(password, salt)
        private var plainBuf: ByteArray = ByteArray(0)
        private var plainPos = 0
        private var chunkIndex = 0L
        private var finalSeen = false
        private var eof = false

        init {
            if (chunkSize < MIN_CHUNK_SIZE || chunkSize > MAX_CHUNK_SIZE) {
                throw javax.crypto.AEADBadTagException("Invalid encrypted backup chunk size")
            }
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return when (val n = read(one, 0, 1)) {
                -1 -> -1
                else -> if (n == 1) one[0].toInt() and 0xff else -1
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (plainPos >= plainBuf.size) {
                if (eof) return -1
                decryptNextChunk()
            }
            val n = minOf(len, plainBuf.size - plainPos)
            System.arraycopy(plainBuf, plainPos, b, off, n)
            plainPos += n
            return n
        }

        private fun decryptNextChunk() {
            if (finalSeen) {
                eof = true
                return
            }
            val cipherLenBytes = readFully(raw, 4)
                ?: throw javax.crypto.AEADBadTagException("Unexpected end of encrypted backup")
            val cipherLen = bytesInt(cipherLenBytes)
            val finalFlagByte = readFully(raw, 1)?.first()
                ?: throw javax.crypto.AEADBadTagException("Unexpected end of encrypted backup")
            val finalFlag = finalFlagByte.toInt() and 0xff
            if (finalFlag != 0 && finalFlag != 1) {
                throw javax.crypto.AEADBadTagException("Invalid encrypted backup chunk flag")
            }
            if (cipherLen < 16 || cipherLen > chunkSize + 64) {
                throw javax.crypto.AEADBadTagException("Invalid encrypted backup chunk length")
            }
            val cipherBytes = readFully(raw, cipherLen)
                ?: throw javax.crypto.AEADBadTagException("Unexpected end of encrypted backup")
            val nonce = nonceFor(chunkIndex)
            val aad = aadFor(chunkIndex, finalFlagByte)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            plainBuf = cipher.doFinal(cipherBytes)
            plainPos = 0
            chunkIndex++
            if (finalFlag == 1) {
                finalSeen = true
            }
        }

        private fun nonceFor(index: Long): ByteArray {
            val nonce = baseNonce.copyOf()
            val idxBytes = longBytes(index)
            for (i in 0 until 8) {
                nonce[4 + i] = (nonce[4 + i].toInt() xor (idxBytes[i].toInt() and 0xff)).toByte()
            }
            return nonce
        }

        private fun aadFor(index: Long, finalFlag: Byte): ByteArray {
            val aad = ByteArray(9)
            val idx = longBytes(index)
            System.arraycopy(idx, 0, aad, 0, 8)
            aad[8] = finalFlag
            return aad
        }
    }

    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun bytesInt(value: ByteArray): Int =
        (value[0].toInt() and 0xff shl 24) or
            (value[1].toInt() and 0xff shl 16) or
            (value[2].toInt() and 0xff shl 8) or
            (value[3].toInt() and 0xff)

    private fun longBytes(value: Long): ByteArray = byteArrayOf(
        (value ushr 56).toByte(),
        (value ushr 48).toByte(),
        (value ushr 40).toByte(),
        (value ushr 32).toByte(),
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun readFully(input: InputStream, length: Int): ByteArray? {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(out, offset, length - offset)
            if (count < 0) return null
            offset += count
        }
        return out
    }

    /** GCM reports a wrong password as an authentication-tag failure. */
    private fun Throwable.isBadTag(): Boolean {
        var current: Throwable? = this
        var depth = 0
        while (current != null && depth < 8) {
            if (current is javax.crypto.AEADBadTagException) return true
            current = current.cause
            depth++
        }
        return false
    }

    data class RestoreSummary(val books: Int, val files: Int)

    private companion object {
        const val FORMAT_VERSION = 1
        const val MAX_ARCHIVE_BYTES = 8L * 1024 * 1024 * 1024
        val CRYPTO_MAGIC = "CITIGEN1".toByteArray(Charsets.US_ASCII)
        // Same length as CRYPTO_MAGIC (8 bytes); final version byte bumped to 0x02.
        val CRYPTO_MAGIC_V2 = byteArrayOf(
            'C'.code.toByte(), 'I'.code.toByte(), 'T'.code.toByte(), 'I'.code.toByte(),
            'G'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 0x02,
        )
        const val CRYPTO_VERSION = 1
        const val PBKDF2_ITERATIONS = 210_000
        const val SALT_BYTES = 16
        const val IV_BYTES = 12
        const val CHUNK_SIZE = 256 * 1024
        const val MIN_CHUNK_SIZE = 1024
        const val MAX_CHUNK_SIZE = 4 * 1024 * 1024
    }
}
