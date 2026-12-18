package com.citigen.reader.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.repository.DeviceBookScanner
import com.citigen.reader.data.repository.DeviceScanProgress
import com.citigen.reader.data.repository.DeviceScanStateBus
import com.citigen.reader.data.repository.DeviceScanWorker
import com.citigen.reader.data.repository.FolderScanResult
import com.citigen.reader.data.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeviceScanUiState(
    val hasAccess: Boolean = false,
    val isScanning: Boolean = false,
    val pillHidden: Boolean = false,
    val progress: DeviceScanProgress = DeviceScanProgress(),
    val message: String? = null,
    val permissionMessage: String? = null,
)

class DeviceScanViewModel(
    context: Context,
    private val repository: LibraryRepository,
) : ViewModel() {
    private val appContext = context.applicationContext
    private val scanner = DeviceBookScanner(appContext, repository)
    private var folderScanJob: Job? = null

    private val _uiState = MutableStateFlow(DeviceScanUiState(hasAccess = scanner.hasAccess()))
    val uiState: StateFlow<DeviceScanUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            DeviceScanStateBus.state.collect { bus ->
                _uiState.update { current ->
                    val folderActive = folderScanJob?.isActive == true
                    val stillScanning = bus.isScanning || folderActive
                    current.copy(
                        isScanning = stillScanning,
                        pillHidden = if (!stillScanning) false else current.pillHidden,
                        progress = bus.progress,
                        message = bus.message ?: current.message,
                    )
                }
            }
        }
    }

    fun hasAccess(): Boolean = scanner.hasAccess()

    fun refreshPermission() {
        _uiState.update { it.copy(hasAccess = hasAccess()) }
    }

    fun startDeviceScan() {
        if (!hasAccess()) {
            _uiState.update {
                it.copy(
                    permissionMessage = "Android needs All files access to search shared storage. You can also choose one folder instead.",
                )
            }
            return
        }
        if (_uiState.value.isScanning) {
            _uiState.update { it.copy(pillHidden = false) }
            return
        }

        _uiState.update {
            it.copy(
                hasAccess = true,
                isScanning = true,
                pillHidden = false,
                progress = DeviceScanProgress(),
            )
        }
        DeviceScanWorker.enqueue(appContext)
    }

    fun scanFolder(uri: Uri) {
        if (_uiState.value.isScanning) return
        folderScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    hasAccess = hasAccess(),
                    isScanning = true,
                    pillHidden = false,
                    progress = DeviceScanProgress(),
                )
            }
            try {
                val result = repository.scanFolder(uri)
                val scan = result.getOrNull()
                val msg = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: if (scan == null) {
                        "Could not open the selected folder."
                    } else {
                        folderResultMessage(scan)
                    }
                _uiState.update {
                    it.copy(
                        hasAccess = hasAccess(),
                        isScanning = false,
                        pillHidden = false,
                        message = msg,
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        pillHidden = false,
                        message = "Background scan stopped.",
                    )
                }
                throw e
            }
        }
    }

    fun hideProgressPill() {
        _uiState.update { it.copy(pillHidden = true) }
    }

    fun cancelScan() {
        folderScanJob?.cancel()
        folderScanJob = null
        DeviceScanWorker.cancel(appContext)
        DeviceScanStateBus.markCancelled()
        _uiState.update {
            it.copy(
                isScanning = false,
                pillHidden = false,
                message = "Background scan stopped.",
            )
        }
    }

    fun clearMessage() {
        DeviceScanStateBus.clearMessage()
        _uiState.update { it.copy(message = null) }
    }

    fun clearPermissionMessage() {
        _uiState.update { it.copy(permissionMessage = null) }
    }

    private fun folderResultMessage(result: FolderScanResult): String = when {
        result.found == 0 -> "Folder scan complete: no supported books found."
        result.imported == 0 -> "Folder scan complete: all ${result.duplicates} books are already in your library."
        else -> buildString {
            append("Added ${result.imported} book${if (result.imported == 1) "" else "s"} from folder")
            if (result.duplicates > 0) append(" (${result.duplicates} already in library)")
            if (result.failed > 0) append(" · ${result.failed} skipped")
            append(".")
        }
    }
}
