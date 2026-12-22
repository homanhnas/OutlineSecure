package com.outlinesecure.domain.usecase

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.ServerProfile
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController
import kotlinx.coroutines.flow.Flow

class ManageServersUseCase(
    private val serverRepository: ServerRepository,
    private val settingsRepository: SettingsRepository,
    private val vpnController: VpnController,
    private val parseOutlineKey: ParseOutlineKeyUseCase
) {
    fun observeServers(): Flow<List<ServerProfile>> = serverRepository.observeServers()

    suspend fun importKey(rawKey: String, customName: String?): AppResult<ServerProfile> {
        return when (val parsed = parseOutlineKey(rawKey)) {
            is AppResult.Error -> parsed
            is AppResult.Success -> {
                val key = parsed.data
                val finalName = customName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: key.suggestedName
                    ?: "Outline Server (${key.port})"

                val saved = serverRepository.addServer(finalName, key)
                if (saved is AppResult.Success) {
                    val currentSelected = settingsRepository.getCurrentSettings().selectedServerId
                    if (currentSelected == null) {
                        settingsRepository.setSelectedServerId(saved.data.id)
                    }
                }
                saved
            }
        }
    }

    suspend fun renameServer(serverId: String, newName: String): AppResult<Unit> {
        val cleaned = newName.trim()
        if (cleaned.isEmpty()) {
            return AppResult.Error("INVALID_NAME", "Server name cannot be blank.")
        }
        return serverRepository.renameServer(serverId, cleaned.take(64))
    }

    suspend fun deleteServer(serverId: String): AppResult<Unit> {
        val activeId = vpnController.connectionState.value.activeServerId
        if (activeId == serverId && vpnController.connectionState.value.isConnected) {
            vpnController.disconnect()
        }
        val result = serverRepository.deleteServer(serverId)
        if (result is AppResult.Success) {
            val currentSettings = settingsRepository.getCurrentSettings()
            if (currentSettings.selectedServerId == serverId) {
                settingsRepository.setSelectedServerId(null)
            }
        }
        return result
    }

    suspend fun selectServer(serverId: String) {
        settingsRepository.setSelectedServerId(serverId)
    }
}
