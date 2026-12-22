package com.outlinesecure.domain.model

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class AppSettings(
    val autoReconnect: Boolean = true,
    val showConnectionNotifications: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val primaryDnsServer: String = DEFAULT_PRIMARY_DNS,
    val secondaryDnsServer: String = DEFAULT_SECONDARY_DNS,
    val forceTcpDns: Boolean = false,
    val selectedServerId: String? = null
) {
    companion object {
        const val DEFAULT_PRIMARY_DNS = "1.1.1.1"
        const val DEFAULT_SECONDARY_DNS = "9.9.9.9"
    }
}
