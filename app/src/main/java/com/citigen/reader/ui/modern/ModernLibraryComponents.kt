package com.citigen.reader.ui.modern

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.repository.LibraryLayout

@Composable
fun ModernLibraryLayoutBar(
    current: LibraryLayout,
    onSelect: (LibraryLayout) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        LibraryLayout.BOOKCASE to "Shelf",
        LibraryLayout.BRIEF to "Brief",
        LibraryLayout.FULL to "Full",
        LibraryLayout.THUMBNAILS to "Thumbs",
        LibraryLayout.GRID to "Grid",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ModernTokens.CardSurface,
        border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (layout, label) ->
                val selected = layout == current
                Surface(
                    onClick = { onSelect(layout) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ModernTokens.AccentEmerald.copy(alpha = 0.22f) else ModernTokens.CardSurface,
                    contentColor = if (selected) ModernTokens.AccentEmerald else ModernTokens.TextSecondary,
                    border = if (selected) BorderStroke(1.dp, ModernTokens.AccentEmerald) else null,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}
