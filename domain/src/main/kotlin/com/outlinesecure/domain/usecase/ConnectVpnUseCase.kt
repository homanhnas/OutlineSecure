package com.outlinesecure.domain.usecase

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController

class ConnectVpnUseCase(
    private val vpnController: VpnController,
    private val settingsRepository: SettingsRepository
) {
    suspend fun connectSelected(): AppResult<Unit> {
        val selectedId = settingsRepository.getCurrentSettings().selectedServerId
            ?: return AppResult.Error("NO_SERVER_SELECTED", "Select or import an Outline server first.")
        return vpnController.connect(selectedId)
    }

    suspend fun connectTo(serverId: String): AppResult<Unit> {
        settingsRepository.setSelectedServerId(serverId)
        return vpnController.connect(serverId)
    }

    suspend fun disconnect(): AppResult<Unit> = vpnController.disconnect()
}
