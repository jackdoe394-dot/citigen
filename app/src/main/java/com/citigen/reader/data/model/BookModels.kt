package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

enum class BookFormat(val displayName: String, val extensions: Set<String>) {
    TXT("Text", setOf("txt", "text")),
    DOC("Word (legacy)", setOf("doc")),
    DOCX("Word", setOf("docx")),
    HTML("HTML", setOf("html", "htm", "xhtml")),
    PDF("PDF", setOf("pdf")),
    EPUB("EPUB", setOf("epub")),
    DJVU("DjVu", setOf("djvu", "djv")),
    FB2("FictionBook", setOf("fb2")),
    MOBI("Mobipocket", setOf("mobi", "prc")),
    AZW3("Kindle", setOf("azw3", "azw")),
    RTF("Rich Text", setOf("rtf")),
    ODT("OpenDocument", setOf("odt")),
    MD("Markdown", setOf("md", "markdown")),
    CBZ("Comic ZIP", setOf("cbz")),
    CBR("Comic RAR", setOf("cbr")),
    RAR("RAR archive", setOf("rar")),
    CB7("Comic 7Z", setOf("cb7")),
    CHM("Compiled HTML", setOf("chm")),
    ZIP("Archive", setOf("zip")),
    UNKNOWN("Unknown", emptySet());

    companion object {
        fun fromFileName(fileName: String): BookFormat {
            val extension = fileName.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { extension in it.extensions } ?: UNKNOWN
        }

        /** Fallback for share intents whose display name has no usable extension. */
        fun fromMimeType(mimeType: String?): BookFormat {
            val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            return when (mime) {
                "text/plain" -> TXT
                "text/html", "application/xhtml+xml" -> HTML
                "text/markdown", "text/x-markdown" -> MD
                "text/rtf", "application/rtf" -> RTF
                "application/pdf" -> PDF
                "application/epub+zip" -> EPUB
                "application/msword" -> DOC
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DOCX
                "application/vnd.oasis.opendocument.text" -> ODT
                "application/x-djvu", "image/vnd.djvu" -> DJVU
                "application/x-fictionbook+xml" -> FB2
                "application/x-mobipocket-ebook" -> MOBI
                "application/x-mobi8-ebook", "application/vnd.amazon.ebook" -> AZW3
                "application/zip", "application/x-zip", "application/x-zip-compressed",
                "application/comic+zip", "application/x-cbz" -> ZIP
                "application/x-rar-compressed", "application/vnd.rar", "application/x-cbr",
                "application/vnd.comicbook-rar" -> RAR
                "application/x-7z-compressed" -> CB7
                "application/vnd.ms-htmlhelp", "application/x-chm" -> CHM
                else -> UNKNOWN
            }
        }
    }
}

@Entity(tableName = "books")
data class Book(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val author: String? = null,
    val format: BookFormat,
    val filePath: String,
    val sourceUri: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long? = null,
    val progress: Float = 0f,
    val pageCount: Int = 0,
    val chapterCount: Int = 0,
    /** Absolute path to a locally cached cover JPEG, when one has been resolved. */
    val coverPath: String? = null,
)

/** Treats any .epub file as an EPUB even if an older import misclassified it. */
val Book.isEpub: Boolean
    get() = format == BookFormat.EPUB ||
        filePath.substringAfterLast('.').equals("epub", ignoreCase = true)

@Entity(tableName = "bookmarks")
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val label: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "highlights")
data class Highlight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int,
    val pageIndex: Int = 0,
    val text: String,
    val note: String? = null,
    val color: String = "YELLOW",
    val category: String = CATEGORY_QUOTE,
    val createdAt: Long = System.currentTimeMillis(),
    /** Exact Readium locator, when the annotation came from an EPUB selection. */
    val locatorJson: String? = null,
) {
    companion object {
        const val CATEGORY_QUOTE = "QUOTE"
        const val CATEGORY_NOTE = "NOTE"
        const val CATEGORY_REVIEW = "REVIEW"
    }
}

@Entity(tableName = "dictionary_entries")
data class DictionaryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val word: String,
    val definition: String,
    val phonetic: String? = null,
    val bookId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)
