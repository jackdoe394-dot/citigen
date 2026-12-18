package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.dictionary.DictionaryInstallProgress
import com.citigen.reader.data.dictionary.InstalledDictionary
import com.citigen.reader.data.dictionary.OfflineDictionaryCatalog
import com.citigen.reader.data.dictionary.OfflineDictionaryCatalogEntry
import com.citigen.reader.data.dictionary.OfflineDictionaryManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DictionariesUiState(
    val installed: List<InstalledDictionary> = emptyList(),
    val busyIds: Set<String> = emptySet(),
    val progress: DictionaryInstallProgress? = null,
)

class DictionariesViewModel(
    private val manager: OfflineDictionaryManager,
) : ViewModel() {

    val uiState: StateFlow<DictionariesUiState> = combine(
        manager.installed,
        manager.busyIds,
        manager.progress,
    ) { installed, busy, progress ->
        DictionariesUiState(installed, busy, progress)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DictionariesUiState(),
    )

    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _customUrl = MutableStateFlow("")
    val customUrl: StateFlow<String> = _customUrl.asStateFlow()

    fun onCustomUrlChange(value: String) {
        _customUrl.value = value
    }

    fun installCatalogEntry(entry: OfflineDictionaryCatalogEntry) {
        viewModelScope.launch {
            if (manager.isInstalled(entry.id)) {
                _messages.emit("${entry.label} is already installed.")
                return@launch
            }
            _messages.emit("Installing ${entry.label}…")
            manager.install(entry).fold(
                onSuccess = { installed ->
                    _messages.emit("Installed ${installed.label} (${installed.entryCount} entries).")
                },
                onFailure = { error ->
                    _messages.emit(error.message ?: "Could not install ${entry.label}.")
                },
            )
        }
    }

    fun installCustomUrl() {
        val raw = _customUrl.value.trim()
        val validated = validateUrl(raw)
        if (validated == null) {
            viewModelScope.launch {
                _messages.emit("Use an HTTPS link ending in .zip or .tar.xz.")
            }
            return
        }
        val id = manager.suggestId(validated)
        val catalogEntry = OfflineDictionaryCatalog.byId(id)
        viewModelScope.launch {
            if (manager.isInstalled(id)) {
                _messages.emit("A dictionary named \"$id\" is already installed.")
                return@launch
            }
            _messages.emit("Installing $id…")
            manager.installFromUrl(
                id = id,
                label = catalogEntry?.label ?: id,
                source = catalogEntry?.source ?: "Custom URL",
                url = validated,
                preferredFormat = catalogEntry?.archiveFormat
                    ?: com.citigen.reader.data.dictionary.DictionaryArchiveFormat.UNKNOWN,
            ).fold(
                onSuccess = { installed ->
                    _messages.emit("Installed ${installed.label} (${installed.entryCount} entries).")
                    _customUrl.update { "" }
                },
                onFailure = { error ->
                    _messages.emit(error.message ?: "Could not install this dictionary.")
                },
            )
        }
    }

    fun remove(dictionary: InstalledDictionary) {
        viewModelScope.launch {
            manager.remove(dictionary.id).fold(
                onSuccess = { _messages.emit("Removed ${dictionary.label}.") },
                onFailure = { error -> _messages.emit(error.message ?: "Could not remove ${dictionary.label}.") },
            )
        }
    }

    private fun validateUrl(raw: String): String? {
        if (!raw.startsWith("https://", ignoreCase = true)) return null
        val path = raw.substringBefore('?').substringBefore('#')
        val supported = listOf(".zip", ".tar.xz", ".tar.gz", ".tgz", ".dict.dz")
        if (supported.none { path.endsWith(it, ignoreCase = true) }) return null
        return runCatching { java.net.URL(raw) }.getOrNull()?.toExternalForm()
    }
}
