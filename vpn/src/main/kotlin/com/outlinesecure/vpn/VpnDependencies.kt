package com.outlinesecure.vpn

import com.outlinesecure.core.network.ExitIpVerifier
import com.outlinesecure.core.network.NetworkMonitor
import com.outlinesecure.core.security.LockdownInspector
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.engine.OutlineEngineBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared thread-safe state holder observed by UI and updated exclusively by the VPN layer.
 */
class VpnStateHolder {
    private val _connectionState = MutableStateFlow(VpnConnectionState())
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _lockdownStatus = MutableStateFlow(LockdownStatus())
    val lockdownStatus: StateFlow<LockdownStatus> = _lockdownStatus.asStateFlow()

    fun updateConnection(transform: (VpnConnectionState) -> VpnConnectionState) {
        _connectionState.update(transform)
    }

    fun setConnection(state: VpnConnectionState) {
        _connectionState.value = state
    }

    fun setLockdown(status: LockdownStatus) {
        _lockdownStatus.value = status
    }
}

/**
 * Dependency bundle supplied by the Application container so OutlineVpnService works
 * cleanly even when cold-started by Android Always-on VPN without MainActivity.
 */
data class VpnDependencies(
    val serverRepository: ServerRepository,
    val settingsRepository: SettingsRepository,
    val engineBridge: OutlineEngineBridge,
    val networkMonitor: NetworkMonitor,
    val exitIpVerifier: ExitIpVerifier,
    val lockdownInspector: LockdownInspector,
    val stateHolder: VpnStateHolder
)

interface VpnServiceHostProvider {
    fun provideVpnDependencies(): VpnDependencies
}
