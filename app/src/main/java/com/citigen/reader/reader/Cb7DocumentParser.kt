package com.citigen.reader.reader

import java.io.File

object Cb7DocumentParser : DocumentParser {
    override suspend fun parse(file: File, displayName: String): ReaderDocument =
        ReaderDocument.Unsupported(
            title = displayName.substringBeforeLast('.').ifBlank { "Document" },
            reason = "CB7 (7-Zip comic) is not implemented yet. It needs a 7-Zip extraction library (Phase 2).",
        )
}
