package com.citigen.reader.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Where a summary's content came from. Cached older summaries default to the book text. */
enum class SummaryProvenance {
    BOOK_TEXT,
    EXTERNAL_WEB,
}

/** A web page used to build an external summary. */
data class ExternalSource(
    val title: String,
    val url: String,
    /** Human-readable site name, for example "Wikipedia" or "Open Library". */
    val siteName: String,
    /** What kind of page this is, for example "Encyclopedia article". */
    val kind: String,
)

/** Structured book/chapter summary using Reading Assistant's summary shape. */
data class StructuredSummary(
    val coreThesis: String,
    val keyInsights: List<String>,
    val actionableTakeaways: List<String>,
    val whoItsFor: String,
    val chapterBreakdown: List<ChapterSummary> = emptyList(),
    val raw: String = "",
    /** BOOK_TEXT for summaries built from the file, EXTERNAL_WEB for web-derived summaries. */
    val provenance: SummaryProvenance = SummaryProvenance.BOOK_TEXT,
    /** Pages cited by an external summary, in citation order. Empty for book-text summaries. */
    val sources: List<ExternalSource> = emptyList(),
    /** Name of the web provider that produced an external summary. */
    val externalProvider: String = "",
)

data class ChapterSummary(
    val chapter: String,
    val summary: String,
)

/** Hierarchical mind map node returned by the AI mind-map tool. */
data class MindMapNode(
    val label: String,
    val children: List<MindMapNode> = emptyList(),
)

@Entity(tableName = "ai_interactions")
data class AiInteraction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int = -1,
    /** SUMMARY_BOOK, SUMMARY_CHAPTER, CHAT, EXPLAIN, DEFINE, TRANSLATE, TRANSLATE_CHAPTER, PERSPECTIVE, MIND_MAP */
    val kind: String,
    val title: String? = null,
    val prompt: String,
    val response: String,
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val KIND_SUMMARY_BOOK = "SUMMARY_BOOK"
        /** Web-derived summary stored separately from [KIND_SUMMARY_BOOK]. */
        const val KIND_SUMMARY_BOOK_EXTERNAL = "SUMMARY_BOOK_EXTERNAL"
        const val KIND_SUMMARY_CHAPTER = "SUMMARY_CHAPTER"
        const val KIND_CHAT = "CHAT"
        const val KIND_EXPLAIN = "EXPLAIN"
        const val KIND_DEFINE = "DEFINE"
        const val KIND_TRANSLATE = "TRANSLATE"
        const val KIND_TRANSLATE_CHAPTER = "TRANSLATE_CHAPTER"
        const val KIND_PERSPECTIVE = "PERSPECTIVE"
        const val KIND_MIND_MAP = "MIND_MAP"
    }
}
