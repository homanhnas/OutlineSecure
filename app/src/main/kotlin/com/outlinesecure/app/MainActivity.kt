package com.outlinesecure.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outlinesecure.app.ui.navigation.OutlineSecureRoot
import com.outlinesecure.app.ui.settings.SettingsViewModel
import com.outlinesecure.app.ui.theme.OutlineSecureTheme
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.feature.diagnostics.DiagnosticsViewModel
import com.outlinesecure.feature.home.HomeViewModel
import com.outlinesecure.feature.security.SecurityViewModel
import com.outlinesecure.feature.servers.ServersViewModel

class MainActivity : ComponentActivity() {

    private lateinit var homeViewModel: HomeViewModel
    private lateinit var serversViewModel: ServersViewModel
    private lateinit var securityViewModel: SecurityViewModel
    private lateinit var diagnosticsViewModel: DiagnosticsViewModel
    private lateinit var settingsViewModel: SettingsViewModel

    private var pendingConnectServerId: String? = null
    private var hasPendingConnect: Boolean = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && hasPendingConnect) {
            val serverId = pendingConnectServerId
            hasPendingConnect = false
            pendingConnectServerId = null
            homeViewModel.connectWithPermissionGranted(serverId)
        } else {
            hasPendingConnect = false
            pendingConnectServerId = null
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // VPN tunnel operates regardless of notification permission; no blocking error needed.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as OutlineSecureApp).container
        val factory = AppViewModelFactory(container)
        val provider = ViewModelProvider(this, factory)

        homeViewModel = provider[HomeViewModel::class.java]
        serversViewModel = provider[ServersViewModel::class.java]
        securityViewModel = provider[SecurityViewModel::class.java]
        diagnosticsViewModel = provider[DiagnosticsViewModel::class.java]
        settingsViewModel = provider[SettingsViewModel::class.java]

        setContent {
            val settings by container.settingsRepository
                .observeSettings()
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            OutlineSecureTheme(themeMode = settings.themeMode) {
                OutlineSecureRoot(
                    homeViewModel = homeViewModel,
                    serversViewModel = serversViewModel,
                    securityViewModel = securityViewModel,
                    diagnosticsViewModel = diagnosticsViewModel,
                    settingsViewModel = settingsViewModel,
                    onRequestConnect = { serverId ->
                        requestPermissionsAndConnect(serverId)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        homeViewModel.refreshSecurityState()
        securityViewModel.refresh()
    }

    private fun requestPermissionsAndConnect(serverId: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            pendingConnectServerId = serverId
            hasPendingConnect = true
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            homeViewModel.connectWithPermissionGranted(serverId)
        }
    }
}

private class AppViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        HomeViewModel::class.java -> HomeViewModel(
            serverRepository = container.serverRepository,
            settingsRepository = container.settingsRepository,
            vpnController = container.vpnController,
            connectVpnUseCase = container.connectVpnUseCase
        ) as T

        ServersViewModel::class.java -> ServersViewModel(
            manageServersUseCase = container.manageServersUseCase,
            settingsRepository = container.settingsRepository,
            vpnController = container.vpnController
        ) as T

        SecurityViewModel::class.java -> SecurityViewModel(
            vpnController = container.vpnController,
            settingsRepository = container.settingsRepository
        ) as T

        DiagnosticsViewModel::class.java -> DiagnosticsViewModel(
            runSecurityDiagnosticsUseCase = container.runSecurityDiagnosticsUseCase
        ) as T

        SettingsViewModel::class.java -> SettingsViewModel(
            settingsRepository = container.settingsRepository
        ) as T

        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
