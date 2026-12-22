package com.outlinesecure.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.ServerProfile
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController
import com.outlinesecure.domain.usecase.ConnectVpnUseCase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val vpnState: VpnConnectionState = VpnConnectionState(),
    val selectedServer: ServerProfile? = null,
    val totalServers: Int = 0,
    val lockdownStatus: LockdownStatus = LockdownStatus(),
    val elapsedSeconds: Long = 0L,
    val transientMessage: String? = null
)

class HomeViewModel(
    serverRepository: ServerRepository,
    settingsRepository: SettingsRepository,
    private val vpnController: VpnController,
    private val connectVpnUseCase: ConnectVpnUseCase
) : ViewModel() {

    private val transientMessage = MutableStateFlow<String?>(null)

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000L)
        }
    }

    private val baseFlow = combine(
        vpnController.connectionState,
        serverRepository.observeServers(),
        settingsRepository.observeSettings(),
        vpnController.lockdownStatus
    ) { vpnState, servers, settings, lockdown ->
        val selected = servers.firstOrNull { it.id == settings.selectedServerId }
            ?: servers.firstOrNull { it.id == vpnState.activeServerId }
        Quad(vpnState, selected, servers.size, lockdown)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        baseFlow,
        tickerFlow,
        transientMessage
    ) { quad, nowMs, message ->
        val connectedSince = quad.vpnState.connectedSinceEpochMs
        val elapsed = if (quad.vpnState.isConnected && connectedSince != null) {
            ((nowMs - connectedSince) / 1_000L).coerceAtLeast(0L)
        } else {
            0L
        }
        HomeUiState(
            vpnState = quad.vpnState,
            selectedServer = quad.selectedServer,
            totalServers = quad.totalServers,
            lockdownStatus = quad.lockdown,
            elapsedSeconds = elapsed,
            transientMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    fun connectWithPermissionGranted(serverId: String?) {
        viewModelScope.launch {
            transientMessage.value = null
            val result = if (serverId != null) {
                connectVpnUseCase.connectTo(serverId)
            } else {
                connectVpnUseCase.connectSelected()
            }
            if (result is AppResult.Error) {
                transientMessage.value = result.message
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            transientMessage.value = null
            val result = connectVpnUseCase.disconnect()
            if (result is AppResult.Error) {
                transientMessage.value = result.message
            }
        }
    }

    fun refreshSecurityState() {
        viewModelScope.launch {
            vpnController.refreshSecurityState()
        }
    }

    fun clearMessage() {
        transientMessage.value = null
    }

    private data class Quad(
        val vpnState: VpnConnectionState,
        val selectedServer: ServerProfile?,
        val totalServers: Int,
        val lockdown: LockdownStatus
    )
}
