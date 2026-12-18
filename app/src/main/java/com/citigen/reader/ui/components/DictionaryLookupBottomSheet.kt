package com.citigen.reader.ui.components

import androidx.compose.runtime.Composable
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import com.citigen.reader.data.repository.DictionaryLookupRequest
import com.citigen.reader.data.repository.DictionaryRepository
import com.citigen.reader.data.repository.SettingsRepository
import com.citigen.reader.data.repository.VocabularyRepository

@Composable
fun DictionaryLookupBottomSheet(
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
    DictionaryDefinitionSheet(
        request = request,
        dictionaryRepository = dictionaryRepository,
        vocabularyRepository = vocabularyRepository,
        settingsRepository = settingsRepository,
        offlineDictionaryManager = offlineDictionaryManager,
        onAskAi = onAskAi,
        onTranslateWord = onTranslateWord,
        onManageDictionaries = onManageDictionaries,
        onDismiss = onDismiss,
    )
}
