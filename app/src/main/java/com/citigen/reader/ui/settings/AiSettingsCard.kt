package com.citigen.reader.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import com.citigen.reader.viewmodel.ProviderTestStatus
import com.citigen.reader.ui.modern.ModernStatusBadge
import com.citigen.reader.ui.modern.ModernTokens

@Composable
fun AiSettingsCard(
    config: AiRoutingConfig,
    testStatuses: Map<ActiveAiEngine, ProviderTestStatus>,
    onUpdateConfig: ((AiRoutingConfig) -> AiRoutingConfig) -> Unit,
    onSelectPreferredEngine: (ActiveAiEngine?) -> Unit,
    onTestEngine: (ActiveAiEngine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeEngine = remember(config) { AiProviderRouter.resolveChatEngine(config) }
    var expandedEngine by remember { mutableStateOf<ActiveAiEngine?>(ActiveAiEngine.GEMINI) }

    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "AI Reading Companion",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                ModernStatusBadge(
                    text = when {
                        config.preferredEngine == null && activeEngine == ActiveAiEngine.NONE -> "No Key"
                        config.preferredEngine == null -> "Active: Auto Routing"
                        else -> "Active: ${config.preferredEngine?.displayName ?: activeEngine.displayName}"
                    },
                    accent = if (activeEngine == ActiveAiEngine.NONE) ModernTokens.AccentAmber else ModernTokens.AccentEmerald,
                    showDot = activeEngine != ActiveAiEngine.NONE,
                )
            }

            Text(
                text = "Add any free API key below. Citigen automatically picks the strongest configured model and batches 300-page summaries & translations to fit free limits.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = config.preferredEngine == null,
                        onClick = { onSelectPreferredEngine(null) },
                        label = { Text("Auto Routing") },
                    )
                }
                val selectableEngines = listOf(
                    ActiveAiEngine.GEMINI,
                    ActiveAiEngine.OPENROUTER,
                    ActiveAiEngine.GROQ,
                    ActiveAiEngine.CLOUDFLARE, ActiveAiEngine.NVIDIA_NIM, ActiveAiEngine.KILO_FREE,
                )
                items(selectableEngines.size) { index ->
                    val engine = selectableEngines[index]
                    FilterChip(
                        selected = config.preferredEngine == engine,
                        onClick = { onSelectPreferredEngine(engine) },
                        label = { Text(engine.displayName) },
                    )
                }
            }

            HorizontalDivider()

            // 1. Google Gemini
            ProviderSection(
                engine = ActiveAiEngine.GEMINI,
                subtitle = "1M context • Best for 300-page books (aistudio.google.com)",
                isConfigured = config.geminiApiKey.isNotBlank(),
                isExpanded = expandedEngine == ActiveAiEngine.GEMINI,
                status = testStatuses[ActiveAiEngine.GEMINI] ?: ProviderTestStatus.Idle,
                onToggleExpand = {
                    expandedEngine = if (expandedEngine == ActiveAiEngine.GEMINI) null else ActiveAiEngine.GEMINI
                },
                onTest = { onTestEngine(ActiveAiEngine.GEMINI) },
            ) {
                SecretField(
                    label = "Gemini API Key",
                    value = config.geminiApiKey,
                    onValueChange = { v -> onUpdateConfig { it.copy(geminiApiKey = v) } },
                )
                OutlinedTextField(
                    value = config.geminiModel,
                    onValueChange = { v -> onUpdateConfig { it.copy(geminiModel = v) } },
                    label = { Text("Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ModelPresetRow(AiProviderRouter.GEMINI_FREE_MODELS, config.geminiModel) { m -> onUpdateConfig { it.copy(geminiModel = m) } }
            }

            HorizontalDivider()

            // 2. OpenRouter
            ProviderSection(
                engine = ActiveAiEngine.OPENROUTER,
                subtitle = "Free 1M-context models (openrouter.ai)",
                isConfigured = config.openRouterApiKey.isNotBlank(),
                isExpanded = expandedEngine == ActiveAiEngine.OPENROUTER,
                status = testStatuses[ActiveAiEngine.OPENROUTER] ?: ProviderTestStatus.Idle,
                onToggleExpand = {
                    expandedEngine = if (expandedEngine == ActiveAiEngine.OPENROUTER) null else ActiveAiEngine.OPENROUTER
                },
                onTest = { onTestEngine(ActiveAiEngine.OPENROUTER) },
            ) {
                SecretField(
                    label = "OpenRouter API Key",
                    value = config.openRouterApiKey,
                    onValueChange = { v -> onUpdateConfig { it.copy(openRouterApiKey = v) } },
                )
                OutlinedTextField(
                    value = config.openRouterModel,
                    onValueChange = { v -> onUpdateConfig { it.copy(openRouterModel = v) } },
                    label = { Text("Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ModelPresetRow(AiProviderRouter.OPENROUTER_FREE_MODELS, config.openRouterModel) { m -> onUpdateConfig { it.copy(openRouterModel = m) } }
            }

            HorizontalDivider()

            // 3. Groq
            ProviderSection(
                engine = ActiveAiEngine.GROQ,
                subtitle = "Ultra-fast Llama inference (console.groq.com)",
                isConfigured = config.groqApiKey.isNotBlank(),
                isExpanded = expandedEngine == ActiveAiEngine.GROQ,
                status = testStatuses[ActiveAiEngine.GROQ] ?: ProviderTestStatus.Idle,
                onToggleExpand = {
                    expandedEngine = if (expandedEngine == ActiveAiEngine.GROQ) null else ActiveAiEngine.GROQ
                },
                onTest = { onTestEngine(ActiveAiEngine.GROQ) },
            ) {
                SecretField(
                    label = "Groq API Key",
                    value = config.groqApiKey,
                    onValueChange = { v -> onUpdateConfig { it.copy(groqApiKey = v) } },
                )
                OutlinedTextField(
                    value = config.groqModel,
                    onValueChange = { v -> onUpdateConfig { it.copy(groqModel = v) } },
                    label = { Text("Model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ModelPresetRow(AiProviderRouter.GROQ_FREE_MODELS, config.groqModel) { m -> onUpdateConfig { it.copy(groqModel = m) } }
            }

            HorizontalDivider()

            // 4. Cloudflare Workers AI
            ProviderSection(
                engine = ActiveAiEngine.CLOUDFLARE,
                subtitle = "Free daily Workers AI neurons (dash.cloudflare.com)",
                isConfigured = config.cloudflareAccountId.isNotBlank() && config.cloudflareApiToken.isNotBlank(),
                isExpanded = expandedEngine == ActiveAiEngine.CLOUDFLARE,
                status = testStatuses[ActiveAiEngine.CLOUDFLARE] ?: ProviderTestStatus.Idle,
                onToggleExpand = {
                    expandedEngine = if (expandedEngine == ActiveAiEngine.CLOUDFLARE) null else ActiveAiEngine.CLOUDFLARE
                },
                onTest = { onTestEngine(ActiveAiEngine.CLOUDFLARE) },
            ) {
                OutlinedTextField(
                    value = config.cloudflareAccountId,
                    onValueChange = { v -> onUpdateConfig { it.copy(cloudflareAccountId = v) } },
                    label = { Text("Cloudflare Account ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SecretField(
                    label = "Cloudflare API Token",
                    value = config.cloudflareApiToken,
                    onValueChange = { v -> onUpdateConfig { it.copy(cloudflareApiToken = v) } },
                )
                OutlinedTextField(
                    value = config.cloudflareModel,
                    onValueChange = { v -> onUpdateConfig { it.copy(cloudflareModel = v)} }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ModelPresetRow(AiProviderRouter.CLOUDFLARE_FREE_MODELS, config.cloudflareModel) { m -> onUpdateConfig { it.copy(cloudflareModel = m) } }
            }
            HorizontalDivider()
            ProviderSection(ActiveAiEngine.NVIDIA_NIM, "Auto-rotates Nemotron 3 Ultra, DeepSeek V4.1 & Kimi K3.1", config.nvidiaApiKey.isNotBlank(), expandedEngine == ActiveAiEngine.NVIDIA_NIM, testStatuses[ActiveAiEngine.NVIDIA_NIM] ?: ProviderTestStatus.Idle, { expandedEngine = if (expandedEngine == ActiveAiEngine.NVIDIA_NIM) null else ActiveAiEngine.NVIDIA_NIM }, { onTestEngine(ActiveAiEngine.NVIDIA_NIM) }) {
                SecretField("NVIDIA NIM API Key", config.nvidiaApiKey) { v -> onUpdateConfig { it.copy(nvidiaApiKey = v) } }
                OutlinedTextField(value = config.nvidiaModel, onValueChange = { v -> onUpdateConfig { it.copy(nvidiaModel = v) } }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ModelPresetRow(AiProviderRouter.NVIDIA_FREE_MODELS, config.nvidiaModel) { m -> onUpdateConfig { it.copy(nvidiaModel = m) } }
            }
            HorizontalDivider()
            ProviderSection(ActiveAiEngine.KILO_FREE, "Zero-key anonymous fallback (kilo-auto/free)", config.kiloFallbackEnabled, expandedEngine == ActiveAiEngine.KILO_FREE, testStatuses[ActiveAiEngine.KILO_FREE] ?: ProviderTestStatus.Idle, { expandedEngine = if (expandedEngine == ActiveAiEngine.KILO_FREE) null else ActiveAiEngine.KILO_FREE }, { onTestEngine(ActiveAiEngine.KILO_FREE) }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Use kilo-auto/free when API keys hit limits", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = config.kiloFallbackEnabled, onCheckedChange = { e -> onUpdateConfig { it.copy(kiloFallbackEnabled = e) } })
                }
            }

            HorizontalDivider()

            // 5. Optional web-search key (used by the Science screen).
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Web search (optional)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "A free Tavily key (1,000 searches/month, no card) keeps research " +
                        "database lookups fast and reliable. Without it the app uses DuckDuckGo Lite.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecretField(
                    label = "Tavily API Key",
                    value = config.tavilyApiKey,
                    onValueChange = { v -> onUpdateConfig { it.copy(tavilyApiKey = v) } },
                )
            }
        }
    }
}

@Composable
private fun ProviderSection(
    engine: ActiveAiEngine,
    subtitle: String,
    isConfigured: Boolean,
    isExpanded: Boolean,
    status: ProviderTestStatus,
    onToggleExpand: () -> Unit,
    onTest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = engine.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isConfigured) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Configured",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
            )
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onTest,
                        enabled = status !is ProviderTestStatus.Testing,
                    ) {
                        if (status is ProviderTestStatus.Testing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Testing…")
                        } else {
                            Text("Test Key")
                        }
                    }

                    when (status) {
                        is ProviderTestStatus.Success -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = status.message,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        is ProviderTestStatus.Error -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = status.message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SecretField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Hide key" else "Show key",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable private fun ModelPresetRow(presets: List<String>, selected: String, onSelect: (String) -> Unit) { LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(presets.size) { i -> val m = presets[i]; FilterChip(selected = selected.trim() == m, onClick = { onSelect(m) }, label = { Text(m.substringAfterLast("/"), maxLines = 1, overflow = TextOverflow.Ellipsis) }) } } }

