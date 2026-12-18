package com.citigen.reader.reader

import com.github.axet.djvulibre.DjvuLibre
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Word boxes for DjVu pages, in the same normalized 0..1 page coordinates used
 * by PDF/OCR selection.
 *
 * The continuous reader keeps one [com.citigen.reader.ui.components.DjvuSelectionController]
 * for the whole document. Page views register the words they already extracted
 * while rendering; this helper fills the gaps when a selection has to include a
 * page that has not been rendered yet (for example "Select all pages").
 */
object DjvuTextWords {

    /** Native DjVuLibre text layer for one page, ordered for stable selection. */
    fun words(path: String, pageIndex: Int): List<OcrWord> = DjvuNative.withLock {
        val stream = FileInputStream(path)
        var document: DjvuLibre? = null
        try {
            // The constructor calls create(); do not call it again.
            document = DjvuLibre(stream.fd)
            val count = document.getPagesCount().coerceAtLeast(1)
            val page = pageIndex.coerceIn(0, count - 1)
            nativeWords(document, page).ifEmpty {
                TextExtractor.cachedOcrWordsForPath(path, page)
            }.let(::normalize)
        } catch (t: Throwable) {
            TextExtractor.cachedOcrWordsForPath(path, pageIndex).let(::normalize)
        } finally {
            runCatching { document?.close() }
            runCatching { stream.close() }
        }
    }

    /**
     * Converts DjVuLibre page-space rectangles into normalized OcrWord boxes.
     *
     * Word zones are the best source, but some DjVu text layers only carry
     * character or line zones. Falling back to those keeps older/internet
     * archive books selectable instead of leaving the page with no text at all.
     */
    fun nativeWords(document: DjvuLibre, page: Int): List<OcrWord> {
        val info = document.getPageInfo(page)
        val pageWidth = info.width.coerceAtLeast(1)
        val pageHeight = info.height.coerceAtLeast(1)

        zones(document, page, DjvuLibre.ZONE_WORD, pageWidth, pageHeight).let { words ->
            if (words.isNotEmpty()) return words
        }
        zones(document, page, DjvuLibre.ZONE_CHARACTER, pageWidth, pageHeight).let { chars ->
            if (chars.isNotEmpty()) return mergeCharacters(chars)
        }
        zones(document, page, DjvuLibre.ZONE_LINE, pageWidth, pageHeight).let { lines ->
            if (lines.isNotEmpty()) return splitLines(lines)
        }
        return emptyList()
    }

    /** One DjVuLibre zone type as normalized boxes, in native order. */
    private fun zones(
        document: DjvuLibre,
        page: Int,
        zone: Int,
        pageWidth: Int,
        pageHeight: Int,
    ): List<OcrWord> {
        val layer = runCatching { document.getText(page, zone) }.getOrNull()
            ?: return emptyList()
        val texts = layer.text.orEmpty()
        val rects = layer.bounds.orEmpty()
        return texts.indices.mapNotNull { index ->
            val rect = rects.getOrNull(index) ?: return@mapNotNull null
            val text = texts[index]
            if (text.isBlank()) return@mapNotNull null
            OcrWord(
                text = text,
                left = (rect.left.toFloat() / pageWidth).coerceIn(0f, 1f),
                top = (rect.top.toFloat() / pageHeight).coerceIn(0f, 1f),
                right = (rect.right.toFloat() / pageWidth).coerceIn(0f, 1f),
                bottom = (rect.bottom.toFloat() / pageHeight).coerceIn(0f, 1f),
            )
        }
    }

    /**
     * Groups character zones into words. DjVu text chunks often expose one box
     * per glyph, so consecutive glyphs on the same line are merged until a
     * whitespace glyph or a visible gap marks a word boundary.
     */
    private fun mergeCharacters(chars: List<OcrWord>): List<OcrWord> {
        val result = mutableListOf<OcrWord>()
        val text = StringBuilder()
        var left = 0f
        var top = 0f
        var right = 0f
        var bottom = 0f

        fun flush() {
            val value = text.toString().trim()
            if (value.isNotEmpty() && right > left && bottom > top) {
                result += OcrWord(value, left, top, right, bottom)
            }
            text.clear()
            left = 0f
            top = 0f
            right = 0f
            bottom = 0f
        }

        for (word in chars) {
            val glyph = word.text
            if (glyph.isBlank()) {
                flush()
                continue
            }
            if (text.isNotEmpty()) {
                val height = (bottom - top).coerceAtLeast(1f)
                val glyphWidth = (word.right - word.left).coerceAtLeast(0.001f)
                val sameLine = abs(word.top - top) <= height * 0.6f
                val gap = word.left - right
                val tooFar = gap > (glyphWidth * 1.2f).coerceAtLeast(0.008f)
                if (!sameLine || tooFar) flush()
            }
            if (text.isEmpty()) {
                left = word.left
                top = word.top
                right = word.right
                bottom = word.bottom
            } else {
                left = minOf(left, word.left)
                top = minOf(top, word.top)
                right = maxOf(right, word.right)
                bottom = maxOf(bottom, word.bottom)
            }
            text.append(glyph)
        }
        flush()
        return result
    }

    /**
     * Splits line zones into word boxes by distributing the line rectangle
     * proportionally over its tokens. Used only when a layer has no word or
     * character zones, where approximate boxes are still better than none.
     */
    private fun splitLines(lines: List<OcrWord>): List<OcrWord> {
        val result = mutableListOf<OcrWord>()
        for (line in lines) {
            val tokens = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            if (tokens.size == 1) {
                result += line.copy(text = tokens.first())
                continue
            }
            val total = tokens.sumOf { it.length }.coerceAtLeast(1)
            val width = (line.right - line.left).coerceAtLeast(0.001f)
            var x = line.left
            for (token in tokens) {
                val tokenWidth = width * token.length / total
                result += OcrWord(
                    text = token,
                    left = x,
                    top = line.top,
                    right = (x + tokenWidth).coerceAtMost(line.right),
                    bottom = line.bottom,
                )
                x += tokenWidth
            }
        }
        return result
    }

    /**
     * Stable top-to-bottom, left-to-right order. The highlight, the selected
     * text and Copy all walk this same list, so they can never disagree.
     */
    fun normalize(words: List<OcrWord>): List<OcrWord> = words.sortedWith(
        compareBy<OcrWord> { (it.top * 100f).roundToInt() }.thenBy { it.left },
    )
}
