package com.citigen.reader.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

fun highlightedText(
    text: String,
    query: String,
    highlight: SpanStyle,
): AnnotatedString = buildAnnotatedString {
    append(text)
    if (query.isBlank()) return@buildAnnotatedString

    var startIndex = 0
    while (true) {
        val index = text.indexOf(query, startIndex, ignoreCase = true)
        if (index < 0) break
        addStyle(highlight, index, index + query.length)
        startIndex = index + query.length
    }
}
