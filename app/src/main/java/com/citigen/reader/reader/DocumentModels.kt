package com.citigen.reader.reader

enum class TextRenderMode { PLAIN_TEXT, HTML }

data class DocumentChapter(
    val index: Int,
    val title: String,
    val content: String,
    val plainText: String = content,
)

sealed class ReaderDocument {
    abstract val title: String
    abstract val author: String?
    abstract val chapterCount: Int
    abstract val pageCount: Int
    abstract val supportsTextSearch: Boolean

    data class Textual(
        override val title: String,
        override val author: String? = null,
        val chapters: List<DocumentChapter>,
        val renderMode: TextRenderMode,
    ) : ReaderDocument() {
        override val chapterCount: Int get() = chapters.size
        override val pageCount: Int get() = 0
        override val supportsTextSearch: Boolean get() = true
    }

    data class Epub(
        override val title: String,
        override val author: String? = null,
        val extractedDir: String,
        val spine: List<String>,
        /** Estimated from word count; EPUB is reflowable and has no fixed pages. */
        val estimatedPageCount: Int = 0,
    ) : ReaderDocument() {
        override val chapterCount: Int get() = spine.size.coerceAtLeast(1)
        override val pageCount: Int get() = estimatedPageCount
        override val supportsTextSearch: Boolean get() = false
    }

    data class Comic(
        override val title: String,
        val imagePaths: List<String>,
    ) : ReaderDocument() {
        override val author: String? = null
        override val chapterCount: Int get() = imagePaths.size.coerceAtLeast(1)
        override val pageCount: Int get() = imagePaths.size
        override val supportsTextSearch: Boolean get() = false
    }

    data class Djvu(
        override val title: String,
        val filePath: String,
        override val pageCount: Int,
    ) : ReaderDocument() {
        override val author: String? = null
        override val chapterCount: Int get() = 1
        override val supportsTextSearch: Boolean get() = false
    }

    data class Pdf(
        override val title: String,
        val filePath: String,
        override val pageCount: Int,
    ) : ReaderDocument() {
        override val author: String? = null
        override val chapterCount: Int get() = 1
        override val supportsTextSearch: Boolean get() = false
    }

    data class Unsupported(
        override val title: String,
        val reason: String,
    ) : ReaderDocument() {
        override val author: String? = null
        override val chapterCount: Int get() = 0
        override val pageCount: Int get() = 0
        override val supportsTextSearch: Boolean get() = false
    }
}

data class SearchResult(
    val chapterIndex: Int,
    val chapterTitle: String,
    val snippet: String,
    /** Page index for PDF/DjVu/Comic results; -1 for chapter-based documents. */
    val pageIndex: Int = -1,
)
