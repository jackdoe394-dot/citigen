package com.citigen.reader.data.dictionary

/** Reader surface a word came from. Keeps one lookup path for every format. */
enum class DocumentFormat(val displayName: String) {
    PDF("PDF"),
    DJVU("DjVu"),
    EPUB("EPUB"),
    DOC("DOC"),
    MOBI("MOBI"),
    OTHER("Book"),
    UNKNOWN("Text");

    companion object {
        fun from(value: String?): DocumentFormat = entries.firstOrNull {
            it.name.equals(value.orEmpty(), ignoreCase = true) ||
                it.displayName.equals(value.orEmpty(), ignoreCase = true)
        } ?: UNKNOWN
    }
}

/** Archive payload layout. Custom archives are sniffed from their contents. */
enum class DictionaryArchiveFormat {
    DICT_D,
    CC_CEDICT,
    GCIDE,
    WIKTIONARY_GLOSS,
    WIKTIONARY_TSV,
    DEXONLINE_XML,
    PLAIN_TEXT,
    UNKNOWN,
}

data class OfflineDictionaryCatalogEntry(
    val id: String,
    val label: String,
    val source: String,
    val wordCountLabel: String,
    val sizeLabel: String,
    val url: String,
    val archiveFormat: DictionaryArchiveFormat = DictionaryArchiveFormat.DICT_D,
    val maximumEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    val fileName: String get() = "$id.${url.archiveExtension()}"

    companion object {
        const val DEFAULT_MAX_ENTRIES = 220_000
    }
}

data class InstalledDictionary(
    val id: String,
    val label: String,
    val source: String,
    val entryCount: Int,
    val sizeBytes: Long,
    val format: DictionaryArchiveFormat,
    val installedAt: Long,
)

data class DictionaryEntryMatch(
    val word: String,
    val definition: String,
    val dictionaryId: String,
    val dictionaryLabel: String,
    val source: String,
)

data class DictionaryInstallProgress(
    val dictionaryId: String,
    val label: String,
    val stage: String,
    val fraction: Float,
)

private fun String.archiveExtension(): String = when {
    endsWith(".tar.xz", ignoreCase = true) -> "tar.xz"
    endsWith(".tar.gz", ignoreCase = true) -> "tar.gz"
    endsWith(".tgz", ignoreCase = true) -> "tgz"
    endsWith(".zip", ignoreCase = true) -> "zip"
    endsWith(".dict.dz", ignoreCase = true) -> "dict.dz"
    else -> "bin"
}
