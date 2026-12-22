package com.outlinesecure.feature.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SecurityUiState(
    val vpnState: VpnConnectionState = VpnConnectionState(),
    val lockdownStatus: LockdownStatus = LockdownStatus(),
    val settings: AppSettings = AppSettings()
)

class SecurityViewModel(
    private val vpnController: VpnController,
    settingsRepository: SettingsRepository
) : ViewModel() {

    val uiState: StateFlow<SecurityUiState> = combine(
        vpnController.connectionState,
        vpnController.lockdownStatus,
        settingsRepository.observeSettings()
    ) { vpnState, lockdown, settings ->
        SecurityUiState(
            vpnState = vpnState,
            lockdownStatus = lockdown,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SecurityUiState()
    )

    fun refresh() {
        viewModelScope.launch {
            vpnController.refreshSecurityState()
        }
    }
}
