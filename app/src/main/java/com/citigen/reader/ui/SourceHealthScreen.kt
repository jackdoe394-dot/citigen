package com.citigen.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.viewmodel.HealthCheck
import com.citigen.reader.viewmodel.HealthGroup
import com.citigen.reader.viewmodel.SourceHealthViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live & persisted status report of every AI module, API key, translation module,
 * book catalog, and scientific database. Checks continue in the background even
 * after closing this window and remain saved when you return later.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceHealthScreen(viewModel: SourceHealthViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appTheme = LocalAppTheme.current
    val failures = state.rows.filter { !it.ok && !it.skipped }
    val okCount = state.rows.count { it.ok }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Source health", color = Color.White) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = appTheme.cardSurface,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Checks AI modules, saved API keys, translation providers, book catalogs, " +
                        "and scientific databases in the background. You can close this window at " +
                        "any time—progress continues automatically and the report stays saved.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFE2E8F0),
                )
            }
            if (state.lastCheckedAtMs > 0L || state.rows.isNotEmpty()) {
                item {
                    val formattedTime = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault())
                        .format(Date(state.lastCheckedAtMs.coerceAtLeast(System.currentTimeMillis())))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = appTheme.cardSurface,
                        border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (state.checking) {
                                    "Background check running · ${state.rows.size} checked so far"
                                } else {
                                    "Saved Status Report · $formattedTime"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(
                                text = "$okCount responding · ${failures.size} failing · ${state.rows.count { it.skipped }} not configured",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE2E8F0),
                            )
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = viewModel::check,
                    enabled = !state.checking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.checking) "Checking in background…" else "Check now")
                }
            }
            if (state.checking) {
                item {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Run in Background & Close")
                    }
                }
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            item {
                OutlinedButton(
                    onClick = {
                        val clipboard = context
                            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText(
                                "Source health errors",
                                errorReport(failures),
                            ),
                        )
                        Toast.makeText(context, AppStrings.tr(context, "Errors copied"), Toast.LENGTH_SHORT).show()
                    },
                    enabled = failures.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (failures.isEmpty()) {
                            "No errors to copy"
                        } else {
                            "Copy errors (${failures.size})"
                        },
                    )
                }
            }
            state.error?.let { error ->
                item {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            HealthGroup.entries.forEach { group ->
                val rows = state.rows.filter { it.group == group }
                if (rows.isNotEmpty()) {
                    item(key = "header:${group.name}") {
                        Text(
                            group.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = appTheme.accent,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    items(items = rows, key = { it.id }) { row ->
                        HealthRow(row)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun HealthRow(row: HealthCheck) {
    val appTheme = LocalAppTheme.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = appTheme.cardSurface,
        ),
        border = BorderStroke(1.dp, appTheme.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    row.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                Text(
                    row.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE2E8F0),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                buildString {
                    append(row.label)
                    if (row.millis > 0) append(" · ").append(row.millis).append(" ms")
                },
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    row.skipped -> Color(0xFF94A3B8)
                    row.ok -> appTheme.accent
                    else -> MaterialTheme.colorScheme.error
                },
            )
        }
    }
}

private fun errorReport(rows: List<HealthCheck>): String = buildString {
    appendLine("Source health errors (${rows.size} failing)")
    rows.groupBy { it.group }.forEach { (group, groupRows) ->
        appendLine()
        appendLine("## ${group.title}")
        groupRows.forEach { row ->
            appendLine("- ${row.name}: ${row.label}")
            appendLine("  ${row.detail}")
        }
    }
}
