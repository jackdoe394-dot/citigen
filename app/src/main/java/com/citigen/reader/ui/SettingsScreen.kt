package com.citigen.reader.ui

import androidx.compose.foundation.layout.FlowRowScope

import androidx.compose.foundation.layout.FlowRow

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.citigen.reader.viewmodel.AiSettingsViewModel
import com.citigen.reader.ui.settings.AiSettingsCard
import com.citigen.reader.data.repository.AiSettingsStore
import androidx.compose.runtime.collectAsState

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.CitigenApp
import com.citigen.reader.CrashLogger
import com.citigen.reader.DiagnosticsReport
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.repository.AiCompatibilityTier
import com.citigen.reader.data.repository.AiDiagnostics
import com.citigen.reader.data.repository.AiKeyBook
import com.citigen.reader.data.repository.AiModelCatalog
import com.citigen.reader.data.repository.AiModelManager
import com.citigen.reader.data.repository.AiProvider
import com.citigen.reader.data.repository.AppLanguage
import com.citigen.reader.data.repository.CustomFont
import com.citigen.reader.data.repository.CustomModulesAndVaultStore
import com.citigen.reader.data.repository.DictionaryUrl
import com.citigen.reader.data.repository.FontCatalog
import com.citigen.reader.data.repository.FontRepository
import com.citigen.reader.data.repository.FontSearchRepository
import com.citigen.reader.data.repository.LocalAiCompatibility
import com.citigen.reader.data.repository.ReaderFont
import com.citigen.reader.data.repository.ReaderTheme
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.TinyModelTestResult
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.data.repository.TtsLanguage
import com.citigen.reader.data.repository.WiktionaryEditions
import com.citigen.reader.data.repository.displayLabel
import com.citigen.reader.data.translation.CloudflareCredentials
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.jobs.enqueueAiModelDownload
import com.citigen.reader.ui.AppStrings
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.theme.AppThemeCatalog
import com.citigen.reader.ui.theme.LocalAppTheme
import com.citigen.reader.viewmodel.BackupViewModel
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    fontRepository: FontRepository,
    aiModelManager: AiModelManager,
    backupViewModel: BackupViewModel,
    onScanDevice: () -> Unit,
    onDictionaries: () -> Unit,
    onDictionary: () -> Unit = {},
    onApiKeysGuide: () -> Unit,
    onSourceHealth: () -> Unit,
    onTranslationProgress: () -> Unit,
    onBack: () -> Unit,
) {
    val appTheme = LocalAppTheme.current
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val backupState by backupViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelTestScope = remember { CitigenApp.instanceOrNull()?.aiTestScope ?: scope }
    var crashDialogVisible by remember { mutableStateOf(false) }
    var crashReport by remember { mutableStateOf("") }
    var crashCopied by remember { mutableStateOf(false) }
    var diagnosticsDialogVisible by remember { mutableStateOf(false) }
    var diagnosticsReport by remember { mutableStateOf("") }
    var diagnosticsCopied by remember { mutableStateOf(false) }
    var isBuildingDiagnostics by remember { mutableStateOf(false) }
    var errorLogCopied by remember { mutableStateOf(false) }
    var pdfTextLayerEnabled by remember { mutableStateOf(!CrashLogger.textLayerDisabled(context)) }
    var fonts by remember { mutableStateOf(fontRepository.listFonts()) }
    var fontMessage by remember { mutableStateOf<String?>(null) }
    var fontQuery by remember { mutableStateOf("") }
    var fontSearchResults by remember { mutableStateOf(FontCatalog.entries) }
    var fontSearching by remember { mutableStateOf(false) }
    var fontSearchError by remember { mutableStateOf<String?>(null) }
    var downloadingFontId by remember { mutableStateOf<String?>(null) }
    var fontDownloadFraction by remember { mutableStateOf(0f) }
    var bulkDownloadingFonts by remember { mutableStateOf(false) }
    var bulkFontProgress by remember { mutableStateOf(0f) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var activeSubWindow by rememberSaveable { mutableStateOf(SettingsSubWindow.DASHBOARD) }
    var showFontCatalogDialog by remember { mutableStateOf(false) }
    var showCloudflareToken by remember { mutableStateOf(false) }
    val aiModels by aiModelManager.installed.collectAsStateWithLifecycle()
    val aiBusyIds by aiModelManager.busyIds.collectAsStateWithLifecycle()
    val aiDownloadProgress by aiModelManager.progress.collectAsStateWithLifecycle()
    val aiPartialProgress by aiModelManager.partialProgress.collectAsStateWithLifecycle()
    val customStore = remember { CustomModulesAndVaultStore(context) }

    // One key, every AI surface: Companion, Assistant, Web Summaries, News and
    // Whole-Book Translation all share the provider key saved here.
    fun saveUnifiedAiKey(value: String) {
        val provider = settings.ai.provider
        settingsRepository.updateAi {
            it.copy(
                apiKey = value,
                providerKeys = AiKeyBook.store(it.providerKeys, provider.name, value),
                externalSummaryApiKey = if (
                    value.isNotBlank() &&
                    provider != AiProvider.TINY_MODEL &&
                    provider != AiProvider.OLLAMA
                ) {
                    value
                } else {
                    it.externalSummaryApiKey
                },
            )
        }
        settingsRepository.updateTranslation {
            when (provider) {
                AiProvider.GEMINI -> it.copy(geminiKey = value)
                AiProvider.GROQ -> it.copy(groqKey = value)
                AiProvider.CLOUDFLARE_WORKERS_AI -> it.copy(cloudflareToken = value)
                else -> it
            }
        }
    }

    var aiTestMessage by remember { mutableStateOf<String?>(null) }
    var isTestingAi by remember { mutableStateOf(false) }
    var testingTinyModelId by remember { mutableStateOf<String?>(null) }
    var ollamaTestMessage by remember { mutableStateOf<String?>(null) }
    var isTestingOllama by remember { mutableStateOf(false) }
    var ollamaUrlDraft by remember(settings.ai.provider, settings.ai.baseUrl) {
        mutableStateOf(
            if (settings.ai.provider == AiProvider.OLLAMA && settings.ai.baseUrl.isNotBlank()) {
                settings.ai.baseUrl
            } else {
                "http://127.0.0.1:11434"
            },
        )
    }
    var ollamaModelDraft by remember(settings.ai.provider, settings.ai.model) {
        mutableStateOf(
            if (settings.ai.provider == AiProvider.OLLAMA && settings.ai.model.isNotBlank()) {
                settings.ai.model
            } else {
                "llama3.1"
            },
        )
    }
    var networkCheckMessage by remember { mutableStateOf<String?>(null) }
    var isCheckingNetwork by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            fontRepository.import(uri).fold(
                onSuccess = { font ->
                    fonts = fontRepository.listFonts()
                    settingsRepository.update {
                        it.copy(fontFamily = ReaderFont.CUSTOM, customFontPath = font.path)
                    }
                    fontMessage = "Using ${font.name}."
                },
                onFailure = { error ->
                    fontMessage = error.message ?: "Could not import this font."
                },
            )
        }
    }
    val backupPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) backupViewModel.requestExport(uri)
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) backupViewModel.requestRestore(uri)
    }

    LaunchedEffect(fontQuery) {
        delay(300)
        if (fontQuery.isBlank()) {
            fontSearchResults = FontCatalog.entries
            fontSearchError = null
            fontSearching = false
            return@LaunchedEffect
        }
        fontSearching = true
        fontSearchError = null
        FontSearchRepository.search(fontQuery).fold(
            onSuccess = { fontSearchResults = it },
            onFailure = { error ->
                fontSearchResults = FontCatalog.entries.filter { entry ->
                    listOf(entry.label, entry.fileName, entry.source)
                        .any { value -> value.contains(fontQuery, ignoreCase = true) }
                }
                fontSearchError = error.message ?: "Font search failed."
            },
        )
        fontSearching = false
    }

    BackHandler(enabled = activeSubWindow != SettingsSubWindow.DASHBOARD) {
        activeSubWindow = SettingsSubWindow.DASHBOARD
    }

    val activeProviderLabel = enumLabel(settings.ai.provider)
    val activeModelLabel = settings.ai.model.ifBlank { "default" }
    val hasUnifiedKey = settings.ai.apiKey.isNotBlank() ||
        settings.ai.providerKeys.values.any { it.isNotBlank() } ||
        settings.translation.geminiKey.isNotBlank() ||
        settings.translation.groqKey.isNotBlank() ||
        settings.translation.cloudflareToken.isNotBlank()
    val aiStatusSummary =
        "Active Provider: $activeProviderLabel ($activeModelLabel) · ${aiModels.size} local models installed · Key Vault: ${if (hasUnifiedKey) "Configured" else "Not set"}"

    val configuredScienceKeys = buildList {
        if (settings.art.smithsonianApiKey.isNotBlank()) add("Smithsonian")
        if (settings.scientific.googleBooksApiKey.isNotBlank()) add("Google Books")
        if (settings.scientific.openAlexApiKey.isNotBlank()) add("OpenAlex")
        if (settings.scientific.semanticScholarApiKey.isNotBlank()) add("Semantic Scholar")
    }
    val scienceStatusSummary = if (configuredScienceKeys.isNotEmpty()) {
        "${configuredScienceKeys.joinToString(", ")} configured · 10 open sources ready"
    } else {
        "10 open sources ready · Optional API keys available"
    }

    val typographyStatusSummary =
        "${fonts.size + 2} fonts installed · 2 offline dictionaries active"
    val systemStatusSummary =
        "Encrypted backup v2 chunked-GCM · Diagnostic profile: ${android.os.Build.MODEL}"

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            ExecutiveSettingsTopBar(
                title = "Reader settings",
                subtitle = "SYSTEM & INTEGRATIONS · CITIGEN",
                onBack = {
                    if (activeSubWindow != SettingsSubWindow.DASHBOARD) {
                        activeSubWindow = SettingsSubWindow.DASHBOARD
                    } else {
                        onBack()
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .background(appTheme.backgroundBrush())
                .verticalScroll(rememberScrollState())
                .padding(
                    top = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 10.dp else 20.dp,
                    start = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 10.dp else 16.dp,
                    end = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 10.dp else 16.dp,
                    bottom = 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 10.dp else 14.dp),
        ) {
            if (activeSubWindow == SettingsSubWindow.DASHBOARD) {
                SettingsDashboardTile(
                    title = "AI & Translation Hub",
                    subtitle = "Single-key configuration for AI Companion, AI Assistant, Web Summaries, and Translation. No duplicate fields; keys stored locally with zero cloud exposure.",
                    icon = Icons.Outlined.Memory,
                    accent = Color(0xFF58A6FF),
                    badges = listOf(
                        "UNIFIED SECURITY" to false,
                        "ENCRYPTED" to true,
                    ),
                    statusSummary = aiStatusSummary,
                    onClick = { activeSubWindow = SettingsSubWindow.AI_HUB },
                )
                SettingsDashboardTile(
                    title = "App Themes & Custom Palette",
                    subtitle = "21 curated aesthetic themes and custom color spectrum bar for Settings, Find books, Science, AI, Radio, and Audiobooks. Scope restricted (Art and Reader implementations stay independent).",
                    icon = Icons.Outlined.Palette,
                    accent = Color(0xFF60A5FA),
                    badges = listOf(
                        "SCOPED TO 6 SECTIONS" to false,
                    ),
                    footerContent = {
                        val executiveSwatches = listOf(
                            Color(0xFF58A6FF) to "executive_obsidian",
                            Color(0xFFEF4444) to "swiss_grid",
                            Color(0xFFD97706) to "dark_academia",
                            Color(0xFF22D3EE) to "frutiger_aero",
                            Color(0xFF34D399) to "solarpunk_botanical",
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            executiveSwatches.forEach { (swatchColor, presetId) ->
                                val isSelected = settings.appThemePresetId == presetId
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(swatchColor)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) Color.White else appTheme.cardBorder,
                                            shape = RoundedCornerShape(5.dp),
                                        ),
                                )
                            }
                        }
                    },
                    onClick = { activeSubWindow = SettingsSubWindow.THEMES },
                )
                SettingsDashboardTile(
                    title = "Science Databases & Academic Access",
                    subtitle = "API configuration and access tokens for PubMed, arXiv, OpenAlex, Crossref, Semantic Scholar, Smithsonian, and custom academic repositories.",
                    icon = Icons.Outlined.Hub,
                    accent = Color(0xFF3FB950),
                    badges = listOf(
                        "12 SOURCES + CUSTOM" to false,
                    ),
                    statusSummary = scienceStatusSummary,
                    onClick = { activeSubWindow = SettingsSubWindow.SCIENCE_DBS },
                )
                SettingsDashboardTile(
                    title = "Typography, Reference & Reading Targets",
                    subtitle = "Reader font families, offline dictionaries (dexonline.ro, Wiktionary), speech-to-text voice input, daily reading goals, and TTS narration parameters.",
                    icon = Icons.Filled.MenuBook,
                    accent = Color(0xFFA5B4FC),
                    customIcon = {
                        ExecutiveTypographyGlyph(tint = Color(0xFFA5B4FC))
                    },
                    statusSummary = typographyStatusSummary,
                    onClick = { activeSubWindow = SettingsSubWindow.FONTS_DICTIONARY_GOALS },
                )
                SettingsDashboardTile(
                    title = "System, Backup & Diagnostics",
                    subtitle = "App language (English / Română), package-independent encrypted backup archives (.ZIP), database source health, local device storage scan, and crash logs.",
                    icon = Icons.Outlined.VerifiedUser,
                    accent = Color(0xFF94A3B8),
                    statusSummary = systemStatusSummary,
                    onClick = { activeSubWindow = SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS },
                )
                SettingsDashboardTile(
                    title = "Contact",
                    subtitle = "Reach out on Telegram (@provision74) or Reddit (u/Sad_Sympathy_217) for feedback, bug reports, or questions.",
                    icon = Icons.Outlined.Hub,
                    accent = Color(0xFF38BDF8),
                    statusSummary = "Telegram · Reddit",
                    onClick = { activeSubWindow = SettingsSubWindow.CONTACT },
                )
            } else {
                SettingsSubWindowHeader(
                    title = when (activeSubWindow) {
                        SettingsSubWindow.AI_HUB -> "AI & Translation Hub"
                        SettingsSubWindow.THEMES -> "App Themes & Custom Palette"
                        SettingsSubWindow.SCIENCE_DBS -> "Science Databases & Academic Access"
                        SettingsSubWindow.FONTS_DICTIONARY_GOALS -> "Typography, Reference & Reading Targets"
                        SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS -> "System, Backup & Diagnostics"
                        SettingsSubWindow.CONTACT -> "Contact"
                        SettingsSubWindow.DASHBOARD -> "Reader settings"
                    },
                    onBack = { activeSubWindow = SettingsSubWindow.DASHBOARD },
                )
            }

            if (activeSubWindow == SettingsSubWindow.CONTACT) {
                val openLink: (String) -> Unit = { url ->
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
                val copyText: (String, String) -> Unit = { label, value ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText(label, value))
                }
                SettingSection("Telegram") {
                    Text("@provision74", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text("https://t.me/provision74", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD8E0EA))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { openLink("https://t.me/provision74") }, modifier = Modifier.weight(1f)) { Text("Open Telegram") }
                        OutlinedButton(onClick = { copyText("Telegram", "@provision74") }) { Text("Copy") }
                    }
                }
                SettingSection("Reddit") {
                    Text("u/Sad_Sympathy_217", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text("https://www.reddit.com/user/Sad_Sympathy_217", style = MaterialTheme.typography.bodySmall, color = Color(0xFFD8E0EA))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { openLink("https://www.reddit.com/user/Sad_Sympathy_217") }, modifier = Modifier.weight(1f)) { Text("Open Reddit") }
                        OutlinedButton(onClick = { copyText("Reddit", "u/Sad_Sympathy_217") }) { Text("Copy") }
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS) {
                SettingSection("Source health") {
                    Text(
                        "Runs checks against AI engines, translation modules, and book catalogs in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onSourceHealth, modifier = Modifier.fillMaxWidth()) {
                        Text("Check catalogs")
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS) {
                SettingSection("App updates") {
                    com.citigen.reader.AppUpdateSettingsContent()
                }
                SettingSection("Backup & restore") {
                    Text(
                        "Save your library, notes, settings and documents to a local ZIP file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { backupPicker.launch("citigen-backup.zip") },
                            enabled = !backupState.isWorking,
                        ) {
                            Text("Create backup")
                        }
                        OutlinedButton(
                            onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                            enabled = !backupState.isWorking,
                        ) {
                            Text("Restore backup")
                        }
                    }
                    if (backupState.isWorking) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { backupState.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    backupState.message?.let { message ->
                        Spacer(Modifier.height(6.dp))
                        Text(message, style = MaterialTheme.typography.bodySmall, color = appTheme.accent)
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS) {
                SettingSection("General") {
                    Text("App language", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    EnumChooser(
                        values = AppLanguage.entries,
                        selected = settings.language,
                        onSelect = { value ->
                            settingsRepository.update { it.copy(language = value) }
                        },
                    )
                }
            }

            if (activeSubWindow == SettingsSubWindow.THEMES) {
                SettingSection("Themes") {
                    VividAppThemesPickerSection(
                        selectedPresetId = settings.appThemePresetId,
                        customAccentArgb = settings.customAppThemeAccentArgb,
                        customSurfaceArgb = settings.customAppThemeSurfaceArgb,
                        onSelectPreset = { id ->
                            settingsRepository.update { it.copy(appThemePresetId = id) }
                        },
                        onUpdateCustomPalette = { accent, surface ->
                            settingsRepository.update {
                                it.copy(
                                    appThemePresetId = AppThemeCatalog.CUSTOM_ID,
                                    customAppThemeAccentArgb = accent,
                                    customAppThemeSurfaceArgb = surface,
                                )
                            }
                        },
                    )

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))
                    Text("Reading themes by format", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        "Each book follows its format default until you change its theme " +
                            "inside the reader. That change applies only to that book.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { showThemeDialog = true }) {
                        Text("Choose theme by format")
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))
                    Text("News article theme", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ReaderTheme.entries.forEach { theme ->
                            FilterChip(
                                selected = settings.newsArticleTheme == theme,
                                onClick = {
                                    settingsRepository.update { it.copy(newsArticleTheme = theme) }
                                },
                                label = {
                                    Text(
                                        theme.name.lowercase()
                                            .replace('_', ' ')
                                            .replaceFirstChar { it.uppercase() },
                                    )
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))
                    Text("Artwork theme", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        "Home & Library artwork themes are managed in Art & culture.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9AA5B4),
                    )
                }
            }

            if (activeSubWindow == SettingsSubWindow.FONTS_DICTIONARY_GOALS) {
                SettingSection("Fonts") {
                    Text("Reading font", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        EnumChooser(
                            values = ReaderFont.entries,
                            selected = settings.fontFamily,
                            onSelect = { value ->
                                settingsRepository.update { it.copy(fontFamily = value) }
                            },
                        )
                    }
                    if (settings.fontFamily == ReaderFont.CUSTOM) {
                        val current = fonts.firstOrNull { it.path == settings.customFontPath }
                        Text(
                            if (current != null) {
                                "Using ${current.name}."
                            } else {
                                "No custom font selected yet. Open the font catalog or tap Use below."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = appTheme.accent,
                        )
                    }
                    if (fonts.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Installed custom fonts", style = MaterialTheme.typography.titleSmall, color = Color.White)
                        Spacer(Modifier.height(4.dp))
                        fonts.forEach { font ->
                            FontRow(
                                font = font,
                                selected = settings.fontFamily == ReaderFont.CUSTOM &&
                                    settings.customFontPath == font.path,
                                onSelect = {
                                    settingsRepository.update {
                                        it.copy(
                                            fontFamily = ReaderFont.CUSTOM,
                                            customFontPath = font.path,
                                        )
                                    }
                                    fontMessage = "Using ${font.name}."
                                },
                                onDelete = {
                                    fontRepository.delete(font)
                                    fonts = fontRepository.listFonts()
                                    if (settings.customFontPath == font.path) {
                                        settingsRepository.update {
                                            it.copy(fontFamily = ReaderFont.SERIF, customFontPath = null)
                                        }
                                    }
                                    fontMessage = "Deleted ${font.name}."
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Import TTF/OTF files or open the catalog to download fonts. Downloaded fonts activate immediately and remain listed here for one-tap switching.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsWrappingRow {
                        Button(onClick = { fontPicker.launch(arrayOf("*/*")) }) {
                            Text("Add font from device")
                        }
                        OutlinedButton(onClick = { showFontCatalogDialog = true }) {
                            Text("Open font catalog")
                        }
                    }
                    if (!fontMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            fontMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = appTheme.accent,
                        )
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS) {
                SettingSection("Library") {
                    Text("Find books on this device", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        "Search all shared storage for supported documents and add new books to your library.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onScanDevice) {
                        Text("Scan device")
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.FONTS_DICTIONARY_GOALS) {
                SettingSection("Dictionary") {
                    Text(
                        "Lookups use Wiktionary and any offline dictionaries you install. Saved words and their review history stay on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(12.dp))
                    SettingsWrappingRow {
                        Button(onClick = onDictionaries) {
                            Text("Offline dictionaries")
                        }
                        OutlinedButton(onClick = onDictionary) {
                            Text("Dictionary & Vocabulary")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Dictionary edition", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        WiktionaryEditions.all.forEach { edition ->
                            FilterChip(
                                selected = DictionaryUrl.host(settings.dictionary.baseUrl)
                                    .equals(edition.host, ignoreCase = true),
                                onClick = {
                                    settingsRepository.updateDictionary {
                                        it.copy(baseUrl = "https://${edition.host}")
                                    }
                                },
                                label = { Text(edition.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = settings.dictionary.baseUrl,
                        onValueChange = { value -> settingsRepository.updateDictionary { it.copy(baseUrl = value) } },
                        label = { Text("Dictionary site URL") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text(
                        if (DictionaryUrl.normalise(settings.dictionary.baseUrl) == null) {
                            "Use an HTTPS address, for example https://en.wiktionary.org."
                        } else {
                            "Definitions and full entries open on ${DictionaryUrl.host(settings.dictionary.baseUrl)}."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9AA5B4),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = settings.dictionary.altLanguage,
                        onValueChange = { value ->
                            settingsRepository.updateDictionary {
                                it.copy(altLanguage = value.trim().lowercase().take(35).ifBlank { "none" })
                            }
                        },
                        label = { Text("Translation language code") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text(
                        "Wiktionary translation tables use this language code. Write none to hide them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9AA5B4),
                    )
                }
            }

            if (activeSubWindow == SettingsSubWindow.AI_HUB) {
                SettingSection("AI & Translation") {
                    ApiKeyPrivacyNoticeCard(onOpenApiKeysGuide = onApiKeysGuide)
                    Spacer(Modifier.height(10.dp))
                    val aiHubContext = LocalContext.current
                    val aiHubVm = remember(aiHubContext) {
                        AiSettingsViewModel(
                            com.citigen.reader.CitigenApp.instanceOrNull()?.aiSettingsStore
                                ?: AiSettingsStore(aiHubContext.applicationContext),
                        )
                    }
                    val aiHubConfig by aiHubVm.config.collectAsState()
                    val aiHubStatuses by aiHubVm.testStatuses.collectAsState()
                    AiSettingsCard(
                        config = aiHubConfig,
                        testStatuses = aiHubStatuses,
                        onUpdateConfig = aiHubVm::updateConfig,
                        onSelectPreferredEngine = aiHubVm::setPreferredEngine,
                        onTestEngine = aiHubVm::testEngine,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("AI Companion", "AI Assistant", "Web Summaries", "Side-by-Side & Whole-Book Translation").forEach { label ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = appTheme.backgroundTop.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, appTheme.cardBorder),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFD8E0EA),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("AI Assistant & Companion", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = "Enable AI assistant",
                        description = "Summaries, chat, explanations, translations, and mind maps are saved on this device.",
                        checked = settings.ai.enabled,
                        onCheckedChange = { enabled ->
                            settingsRepository.updateAi { it.copy(enabled = enabled) }
                        },
                    )
                    if (!aiTestMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            aiTestMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = appTheme.accent,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    val isLocalTinyMode = settings.ai.provider == AiProvider.TINY_MODEL
                    val activeLocalModelName = remember(settings.ai.localModelPath, settings.ai.model, aiModels) {
                        val inst = aiModels.firstOrNull { it.path == settings.ai.localModelPath }
                        val lbl = inst?.let { m -> AiModelCatalog.entries.firstOrNull { it.id == m.id }?.label }
                        lbl ?: settings.ai.model.ifBlank { java.io.File(settings.ai.localModelPath).nameWithoutExtension.ifBlank { "None selected" } }
                    }
                    val cloudLabel = when (settings.ai.provider) {
                        AiProvider.GEMINI -> "Gemini"
                        AiProvider.OPENROUTER -> "OpenRouter"
                        AiProvider.GROQ -> "Groq"
                        AiProvider.CLOUDFLARE_WORKERS_AI -> "Cloudflare AI"
                        AiProvider.OPENAI_COMPATIBLE -> settings.ai.model.ifBlank { "Custom" }
                        else -> "Gemini"
                    }
                    val modeSummary = if (isLocalTinyMode) "Local Tiny Models - $activeLocalModelName" else "Cloud AI provider - $cloudLabel"
                    Surface(shape = RoundedCornerShape(14.dp), color = Color(0x22101824), border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.45f)), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("AI Execution Mode", style = MaterialTheme.typography.titleSmall, color = Color.White)
                            Text("Active: $modeSummary", style = MaterialTheme.typography.bodySmall, color = appTheme.accent)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !isLocalTinyMode, onClick = { if (isLocalTinyMode) { val fb = listOf(AiProvider.GEMINI, AiProvider.OPENROUTER, AiProvider.GROQ, AiProvider.CLOUDFLARE_WORKERS_AI).firstOrNull { settings.ai.providerKeys[it.name].orEmpty().isNotBlank() } ?: AiProvider.GEMINI; settingsRepository.updateAi { it.copy(provider = fb, apiKey = it.providerKeys[fb.name].orEmpty()) } } }, label = { Text("Cloud AI provider") })
                                FilterChip(selected = isLocalTinyMode, onClick = { val tf = settings.ai.localModelPath.takeIf { it.isNotBlank() && java.io.File(it).isFile } ?: aiModels.firstOrNull { it.path.isNotBlank() && java.io.File(it.path).isFile }?.path.orEmpty(); val mid = aiModels.firstOrNull { it.path == tf }?.id; val tl = AiModelCatalog.entries.firstOrNull { it.id == mid }?.label ?: settings.ai.model.ifBlank { java.io.File(tf).nameWithoutExtension }; if (tf.isNotBlank()) { settingsRepository.updateAi { it.copy(provider = AiProvider.TINY_MODEL, localModelPath = tf, model = tl) }; aiTestMessage = "Switched to Local Tiny Models ($tl)." } else { aiTestMessage = "Download a model in Local text models below first." } }, label = { Text("Local Tiny Models") })
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    CustomAiModulesSection(
                        store = customStore,
                        onSelectModule = { mod ->
                            settingsRepository.updateAi {
                                it.copy(
                                    provider = AiProvider.OPENAI_COMPATIBLE,
                                    baseUrl = mod.baseUrl,
                                    model = mod.model,
                                    apiKey = mod.apiKey,
                                    providerKeys = AiKeyBook.store(
                                        it.providerKeys,
                                        AiProvider.OPENAI_COMPATIBLE.name,
                                        mod.apiKey,
                                    ),
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    EncryptedKeyVaultCard(
                        store = customStore,
                        savedKeys = listOf(
                            "Active AI Key" to settings.ai.apiKey,
                            "Gemini" to settings.ai.providerKeys[AiProvider.GEMINI.name].orEmpty().ifBlank { settings.translation.geminiKey }.ifBlank { aiHubConfig.geminiApiKey },
                            "OpenRouter" to settings.ai.providerKeys[AiProvider.OPENROUTER.name].orEmpty().ifBlank { aiHubConfig.openRouterApiKey },
                            "Groq" to settings.ai.providerKeys[AiProvider.GROQ.name].orEmpty().ifBlank { settings.translation.groqKey }.ifBlank { aiHubConfig.groqApiKey },
                            "Cloudflare Token" to settings.ai.providerKeys[AiProvider.CLOUDFLARE_WORKERS_AI.name].orEmpty().ifBlank { settings.translation.cloudflareToken }.ifBlank { aiHubConfig.cloudflareApiToken },
                            "NVIDIA NIM" to settings.ai.providerKeys[AiProvider.NVIDIA_NIM.name].orEmpty().ifBlank { aiHubConfig.nvidiaApiKey },
                            "Smithsonian" to settings.art.smithsonianApiKey,
                            "Google Books" to settings.scientific.googleBooksApiKey,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Max context: ${settings.ai.maxContextChars / 1000}k characters",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                    )
                    Slider(
                        value = settings.ai.maxContextChars.toFloat(),
                        valueRange = 2_000f..40_000f,
                        steps = 18,
                        onValueChange = { value ->
                            settingsRepository.updateAi {
                                it.copy(maxContextChars = (value / 1000).roundToInt() * 1000)
                            }
                        },
                    )

                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))
                    Text("Translation Routing & Languages", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Choosing a module uses that provider alone. Automatic tries NVIDIA NIM, Gemini, Cloudflare, Groq, OpenRouter, Kilo Free, MyMemory, then Local AI using the keys saved above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Module", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TranslationModule.entries.forEach { module ->
                            FilterChip(
                                selected = settings.translation.module == module,
                                onClick = {
                                    settingsRepository.updateTranslation { it.copy(module = module) }
                                },
                                label = { Text(translationModuleLabel(module)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Source language", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    val sourceOptions = listOf(
                        com.citigen.reader.data.translation.TranslationLanguage("", "Choose source"),
                    ) + TranslationLanguages.options
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sourceOptions.forEach { language ->
                            FilterChip(
                                selected = settings.translation.sourceLanguage == language.code,
                                onClick = {
                                    settingsRepository.updateTranslation {
                                        it.copy(sourceLanguage = language.code)
                                    }
                                },
                                label = {
                                    Text(
                                        if (language.code.isEmpty()) {
                                            language.label
                                        } else {
                                            "From: ${language.label}"
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Target language", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    val targetOptions = listOf(
                        com.citigen.reader.data.translation.TranslationLanguage("", "Choose target"),
                    ) + TranslationLanguages.options.filter { it.code != "auto" }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        targetOptions.forEach { language ->
                            FilterChip(
                                selected = settings.translation.targetLanguage == language.code,
                                onClick = {
                                    settingsRepository.updateTranslation {
                                        it.copy(targetLanguage = language.code)
                                    }
                                },
                                label = {
                                    Text(
                                        if (language.code.isEmpty()) {
                                            language.label
                                        } else {
                                            "To: ${language.label}"
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onTranslationProgress, modifier = Modifier.fillMaxWidth()) {
                        Text("Open translation progress")
                    }

                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))
                    Text("Local text models", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        "On-device models and local Ollama servers run completely offline with zero cloud API keys.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    val deviceAiProfile = remember(context, aiModels.size) {
                        LocalAiCompatibility.inspectDevice(context)
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = appTheme.backgroundTop.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, appTheme.cardBorder),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Device compatibility", style = MaterialTheme.typography.labelLarge, color = Color.White)
                            Text(
                                LocalAiCompatibility.deviceSummaryLine(deviceAiProfile),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD8E0EA),
                            )
                        }
                    }
                    AiModelCatalog.entries.forEach { entry ->
                        val installedModel = aiModels.firstOrNull { it.id == entry.id }
                        val busy = entry.id in aiBusyIds
                        val partialFraction = aiPartialProgress[entry.id] ?: 0f
                        val resumable = partialFraction > 0f && !busy && installedModel == null
                        val compat = remember(deviceAiProfile, entry.id, installedModel != null) {
                            LocalAiCompatibility.evaluate(deviceAiProfile, entry, installedModel != null)
                        }
                        val compatColor = when (compat.tier) {
                            AiCompatibilityTier.COMPATIBLE -> appTheme.accent
                            AiCompatibilityTier.TIGHT -> Color(0xFFFBBF24)
                            AiCompatibilityTier.INCOMPATIBLE -> MaterialTheme.colorScheme.error
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = appTheme.backgroundTop.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, appTheme.cardBorder),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(entry.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                                Text(
                                    entry.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD8E0EA),
                                )
                                Text(
                                    "%.0f MB".format(entry.sizeBytes / (1024f * 1024f)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF9AA5B4),
                                )
                                val translatedHeadline = AppStrings.tr(context, compat.headline)
                                val translatedDetail = compat.detail
                                    .split(" · ")
                                    .joinToString(" · ") { part -> AppStrings.tr(context, part) }
                                Text(
                                    "$translatedHeadline — $translatedDetail",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = compatColor,
                                )
                                if (busy || resumable) {
                                    val progress = aiDownloadProgress?.takeIf { it.id == entry.id }
                                    val fraction = if (busy) progress?.fraction ?: partialFraction else partialFraction
                                    LinearProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    )
                                    val stage = if (busy) {
                                        progress?.stage ?: "Downloading model"
                                    } else {
                                        "Partial download saved (${(partialFraction * 100).toInt()}%). Tap Resume."
                                    }
                                    Text(stage, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD8E0EA))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (installedModel != null) {
                                        Text(
                                            "Installed",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = appTheme.accent,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            enabled = testingTinyModelId == null,
                                            onClick = {
                                                settingsRepository.updateAi {
                                                    it.copy(
                                                        enabled = true,
                                                        provider = AiProvider.TINY_MODEL,
                                                        localModelPath = installedModel.path,
                                                        model = entry.label,
                                                    )
                                                }
                                                testingTinyModelId = entry.id
                                                aiTestMessage = "Loading ${entry.label} offline…"
                                                modelTestScope.launch {
                                                    AiDiagnostics.testTinyModel(installedModel.path).fold(
                                                        onSuccess = { result ->
                                                            aiTestMessage = "Using ${entry.label} offline.\n" +
                                                                formatTinyModelTest(entry.label, result)
                                                        },
                                                        onFailure = { error ->
                                                            aiTestMessage = "Selected ${entry.label}, but it did not start: " +
                                                                (error.message ?: "unknown error")
                                                        },
                                                    )
                                                    testingTinyModelId = null
                                                }
                                            },
                                        ) {
                                            Text(if (testingTinyModelId == entry.id) "Loading…" else "Use")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    aiModelManager.remove(entry.id)
                                                    if (settings.ai.localModelPath == installedModel.path) {
                                                        settingsRepository.updateAi {
                                                            it.copy(localModelPath = "")
                                                        }
                                                    }
                                                }
                                            },
                                        ) {
                                            Text("Remove")
                                        }
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            enabled = !busy && compat.canDownload,
                                            onClick = {
                                                enqueueAiModelDownload(context, entry.id)
                                                aiTestMessage = if (resumable) {
                                                    "Resuming ${entry.label} in the background."
                                                } else {
                                                    "Downloading ${entry.label} in the background."
                                                }
                                            },
                                        ) {
                                            Text(
                                                when {
                                                    busy -> "Downloading…"
                                                    resumable -> "Resume"
                                                    else -> "Download"
                                                },
                                            )
                                        }
                                    }
                                }
                                if (installedModel != null) {
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        enabled = testingTinyModelId == null,
                                        onClick = {
                                            testingTinyModelId = entry.id
                                            aiTestMessage = "Running an offline test on ${entry.label}…"
                                            modelTestScope.launch {
                                                AiDiagnostics.testTinyModel(installedModel.path).fold(
                                                    onSuccess = { result ->
                                                        aiTestMessage = formatTinyModelTest(entry.label, result)
                                                    },
                                                    onFailure = { error ->
                                                        aiTestMessage = "Could not test ${entry.label}: " +
                                                            (error.message ?: "unknown error")
                                                    },
                                                )
                                                testingTinyModelId = null
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            if (testingTinyModelId == entry.id) {
                                                "Testing model…"
                                            } else {
                                                "Test model"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    aiTestMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = appTheme.backgroundTop.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, appTheme.accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // Ollama (On-Device Termux or LAN Server) inside Local text models
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = appTheme.backgroundTop.copy(alpha = 0.72f),
                        border = BorderStroke(
                            width = if (settings.ai.provider == AiProvider.OLLAMA) 1.5.dp else 1.dp,
                            color = if (settings.ai.provider == AiProvider.OLLAMA) appTheme.accent else appTheme.cardBorder,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Ollama (On-Device Termux or LAN Server)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f),
                                )
                                if (settings.ai.provider == AiProvider.OLLAMA) {
                                    Text(
                                        "Active",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = appTheme.accent,
                                    )
                                }
                            }
                            Text(
                                "Connects to Ollama running locally via Termux (http://127.0.0.1:11434) or on your home Wi-Fi PC. Zero cloud dependency.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD8E0EA),
                            )
                            Text(
                                if (ollamaUrlDraft.startsWith("http://") || ollamaUrlDraft.startsWith("https://")) {
                                    "Endpoint ready — tap Use Ollama or Test Ollama below."
                                } else {
                                    "Enter a valid http:// or https:// Ollama endpoint."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = appTheme.accent,
                            )
                            OutlinedTextField(
                                value = ollamaUrlDraft,
                                onValueChange = { value ->
                                    ollamaUrlDraft = value
                                    if (settings.ai.provider == AiProvider.OLLAMA) {
                                        settingsRepository.updateAi { it.copy(baseUrl = value.trim()) }
                                    }
                                },
                                label = { Text("Ollama Base URL") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = ollamaModelDraft,
                                onValueChange = { value ->
                                    ollamaModelDraft = value
                                    if (settings.ai.provider == AiProvider.OLLAMA) {
                                        settingsRepository.updateAi { it.copy(model = value.trim()) }
                                    }
                                },
                                label = { Text("Ollama Model") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Button(
                                    onClick = {
                                        val cleanUrl = ollamaUrlDraft.trim().ifBlank { "http://127.0.0.1:11434" }
                                        val cleanModel = ollamaModelDraft.trim().ifBlank { "llama3.1" }
                                        settingsRepository.updateAi {
                                            it.copy(
                                                enabled = true,
                                                provider = AiProvider.OLLAMA,
                                                baseUrl = cleanUrl,
                                                model = cleanModel,
                                            )
                                        }
                                        ollamaTestMessage = "Ollama ($cleanModel) set as active local engine."
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Use Ollama")
                                }
                                OutlinedButton(
                                    enabled = !isTestingOllama && ollamaUrlDraft.isNotBlank(),
                                    onClick = {
                                        isTestingOllama = true
                                        ollamaTestMessage = null
                                        val probeAi = settings.ai.copy(
                                            provider = AiProvider.OLLAMA,
                                            baseUrl = ollamaUrlDraft.trim(),
                                            model = ollamaModelDraft.trim().ifBlank { "llama3.1" },
                                        )
                                        scope.launch {
                                            AiDiagnostics.testSettingsProvider(
                                                probeAi,
                                                settings.translation,
                                            ).fold(
                                                onSuccess = { ollamaTestMessage = it },
                                                onFailure = { ollamaTestMessage = it.message ?: "Ollama connection failed." },
                                            )
                                            isTestingOllama = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (isTestingOllama) "Testing…" else "Test Ollama")
                                }
                            }
                            if (!ollamaTestMessage.isNullOrBlank()) {
                                Text(
                                    ollamaTestMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = appTheme.accent,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    LocalAiTutorialsButton()
                }
            }

            if (activeSubWindow == SettingsSubWindow.SCIENCE_DBS) {
                SettingSection("Science databases") {
                    ApiKeyPrivacyNoticeCard(onOpenApiKeysGuide = onApiKeysGuide)
                    Spacer(Modifier.height(10.dp))
                    CustomScienceDatabasesSection(store = customStore)
                    Spacer(Modifier.height(10.dp))
                    ApiKeyField("Smithsonian Open Access API key", settings.art.smithsonianApiKey) { value ->
                        settingsRepository.updateArt { it.copy(smithsonianApiKey = value) }
                    }
                    ApiKeyField("Google Books API key", settings.scientific.googleBooksApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(googleBooksApiKey = value) }
                    }
                    ApiKeyField("OpenAlex API key", settings.scientific.openAlexApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(openAlexApiKey = value) }
                    }
                    ApiKeyField("Europeana API key", settings.scientific.europeanaApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(europeanaApiKey = value) }
                    }
                    ApiKeyField("Semantic Scholar API key", settings.scientific.semanticScholarApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(semanticScholarApiKey = value) }
                    }
                    ApiKeyField("CORE API key", settings.scientific.coreApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(coreApiKey = value) }
                    }
                    ApiKeyField("DPLA API key", settings.scientific.dplaApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(dplaApiKey = value) }
                    }
                    ApiKeyField("NASA ADS token", settings.scientific.nasaAdsToken) { value ->
                        settingsRepository.updateScientific { it.copy(nasaAdsToken = value) }
                    }
                    ApiKeyField("Trove API key", settings.scientific.troveApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(troveApiKey = value) }
                    }
                    ApiKeyField("Scopus API key", settings.scientific.scopusApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(scopusApiKey = value) }
                    }
                    ApiKeyField("Lens API token", settings.scientific.lensApiToken) { value ->
                        settingsRepository.updateScientific { it.copy(lensApiToken = value) }
                    }
                    ApiKeyField("Web search API key", settings.scientific.webSearchApiKey) { value ->
                        settingsRepository.updateScientific { it.copy(webSearchApiKey = value) }
                    }
                    ApiKeyField("Web search endpoint", settings.scientific.webSearchEndpoint, secret = false) { value ->
                        settingsRepository.updateScientific { it.copy(webSearchEndpoint = value) }
                    }
                    ApiKeyField("Crawl4AI endpoint", settings.scientific.crawl4aiEndpoint, secret = false) { value ->
                        settingsRepository.updateScientific { it.copy(crawl4aiEndpoint = value) }
                    }
                    ApiKeyField("Crawl4AI token", settings.scientific.crawl4aiApiToken) { value ->
                        settingsRepository.updateScientific { it.copy(crawl4aiApiToken = value) }
                    }
                }
            }

            if (activeSubWindow == SettingsSubWindow.FONTS_DICTIONARY_GOALS) {
                SettingSection("Reading goals") {
                    SliderRow(
                        title = "Daily page goal",
                        description = "Target shown on Home and in Statistics.",
                        value = settings.dailyPageGoal.toFloat(),
                        valueRange = 5f..100f,
                        steps = 18,
                        valueLabel = "${settings.dailyPageGoal} pages/day",
                        onValueChange = { value ->
                            settingsRepository.update { it.copy(dailyPageGoal = value.roundToInt()) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SliderRow(
                        title = "Weekly page goal",
                        description = "Rolling seven-day page target.",
                        value = settings.weeklyPageGoal.toFloat(),
                        valueRange = 50f..1000f,
                        steps = 18,
                        valueLabel = "${settings.weeklyPageGoal} pages/week",
                        onValueChange = { value ->
                            settingsRepository.update { it.copy(weeklyPageGoal = value.roundToInt()) }
                        },
                    )
                }
            }

            if (activeSubWindow == SettingsSubWindow.FONTS_DICTIONARY_GOALS) {
                SettingSection("Behavior") {
                    SwitchRow(
                        title = "Read aloud",
                        description = "Show the play button in the reader toolbar.",
                        checked = settings.textToSpeechEnabled,
                        onCheckedChange = { enabled ->
                            settingsRepository.update { it.copy(textToSpeechEnabled = enabled) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Narration language", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    Text(
                        "Choose the read-aloud voice. Auto follows the app language.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    EnumChooser(
                        values = TtsLanguage.entries,
                        selected = settings.ttsLanguage,
                        onSelect = { language ->
                            settingsRepository.update { it.copy(ttsLanguage = language) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SliderRow(
                        title = "Speech rate",
                        description = "How fast the narrator speaks.",
                        value = settings.ttsRate,
                        valueRange = 0.5f..2f,
                        steps = 5,
                        valueLabel = "${settings.ttsRate.roundToDecimals()}x",
                        onValueChange = { value ->
                            settingsRepository.update { it.copy(ttsRate = value) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SliderRow(
                        title = "Speech pitch",
                        description = "How high or low the voice sounds.",
                        value = settings.ttsPitch,
                        valueRange = 0.5f..2f,
                        steps = 5,
                        valueLabel = "${settings.ttsPitch.roundToDecimals()}x",
                        onValueChange = { value ->
                            settingsRepository.update { it.copy(ttsPitch = value) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SliderRow(
                        title = "Sleep timer",
                        description = "Stop playback after this many minutes. Zero keeps playing.",
                        value = settings.ttsSleepMinutes.toFloat(),
                        valueRange = 0f..60f,
                        steps = 11,
                        valueLabel = if (settings.ttsSleepMinutes == 0) {
                            "Off"
                        } else {
                            "${settings.ttsSleepMinutes} min"
                        },
                        onValueChange = { value ->
                            settingsRepository.update { it.copy(ttsSleepMinutes = value.roundToInt()) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = "Volume keys turn pages",
                        description = "Saved for the next iteration of the reader key handler.",
                        checked = settings.volumeKeysTurnPages,
                        onCheckedChange = { enabled ->
                            settingsRepository.update { it.copy(volumeKeysTurnPages = enabled) }
                        },
                    )
                }
            }

            if (activeSubWindow == SettingsSubWindow.GENERAL_BACKUP_DIAGNOSTICS) {
                SettingSection("Diagnostics") {
                    val displayConfiguration = context.resources.configuration
                    val displayProfile = DeviceProfiles.resolve(
                        smallestWidthDp = displayConfiguration.smallestScreenWidthDp,
                    )
                    val naturalShortSide = minOf(
                        displayConfiguration.screenWidthDp,
                        displayConfiguration.screenHeightDp,
                    ).toFloat()
                    val referenceShortSide = effectiveReferenceShortSideDp(naturalShortSide, displayProfile)
                    Text(
                        "Display profile: ${DeviceProfiles.describe(displayProfile)}" +
                            if (referenceShortSide > 0f) " · ${referenceShortSide.roundToInt()}dp reference" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "If the app restarts while opening a PDF, copy the crash report and the full diagnostics here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = "PDF text-layer selection",
                        description = "Read selectable text directly from PDF pages. Turn off only if a specific PDF crashes.",
                        checked = pdfTextLayerEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) CrashLogger.enableTextLayer(context) else CrashLogger.disableTextLayer(context)
                            pdfTextLayerEnabled = enabled
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        crashReport = buildString {
                            append(
                                CrashLogger.readLastCrash(context)
                                    ?: "No Java crash report has been recorded yet. If the app restarted without a report, the crash was likely native.",
                            )
                            append("\n\n")
                            append(CrashLogger.readAiErrorSummary(context))
                        }
                        crashCopied = false
                        crashDialogVisible = true
                    }) {
                        Text("Crash reports")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        copyToClipboard(
                            context,
                            "CITIGEN error log",
                            CrashLogger.readAiErrorSummary(context),
                        )
                        errorLogCopied = true
                    }) {
                        Text(if (errorLogCopied) "Error log copied" else "Copy error log")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            isBuildingDiagnostics = true
                            scope.launch {
                                diagnosticsReport = DiagnosticsReport.build(context)
                                diagnosticsCopied = false
                                isBuildingDiagnostics = false
                                diagnosticsDialogVisible = true
                            }
                        },
                        enabled = !isBuildingDiagnostics,
                    ) {
                        Text(if (isBuildingDiagnostics) "Building report…" else "Full diagnostics")
                    }
                }
            }
        }
    }

    if (crashDialogVisible) {
        ReportDialog(
            title = "Crash reports",
            report = crashReport,
            copied = crashCopied,
            onCopy = {
                copyToClipboard(context, "CITIGEN crash", crashReport)
                crashCopied = true
            },
            onClear = {
                CrashLogger.clear(context)
                crashReport = "No crash report has been recorded yet."
                crashCopied = false
                crashDialogVisible = false
            },
            onClose = { crashDialogVisible = false },
        )
    }

    if (diagnosticsDialogVisible) {
        ReportDialog(
            title = "Full diagnostics",
            report = diagnosticsReport,
            copied = diagnosticsCopied,
            onCopy = {
                copyToClipboard(context, "CITIGEN diagnostics", diagnosticsReport)
                diagnosticsCopied = true
            },
            onClear = null,
            onClose = { diagnosticsDialogVisible = false },
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Themes", color = Color.White) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Each book follows its format default until you change its theme " +
                            "inside the reader. That change applies only to that book.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )
                    BookFormat.entries.forEach { format ->
                        ThemeDropdownRow(
                            label = format.displayName,
                            selected = settings.formatThemes[format] ?: ReaderTheme.SYSTEM,
                            onSelect = { value ->
                                settingsRepository.setThemeForFormat(format, value)
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close", color = appTheme.accent) }
            },
        )
    }

    if (showFontCatalogDialog) {
        AlertDialog(
            onDismissRequest = { if (!bulkDownloadingFonts) showFontCatalogDialog = false },
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Font catalog", color = Color.White) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Download installs and immediately activates a font. You can switch between installed fonts anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD8E0EA),
                    )

                    Spacer(Modifier.height(10.dp))
                    Text("On this device", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    if (fonts.isEmpty()) {
                        Text(
                            "No fonts installed yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA5B4),
                        )
                    } else {
                        fonts.forEach { font ->
                            FontRow(
                                font = font,
                                selected = settings.fontFamily == ReaderFont.CUSTOM &&
                                    settings.customFontPath == font.path,
                                onSelect = {
                                    settingsRepository.update {
                                        it.copy(
                                            fontFamily = ReaderFont.CUSTOM,
                                            customFontPath = font.path,
                                        )
                                    }
                                    fontMessage = "Using ${font.name}."
                                },
                                onDelete = {
                                    fontRepository.delete(font)
                                    fonts = fontRepository.listFonts()
                                    if (settings.customFontPath == font.path) {
                                        settingsRepository.update {
                                            it.copy(fontFamily = ReaderFont.SERIF, customFontPath = null)
                                        }
                                    }
                                    fontMessage = "Deleted ${font.name}."
                                },
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = appTheme.cardBorder)
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = fontQuery,
                        onValueChange = { fontQuery = it },
                        label = { Text("Search fonts") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { fontQuery = "" }) {
                                Icon(Icons.Filled.Search, contentDescription = "Clear font search", tint = Color.White)
                            }
                        },
                    )
                    if (fontSearching) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    if (!fontSearchError.isNullOrBlank()) {
                        Text(
                            fontSearchError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA5B4),
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    val visibleFontEntries = fontSearchResults
                    val pendingEntries = visibleFontEntries
                        .distinctBy { it.fileName }
                        .filter { entry ->
                            fonts.none { font ->
                                font.name.equals(
                                    entry.fileName.substringBeforeLast('.'),
                                    ignoreCase = true,
                                )
                            }
                        }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            enabled = !bulkDownloadingFonts &&
                                downloadingFontId == null &&
                                pendingEntries.isNotEmpty(),
                            onClick = {
                                bulkDownloadingFonts = true
                                bulkFontProgress = 0f
                                scope.launch {
                                    var failed = 0
                                    pendingEntries.forEachIndexed { index, entry ->
                                        fontRepository.download(entry.url, entry.fileName) { fraction ->
                                            bulkFontProgress = (index + fraction) / pendingEntries.size
                                        }.onFailure { failed++ }
                                        bulkFontProgress = (index + 1f) / pendingEntries.size
                                    }
                                    fonts = fontRepository.listFonts()
                                    bulkDownloadingFonts = false
                                    val downloaded = pendingEntries.size - failed
                                    fontMessage = when {
                                        pendingEntries.isEmpty() -> "Those fonts are already downloaded."
                                        failed == 0 ->
                                            "Downloaded $downloaded fonts. Tap Use to apply one."
                                        else ->
                                            "Downloaded $downloaded fonts; $failed could not be downloaded."
                                    }
                                }
                            },
                        ) {
                            Text(
                                if (bulkDownloadingFonts) {
                                    "Downloading… ${(bulkFontProgress * 100).toInt()}%"
                                } else {
                                    "Download all (${pendingEntries.size})"
                                },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${fonts.size} installed",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9AA5B4),
                        )
                    }
                    if (bulkDownloadingFonts) {
                        LinearProgressIndicator(
                            progress = { bulkFontProgress },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                    if (!fontMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            fontMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = appTheme.accent,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    if (visibleFontEntries.isEmpty()) {
                        Text(
                            "No fonts match this search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA5B4),
                        )
                    }
                    visibleFontEntries.forEach { entry ->
                        val installedFont = fonts.firstOrNull {
                            it.name.equals(entry.fileName.substringBeforeLast('.'), ignoreCase = true)
                        }
                        val busy = downloadingFontId == entry.id
                        Card(
                            colors = CardDefaults.cardColors(containerColor = appTheme.backgroundTop.copy(alpha = 0.72f)),
                            border = BorderStroke(1.dp, appTheme.cardBorder),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(entry.label, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                                Text(
                                    entry.source,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF9AA5B4),
                                )
                                if (busy) {
                                    LinearProgressIndicator(
                                        progress = { fontDownloadFraction },
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (installedFont != null) {
                                        Text(
                                            "Downloaded",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = appTheme.accent,
                                        )
                                        Spacer(Modifier.weight(1f))
                                        OutlinedButton(onClick = {
                                            settingsRepository.update {
                                                it.copy(
                                                    fontFamily = ReaderFont.CUSTOM,
                                                    customFontPath = installedFont.path,
                                                )
                                            }
                                            fontMessage = "Using ${entry.label}."
                                        }) {
                                            Text("Use")
                                        }
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            enabled = downloadingFontId == null &&
                                                !bulkDownloadingFonts,
                                            onClick = {
                                                downloadingFontId = entry.id
                                                fontDownloadFraction = 0f
                                                scope.launch {
                                                    fontRepository.download(
                                                        entry.url,
                                                        entry.fileName,
                                                    ) { fraction ->
                                                        fontDownloadFraction = fraction
                                                    }.fold(
                                                        onSuccess = {
                                                            fonts = fontRepository.listFonts()
                                                            val activated = fonts.firstOrNull {
                                                                it.name.equals(
                                                                    entry.fileName.substringBeforeLast('.'),
                                                                    ignoreCase = true,
                                                                )
                                                            }
                                                            if (activated != null) {
                                                                settingsRepository.update {
                                                                    it.copy(
                                                                        fontFamily = ReaderFont.CUSTOM,
                                                                        customFontPath = activated.path,
                                                                    )
                                                                }
                                                                fontMessage = "Downloaded and activated ${entry.label}."
                                                            } else {
                                                                fontMessage = "Downloaded ${entry.label}."
                                                            }
                                                        },
                                                        onFailure = { error ->
                                                            fontMessage = error.message
                                                                ?: "Could not download ${entry.label}."
                                                        },
                                                    )
                                                    downloadingFontId = null
                                                }
                                            },
                                        ) {
                                            Text(if (busy) "Downloading…" else "Download")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { if (!bulkDownloadingFonts) showFontCatalogDialog = false },
                    enabled = !bulkDownloadingFonts,
                ) {
                    Text("Close", color = appTheme.accent)
                }
            },
        )
    }

    backupState.pendingExport?.let {
        var password by remember { mutableStateOf("") }
        var confirmation by remember { mutableStateOf("") }
        val mismatch = password.isNotBlank() && password != confirmation
        AlertDialog(
            onDismissRequest = backupViewModel::dismissDialogs,
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Create backup", color = Color.White) },
            text = {
                Column {
                    Text(
                        "The backup contains your library, notes, settings and API keys.",
                        color = Color(0xFFD8E0EA),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (recommended)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = SecretFieldVisualTransformation,
                    )
                    if (password.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = confirmation,
                            onValueChange = { confirmation = it },
                            label = { Text("Confirm password") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            isError = mismatch,
                            visualTransformation = SecretFieldVisualTransformation,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (password.isBlank()) {
                            "Without a password the file is a plain ZIP and anyone who " +
                                "opens it can read your API keys."
                        } else {
                            "Keep this password safe: without it the backup cannot be restored."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (password.isBlank()) {
                            MaterialTheme.colorScheme.error
                        } else {
                            Color(0xFFD8E0EA)
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { backupViewModel.confirmExport(password) },
                    enabled = !mismatch,
                ) { Text("Create", color = appTheme.accent) }
            },
            dismissButton = {
                TextButton(onClick = backupViewModel::dismissDialogs) { Text("Cancel", color = Color(0xFFD8E0EA)) }
            },
        )
    }

    backupState.pendingRestore?.let {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = backupViewModel::dismissDialogs,
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Restore backup", color = Color.White) },
            text = {
                Column {
                    Text(
                        "This replaces the current library, notes, AI history and settings. " +
                            "Documents in the backup overwrite files with the same name.",
                        color = Color(0xFFD8E0EA),
                    )
                    if (backupState.restoreEncrypted) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Backup password") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = SecretFieldVisualTransformation,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { backupViewModel.confirmRestore(password) },
                    enabled = !backupState.restoreEncrypted || password.isNotBlank(),
                ) { Text("Replace", color = appTheme.accent) }
            },
            dismissButton = {
                TextButton(onClick = backupViewModel::dismissDialogs) { Text("Cancel", color = Color(0xFFD8E0EA)) }
            },
        )
    }

    backupState.error?.let { error ->
        AlertDialog(
            onDismissRequest = backupViewModel::clearMessage,
            containerColor = appTheme.cardSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFD8E0EA),
            title = { Text("Backup error", color = Color.White) },
            text = { Text(error, color = Color(0xFFD8E0EA)) },
            confirmButton = {
                TextButton(onClick = backupViewModel::clearMessage) { Text("OK", color = appTheme.accent) }
            },
        )
    }
}

private fun com.citigen.reader.data.repository.ReaderSettings.apiKeyOrCfToken(
    translationCfToken: String,
): String = ai.apiKey.ifBlank {
    ai.providerKeys[AiProvider.CLOUDFLARE_WORKERS_AI.name].orEmpty().ifBlank { translationCfToken }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
private fun ReportDialog(
    title: String,
    report: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onClear: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val appTheme = LocalAppTheme.current
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = appTheme.cardSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFD8E0EA),
        title = { Text(title, color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = report,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(title) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 460.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                )
                if (copied) {
                    Text(
                        "Copied to clipboard.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) {
                Text("Copy")
            }
        },
        dismissButton = {
            Row {
                if (onClear != null) {
                    TextButton(onClick = onClear) {
                        Text("Clear")
                    }
                }
                TextButton(onClick = onClose) {
                    Text("Close")
                }
            }
        },
    )
}

@Composable
private fun FontRow(
    font: CustomFont,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(font.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (selected) {
            Text("Active", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        OutlinedButton(onClick = onSelect) { Text("Use") }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete ${font.name}")
        }
    }
}

@Composable
fun SettingSection(
    title: String,
    content: @Composable () -> Unit,
) {
    val appTheme = LocalAppTheme.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = appTheme.cardSurface,
        border = BorderStroke(1.dp, appTheme.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun ThemeDropdownRow(
    label: String,
    selected: ReaderTheme,
    onSelect: (ReaderTheme) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(selected.displayLabel)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                ReaderTheme.entries.forEach { theme ->
                    DropdownMenuItem(
                        text = { Text(theme.displayLabel) },
                        onClick = {
                            expanded = false
                            onSelect(theme)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T : Enum<T>> EnumChooser(
    values: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(enumLabel(value)) },
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    title: String,
    description: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            valueLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun Float.roundToDecimals(): String = String.format(Locale.getDefault(), "%.1f", this)

private fun formatTinyModelTest(label: String, result: TinyModelTestResult): String = buildString {
    append(if (result.passed) "Offline model test passed" else "Offline model test did not pass")
    append(" in %.1f s\n".format(Locale.getDefault(), result.elapsedMs / 1000f))
    if (result.engine.isNotBlank()) {
        append(result.engine)
        append('\n')
    }
    result.steps.forEach { step ->
        val reply = step.reply.replace('\n', ' ').trim().take(140).ifBlank { "(empty answer)" }
        append(if (step.passed) "✓ " else "✗ ")
        append(step.label)
        append(": ")
        append(reply)
        append('\n')
    }
    append("Tested $label with no network connection.")
}

private fun aiPreset(
    provider: AiProvider,
    currentUrl: String,
    currentModel: String,
): Pair<String, String> = when (provider) {
    AiProvider.OPENAI -> "https://api.openai.com/v1" to "gpt-4o-mini"
    AiProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta/openai" to "gemini-4-hydrogen"
    AiProvider.CLAUDE -> "https://api.anthropic.com" to "claude-3-5-haiku-latest"
    AiProvider.DEEPSEEK -> "https://api.deepseek.com/v1" to "deepseek-chat"
    AiProvider.OPENROUTER -> "https://openrouter.ai/api/v1" to "openrouter/free"
    AiProvider.GROQ -> "https://api.groq.com/openai/v1" to "openai/gpt-oss-120b"
    AiProvider.CLOUDFLARE_WORKERS_AI -> "" to "@cf/mistralai/mistral-small-3.1-24b-instruct"
    AiProvider.NVIDIA_NIM -> "https://integrate.api.nvidia.com/v1" to "nvidia/nemotron-3-ultra-550b-a55b"
    AiProvider.KILO_FREE -> "https://ai-gateway.kilo.ai/api/v1" to "kilo-auto/free"
    AiProvider.OLLAMA -> "http://127.0.0.1:11434" to "llama3.1"
    AiProvider.TINY_MODEL -> currentUrl to "Local TinyModel"
    AiProvider.OPENAI_COMPATIBLE ->
        currentUrl.ifBlank { "https://api.openai.com/v1" } to currentModel
}

private fun enumLabel(value: Enum<*>): String = when (value) {
    is com.citigen.reader.data.repository.ReaderTheme -> value.displayLabel
    AppLanguage.ENGLISH -> "English"
    AppLanguage.ROMANIAN -> "Română"
    TtsLanguage.AUTO -> "Auto"
    TtsLanguage.ENGLISH -> "English"
    TtsLanguage.ROMANIAN -> "Romanian"
    AiProvider.GROQ -> "Groq"
    AiProvider.CLOUDFLARE_WORKERS_AI -> "Cloudflare Workers AI"
    AiProvider.NVIDIA_NIM -> "NVIDIA NIM"
    AiProvider.KILO_FREE -> "Kilo Auto Free"
    AiProvider.OPENAI_COMPATIBLE -> "OpenAI-compatible"
    else -> value.name.lowercase().replaceFirstChar { it.uppercase() }
}

private fun translationModuleLabel(module: TranslationModule): String = when (module) {
    TranslationModule.AUTOMATIC -> "Automatic"
    TranslationModule.MY_MEMORY -> "MyMemory"
    TranslationModule.GEMINI -> "Gemini"
    TranslationModule.OPENROUTER -> "OpenRouter"
    TranslationModule.GROQ -> "Groq"
    TranslationModule.CLOUDFLARE_WORKERS_AI -> "Cloudflare AI"
    TranslationModule.NVIDIA_NIM -> "NVIDIA NIM"
    TranslationModule.KILO_FREE -> "Kilo Auto Free"
    TranslationModule.LOCAL_AI -> "Offline AI"
}

@Composable
private fun ApiKeyField(
    label: String,
    value: String,
    secret: Boolean = true,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = if (secret) {
            SecretFieldVisualTransformation
        } else {
            VisualTransformation.None
        },
    )
    Spacer(Modifier.height(8.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsWrappingRow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
