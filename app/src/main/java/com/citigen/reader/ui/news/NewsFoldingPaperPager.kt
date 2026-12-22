package com.citigen.reader.ui.news
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.citigen.reader.ui.LocalizedText as Text
import kotlin.math.abs

/**
 * Vertical bottom-to-top folding-paper pager for the News Flip view.
 * Swiping UP folds the current sheet upward and unfolds the next story from the bottom.
 */
@Composable
fun <T> NewsFoldingPaperPager(
    items: List<T>,
    key: (T) -> Any,
    isTranslating: (T) -> Boolean,
    isTranslated: (T) -> Boolean,
    onRead: (T) -> Unit,
    onOpenBrowser: (T) -> Unit,
    onToggleTranslate: (T) -> Unit,
    cardContent: @Composable (item: T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { items.size })

    VerticalPager(
        state = pagerState,
        key = { index -> key(items[index]) },
        modifier = modifier.fillMaxSize(),
    ) { page ->
        val item = items[page]
        // Negative = current page being pushed UP; Positive = next page unfolding from BOTTOM
        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
            .coerceIn(-1f, 1f)
        val absOffset = abs(pageOffset)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp, vertical = 4.dp)
                .graphicsLayer {
                    cameraDistance = 18f * density
                    if (pageOffset < 0f) {
                        // Outgoing sheet folds upward around the top edge
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        rotationX = pageOffset * 72f
                    } else {
                        // Incoming sheet unfolds upward from the bottom edge
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        rotationX = pageOffset * 72f
                    }
                    val scale = 1f - (absOffset * 0.05f)
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - absOffset * 0.35f).coerceIn(0.25f, 1f)
                },
        ) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            cardContent(item)
                        }

                        Spacer(Modifier.height(8.dp))

                        // Bottom action bar: Read, Browser, Translate (Next button removed)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val pad = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            val st = MaterialTheme.typography.labelMedium
                            Button(onClick = { onRead(item) }, contentPadding = pad, modifier = Modifier.weight(0.85f).height(38.dp)) {
                                Text("Read", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = st)
                            }
                            OutlinedButton(onClick = { onOpenBrowser(item) }, contentPadding = pad, modifier = Modifier.weight(1f).height(38.dp)) {
                                Text("Browser", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = st)
                            }
                            OutlinedButton(onClick = { onToggleTranslate(item) }, enabled = !isTranslating(item), contentPadding = pad, modifier = Modifier.weight(1.15f).height(38.dp)) {
                                val lbl = when { isTranslating(item) -> "Translating…"; isTranslated(item) -> "Original"; else -> "Translate" }
                                Text(lbl, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = st)
                            }
                        }
                    }

                    // Dynamic paper-crease shadow overlay during the fold
                    if (absOffset > 0.01f) {
                        val shadowAlpha = (absOffset * 0.45f).coerceIn(0f, 0.45f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.verticalGradient(
                                        colors = if (pageOffset < 0f) {
                                            listOf(Color.Black.copy(alpha = shadowAlpha), Color.Transparent)
                                        } else {
                                            listOf(Color.Transparent, Color.Black.copy(alpha = shadowAlpha))
                                        },
                                    ),
                                ),
                        )
                    }
                }
            }
        }
    }
}
