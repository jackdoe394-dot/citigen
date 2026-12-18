package com.citigen.reader.data.repository

import com.citigen.reader.data.dictionary.DocumentFormat

/**
 * One dictionary lookup opened from a reader. The sentence and location are
 * optional so the definition sheet can also be opened from the Dictionary tab.
 * [format] identifies the reader surface without changing the lookup path.
 */
data class DictionaryLookupRequest(
    val word: String,
    val sentence: String? = null,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val locator: String? = null,
    val format: DocumentFormat = DocumentFormat.OTHER,
)
