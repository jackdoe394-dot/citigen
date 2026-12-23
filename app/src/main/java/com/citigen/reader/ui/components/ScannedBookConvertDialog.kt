package com.citigen.reader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.citigen.reader.ui.LocalizedText as Text

enum class ScannedOutputFormat {
    EPUB,
    TXT,
}

data class ScannedConversionConfig(
    val format: ScannedOutputFormat = ScannedOutputFormat.EPUB,
    val includeImages: Boolean = true,
)

/**
 * First-open choice for a scanned PDF or DjVu: convert it to a reflowable
 * book, or keep reading the original page images.
 */
@Composable
fun ScannedBookConvertDialog(
    bookTitle: String,
    initialIncludeImages: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (ScannedConversionConfig) -> Unit,
    onBuildSearchableText: (() -> Unit)? = null,
) {
    var selectedFormat by remember { mutableStateOf(ScannedOutputFormat.EPUB) }
    var includeImages by remember(initialIncludeImages) { mutableStateOf(initialIncludeImages) }

    val emerald = Color(0xFF10B981)
    val surfaceDark = Color(0xFF12151A)
    val cardElevated = Color(0xFF181C23)
    val textPrimary = Color(0xFFF9FAFB)
    val textSecondary = Color(0xFF9CA3AF)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surfaceDark,
        titleContentColor = textPrimary,
        textContentColor = textPrimary,
        shape = RoundedCornerShape(18.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Convert Scanned Book",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary,
                    maxLines = 1,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Turn this scanned document into an editable book so it reflows " +
                        "comfortably and works with reading tools.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textPrimary,
                )

                // Honest notice about what conversion cannot preserve.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFFBBF24).copy(alpha = 0.10f))
                        .border(
                            1.dp,
                            Color(0xFFFBBF24).copy(alpha = 0.35f),
                            RoundedCornerShape(12.dp),
                        )
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier
                            .size(18.dp)
                            .padding(top = 1.dp),
                    )
                    Text(
                        text = "Converted text reflows dynamically and will not preserve exact " +
                            "original page alignment, multi-column layout, or fixed visual placement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE5E7EB),
                        lineHeight = 16.sp,
                    )
                }

                // Format selector: EPUB vs TXT.
                Text(
                    text = "Output format",
                    style = MaterialTheme.typography.labelMedium,
                    color = textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormatChoiceCard(
                        title = "EPUB",
                        subtitle = "Reflowable chapters",
                        selected = selectedFormat == ScannedOutputFormat.EPUB,
                        accent = emerald,
                        cardBg = cardElevated,
                        onClick = { selectedFormat = ScannedOutputFormat.EPUB },
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.AutoStories,
                                contentDescription = null,
                                tint = if (selectedFormat == ScannedOutputFormat.EPUB) {
                                    emerald
                                } else {
                                    textSecondary
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    FormatChoiceCard(
                        title = "TXT",
                        subtitle = "Plain text only",
                        selected = selectedFormat == ScannedOutputFormat.TXT,
                        accent = emerald,
                        cardBg = cardElevated,
                        onClick = {
                            selectedFormat = ScannedOutputFormat.TXT
                            includeImages = false
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                tint = if (selectedFormat == ScannedOutputFormat.TXT) {
                                    emerald
                                } else {
                                    textSecondary
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Include-images option (mirrors the whole-book translation flow).
                val imagesEnabled = selectedFormat == ScannedOutputFormat.EPUB
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(cardElevated)
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable(enabled = imagesEnabled) { includeImages = !includeImages }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Image,
                        contentDescription = null,
                        tint = if (imagesEnabled && includeImages) emerald else textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include images",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (imagesEnabled) textPrimary else textSecondary,
                        )
                        Text(
                            text = if (imagesEnabled) {
                                "Embed extracted page pictures inside the EPUB"
                            } else {
                                "TXT is plain text and cannot embed images"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = textSecondary,
                        )
                    }
                    Switch(
                        checked = imagesEnabled && includeImages,
                        enabled = imagesEnabled,
                        onCheckedChange = { includeImages = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = emerald,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        ScannedConversionConfig(
                            format = selectedFormat,
                            includeImages = selectedFormat == ScannedOutputFormat.EPUB &&
                                includeImages,
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = emerald),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = if (selectedFormat == ScannedOutputFormat.EPUB) {
                        "Convert to EPUB"
                    } else {
                        "Convert to TXT"
                    },
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onBuildSearchableText != null) {
                    TextButton(onClick = { onDismiss(); onBuildSearchableText() }) {
                        Text(text = "Build searchable text", color = Color(0xFF10B981))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Keep Scanned",
                        color = textSecondary,
                    )
                }
            }
        },
    )
}

@Composable
private fun FormatChoiceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    cardBg: Color,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.14f) else cardBg)
            .border(
                width = 1.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.10f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            icon()
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else Color(0xFFF9FAFB),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF9CA3AF),
        )
    }
}
