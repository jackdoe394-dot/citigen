package com.citigen.reader.ui.modern

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class ReaderAccentProfile(val color: Color) {
    PDF(ModernTokens.AccentEmerald),
    DJVU(ModernTokens.AccentAmber),
    EPUB(ModernTokens.AccentIndigo),
    TEXT(ModernTokens.AccentEmerald),
}

@Composable
fun ModernDjvuLayerBar(
    selectedMode: String,
    modes: List<String> = listOf("Bitonal (Scanned)", "Text Layer (OCR)", "Color Scan", "Annotations"),
    onSelectMode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        modes.forEach { mode ->
            val selected = mode == selectedMode
            Surface(
                onClick = { onSelectMode(mode) },
                shape = RoundedCornerShape(999.dp),
                color = if (selected) ModernTokens.AccentAmber.copy(alpha = 0.2f) else ModernTokens.CardSurface,
                contentColor = if (selected) ModernTokens.AccentAmber else ModernTokens.TextSecondary,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) ModernTokens.AccentAmber else ModernTokens.SubtleBorder,
                ),
            ) {
                Text(
                    text = mode,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}
