package com.outlinesecure.feature.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.ServerProfile
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController
import com.outlinesecure.domain.usecase.ManageServersUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ServersUiState(
    val servers: List<ServerProfile> = emptyList(),
    val selectedServerId: String? = null,
    val activeServerId: String? = null,
    val isVpnConnected: Boolean = false,
    val feedbackError: String? = null,
    val feedbackSuccess: String? = null
)

class ServersViewModel(
    private val manageServersUseCase: ManageServersUseCase,
    settingsRepository: SettingsRepository,
    vpnController: VpnController
) : ViewModel() {

    private val feedbackError = MutableStateFlow<String?>(null)
    private val feedbackSuccess = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ServersUiState> = combine(
        manageServersUseCase.observeServers(),
        settingsRepository.observeSettings(),
        vpnController.connectionState,
        feedbackError,
        feedbackSuccess
    ) { servers, settings, vpnState, err, ok ->
        ServersUiState(
            servers = servers,
            selectedServerId = settings.selectedServerId,
            activeServerId = vpnState.activeServerId,
            isVpnConnected = vpnState.isConnected,
            feedbackError = err,
            feedbackSuccess = ok
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ServersUiState()
    )

    fun importKey(rawKey: String, customName: String?, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            clearMessages()
            when (val res = manageServersUseCase.importKey(rawKey, customName)) {
                is AppResult.Success -> {
                    feedbackSuccess.value = "Imported \"${res.data.name}\" into encrypted keystore storage."
                    onSuccess()
                }
                is AppResult.Error -> {
                    feedbackError.value = res.message
                }
            }
        }
    }

    fun renameServer(serverId: String, newName: String) {
        viewModelScope.launch {
            clearMessages()
            when (val res = manageServersUseCase.renameServer(serverId, newName)) {
                is AppResult.Success -> feedbackSuccess.value = "Server renamed."
                is AppResult.Error -> feedbackError.value = res.message
            }
        }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            clearMessages()
            when (val res = manageServersUseCase.deleteServer(serverId)) {
                is AppResult.Success -> feedbackSuccess.value = "Server profile deleted."
                is AppResult.Error -> feedbackError.value = res.message
            }
        }
    }

    fun selectServer(serverId: String) {
        viewModelScope.launch {
            clearMessages()
            manageServersUseCase.selectServer(serverId)
        }
    }

    fun clearMessages() {
        feedbackError.value = null
        feedbackSuccess.value = null
    }
}
