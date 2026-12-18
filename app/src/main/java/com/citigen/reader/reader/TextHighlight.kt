package com.citigen.reader.reader

/** Maps a search phrase to the OCR word boxes that should be highlighted. */
object TextHighlight {
    /**
     * Word indices covered by [query]. Single words, multiple words, and
     * phrases spanning line breaks are supported because the OCR layer keeps
     * words in reading order.
     */
    fun wordIndices(query: String, words: List<OcrWord>): Set<Int> {
        val needle = query.trim().replace(Regex("\\s+"), " ")
        if (needle.isEmpty() || words.isEmpty()) return emptySet()

        val spans = ArrayList<Pair<Int, Int>>(words.size)
        val text = buildString {
            words.forEachIndexed { index, word ->
                if (index > 0) append(' ')
                val start = length
                append(word.text)
                spans += start to length
            }
        }

        val hits = HashSet<Int>()
        var from = 0
        while (from <= text.length - needle.length) {
            val found = text.indexOf(needle, from, ignoreCase = true)
            if (found < 0) break
            val end = found + needle.length
            spans.forEachIndexed { index, (start, stop) ->
                if (start < end && stop > found) hits += index
            }
            from = found + 1
        }
        if (hits.isEmpty()) {
            // Fallback for OCR word order that differs from the sidecar text.
            words.forEachIndexed { index, word ->
                if (word.text.contains(needle, ignoreCase = true)) hits += index
            }
        }
        return hits
    }
}
