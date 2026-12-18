package com.citigen.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.repository.CustomAiModule
import com.citigen.reader.data.repository.CustomModulesAndVaultStore
import com.citigen.reader.data.repository.CustomScienceDatabase
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.ui.LocalizedText as Text

/**
 * Dedicated button & modal window placed at the bottom of Local text models,
 * providing step-by-step setup guides for all 4 local engines:
 * Qwen3 0.6B, DeepSeek R1 Distill Qwen 1.5B, Qwen3.5 2B, and Ollama.
 */
@Composable
fun LocalAiTutorialsButton(modifier: Modifier = Modifier) {
    var showTutorialsDialog by remember { mutableStateOf(false) }
    val appTheme = LocalAppTheme.current

    OutlinedButton(
        onClick = { showTutorialsDialog = true },
        border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.65f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Filled.HelpOutline,
            contentDescription = null,
            tint = appTheme.accent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text("Local AI Setup & Model Tutorials", color = Color.White)
    }

    if (showTutorialsDialog) {
        AlertDialog(
            onDismissRequest = { showTutorialsDialog = false },
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = {
                Text(
                    "Local AI Setup & Model Tutorials",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 500.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TutorialGuideBlock(
                        title = "1. Qwen3 0.6B (Small · ~613 MB · Direct Download)",
                        steps = listOf(
                            "Best for: Fast offline answers, short chapter summaries, and devices with 4–6 GB RAM.",
                            "Step 1: Tap Download next to Qwen3 0.6B (small) in Local text models.",
                            "Step 2: Once installed, tap Use to set it as the active offline engine, then tap Test model to verify offline responses.",
                        ),
                    )
                    HorizontalDivider(color = appTheme.cardBorder)
                    TutorialGuideBlock(
                        title = "2. DeepSeek R1 Distill Qwen 1.5B (Medium · ~1.83 GB · Direct Download)",
                        steps = listOf(
                            "Best for: Step-by-step analytical reasoning and deeper Q&A on 6–8 GB RAM devices.",
                            "Step 1: Connect to Wi-Fi and tap Download next to DeepSeek R1 Distill Qwen 1.5B.",
                            "Step 2: Close heavy background apps before loading, tap Use, and verify with Test model.",
                        ),
                    )
                    HorizontalDivider(color = appTheme.cardBorder)
                    TutorialGuideBlock(
                        title = "3. Qwen3.5 2B (High · ~1.90 GB · Direct Download)",
                        steps = listOf(
                            "Best for: Highest on-device literary and translation quality on 8 GB+ tablets (such as Xiaomi Pad 6).",
                            "Step 1: Tap Download next to Qwen3.5 2B (high) and wait for SHA-256 verification to finish.",
                            "Step 2: Tap Use to activate fully offline inference with zero internet or API key required.",
                        ),
                    )
                    HorizontalDivider(color = appTheme.cardBorder)
                    TutorialGuideBlock(
                        title = "4. Ollama (On-Device via Termux or LAN PC Server)",
                        steps = listOf(
                            "Option A — Directly on this tablet (Termux): Install Termux from F-Droid, run 'pkg update && pkg install -y ollama', start the server with 'ollama serve &', and pull a model with 'ollama pull llama3.1'. Keep Base URL as http://127.0.0.1:11434.",
                            "Option B — Computer on your Wi-Fi: Install Ollama (ollama.com), run 'OLLAMA_HOST=0.0.0.0 ollama serve', pull 'ollama pull llama3.1', and set Base URL to your PC's LAN IP (e.g. http://192.168.1.50:11434).",
                            "Step 3: Tap Use Ollama and Test Ollama in Local text models to confirm connectivity.",
                        ),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTutorialsDialog = false }) {
                    Text("Close", color = appTheme.accent)
                }
            },
        )
    }
}

@Composable
private fun TutorialGuideBlock(
    title: String,
    steps: List<String>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        steps.forEach { step ->
            Text(
                text = step,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFD8E0EA),
            )
        }
    }
}

@Composable
fun CustomAiModulesSection(
    store: CustomModulesAndVaultStore,
    onSelectModule: (CustomAiModule) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    var modules by remember { mutableStateOf(store.getCustomAiModules()) }
    var showDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Custom AI modules",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { showDialog = true },
                border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.65f)),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = appTheme.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Add module", color = Color.White)
            }
        }
        modules.forEach { mod ->
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = appTheme.backgroundTop.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, appTheme.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mod.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            "${mod.model} · ${mod.baseUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD8E0EA),
                        )
                    }
                    TextButton(onClick = { onSelectModule(mod) }) { Text("Use", color = appTheme.accent) }
                    IconButton(onClick = { modules = store.removeCustomAiModule(mod.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Color(0xFFD8E0EA))
                    }
                }
            }
        }
    }

    if (showDialog) {
        var name by remember { mutableStateOf("") }
        var baseUrl by remember { mutableStateOf("") }
        var model by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }
        var docsUrl by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Add custom AI module", color = Color.White, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL (OpenAI-compatible)") }, singleLine = true)
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model ID") }, singleLine = true)
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    OutlinedTextField(value = docsUrl, onValueChange = { docsUrl = it }, label = { Text("API Keys Guide link (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank(),
                    onClick = {
                        modules = store.saveCustomAiModule(
                            CustomAiModule(
                                name = name.trim(),
                                baseUrl = baseUrl.trim(),
                                model = model.trim(),
                                apiKey = apiKey.trim(),
                                docsUrl = docsUrl.trim(),
                            ),
                        )
                        showDialog = false
                    },
                ) { Text("Save", color = appTheme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel", color = Color(0xFFD8E0EA)) }
            },
        )
    }
}

@Composable
fun CustomScienceDatabasesSection(
    store: CustomModulesAndVaultStore,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    var dbs by remember { mutableStateOf(store.getCustomScienceDatabases()) }
    var showDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Custom Science databases",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { showDialog = true },
                border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.65f)),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = appTheme.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Add database", color = Color.White)
            }
        }
        dbs.forEach { db ->
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = appTheme.backgroundTop.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, appTheme.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(db.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                        if (db.endpointUrl.isNotBlank()) {
                            Text(
                                db.endpointUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD8E0EA),
                            )
                        }
                    }
                    IconButton(onClick = { dbs = store.removeCustomScienceDatabase(db.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = Color(0xFFD8E0EA))
                    }
                }
            }
        }
    }

    if (showDialog) {
        var name by remember { mutableStateOf("") }
        var endpoint by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Add custom Science database", color = Color.White, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Database name") }, singleLine = true)
                    OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("Search API URL") }, singleLine = true)
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        dbs = store.saveCustomScienceDatabase(
                            CustomScienceDatabase(
                                name = name.trim(),
                                endpointUrl = endpoint.trim(),
                                apiKey = apiKey.trim(),
                            ),
                        )
                        showDialog = false
                    },
                ) { Text("Save", color = appTheme.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel", color = Color(0xFFD8E0EA)) }
            },
        )
    }
}

@Composable
fun EncryptedKeyVaultCard(
    store: CustomModulesAndVaultStore,
    savedKeys: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    val appTheme = LocalAppTheme.current
    val context = LocalContext.current
    var configured by remember { mutableStateOf(store.isVaultConfigured()) }
    var unlocked by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var revealKeys by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = appTheme.backgroundTop.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, appTheme.cardBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (unlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                    contentDescription = null,
                    tint = appTheme.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Encrypted Key Vault",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (unlocked) {
                    TextButton(onClick = {
                        unlocked = false
                        revealKeys = false
                        passphrase = ""
                    }) { Text("Lock", color = appTheme.accent) }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (!unlocked) {
                Text(
                    text = if (configured) {
                        "Enter your vault passphrase to view or copy saved local API keys."
                    } else {
                        "Set a local vault passphrase to protect viewing and copying your saved API keys."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFD8E0EA),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        error = null
                    },
                    label = { Text(if (configured) "Vault passphrase" else "Create vault passphrase") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = passphrase.length >= 4,
                    onClick = {
                        if (!configured) {
                            store.setVaultPassphrase(passphrase)
                            configured = true
                            unlocked = true
                            passphrase = ""
                        } else if (store.verifyVaultPassphrase(passphrase)) {
                            unlocked = true
                            passphrase = ""
                        } else {
                            error = "Incorrect vault passphrase."
                        }
                    },
                ) {
                    Text(if (configured) "Unlock vault" else "Set passphrase & unlock")
                }
            } else {
                val nonEmpty = savedKeys.filter { it.second.isNotBlank() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${nonEmpty.size} keys stored locally on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { revealKeys = !revealKeys }) {
                        Icon(
                            if (revealKeys) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = "Toggle key visibility",
                            tint = Color.White,
                        )
                    }
                }
                nonEmpty.forEach { (label, value) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text(
                                text = if (revealKeys) value else "••••••••" + value.takeLast(4),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD8E0EA),
                            )
                        }
                        IconButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(label, value))
                        }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy key", tint = appTheme.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
