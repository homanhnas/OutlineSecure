package com.outlinesecure.vpn

import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.ServiceCompat
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.domain.model.ConnectionPhase
import com.outlinesecure.domain.model.VpnConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Native Android VpnService hosting the OutlineSecure full-device tunnel.
 * Supports manual connections, Android Always-on VPN cold starts, and OS Lockdown reporting.
 */
class OutlineVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var dependencies: VpnDependencies
    private lateinit var notificationManager: VpnNotificationManager
    private lateinit var lifecycleManager: VpnLifecycleManager
    private val tunConfigurator = VpnTunConfigurator()

    private var initialized = false

    override fun onCreate() {
        super.onCreate()
        val provider = applicationContext as? VpnServiceHostProvider
        if (provider == null) {
            SafeLogger.e(TAG, "Application does not implement VpnServiceHostProvider")
            stopSelf()
            return
        }

        dependencies = provider.provideVpnDependencies()
        notificationManager = VpnNotificationManager(this).apply {
            ensureChannelsCreated()
        }

        val platformAdapter = object : VpnServicePlatformAdapter {
            override fun establishTun(spec: TunConfigurationSpec): TunInterfaceHandle? {
                val pfd: ParcelFileDescriptor = tunConfigurator.establishTun(Builder(), spec)
                    ?: return null
                return object : TunInterfaceHandle {
                    override val fd: Int get() = pfd.fd
                    override fun close() {
                        runCatching { pfd.close() }
                    }
                }
            }

            override fun protectSocket(fd: Int): Boolean {
                return protect(fd)
            }

            override fun syncUnderlyingNetwork() {
                val underlying = dependencies.networkMonitor.findBestUnderlyingNetwork()
                runCatching {
                    if (underlying != null) {
                        setUnderlyingNetworks(arrayOf(underlying))
                    } else {
                        setUnderlyingNetworks(null)
                    }
                }
            }

            override fun onStateChanged(state: VpnConnectionState, showDetailedNotification: Boolean) {
                if (state.phase != ConnectionPhase.DISCONNECTED) {
                    startForegroundCompat(state, showDetailedNotification)
                }
            }

            override fun onSessionStopped() {
                serviceScope.launch {
                    ServiceCompat.stopForeground(this@OutlineVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    notificationManager.cancelNotification()
                    stopSelf()
                }
            }
        }

        lifecycleManager = VpnLifecycleManager(
            serverRepository = dependencies.serverRepository,
            settingsRepository = dependencies.settingsRepository,
            engineBridge = dependencies.engineBridge,
            tunConfigurator = tunConfigurator,
            stateHolder = dependencies.stateHolder,
            underlyingNetworkFlow = dependencies.networkMonitor.observeUnderlyingNetwork(),
            verifyExitIp = { dependencies.exitIpVerifier.verify() },
            platformAdapter = platformAdapter
        )
        initialized = true
        refreshLockdownSnapshot()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!initialized) {
            stopSelf()
            return START_NOT_STICKY
        }

        refreshLockdownSnapshot()

        val action = intent?.action
        when (action) {
            ACTION_DISCONNECT -> {
                serviceScope.launch {
                    lifecycleManager.disconnect()
                }
                return START_NOT_STICKY
            }

            ACTION_REFRESH_LOCKDOWN -> {
                refreshLockdownSnapshot()
                if (!dependencies.stateHolder.connectionState.value.isConnected) {
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                promoteImmediateForeground()
                serviceScope.launch {
                    val targetId = serverId
                        ?: dependencies.settingsRepository.getCurrentSettings().selectedServerId
                    if (targetId.isNullOrBlank()) {
                        dependencies.stateHolder.setConnection(
                            VpnConnectionState(
                                phase = ConnectionPhase.ERROR,
                                errorMessage = "No Outline server selected."
                            )
                        )
                        ServiceCompat.stopForeground(this@OutlineVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@launch
                    }
                    lifecycleManager.connect(targetId)
                }
                return START_STICKY
            }

            else -> {
                // Triggered by Android Always-on VPN (intent == null or action == SERVICE_INTERFACE)
                SafeLogger.i(TAG, "Service started by Android Always-on VPN or system restart")
                promoteImmediateForeground()
                serviceScope.launch {
                    val selectedId = dependencies.settingsRepository.getCurrentSettings().selectedServerId
                    if (selectedId.isNullOrBlank()) {
                        SafeLogger.w(TAG, "Always-on VPN started but no server profile is selected")
                        dependencies.stateHolder.setConnection(
                            VpnConnectionState(
                                phase = ConnectionPhase.ERROR,
                                errorMessage = "Always-on VPN requires a selected Outline server profile."
                            )
                        )
                        ServiceCompat.stopForeground(this@OutlineVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@launch
                    }
                    lifecycleManager.connect(selectedId)
                }
                return START_STICKY
            }
        }
    }

    override fun onRevoke() {
        SafeLogger.w(TAG, "VPN permission revoked by Android OS or another VPN app")
        if (initialized) {
            serviceScope.launch {
                lifecycleManager.disconnect(
                    reason = "VPN permission was revoked by the system or another VPN app."
                )
            }
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        if (initialized) {
            dependencies.lockdownInspector.clearSnapshot()
            lifecycleManager.destroy()
            notificationManager.cancelNotification()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteImmediateForeground() {
        val current = dependencies.stateHolder.connectionState.value
        val placeholder = if (current.phase == ConnectionPhase.DISCONNECTED) {
            current.copy(phase = ConnectionPhase.CONNECTING)
        } else {
            current
        }
        startForegroundCompat(placeholder, showDetailedNotification = true)
    }

    private fun startForegroundCompat(state: VpnConnectionState, showDetailedNotification: Boolean) {
        val notification = notificationManager.buildNotification(state, showDetailedNotification)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            VpnNotificationManager.NOTIFICATION_ID,
            notification,
            serviceType
        )
    }

    private fun refreshLockdownSnapshot() {
        if (!initialized) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            dependencies.lockdownInspector.recordServiceSnapshot(
                isAlwaysOn = isAlwaysOn,
                isLockdownEnabled = isLockdownEnabled
            )
        }
        dependencies.stateHolder.setLockdown(dependencies.lockdownInspector.inspect())
    }

    companion object {
        private const val TAG = "OutlineVpnService"
        const val ACTION_CONNECT = "com.outlinesecure.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.outlinesecure.vpn.ACTION_DISCONNECT"
        const val ACTION_REFRESH_LOCKDOWN = "com.outlinesecure.vpn.ACTION_REFRESH_LOCKDOWN"
        const val EXTRA_SERVER_ID = "com.outlinesecure.vpn.EXTRA_SERVER_ID"
    }
}
