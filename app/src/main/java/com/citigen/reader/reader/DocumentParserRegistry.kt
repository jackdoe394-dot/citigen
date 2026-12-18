package com.citigen.reader.reader

import com.citigen.reader.data.model.BookFormat
import java.io.File

interface DocumentParser {
    suspend fun parse(file: File, displayName: String): ReaderDocument
}

class DocumentParserRegistry {
    private val textParser = TextDocumentParser
    private val htmlParser = HtmlDocumentParser
    private val docxParser = DocxDocumentParser
    private val epubParser = EpubDocumentParser
    private val pdfParser = PdfDocumentParser
    private val djvuParser = DjvuDocumentParser
    private val fb2Parser = Fb2DocumentParser
    private val markdownParser = MarkdownDocumentParser
    private val cbzParser = CbzDocumentParser
    private val cbrParser = CbrDocumentParser
    private val cb7Parser = Cb7DocumentParser
    private val docParser = DocDocumentParser
    private val rtfParser = RtfDocumentParser
    private val odtParser = OdtDocumentParser
    private val chmParser = ChmDocumentParser
    private val zipParser = ZipDocumentParser
    private val mobiParser = MobiDocumentParser

    fun get(format: BookFormat): DocumentParser = when (format) {
        BookFormat.TXT -> textParser
        BookFormat.HTML -> htmlParser
        BookFormat.DOCX -> docxParser
        BookFormat.EPUB -> epubParser
        BookFormat.PDF -> pdfParser
        BookFormat.DJVU -> djvuParser
        BookFormat.FB2 -> fb2Parser
        BookFormat.MD -> markdownParser
        BookFormat.CBZ -> cbzParser
        BookFormat.CBR, BookFormat.RAR -> cbrParser
        BookFormat.CB7 -> cb7Parser
        BookFormat.RTF -> rtfParser
        BookFormat.ODT -> odtParser
        BookFormat.CHM -> chmParser
        BookFormat.MOBI, BookFormat.AZW3 -> mobiParser
        BookFormat.ZIP -> zipParser
        BookFormat.DOC -> docParser
        BookFormat.UNKNOWN -> textParser
    }
}
