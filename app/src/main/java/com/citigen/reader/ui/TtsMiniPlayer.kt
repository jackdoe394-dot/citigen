package com.citigen.reader.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.tts.TtsController
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.theme.SciFiBorder
import com.citigen.reader.ui.theme.SciFiCyan
import com.citigen.reader.ui.theme.SciFiGreen
import com.citigen.reader.ui.theme.SciFiMuted
import com.citigen.reader.ui.theme.SciFiPanelStrong

/**
 * Small persistent transport that follows the user across Compose screens.
 * Playback itself lives in the foreground service, so this is only a client.
 */
@Composable
fun TtsMiniPlayer(
    controller: TtsController,
    modifier: Modifier = Modifier,
) {
    val speaking by controller.isSpeaking.collectAsStateWithLifecycle()
    val paused by controller.isPaused.collectAsStateWithLifecycle()
    val title by controller.title.collectAsStateWithLifecycle()
    val progress by controller.progress.collectAsStateWithLifecycle()
    val error by controller.error.collectAsStateWithLifecycle()

    if (!speaking && error.isNullOrBlank()) return

    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, SciFiBorder.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SciFiPanelStrong),
    ) {
        if (!speaking) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    error.orEmpty(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                IconButton(onClick = { controller.dismissError() }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Dismiss",
                        tint = SciFiMuted,
                    )
                }
            }
            return@Card
        }

        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title.ifBlank { "Read aloud" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        if (paused) "Paused" else "Playing",
                        style = MaterialTheme.typography.labelSmall,
                        color = SciFiMuted,
                    )
                }
                IconButton(onClick = { controller.togglePause() }) {
                    Icon(
                        if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (paused) "Resume" else "Pause",
                        tint = SciFiGreen,
                    )
                }
                IconButton(onClick = { controller.stop() }) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = "Stop",
                        tint = SciFiCyan,
                    )
                }
            }
            if (!error.isNullOrBlank()) {
                Text(
                    error.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = SciFiGreen,
                trackColor = SciFiCyan.copy(alpha = 0.2f),
            )
        }
    }
}
