package com.citigen.reader.data.dictionary

/**
 * Bundled download sources. These are real, public, keyless mirrors; the old
 * placeholder example.com URLs are deliberately not used.
 */
object OfflineDictionaryCatalog {
    private const val FREE_DICT = "https://download.freedict.org/dictionaries"

    val entries: List<OfflineDictionaryCatalogEntry> = listOf(
        entry(
            id = "en-it",
            label = "English → Italian",
            source = "FreeDict / WikDict",
            wordCountLabel = "53,258 headwords",
            sizeLabel = "3.8 MB",
            pair = "eng-ita/2025.11.23/freedict-eng-ita-2025.11.23.dictd.tar.xz",
        ),
        entry(
            id = "it-en",
            label = "Italian → English",
            source = "FreeDict / WikDict",
            wordCountLabel = "29,660 headwords",
            sizeLabel = "1.5 MB",
            pair = "ita-eng/2025.11.23/freedict-ita-eng-2025.11.23.dictd.tar.xz",
        ),
        entry(
            id = "en-fr",
            label = "English → French",
            source = "FreeDict",
            wordCountLabel = "8,799 headwords",
            sizeLabel = "0.2 MB",
            pair = "eng-fra/0.1.6/freedict-eng-fra-0.1.6.dictd.tar.xz",
        ),
        entry(
            id = "fr-en",
            label = "French → English",
            source = "FreeDict",
            wordCountLabel = "8,505 headwords",
            sizeLabel = "0.2 MB",
            pair = "fra-eng/0.4.1/freedict-fra-eng-0.4.1.dictd.tar.xz",
        ),
        entry(
            id = "en-de",
            label = "English → German",
            source = "FreeDict",
            wordCountLabel = "460,315 headwords",
            sizeLabel = "18.3 MB",
            pair = "eng-deu/1.9-fd1/freedict-eng-deu-1.9-fd1.dictd.tar.xz",
            maximumEntries = 300_000,
        ),
        entry(
            id = "de-en",
            label = "German → English",
            source = "FreeDict",
            wordCountLabel = "517,534 headwords",
            sizeLabel = "20.0 MB",
            pair = "deu-eng/1.9-fd1/freedict-deu-eng-1.9-fd1.dictd.tar.xz",
            maximumEntries = 300_000,
        ),
        entry(
            id = "en-es",
            label = "English → Spanish",
            source = "FreeDict / WikDict",
            wordCountLabel = "64,258 headwords",
            sizeLabel = "4.8 MB",
            pair = "eng-spa/2025.11.23/freedict-eng-spa-2025.11.23.dictd.tar.xz",
        ),
        entry(
            id = "es-en",
            label = "Spanish → English",
            source = "FreeDict",
            wordCountLabel = "4,502 headwords",
            sizeLabel = "0.1 MB",
            pair = "spa-eng/0.3.1/freedict-spa-eng-0.3.1.dictd.tar.xz",
        ),
        entry(
            id = "en-pt",
            label = "English → Portuguese",
            source = "FreeDict",
            wordCountLabel = "15,766 headwords",
            sizeLabel = "0.4 MB",
            pair = "eng-por/0.3/freedict-eng-por-0.3.dictd.tar.xz",
        ),
        entry(
            id = "ar-en",
            label = "Arabic → English",
            source = "FreeDict",
            wordCountLabel = "52,996 headwords",
            sizeLabel = "1.4 MB",
            pair = "ara-eng/0.6.3/freedict-ara-eng-0.6.3.dictd.tar.xz",
        ),
        entry(
            id = "en-ar",
            label = "English → Arabic",
            source = "FreeDict",
            wordCountLabel = "87,424 headwords",
            sizeLabel = "1.5 MB",
            pair = "eng-ara/0.6.3/freedict-eng-ara-0.6.3.dictd.tar.xz",
        ),
        entry(
            id = "ja-en",
            label = "Japanese → English",
            source = "WikDict",
            wordCountLabel = "173,747 headwords",
            sizeLabel = "11.0 MB",
            pair = "jpn-eng/0.1/freedict-jpn-eng-0.1.dictd.tar.xz",
        ),
        OfflineDictionaryCatalogEntry(
            id = "zh-en",
            label = "Chinese → English",
            source = "CC-CEDICT",
            wordCountLabel = "~123,000 entries",
            sizeLabel = "3.7 MB",
            url = "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.zip",
            archiveFormat = DictionaryArchiveFormat.CC_CEDICT,
        ),
        entry(
            id = "de-it",
            label = "German → Italian",
            source = "FreeDict",
            wordCountLabel = "4,443 headwords",
            sizeLabel = "0.1 MB",
            pair = "deu-ita/0.2.1/freedict-deu-ita-0.2.1.dictd.tar.xz",
        ),
        OfflineDictionaryCatalogEntry(
            id = "en-en",
            label = "English → English",
            source = "GCIDE / Moby",
            wordCountLabel = "~180,000 entries",
            sizeLabel = "18.0 MB",
            url = "https://ftp.gnu.org/gnu/gcide/gcide-latest.zip",
            archiveFormat = DictionaryArchiveFormat.GCIDE,
        ),
        OfflineDictionaryCatalogEntry(
            id = "en-ro",
            label = "English → Romanian",
            source = "Wiktionary",
            wordCountLabel = "20,188 entries",
            sizeLabel = "1.3 MB",
            url = "https://raw.githubusercontent.com/open-dsl-dict/wiktionary-dict/master/src/en-ro-enwiktionary.txt",
            archiveFormat = DictionaryArchiveFormat.WIKTIONARY_GLOSS,
            maximumEntries = 30_000,
        ),
        OfflineDictionaryCatalogEntry(
            id = "ro-en",
            label = "Romanian → English",
            source = "Wiktionary / kaikki",
            wordCountLabel = "65,521 entries",
            sizeLabel = "13.3 MB",
            url = "https://raw.githubusercontent.com/bk111/stardict-Dictionaries/master/Romanian-English%20Wiktionary%20dictionary.tsv",
            archiveFormat = DictionaryArchiveFormat.WIKTIONARY_TSV,
            maximumEntries = 120_000,
        ),
        OfflineDictionaryCatalogEntry(
            id = "ro-ro",
            label = "Romanian → Romanian (dexonline)",
            source = "dexonline",
            wordCountLabel = "~150,000+ entries",
            sizeLabel = "8.6 MB",
            url = "https://dexonline.ro/update5.php?last=0",
            archiveFormat = DictionaryArchiveFormat.DEXONLINE_XML,
            maximumEntries = 350_000,
        ),
    )

    fun byId(id: String): OfflineDictionaryCatalogEntry? =
        entries.firstOrNull { it.id.equals(id, ignoreCase = true) }

    private fun entry(
        id: String,
        label: String,
        source: String,
        wordCountLabel: String,
        sizeLabel: String,
        pair: String,
        maximumEntries: Int = OfflineDictionaryCatalogEntry.DEFAULT_MAX_ENTRIES,
    ) = OfflineDictionaryCatalogEntry(
        id = id,
        label = label,
        source = source,
        wordCountLabel = wordCountLabel,
        sizeLabel = sizeLabel,
        url = "$FREE_DICT/$pair",
        archiveFormat = DictionaryArchiveFormat.DICT_D,
        maximumEntries = maximumEntries,
    )
}
