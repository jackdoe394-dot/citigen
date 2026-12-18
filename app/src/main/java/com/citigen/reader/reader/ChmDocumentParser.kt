package com.citigen.reader.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jchmlib.ChmEnumerator
import org.jchmlib.ChmFile
import org.jchmlib.ChmUnitInfo
import org.jsoup.Jsoup
import java.io.File

/** CHM reader backed by the pure-Java jchmlib library. */
object ChmDocumentParser : DocumentParser {
    private val htmlExtensions = setOf("html", "htm", "xhtml")

    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        withContext(Dispatchers.IO) {
            val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "Document" }
            var chm: ChmFile? = null
            try {
                chm = ChmFile(file.absolutePath)
                val paths = LinkedHashSet<String>()
                chm.homeFile?.let(paths::add)
                chm.topicsFile?.let(paths::add)

                chm.enumerate(ChmFile.CHM_ENUMERATE_FILES, object : ChmEnumerator {
                    override fun enumerate(unit: ChmUnitInfo) {
                        val path = unit.path ?: return
                        if (path.substringAfterLast('.').lowercase() in htmlExtensions) {
                            paths.add(path)
                        }
                    }
                })

                val chapters = mutableListOf<DocumentChapter>()
                for (path in paths.take(MAX_PAGES)) {
                    val unit = runCatching { chm.resolveObject(path) }.getOrNull() ?: continue
                    val html = runCatching { chm.retrieveObjectAsString(unit) }.getOrNull() ?: continue
                    val text = Jsoup.parse(html).body().text().trim()
                    if (text.isBlank()) continue
                    val chapterTitle = runCatching { chm.getTitleOfObject(path) }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: path.substringAfterLast('/', path)
                    chapters += DocumentChapter(chapters.size, chapterTitle, text, text)
                }

                if (chapters.isEmpty()) {
                    ReaderDocument.Unsupported(
                        title = chm.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                        reason = "No readable HTML pages were found in this CHM file.",
                    )
                } else {
                    ReaderDocument.Textual(
                        title = chm.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                        chapters = chapters,
                        renderMode = TextRenderMode.PLAIN_TEXT,
                    )
                }
            } catch (error: Exception) {
                ReaderDocument.Unsupported(
                    title = fallbackTitle,
                    reason = "Could not read this CHM file: " +
                        (error.message ?: error.javaClass.simpleName),
                )
            } finally {
                runCatching { chm?.releaseLargeTopicsTree(true) }
            }
        }

    private const val MAX_PAGES = 200
}
