package com.citigen.reader.data.scientific

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object WebArticlePdfRenderer {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 48f
    private const val MARGIN_TOP = 54f
    private const val MARGIN_BOTTOM = 54f
    private const val CONTENT_WIDTH = (PAGE_WIDTH - (MARGIN_X * 2)).toInt()

    private data class StyledBlock(
        val text: String,
        val paint: TextPaint,
        val indentX: Float = 0f,
        val spaceBefore: Float = 0f,
        val spaceAfter: Float = 8f,
        val drawQuoteBar: Boolean = false,
    )

    suspend fun renderToPdf(
        extracted: ExtractedWebArticle,
        targetFile: File,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            targetFile.parentFile?.mkdirs()
            val document = PdfDocument()

            try {
                val blocks = buildBlocks(extracted)
                var pageNumber = 1
                var page = startNewPage(document, pageNumber)
                var canvas = page.canvas
                var cursorY = MARGIN_TOP
                val maxY = PAGE_HEIGHT - MARGIN_BOTTOM

                val quoteBarPaint = Paint().apply {
                    color = Color.LTGRAY
                    strokeWidth = 3f
                }

                for (block in blocks) {
                    val availableWidth = (CONTENT_WIDTH - block.indentX).toInt()
                        .coerceAtLeast(100)
                    val layout = StaticLayout.Builder
                        .obtain(block.text, 0, block.text.length, block.paint, availableWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(2f, 1.15f)
                        .setIncludePad(false)
                        .build()

                    cursorY += block.spaceBefore

                    for (lineIndex in 0 until layout.lineCount) {
                        val lineHeight = (layout.getLineBottom(lineIndex) -
                            layout.getLineTop(lineIndex)).toFloat()

                        if (cursorY + lineHeight > maxY) {
                            drawPageFooter(canvas, pageNumber)
                            document.finishPage(page)
                            pageNumber++
                            page = startNewPage(document, pageNumber)
                            canvas = page.canvas
                            cursorY = MARGIN_TOP
                        }

                        val lineText = block.text.substring(
                            layout.getLineStart(lineIndex),
                            layout.getLineEnd(lineIndex),
                        ).trimEnd('\n')

                        if (block.drawQuoteBar) {
                            canvas.drawLine(
                                MARGIN_X + 4f,
                                cursorY,
                                MARGIN_X + 4f,
                                cursorY + lineHeight,
                                quoteBarPaint,
                            )
                        }

                        val baseline = cursorY - layout.getLineAscent(lineIndex)
                        canvas.drawText(lineText, MARGIN_X + block.indentX, baseline, block.paint)
                        cursorY += lineHeight
                    }

                    cursorY += block.spaceAfter
                }

                drawPageFooter(canvas, pageNumber)
                document.finishPage(page)

                val tempFile = File(targetFile.absolutePath + ".tmp")
                FileOutputStream(tempFile).use { out ->
                    document.writeTo(out)
                    out.flush()
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) error("Could not save rendered PDF file.")
                targetFile
            } finally {
                document.close()
            }
        }
    }

    private fun startNewPage(document: PdfDocument, pageNumber: Int): PdfDocument.Page =
        document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())

    private fun drawPageFooter(canvas: android.graphics.Canvas, pageNumber: Int) {
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("— $pageNumber —", PAGE_WIDTH / 2f, PAGE_HEIGHT - 24f, footerPaint)
    }

    private fun buildBlocks(extracted: ExtractedWebArticle): List<StyledBlock> {
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
            typeface = Typeface.SANS_SERIF
        }
        val h1Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 15f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val h2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = Typeface.SERIF
        }
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
        }

        val blocks = mutableListOf(
            StyledBlock(text = extracted.title, paint = titlePaint, spaceAfter = 6f),
            StyledBlock(
                text = "Source: ${extracted.sourceUrl}",
                paint = metaPaint,
                spaceAfter = 16f,
            ),
        )

        var inCodeBlock = false
        val codeBuffer = StringBuilder()

        extracted.markdown.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("```")) {
                if (inCodeBlock && codeBuffer.isNotEmpty()) {
                    blocks += StyledBlock(
                        codeBuffer.toString().trimEnd(),
                        codePaint,
                        indentX = 12f,
                        spaceBefore = 4f,
                        spaceAfter = 10f,
                    )
                    codeBuffer.clear()
                }
                inCodeBlock = !inCodeBlock
                return@forEach
            }
            if (inCodeBlock) {
                codeBuffer.appendLine(rawLine)
                return@forEach
            }
            if (line.isBlank()) return@forEach

            when {
                line.startsWith("### ") -> blocks += StyledBlock(
                    line.removePrefix("### ").trim(),
                    h2Paint,
                    spaceBefore = 10f,
                    spaceAfter = 4f,
                )
                line.startsWith("## ") -> blocks += StyledBlock(
                    line.removePrefix("## ").trim(),
                    h2Paint,
                    spaceBefore = 12f,
                    spaceAfter = 6f,
                )
                line.startsWith("# ") -> blocks += StyledBlock(
                    line.removePrefix("# ").trim(),
                    h1Paint,
                    spaceBefore = 14f,
                    spaceAfter = 6f,
                )
                line.startsWith("> ") -> blocks += StyledBlock(
                    line.removePrefix("> ").trim(),
                    quotePaint,
                    indentX = 16f,
                    spaceBefore = 4f,
                    spaceAfter = 8f,
                    drawQuoteBar = true,
                )
                line.startsWith("• ") || line.startsWith("- ") -> blocks += StyledBlock(
                    "• " + line.removePrefix("• ").removePrefix("- ").trim(),
                    bodyPaint,
                    indentX = 14f,
                    spaceAfter = 4f,
                )
                else -> blocks += StyledBlock(line, bodyPaint, spaceAfter = 8f)
            }
        }
        return blocks
    }
}
