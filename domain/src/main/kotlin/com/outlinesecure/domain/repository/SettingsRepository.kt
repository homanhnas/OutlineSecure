package com.outlinesecure.domain.repository

import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.AppThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun getCurrentSettings(): AppSettings
    suspend fun setAutoReconnect(enabled: Boolean)
    suspend fun setShowNotifications(enabled: Boolean)
    suspend fun setThemeMode(mode: AppThemeMode)
    suspend fun setSelectedServerId(serverId: String?)
    suspend fun setForceTcpDns(enabled: Boolean)
    suspend fun setDnsServers(primary: String, secondary: String)
}
