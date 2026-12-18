package com.citigen.reader.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.citigen.reader.data.dictionary.DictionaryEntryMatch
import com.citigen.reader.data.dictionary.OfflineDictionaryCatalog
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import com.citigen.reader.data.repository.DefinitionOutcome
import com.citigen.reader.data.repository.DefinitionResult
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.DictionaryUrl
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.VocabularyRepository
import com.citigen.reader.data.repository.WiktionaryEditions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import com.citigen.reader.ui.modern.ModernDictionarySheetHeader
import com.citigen.reader.ui.modern.ModernTokens

/**
 * Definition card used by both reader surfaces. Looking up a word never saves
 * it to the spaced-repetition queue; the explicit button does that, with the
 * source sentence and location attached.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryDefinitionSheet(
    request: DictionaryLookupRequest,
    dictionaryRepository: DictionaryRepository,
    vocabularyRepository: VocabularyRepository,
    settingsRepository: SettingsRepository,
    offlineDictionaryManager: OfflineDictionaryManager? = null,
    onAskAi: ((String) -> Unit)? = null,
    onTranslateWord: ((String) -> Unit)? = null,
    onManageDictionaries: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val saveScope = rememberCoroutineScope()
    var result by remember { mutableStateOf<DefinitionResult?>(null) }
    var offlineMatches by remember { mutableStateOf<List<DictionaryEntryMatch>>(emptyList()) }
    var savedOfflineIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var inVocabulary by remember { mutableStateOf(false) }
    var selectedDictionaryId by remember { mutableStateOf<String?>(null) }
    var activeWord by remember(request) { mutableStateOf(request.word) }
    var editableWord by remember(request) { mutableStateOf(request.word) }
    var editingWord by remember(request) { mutableStateOf(false) }

    fun submitEditedWord() {
        val cleaned = editableWord.trim()
        if (cleaned.isNotEmpty()) {
            activeWord = cleaned
            editingWord = false
        }
    }

    val targetLanguage = settings.dictionary.altLanguage.takeIf { it != "none" }
        ?: settings.ai.targetLanguage

    // Which dictionary direction is useful depends on the selected word, not
    // just on which packs happen to be installed:
    //   Romanian word in a Romanian book -> ro-en and ro-ro
    //   English word in an English book  -> en-ro and English Wiktionary
    // Offline hits tell us which source language actually contains the word.
    val installedIds = offlineDictionaryManager?.installed
        ?.collectAsStateWithLifecycle(emptyList())?.value.orEmpty().map { it.id }
    val installedKey = installedIds.sorted().joinToString(",")
    val busyDictionaryIds = offlineDictionaryManager?.busyIds
        ?.collectAsStateWithLifecycle(emptySet())?.value.orEmpty()
    val dictionaryProgress = offlineDictionaryManager?.progress
        ?.collectAsStateWithLifecycle(null)?.value
    val customDictionaryBaseUrl = settings.dictionary.baseUrl
    val translationSourceLanguage = settings.translation.sourceLanguage

    LaunchedEffect(request) {
        selectedDictionaryId = null
    }

    LaunchedEffect(
        request,
        activeWord,
        targetLanguage,
        installedKey,
        selectedDictionaryId,
        customDictionaryBaseUrl,
        translationSourceLanguage,
    ) {
        result = null
        offlineMatches = emptyList()
        savedOfflineIds = emptySet()
        status = null
        inVocabulary = false
        loading = true

        val hits = if (offlineDictionaryManager != null) {
            runCatching {
                withTimeout(5_000) {
                    offlineDictionaryManager.lookup(activeWord, limitPerDictionary = 2)
                }
            }.getOrDefault(emptyList())
        } else emptyList()
        offlineMatches = if (selectedDictionaryId == null) {
            hits
        } else {
            hits.filter { it.dictionaryId.equals(selectedDictionaryId, ignoreCase = true) }
        }

        val hasRomanianDiacritics = activeWord.any {
            it in setOf('ă', 'â', 'î', 'ș', 'ț', 'Ă', 'Â', 'Î', 'Ș', 'Ț')
        }
        val hitLanguage = hits.firstNotNullOfOrNull { hit ->
            hit.dictionaryId.substringBefore('-').takeIf { code ->
                code.length == 2 && WiktionaryEditions.find(code) != null
            }
        }
        val selectedLanguage = selectedDictionaryId?.substringBefore('-')
            ?.takeIf { it.length == 2 && WiktionaryEditions.find(it) != null }
        val inferredLanguage = if (hasRomanianDiacritics) {
            hits.firstOrNull { it.dictionaryId.startsWith("ro-") }?.dictionaryId?.substringBefore('-')
                ?: hitLanguage
        } else {
            hits.firstOrNull { it.dictionaryId.startsWith("en-") }?.dictionaryId?.substringBefore('-')
                ?: hitLanguage
        }
        val bookLanguage = selectedLanguage
            ?: inferredLanguage
            ?: installedIds.firstNotNullOfOrNull { id ->
            id.substringBefore('-').takeIf { it.length == 2 && it != "en" }
        }?.takeIf { WiktionaryEditions.find(it) != null }
            ?: translationSourceLanguage.takeIf {
                it.isNotBlank() && it != "auto" && WiktionaryEditions.find(it) != null
            }

        val editionBase = bookLanguage?.let { WiktionaryEditions.find(it)?.host }
            ?.let { "https://$it" }
        val baseOverride = editionBase?.takeIf {
            customDictionaryBaseUrl.isBlank() ||
                customDictionaryBaseUrl == DictionaryUrl.DEFAULT_BASE_URL
        }

        // A lookup can try several fallback words and endpoints. Bound it so a
        // slow/unreachable wiki can never leave the sheet spinning forever.
        val outcome = runCatching {
            withTimeout(45_000) {
                dictionaryRepository.define(
                    rawWord = activeWord,
                    bookLanguage = bookLanguage,
                    targetLanguage = targetLanguage,
                    baseUrlOverride = baseOverride,
                )
            }
        }.getOrElse { error ->
            DefinitionOutcome.Failed(
                error.message ?: "Lookup timed out",
                DictionaryUrl.host(baseOverride ?: DictionaryUrl.DEFAULT_BASE_URL),
            )
        }
        when (outcome) {
            is DefinitionOutcome.Found -> {
                val found = outcome.result
                result = found
                // Saving into the dictionary DB is best-effort: never make the
                // definition card wait for a second network round trip.
                runCatching {
                    withTimeout(10_000) {
                        dictionaryRepository.lookup(found.word, request.bookId)
                        inVocabulary = vocabularyRepository.isSaved(found.word, found.sourceLanguage)
                    }
                }
            }
            DefinitionOutcome.NotFound -> {
                status = if (offlineMatches.isNotEmpty()) {
                    "Showing offline definitions below."
                } else {
                    "No definition was found for \"$activeWord\"."
                }
            }
            is DefinitionOutcome.Failed -> {
                status = if (offlineMatches.isNotEmpty()) {
                    "Online lookup failed (${outcome.host}); showing offline definitions below."
                } else {
                    "${outcome.message} (${outcome.host})"
                }
            }
        }
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ModernTokens.CardSurface,
        contentColor = ModernTokens.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Dictionary & Quick Insights",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onDismiss) { Text("Close") }
            }

            ModernDictionarySheetHeader(
                word = result?.word ?: activeWord,
                partOfSpeech = result?.senses?.firstOrNull()?.partOfSpeech,
                onAddToVocabulary = {
                    val found = result
                    val def = found?.let { dictionaryRepository.flatten(it) }
                        ?: offlineMatches.firstOrNull()?.definition
                        ?: "Saved from reader"
                    inVocabulary = true
                    status = "Saved $activeWord to your vocabulary."
                    saveScope.launch {
                        runCatching {
                            vocabularyRepository.collect(
                                rawWord = found?.word ?: activeWord,
                                definition = def,
                                language = found?.sourceLanguage?.ifBlank { "en" } ?: "en",
                                translationLanguage = targetLanguage,
                                bookId = request.bookId,
                                bookTitle = request.bookTitle,
                                locator = request.locator,
                                sentence = request.sentence,
                            )
                        }
                    }
                },
                onAskAi = {
                    onDismiss()
                    onAskAi?.invoke(
                        request.sentence?.takeIf { it.isNotBlank() } ?: activeWord,
                    )
                },
                onTranslate = {
                    if (onTranslateWord != null) {
                        onDismiss()
                        onTranslateWord.invoke(activeWord)
                    } else {
                        val found = result
                        status = found?.translations?.firstOrNull()?.let {
                            "${it.language.uppercase()}: ${it.terms.joinToString(", ")}"
                        } ?: "Tap Ask AI to translate this word."
                    }
                },
            )

            val notFound = !loading && result == null && offlineMatches.isEmpty()

            if (notFound || editingWord) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (notFound) {
                        Text(
                            text = "Word not found. Edit it below (e.g., fix OCR typo or use base form) and search again:",
                            style = MaterialTheme.typography.bodySmall,
                            color = ModernTokens.AccentAmber,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = editableWord,
                            onValueChange = { editableWord = it },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            placeholder = { Text("Edit word…") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submitEditedWord() }),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = ::submitEditedWord,
                            enabled = editableWord.trim().isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                    }
                }
            } else {
                TextButton(
                    onClick = {
                        editableWord = activeWord
                        editingWord = true
                    },
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Edit word")
                }
            }

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.padding(horizontal = 8.dp))
                    Text("Looking up \"$activeWord\"…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (!status.isNullOrBlank()) {
                Text(
                    status.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (offlineDictionaryManager != null) {
                Text("Dictionary", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Choose which dictionary answers this word. A missing pack can be downloaded here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedDictionaryId == null,
                        onClick = { selectedDictionaryId = null },
                        label = { Text("All installed") },
                    )
                    OfflineDictionaryCatalog.entries.forEach { entry ->
                        val installed = installedIds.any { it.equals(entry.id, ignoreCase = true) }
                        val busy = entry.id in busyDictionaryIds
                        FilterChip(
                            selected = installed && selectedDictionaryId.equals(entry.id, ignoreCase = true),
                            enabled = !busy,
                            onClick = {
                                if (installed) {
                                    selectedDictionaryId = entry.id
                                } else {
                                    saveScope.launch {
                                        offlineDictionaryManager.install(entry)
                                            .onSuccess {
                                                selectedDictionaryId = entry.id
                                                status = "${entry.label} is ready. Looking up \"$activeWord\" again."
                                            }
                                            .onFailure { error ->
                                                status = "Could not download ${entry.label}: ${error.message ?: "unknown error"}"
                                            }
                                    }
                                }
                            },
                            label = {
                                Text(
                                    when {
                                        busy -> "Downloading ${entry.label}"
                                        installed -> entry.label
                                        else -> "Download ${entry.label}"
                                    },
                                )
                            },
                        )
                    }
                }
                if (dictionaryProgress != null) {
                    LinearProgressIndicator(
                        progress = { dictionaryProgress.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (offlineMatches.isNotEmpty()) {
                Text("Offline dictionaries", style = MaterialTheme.typography.titleSmall)
                offlineMatches.forEach { match ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(match.word, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${match.dictionaryLabel} · ${match.source}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(match.definition, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    enabled = match.dictionaryId !in savedOfflineIds,
                                    onClick = {
                                        savedOfflineIds = savedOfflineIds + match.dictionaryId
                                        status = "Saved ${match.word} from ${match.dictionaryLabel} to your vocabulary."
                                        saveScope.launch {
                                            runCatching {
                                                vocabularyRepository.collect(
                                                    rawWord = match.word,
                                                    definition = match.definition,
                                                    language = match.dictionaryId.substringBefore('-'),
                                                    translationLanguage = targetLanguage,
                                                    bookId = request.bookId,
                                                    bookTitle = request.bookTitle,
                                                    locator = request.locator,
                                                    sentence = request.sentence,
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Text(
                                        if (match.dictionaryId in savedOfflineIds) {
                                            "In vocabulary"
                                        } else {
                                            "Save to vocabulary"
                                        },
                                    )
                                }
                                val entryUrl = offlineDictionaryManager?.entryUrlFor(match)
                                if (entryUrl != null) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching { uriHandler.openUri(entryUrl) }
                                                .onFailure { error ->
                                                    status = "Could not open the browser: ${error.message ?: "no browser available"}"
                                                }
                                        },
                                    ) { Text("Open full entry") }
                                }
                            }
                        }
                    }
                }
                if (result != null) HorizontalDivider()
            }

            result?.let { found ->
                Text(found.word, style = MaterialTheme.typography.titleLarge)
                Text(
                    "${DictionaryUrl.host(found.baseUrl)} · ${found.sourceLanguage.uppercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                found.senses.forEach { sense ->
                    Text(
                        sense.partOfSpeech.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    sense.definitions.forEach { definition ->
                        Text("• $definition", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (found.translations.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Translations", style = MaterialTheme.typography.titleSmall)
                    found.translations.forEach { group ->
                        Text(
                            "${group.language.uppercase()}: ${group.terms.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (!request.sentence.isNullOrBlank()) {
                    Card(Modifier.fillMaxWidth()) {
                        Text(
                            request.sentence.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !inVocabulary,
                        onClick = {
                            val language = found.sourceLanguage.ifBlank { "en" }
                            status = "Saved ${found.word} to your vocabulary."
                            inVocabulary = true
                            saveScope.launch {
                                runCatching {
                                    vocabularyRepository.collect(
                                        rawWord = found.word,
                                        definition = dictionaryRepository.flatten(found),
                                        language = language,
                                        translationLanguage = targetLanguage,
                                        bookId = request.bookId,
                                        bookTitle = request.bookTitle,
                                        locator = request.locator,
                                        sentence = request.sentence,
                                    )
                                }
                            }
                        },
                    ) {
                        Text(if (inVocabulary) "In vocabulary" else "Save to vocabulary")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching { uriHandler.openUri(found.entryUrl) }
                                .onFailure { error ->
                                    status = "Could not open the browser: ${error.message ?: "no browser available"}"
                                }
                        },
                    ) {
                        Text("Open full entry")
                    }
                    TextButton(onDismiss) { Text("Close") }
                }
            } ?: run {
                TextButton(onDismiss) { Text("Close") }
            }
            HorizontalDivider(color = ModernTokens.SubtleBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = {
                        onDismiss()
                        onManageDictionaries?.invoke()
                    },
                ) {
                    Text(
                        "Manage Dictionaries",
                        color = ModernTokens.AccentBlue,
                    )
                }
                Text(
                    text = result?.let { "Source: ${DictionaryUrl.host(it.baseUrl)}" }
                        ?: offlineMatches.firstOrNull()?.let { "Source: ${it.dictionaryLabel}" }
                        ?: "Offline / Wiktionary",
                    style = MaterialTheme.typography.labelSmall,
                    color = ModernTokens.TextSecondary,
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
