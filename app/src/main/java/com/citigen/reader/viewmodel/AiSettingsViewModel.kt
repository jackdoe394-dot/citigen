package com.citigen.reader.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import com.citigen.reader.data.repository.AiSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ProviderTestStatus {
    data object Idle : ProviderTestStatus
    data object Testing : ProviderTestStatus
    data class Success(val message: String) : ProviderTestStatus
    data class Error(val message: String) : ProviderTestStatus
}

class AiSettingsViewModel(
    private val store: AiSettingsStore,
) : ViewModel() {

    val config: StateFlow<AiRoutingConfig> = store.config

    private val _testStatuses =
        MutableStateFlow<Map<ActiveAiEngine, ProviderTestStatus>>(emptyMap())
    val testStatuses: StateFlow<Map<ActiveAiEngine, ProviderTestStatus>> =
        _testStatuses.asStateFlow()


    fun updateConfig(transform: (AiRoutingConfig) -> AiRoutingConfig) {
        store.update(transform)
    }

    fun setPreferredEngine(engine: ActiveAiEngine?) {
        store.update { it.copy(preferredEngine = engine) }
    }

    fun testEngine(engine: ActiveAiEngine) {
        if (_testStatuses.value[engine] is ProviderTestStatus.Testing) return

        _testStatuses.update { it + (engine to ProviderTestStatus.Testing) }
        viewModelScope.launch {
            val result = AiProviderRouter.testProvider(engine, store.currentConfig())
            val nextStatus = result.fold(
                onSuccess = { msg -> ProviderTestStatus.Success(msg) },
                onFailure = { err -> ProviderTestStatus.Error(err.message ?: "Connection failed") },
            )
            _testStatuses.update { it + (engine to nextStatus) }
        }
    }
}
