package com.outlinesecure.data.repository

import com.outlinesecure.data.local.SettingsDataStore
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.AppThemeMode
import com.outlinesecure.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

class SettingsRepositoryImpl(
    private val dataStore: SettingsDataStore
) : SettingsRepository {

    override fun observeSettings(): Flow<AppSettings> = dataStore.settingsFlow

    override suspend fun getCurrentSettings(): AppSettings = dataStore.readCurrent()

    override suspend fun setAutoReconnect(enabled: Boolean) {
        dataStore.setAutoReconnect(enabled)
    }

    override suspend fun setShowNotifications(enabled: Boolean) {
        dataStore.setShowNotifications(enabled)
    }

    override suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.setThemeMode(mode)
    }

    override suspend fun setSelectedServerId(serverId: String?) {
        dataStore.setSelectedServerId(serverId)
    }

    override suspend fun setForceTcpDns(enabled: Boolean) {
        dataStore.setForceTcpDns(enabled)
    }

    override suspend fun setDnsServers(primary: String, secondary: String) {
        dataStore.setDnsServers(primary, secondary)
    }
}
