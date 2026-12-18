package com.citigen.reader.ui.modern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun ModernHeroBookCard(
    title: String,
    author: String,
    progressLabel: String,
    progressFraction: Float,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModernGlassCard(
        modifier = modifier.fillMaxWidth(),
        accentBorder = ModernTokens.AccentEmerald.copy(alpha = 0.45f),
    ) {
        Text(
            text = "Currently Reading",
            style = MaterialTheme.typography.labelMedium,
            color = ModernTokens.AccentEmerald,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (author.isNotBlank()) {
            Text(
                text = author,
                style = MaterialTheme.typography.bodyMedium,
                color = ModernTokens.TextSecondary,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = progressLabel,
            style = MaterialTheme.typography.labelSmall,
            color = ModernTokens.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { progressFraction.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = ModernTokens.AccentEmerald,
            trackColor = ModernTokens.SubtleBorder,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onResume,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ModernTokens.AccentEmerald,
                contentColor = Color.Black,
            ),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Resume", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun ModernReadingPulseCard(
    valueToday: Int,
    dailyGoal: Int,
    streakDays: Int,
    modifier: Modifier = Modifier,
    activityLabel: String = "mins today",
    goalUnit: String = "m",
) {
    val fraction = (valueToday.toFloat() / dailyGoal.coerceAtLeast(1)).coerceIn(0f, 1f)
    ModernGlassCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(64.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(64.dp)) {
                    val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = ModernTokens.SubtleBorder,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke,
                    )
                    drawArc(
                        color = ModernTokens.AccentEmerald,
                        startAngle = -90f,
                        sweepAngle = 360f * fraction,
                        useCenter = false,
                        style = stroke,
                    )
                }
                Text(
                    text = "${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ModernTokens.AccentEmerald,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = "$valueToday $activityLabel • Goal: $dailyGoal$goalUnit",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$streakDays-day reading streak",
                    style = MaterialTheme.typography.bodySmall,
                    color = ModernTokens.TextSecondary,
                )
            }
        }
    }
}

data class ModernFormatTileData(
    val label: String,
    val countLabel: String,
    val icon: ImageVector,
    val accent: Color,
    val onClick: () -> Unit,
)

@Composable
fun ModernQuickFormatRow(
    tiles: List<ModernFormatTileData>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tiles.forEach { tile ->
            ModernGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = tile.onClick),
                cornerRadius = 14.dp,
            ) {
                Icon(
                    imageVector = tile.icon,
                    contentDescription = tile.label,
                    tint = tile.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tile.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = tile.countLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ModernTokens.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}
