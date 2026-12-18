package com.citigen.reader.ui.modern

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object ModernTokens {
    val OledBlack = Color(0xFF000000)
    val CardSurface = Color(0xFF12151A)
    val CardSurfaceElevated = Color(0xFF1A1F26)
    val SubtleBorder = Color(0xFF262C36)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF9CA3AF)

    val AccentEmerald = Color(0xFF10B981) // Home, Library, PDF
    val AccentAmber = Color(0xFFF59E0B)   // DjVu, News
    val AccentIndigo = Color(0xFF818CF8)  // EPUB
    val AccentViolet = Color(0xFFA855F7)  // AI Companion
    val AccentBlue = Color(0xFF38BDF8)    // Find Books, Dictionary
    val AccentCyan = Color(0xFF06B6D4)    // Science / Research
    val AccentCrimson = Color(0xFF991B1B) // Collapsed Nav Handle
}

@Composable
fun ModernGlassCard(
    modifier: Modifier = Modifier,
    accentBorder: Color = ModernTokens.SubtleBorder,
    cornerRadius: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = ModernTokens.CardSurface,
        contentColor = ModernTokens.TextPrimary,
        border = BorderStroke(1.dp, accentBorder),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content,
        )
    }
}

/** Non-interactive status pill replacing dead AssistChip(onClick = {}) widgets. */
@Composable
fun ModernStatusBadge(
    text: String,
    accent: Color = ModernTokens.AccentEmerald,
    showDot: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.14f),
        contentColor = accent,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
