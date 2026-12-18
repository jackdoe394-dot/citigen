package com.citigen.reader.ui.modern

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModernAiPassageCard(
    passage: String,
    pageLabel: String? = null,
    targetLanguageLabel: String = "English",
    onClear: () -> Unit,
    onTranslate: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ModernGlassCard(
        modifier = modifier.fillMaxWidth(),
        accentBorder = ModernTokens.AccentViolet.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.FormatQuote,
                    contentDescription = null,
                    tint = ModernTokens.AccentViolet,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (pageLabel.isNullOrBlank()) {
                        "Selected Passage"
                    } else {
                        "Selected Passage ($pageLabel)"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ModernTokens.TextPrimary,
                )
            }
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Remove passage",
                    tint = ModernTokens.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = "\"${passage.trim()}\"",
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            color = ModernTokens.TextPrimary.copy(alpha = 0.92f),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(12.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModernActionPill(
                label = "Translate to $targetLanguageLabel",
                icon = Icons.Filled.Translate,
                accent = ModernTokens.AccentViolet,
                onClick = onTranslate,
            )
            ModernActionPill(
                label = "Summarize context",
                onClick = { onQuickPrompt("Summarize the context of this passage.") },
            )
            ModernActionPill(
                label = "Explain meaning",
                onClick = { onQuickPrompt("Explain the meaning and nuances of this passage.") },
            )
            ModernActionPill(
                label = "Key entities",
                onClick = { onQuickPrompt("List the key people, places, or concepts in this passage.") },
            )
        }
    }
}

@Composable
fun ModernDictionarySheetHeader(
    word: String,
    phonetic: String? = null,
    partOfSpeech: String? = null,
    isFavorite: Boolean = false,
    onPronounce: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToVocabulary: () -> Unit,
    onAskAi: () -> Unit,
    onTranslate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = word,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = ModernTokens.TextPrimary,
                )
                if (!phonetic.isNullOrBlank() || !partOfSpeech.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!phonetic.isNullOrBlank()) {
                            Text(
                                text = phonetic,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ModernTokens.TextSecondary,
                            )
                        }
                        if (!partOfSpeech.isNullOrBlank()) {
                            ModernStatusBadge(
                                text = partOfSpeech,
                                accent = ModernTokens.AccentBlue,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onPronounce != null) {
                    IconButton(onClick = onPronounce) {
                        Icon(
                            imageVector = Icons.Filled.VolumeUp,
                            contentDescription = "Pronounce word",
                            tint = ModernTokens.AccentBlue,
                        )
                    }
                }
                if (onToggleFavorite != null) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = if (isFavorite) "Remove favorite" else "Favorite word",
                            tint = if (isFavorite) ModernTokens.AccentAmber else ModernTokens.TextSecondary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onAddToVocabulary,
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ModernTokens.AccentBlue,
                    contentColor = Color.Black,
                ),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Vocabulary", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = onAskAi,
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, ModernTokens.AccentViolet.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ModernTokens.AccentViolet),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ask AI", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = onTranslate,
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                border = BorderStroke(1.dp, ModernTokens.SubtleBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ModernTokens.TextPrimary),
            ) {
                Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Translate", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModernSciencePaperCard(
    sourceLabel: String,
    isOpenAccess: Boolean,
    citationCount: Int? = null,
    title: String,
    authorsAndVenue: String,
    abstractSnippet: String,
    tags: List<String> = emptyList(),
    onCleanReader: () -> Unit,
    onCite: () -> Unit,
    onDownloadPdf: () -> Unit,
    onSnowball: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModernGlassCard(
        modifier = modifier.fillMaxWidth(),
        accentBorder = ModernTokens.AccentCyan.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ModernTokens.TextSecondary,
                )
                if (isOpenAccess) {
                    ModernStatusBadge(
                        text = "Open Access",
                        accent = ModernTokens.AccentAmber,
                    )
                }
            }
            if (citationCount != null) {
                ModernStatusBadge(
                    text = "Citations: $citationCount",
                    accent = ModernTokens.AccentCyan,
                    showDot = true,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = ModernTokens.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (authorsAndVenue.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = authorsAndVenue,
                style = MaterialTheme.typography.labelMedium,
                color = ModernTokens.AccentCyan.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (abstractSnippet.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = abstractSnippet,
                style = MaterialTheme.typography.bodySmall,
                color = ModernTokens.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.take(4).forEach { tag ->
                    ModernStatusBadge(
                        text = tag,
                        accent = ModernTokens.TextSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = ModernTokens.SubtleBorder)
        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ScienceCardAction("Clean", Icons.Filled.MenuBook, onCleanReader)
            ScienceCardAction("Cite", Icons.Filled.BookmarkBorder, onCite)
            ScienceCardAction("PDF", Icons.Filled.Download, onDownloadPdf)
            ScienceCardAction("Snowball", Icons.Filled.Hub, onSnowball)
        }
    }
}

@Composable
private fun ModernActionPill(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    accent: Color = ModernTokens.SubtleBorder,
) {
    val isAccented = accent != ModernTokens.SubtleBorder
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (isAccented) accent.copy(alpha = 0.16f) else ModernTokens.CardSurfaceElevated,
        contentColor = if (isAccented) accent else ModernTokens.TextPrimary,
        border = BorderStroke(1.dp, if (isAccented) accent.copy(alpha = 0.55f) else ModernTokens.SubtleBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ScienceCardAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = ModernTokens.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ModernTokens.TextSecondary,
            )
        }
    }
}
