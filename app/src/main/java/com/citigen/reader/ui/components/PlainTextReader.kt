package com.citigen.reader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.citigen.reader.data.repository.ReaderSettings
import com.citigen.reader.reader.DocumentChapter
import com.citigen.reader.ui.theme.fontFamilyFor

@Composable
fun PlainTextReader(
    chapter: DocumentChapter?,
    settings: ReaderSettings,
    query: String,
    modifier: Modifier = Modifier,
) {
    if (chapter == null) return
    val highlightStyle = SpanStyle(
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    val annotated = remember(chapter.plainText, query, highlightStyle) {
        highlightedText(chapter.plainText, query, highlightStyle)
    }
    val fontFamily = fontFamilyFor(settings)

    SelectionContainer {
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        ) {
            item {
                Text(
                    text = annotated,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = settings.fontSizeSp.sp,
                    lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                    fontFamily = fontFamily,
                )
            }
        }
    }
}

@Composable
fun AllPlainTextReader(
    chapters: List<DocumentChapter>,
    settings: ReaderSettings,
    query: String,
    currentChapter: Int,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val fontFamily = fontFamilyFor(settings)
    val highlightStyle = SpanStyle(
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )

    LaunchedEffect(currentChapter) {
        val itemIndex = (currentChapter * 2).coerceIn(0, (chapters.size * 2 - 1).coerceAtLeast(0))
        coroutineScope.launch { listState.animateScrollToItem(itemIndex) }
    }

    SelectionContainer {
        LazyColumn(
            state = listState,
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            chapters.forEachIndexed { index, chapter ->
                item(key = "title-$index") {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                item(key = "content-$index") {
                    Text(
                        text = highlightedText(chapter.plainText, query, highlightStyle),
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                        fontFamily = fontFamily,
                    )
                }
            }
        }
    }
}
