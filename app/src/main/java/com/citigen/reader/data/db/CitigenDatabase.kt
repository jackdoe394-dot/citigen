package com.citigen.reader.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.RoomDatabase.Callback
import androidx.room.RoomDatabase.JournalMode
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.citigen.reader.data.model.AiInteraction
import com.citigen.reader.data.model.Book
import com.citigen.reader.data.model.BookSubject
import com.citigen.reader.data.model.Bookmark
import com.citigen.reader.data.model.CivilizationFacts
import com.citigen.reader.data.model.DictionaryEntry
import com.citigen.reader.data.model.DownloadQueueItem
import com.citigen.reader.data.model.Highlight
import com.citigen.reader.data.model.LibraryIndexEntry
import com.citigen.reader.data.model.PageHistoryEvent
import com.citigen.reader.data.model.ReadingSession
import com.citigen.reader.data.model.ResearchResourceNote
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.model.VocabularyOccurrence
import com.citigen.reader.data.model.VocabularyReview
import com.citigen.reader.data.model.VocabularyWord

@Database(
    entities = [
        Book::class, Bookmark::class, Highlight::class, DictionaryEntry::class,
        AiInteraction::class, ReadingSession::class, PageHistoryEvent::class,
        VocabularyWord::class, VocabularyOccurrence::class, VocabularyReview::class,
        BookSubject::class, DownloadQueueItem::class, LibraryIndexEntry::class,
        ResearchResourceNote::class, TranslationJob::class, CivilizationFacts::class,
    ],
    version = 16,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CitigenDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun readingStatsDao(): ReadingStatsDao
    abstract fun vocabularyDao(): VocabularyDao
    abstract fun discoveryDao(): DiscoveryDao
    abstract fun downloadQueueDao(): DownloadQueueDao
    abstract fun libraryIndexDao(): LibraryIndexDao
    abstract fun researchResourceNoteDao(): ResearchResourceNoteDao
    abstract fun civilizationFactsDao(): CivilizationFactsDao
    abstract fun translationJobDao(): TranslationJobDao

    companion object {
        const val BACKUP_DATABASE_VERSION = 16

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE highlights ADD COLUMN pageIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE highlights ADD COLUMN category TEXT NOT NULL DEFAULT 'QUOTE'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS dictionary_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        word TEXT NOT NULL,
                        definition TEXT NOT NULL,
                        phonetic TEXT,
                        bookId TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS ai_interactions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId TEXT NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        kind TEXT NOT NULL,
                        title TEXT,
                        prompt TEXT NOT NULL,
                        response TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE highlights ADD COLUMN locatorJson TEXT")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reading_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId TEXT NOT NULL,
                        startedAt INTEGER NOT NULL,
                        endedAt INTEGER,
                        lastEventAt INTEGER NOT NULL,
                        pagesRead INTEGER NOT NULL,
                        source TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reading_sessions_bookId ON reading_sessions (bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reading_sessions_startedAt ON reading_sessions (startedAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS page_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId TEXT NOT NULL,
                        sessionId INTEGER,
                        chapterIndex INTEGER NOT NULL,
                        pageIndex INTEGER NOT NULL,
                        progress REAL NOT NULL,
                        locatorJson TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_page_history_bookId ON page_history (bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_page_history_createdAt ON page_history (createdAt)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vocabulary_words (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        word TEXT NOT NULL,
                        normalized TEXT NOT NULL,
                        language TEXT NOT NULL,
                        definition TEXT,
                        translationLanguage TEXT,
                        notes TEXT NOT NULL DEFAULT '',
                        contextSentence TEXT,
                        bookId TEXT,
                        locator TEXT,
                        addedAt INTEGER NOT NULL,
                        dueAt INTEGER NOT NULL,
                        reviewedAt INTEGER,
                        streak INTEGER NOT NULL DEFAULT 0,
                        intervalMinutes INTEGER NOT NULL DEFAULT 0,
                        repetitions INTEGER NOT NULL DEFAULT 0,
                        definitionEdited INTEGER NOT NULL DEFAULT 0,
                        searchText TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_vocabulary_words_normalized_language " +
                        "ON vocabulary_words (normalized, language)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocabulary_words_dueAt ON vocabulary_words (dueAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vocabulary_occurrences (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        wordId INTEGER NOT NULL,
                        bookId TEXT NOT NULL DEFAULT '',
                        bookTitle TEXT NOT NULL DEFAULT '',
                        locationKey TEXT NOT NULL DEFAULT '',
                        locator TEXT,
                        sentence TEXT,
                        lastSeenAt INTEGER NOT NULL,
                        encounters INTEGER NOT NULL DEFAULT 1,
                        occurrenceKey TEXT NOT NULL DEFAULT '',
                        FOREIGN KEY(wordId) REFERENCES vocabulary_words(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocabulary_occurrences_wordId ON vocabulary_occurrences (wordId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocabulary_occurrences_bookId ON vocabulary_occurrences (bookId)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_vocabulary_occurrences_wordId_occurrenceKey " +
                        "ON vocabulary_occurrences (wordId, occurrenceKey)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vocabulary_reviews (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        wordId INTEGER NOT NULL,
                        rating TEXT NOT NULL,
                        reviewedAt INTEGER NOT NULL,
                        intervalMinutes INTEGER NOT NULL,
                        dueAt INTEGER NOT NULL,
                        firstReview INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(wordId) REFERENCES vocabulary_words(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocabulary_reviews_wordId ON vocabulary_reviews (wordId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocabulary_reviews_reviewedAt ON vocabulary_reviews (reviewedAt)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN coverPath TEXT")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_subjects (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId TEXT NOT NULL,
                        subject TEXT NOT NULL,
                        normalized TEXT NOT NULL,
                        source TEXT NOT NULL,
                        weight REAL NOT NULL,
                        fetchedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_book_subjects_bookId_normalized " +
                        "ON book_subjects (bookId, normalized)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_book_subjects_bookId " +
                        "ON book_subjects (bookId)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recommendations (
                        id TEXT NOT NULL,
                        seedBookId TEXT,
                        seedTitle TEXT,
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        author TEXT,
                        authorKey TEXT,
                        catalogSource TEXT NOT NULL,
                        catalogId TEXT NOT NULL,
                        catalogUrl TEXT,
                        coverUrl TEXT,
                        description TEXT,
                        subjectsJson TEXT,
                        series TEXT,
                        seriesIndex TEXT,
                        language TEXT,
                        year INTEGER,
                        score REAL NOT NULL,
                        reasons TEXT,
                        aiWhy TEXT,
                        downloadUrl TEXT,
                        downloadFormat TEXT,
                        downloadSource TEXT,
                        dismissed INTEGER NOT NULL,
                        addedBookId TEXT,
                        createdAt INTEGER NOT NULL,
                        refreshedAt INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_recommendations_seedBookId " +
                        "ON recommendations (seedBookId)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_recommendations_kind " +
                        "ON recommendations (kind)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_recommendations_dismissed " +
                        "ON recommendations (dismissed)",
                )
            }
        }

        /** Discover was removed; its cache table is no longer used. */
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS recommendations")
            }
        }

        /** Persistent background download queue for Find books. */
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_queue` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `detailUrl` TEXT,
                        `downloadUrl` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `progress` REAL NOT NULL,
                        `error` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Full-text index over the user's own library content. */
        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `library_index` USING FTS4(" +
                        "`kind` TEXT NOT NULL, `refId` TEXT NOT NULL, " +
                        "`bookId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL, `locator` TEXT NOT NULL)",
                )
            }
        }

        /** Favorites and research notes for the research directory. */
        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `research_resource_notes` (
                        `resourceId` TEXT NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`resourceId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Whole-book translation jobs with their checkpoint state. */
        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `translation_jobs` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `bookTitle` TEXT NOT NULL,
                        `targetLanguageCode` TEXT NOT NULL,
                        `targetLanguageName` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `totalSegments` INTEGER NOT NULL,
                        `doneSegments` INTEGER NOT NULL,
                        `message` TEXT,
                        `epubPath` TEXT,
                        `savedBookId` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** The translation dialog can now pick the source language too. */
        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE translation_jobs ADD COLUMN sourceLanguageCode TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE translation_jobs ADD COLUMN sourceLanguageName TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        /** The translation dialog can now override the engine and batch size. */
        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE translation_jobs ADD COLUMN engineOverride TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE translation_jobs ADD COLUMN batchScale REAL NOT NULL DEFAULT 1.0",
                )
            }
        }

        /** Cached native History / Mythology / Artifacts panels per civilization. */
        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `civilization_facts` (
                        `civilizationId` TEXT NOT NULL,
                        `historySummary` TEXT NOT NULL,
                        `mythologyAndReligion` TEXT NOT NULL,
                        `artifactsJson` TEXT NOT NULL,
                        `cachedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`civilizationId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        @Volatile
        private var instance: CitigenDatabase? = null

        fun get(context: Context): CitigenDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CitigenDatabase::class.java,
                    "citigen.db",
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(
                        object : Callback() {
                            override fun onOpen(db: SupportSQLiteDatabase) {
                                super.onOpen(db)
                                // Pragmas that return a result row (busy_timeout, mmap_size) must use query() on Android SQLite.
                                runCatching { db.execSQL("PRAGMA foreign_keys = ON") }
                                runCatching { db.execSQL("PRAGMA synchronous = NORMAL") }
                                runCatching { db.query("PRAGMA busy_timeout = 5000").use { it.moveToFirst() } }
                                runCatching { db.execSQL("PRAGMA cache_size = -4000") }
                                runCatching { db.execSQL("PRAGMA temp_store = MEMORY") }
                                runCatching { db.query("PRAGMA mmap_size = 0").use { it.moveToFirst() } }
                            }
                        },
                    )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                        MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                        MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15,
                        MIGRATION_15_16,
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
