package com.outlinesecure.feature.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.outlinesecure.domain.model.SecurityDiagnosticsReport
import com.outlinesecure.domain.usecase.RunSecurityDiagnosticsUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiagnosticsUiState(
    val isRunning: Boolean = false,
    val lastReport: SecurityDiagnosticsReport? = null,
    val error: String? = null
)

class DiagnosticsViewModel(
    private val runSecurityDiagnosticsUseCase: RunSecurityDiagnosticsUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    fun runDiagnostics() {
        if (_uiState.value.isRunning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunning = true, error = null) }
            runCatching { runSecurityDiagnosticsUseCase() }
                .onSuccess { report ->
                    _uiState.update { it.copy(isRunning = false, lastReport = report) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isRunning = false,
                            error = err.message ?: "Diagnostics failed to complete."
                        )
                    }
                }
        }
    }
}
