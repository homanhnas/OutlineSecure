package com.outlinesecure.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.AppThemeMode
import com.outlinesecure.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val dnsError: String? = null,
    val dnsSavedMessage: String? = null
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val dnsError = MutableStateFlow<String?>(null)
    private val dnsSaved = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.observeSettings(),
        dnsError,
        dnsSaved
    ) { settings, err, saved ->
        SettingsUiState(
            settings = settings,
            dnsError = err,
            dnsSavedMessage = saved
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoReconnect(enabled) }
    }

    fun setShowNotifications(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowNotifications(enabled) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setForceTcpDns(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setForceTcpDns(enabled) }
    }

    fun updateDnsServers(primary: String, secondary: String) {
        viewModelScope.launch {
            dnsError.value = null
            dnsSaved.value = null
            runCatching {
                settingsRepository.setDnsServers(primary, secondary)
            }.onSuccess {
                dnsSaved.value = "Tunnel DNS updated. Reconnect VPN to apply."
            }.onFailure { err ->
                dnsError.value = err.message ?: "Invalid IPv4 DNS address."
            }
        }
    }
}
