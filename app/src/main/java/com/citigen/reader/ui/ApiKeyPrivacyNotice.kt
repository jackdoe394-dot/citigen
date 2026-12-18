package com.citigen.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.citigen.reader.ui.LocalizedText as Text

/**
 * Bilingual (EN / RO via LocalizedText + RomanianStrings) privacy & API key notice
 * displayed inside AI Assistant, AI Companion, Science Databases, and Side-by-Side Translation.
 */
@Composable
fun ApiKeyPrivacyNoticeCard(
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Your API keys stay private on this device",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "AI Assistant, AI Companion, Science search, and Side-by-Side Translation require your own API keys to work properly. All keys are stored encrypted locally on your device — only you have access to them. Activate keys in Settings or follow the API Keys Guide for direct links.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onOpenSettings != null || onOpenApiKeysGuide != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (onOpenSettings != null) {
                        OutlinedButton(onClick = onOpenSettings) {
                            Text("Open Settings")
                        }
                    }
                    if (onOpenApiKeysGuide != null) {
                        OutlinedButton(onClick = onOpenApiKeysGuide) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("API Keys Guide")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Circular "i" info button labeled "Apply API KEYS" that opens a popup dialog
 * containing the API key setup & local privacy information.
 */
@Composable
fun ApplyApiKeysInfoButton(
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onOpenSettings: (() -> Unit)? = null,
    onOpenApiKeysGuide: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    androidx.compose.material3.TextButton(
        onClick = { showDialog = true },
        modifier = modifier,
    ) {
        Icon(
            imageVector = androidx.compose.material.icons.Icons.Outlined.Info,
            contentDescription = "Apply API KEYS",
            tint = accentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = "Apply API KEYS",
            style = MaterialTheme.typography.labelLarge,
            color = accentColor,
        )
    }

    if (showDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDialog = false },
            icon = {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Filled.Lock,
                    contentDescription = null,
                    tint = accentColor,
                )
            },
            title = {
                Text(
                    text = "Apply API KEYS",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Your API keys stay private on this device",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "AI Assistant, AI Companion, Science search, and Side-by-Side Translation require your own API keys to work properly. All keys are stored encrypted locally on your device — only you have access to them. Activate keys in Settings or follow the API Keys Guide for direct links.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onOpenSettings != null) {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                showDialog = false
                                onOpenSettings()
                            },
                        ) {
                            Text("Open Settings")
                        }
                    }
                    if (onOpenApiKeysGuide != null) {
                        androidx.compose.material3.TextButton(
                            onClick = {
                                showDialog = false
                                onOpenApiKeysGuide()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(4.dp))
                            Text("API Keys Guide")
                        }
                    }
                    androidx.compose.material3.TextButton(onClick = { showDialog = false }) {
                        Text("Close")
                    }
                }
            },
        )
    }
}
