package com.outlinesecure.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.AppThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

/**
 * Non-sensitive application preferences persisted via Jetpack DataStore.
 * Access keys and credentials are NEVER stored here.
 */
class SettingsDataStore(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = {
                File(context.applicationContext.noBackupFilesDir, SETTINGS_FILE_NAME)
            }
        )
    )

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                SafeLogger.w(TAG, "IO error reading preferences; using defaults")
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> mapToSettings(prefs) }

    suspend fun readCurrent(): AppSettings = settingsFlow.first()

    suspend fun setAutoReconnect(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_RECONNECT] = enabled }
    }

    suspend fun setShowNotifications(enabled: Boolean) {
        dataStore.edit { it[KEY_SHOW_NOTIFICATIONS] = enabled }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setSelectedServerId(serverId: String?) {
        dataStore.edit { prefs ->
            if (serverId.isNullOrBlank()) {
                prefs.remove(KEY_SELECTED_SERVER_ID)
            } else {
                prefs[KEY_SELECTED_SERVER_ID] = serverId
            }
        }
    }

    suspend fun setForceTcpDns(enabled: Boolean) {
        dataStore.edit { it[KEY_FORCE_TCP_DNS] = enabled }
    }

    suspend fun setDnsServers(primary: String, secondary: String) {
        val cleanPrimary = primary.trim()
        val cleanSecondary = secondary.trim()
        require(isValidIpv4(cleanPrimary)) { "Primary DNS must be a valid IPv4 address" }
        require(cleanSecondary.isEmpty() || isValidIpv4(cleanSecondary)) {
            "Secondary DNS must be empty or a valid IPv4 address"
        }
        dataStore.edit { prefs ->
            prefs[KEY_PRIMARY_DNS] = cleanPrimary
            prefs[KEY_SECONDARY_DNS] = cleanSecondary
        }
    }

    private fun mapToSettings(prefs: Preferences): AppSettings {
        val themeRaw = prefs[KEY_THEME_MODE]
        val theme = AppThemeMode.entries.firstOrNull { it.name == themeRaw } ?: AppThemeMode.SYSTEM
        return AppSettings(
            autoReconnect = prefs[KEY_AUTO_RECONNECT] ?: true,
            showConnectionNotifications = prefs[KEY_SHOW_NOTIFICATIONS] ?: true,
            themeMode = theme,
            primaryDnsServer = prefs[KEY_PRIMARY_DNS] ?: AppSettings.DEFAULT_PRIMARY_DNS,
            secondaryDnsServer = prefs[KEY_SECONDARY_DNS] ?: AppSettings.DEFAULT_SECONDARY_DNS,
            forceTcpDns = prefs[KEY_FORCE_TCP_DNS] ?: false,
            selectedServerId = prefs[KEY_SELECTED_SERVER_ID]
        )
    }

    private fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val value = part.toIntOrNull() ?: return@all false
            value in 0..255 && part == value.toString()
        }
    }

    companion object {
        private const val TAG = "SettingsDataStore"
        private const val SETTINGS_FILE_NAME = "outlinesecure_settings.preferences_pb"

        private val KEY_AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        private val KEY_SHOW_NOTIFICATIONS = booleanPreferencesKey("show_notifications")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_PRIMARY_DNS = stringPreferencesKey("primary_dns")
        private val KEY_SECONDARY_DNS = stringPreferencesKey("secondary_dns")
        private val KEY_FORCE_TCP_DNS = booleanPreferencesKey("force_tcp_dns")
        private val KEY_SELECTED_SERVER_ID = stringPreferencesKey("selected_server_id")
    }
}
