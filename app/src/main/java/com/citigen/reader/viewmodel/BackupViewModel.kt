package com.citigen.reader.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.repository.BackupRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BackupUiState(
    val isWorking: Boolean = false,
    val progress: Float = 0f,
    val message: String? = null,
    val error: String? = null,
    /** Restore file chosen; waits for confirmation (and a password if encrypted). */
    val pendingRestore: Uri? = null,
    /** True when the chosen restore file is password-encrypted. */
    val restoreEncrypted: Boolean = false,
    /** Export destination chosen; waits for an optional password. */
    val pendingExport: Uri? = null,
)

class BackupViewModel(
    context: Context,
    private val repository: BackupRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BackupUiState())
    val uiState: StateFlow<BackupUiState> = _uiState.asStateFlow()

    /** The destination is chosen first; the password dialog follows. */
    fun requestExport(uri: Uri) {
        _uiState.value = BackupUiState(pendingExport = uri)
    }

    /** [password] empty means a plain ZIP, with a warning shown in the dialog. */
    fun confirmExport(password: String) {
        val uri = _uiState.value.pendingExport ?: return
        viewModelScope.launch {
            _uiState.value = BackupUiState(isWorking = true, message = "Preparing backup…")
            val result = repository.exportBackup(uri, password) { done, total ->
                val fraction = if (total <= 0L) 1f else done.toFloat() / total.toFloat()
                _uiState.value = _uiState.value.copy(progress = fraction.coerceIn(0f, 1f))
            }
            _uiState.value = result.fold(
                onSuccess = {
                    BackupUiState(message = "Backup saved", progress = 1f)
                },
                onFailure = {
                    BackupUiState(error = it.message ?: "Backup failed")
                },
            )
        }
    }

    /** Reads the file header so the dialog can ask for a password only when needed. */
    fun requestRestore(uri: Uri) {
        viewModelScope.launch {
            val encrypted = repository.isBackupEncrypted(uri)
            _uiState.value = BackupUiState(
                pendingRestore = uri,
                restoreEncrypted = encrypted,
            )
        }
    }

    fun confirmRestore(password: String) {
        val uri = _uiState.value.pendingRestore ?: return
        viewModelScope.launch {
            _uiState.value = BackupUiState(isWorking = true, message = "Restoring backup…")
            val result = repository.restoreBackup(uri, password) { done, total ->
                val fraction = if (total <= 0L) 1f else done.toFloat() / total.toFloat()
                _uiState.value = _uiState.value.copy(progress = fraction.coerceIn(0f, 1f))
            }
            _uiState.value = result.fold(
                onSuccess = { summary ->
                    BackupUiState(
                        message = "Restored ${summary.books} books and ${summary.files} files",
                        progress = 1f,
                    )
                },
                onFailure = {
                    BackupUiState(error = it.message ?: "Restore failed")
                },
            )
        }
    }

    fun dismissDialogs() {
        _uiState.value = _uiState.value.copy(
            pendingRestore = null,
            restoreEncrypted = false,
            pendingExport = null,
            error = null,
        )
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null, error = null)
    }
}
