package com.citigen.reader.ui.standalone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.dictionary.DictionaryEntryMatch
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiSettingsStore
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.translation.TranslationLanguages
import com.citigen.reader.ui.LocalizedText as Text
import com.citigen.reader.ui.modern.ModernGlassCard
import com.citigen.reader.ui.modern.ModernStatusBadge
import com.citigen.reader.ui.modern.ModernTokens
import kotlinx.coroutines.launch

private enum class StandaloneDictMode(val label: String) {
    LOCAL("Local Dictionaries"),
    SYNONYMS("Synonyms"),
    TRANSLATE("Translate"),
}

/**
 * Independent Dictionary hub launched from the universal navigation bar.
 * Never coupled to any opened book or reader session.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StandaloneDictionaryScreen(
    offlineDictionaryManager: OfflineDictionaryManager,
    aiSettingsStore: AiSettingsStore,
    settingsRepository: SettingsRepository,
    onManageDictionaries: () -> Unit,
    onOpenVocabulary: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val installed by offlineDictionaryManager.installed.collectAsStateWithLifecycle(emptyList())

    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(StandaloneDictMode.LOCAL) }
    var loading by remember { mutableStateOf(false) }
    var localMatches by remember { mutableStateOf<List<DictionaryEntryMatch>>(emptyList()) }
    var aiOutput by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val targetLangName = settings.translation.targetLanguage.ifBlank { "English" }
    val targetLangCode = remember(targetLangName) { TranslationLanguages.codeForName(targetLangName) }

    fun runSearch() {
        val word = query.trim()
        if (word.isEmpty()) return
        scope.launch {
            loading = true
            errorMessage = null
            aiOutput = null
            localMatches = emptyList()
            when (mode) {
                StandaloneDictMode.LOCAL -> {
                    val hits = runCatching {
                        offlineDictionaryManager.lookup(word, limitPerDictionary = 5)
                    }.getOrDefault(emptyList())
                    localMatches = hits
                    if (hits.isEmpty()) {
                        errorMessage = if (installed.isEmpty()) {
                            "No offline dictionaries installed yet. Tap Manage Dictionaries below to download one."
                        } else {
                            "No local entry found for \"$word\" in your ${installed.size} installed dictionaries."
                        }
                    }
                }
                StandaloneDictMode.SYNONYMS -> {
                    val config = aiSettingsStore.currentConfig()
                    val res = AiProviderRouter.generateCompletion(
                        config = config,
                        systemPrompt = "You are a concise thesaurus and lexicon. List clear synonyms, antonyms, and short usage nuances for the user's word.",
                        userMessage = "Give synonyms, near-synonyms, and brief usage distinctions for: \"$word\".",
                    )
                    res.onSuccess { aiOutput = it }
                        .onFailure { errorMessage = it.message ?: "Could not fetch synonyms." }
                }
                StandaloneDictMode.TRANSLATE -> {
                    val config = aiSettingsStore.currentConfig()
                    val res = AiProviderRouter.translateSmart(
                        text = word,
                        targetLanguageCode = targetLangCode,
                        targetLanguageName = targetLangName,
                        config = config,
                    )
                    res.onSuccess { aiOutput = it }
                        .onFailure { errorMessage = it.message ?: "Translation failed." }
                }
            }
            loading = false
        }
    }

    Scaffold(
        containerColor = ModernTokens.OledBlack,
        topBar = {
            TopAppBar(
                title = { Text("Dictionary & Lexicon") },
                actions = {
                    TextButton(onClick = onOpenVocabulary) { Text("Vocabulary") }
                    TextButton(onClick = onManageDictionaries) { Text("Manage") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ModernTokens.CardSurface),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Type any word or phrase…") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                trailingIcon = {
                    IconButton(onClick = ::runSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "Search")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StandaloneDictMode.entries.forEach { item ->
                    FilterChip(
                        selected = mode == item,
                        onClick = {
                            mode = item
                            if (query.isNotBlank()) runSearch()
                        },
                        label = { Text(item.label) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModernStatusBadge(
                    text = "${installed.size} offline packs",
                    accent = ModernTokens.AccentBlue,
                )
                ModernStatusBadge(
                    text = "Target: $targetLangName",
                    accent = ModernTokens.AccentEmerald,
                )
            }

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.padding(horizontal = 6.dp))
                    Text("Looking up…", color = ModernTokens.TextSecondary)
                }
            }

            errorMessage?.let { err ->
                ModernGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentBorder = ModernTokens.AccentAmber.copy(alpha = 0.5f),
                ) {
                    Text(err, style = MaterialTheme.typography.bodyMedium)
                    if (installed.isEmpty() && mode == StandaloneDictMode.LOCAL) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onManageDictionaries) {
                            Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Download Offline Dictionaries")
                        }
                    }
                }
            }

            aiOutput?.let { text ->
                ModernGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentBorder = ModernTokens.AccentBlue.copy(alpha = 0.55f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = null,
                            tint = ModernTokens.AccentBlue,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            text = if (mode == StandaloneDictMode.SYNONYMS) "Synonyms for \"$query\"" else "Translation ($targetLangName)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(localMatches) { match ->
                    ModernGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentBorder = ModernTokens.AccentBlue.copy(alpha = 0.35f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = match.word,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            ModernStatusBadge(text = match.dictionaryLabel, accent = ModernTokens.AccentBlue)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(match.definition, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (query.isNotBlank() && !loading) {
                Button(
                    onClick = ::runSearch,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Search \"${query.trim()}\"")
                }
            }
        }
    }
}
