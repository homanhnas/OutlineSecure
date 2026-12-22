package com.outlinesecure.vpn

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.core.network.UnderlyingNetworkState
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.ConnectionPhase
import com.outlinesecure.domain.model.ResolvedServerProfile
import com.outlinesecure.domain.model.TrafficStats
import com.outlinesecure.domain.model.TunnelVerificationState
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.usecase.ExitProbeResult
import com.outlinesecure.engine.EngineEventCallback
import com.outlinesecure.engine.EngineTunnelConfig
import com.outlinesecure.engine.OutlineEngineBridge
import com.outlinesecure.engine.SocketProtectionCallback
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.nio.charset.StandardCharsets

/**
 * Platform TUN handle abstraction enabling full lifecycle & network-transition testing
 * without requiring an Android kernel TUN device during JVM unit tests.
 */
interface TunInterfaceHandle : Closeable {
    val fd: Int
}

interface VpnServicePlatformAdapter {
    fun establishTun(spec: TunConfigurationSpec): TunInterfaceHandle?
    fun protectSocket(fd: Int): Boolean
    fun syncUnderlyingNetwork()
    fun onStateChanged(state: VpnConnectionState, showDetailedNotification: Boolean)
    fun onSessionStopped()
}

/**
 * Coordinates the complete VPN session lifecycle:
 * - Decrypts server credentials only when connecting and wipes buffers after handoff.
 * - Opens a fail-closed TUN interface (IPv4 + ::/0 IPv6 capture + tunnel DNS).
 * - Starts the native Outline engine with mandatory VpnService.protect() callbacks.
 * - Verifies actual tunnel traffic via ExitIpVerifier after connection.
 * - Handles Wi-Fi <-> Cellular transitions and exponential backoff reconnection while
 *   keeping the TUN interface up to prevent transition leaks.
 */
class VpnLifecycleManager(
    private val serverRepository: ServerRepository,
    private val settingsRepository: SettingsRepository,
    private val engineBridge: OutlineEngineBridge,
    private val tunConfigurator: VpnTunConfigurator,
    private val stateHolder: VpnStateHolder,
    private val underlyingNetworkFlow: Flow<UnderlyingNetworkState>,
    private val verifyExitIp: suspend () -> ExitProbeResult,
    private val platformAdapter: VpnServicePlatformAdapter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lifecycleMutex = Mutex()

    private var activeTun: TunInterfaceHandle? = null
    private var activeServerId: String? = null
    private var activeServerName: String? = null
    private var lastObservedNetworkHandle: Long? = null
    private var intentionallyStopped: Boolean = true

    private var statsJob: Job? = null
    private var verificationJob: Job? = null
    private var networkObserverJob: Job? = null
    private var reconnectJob: Job? = null

    suspend fun connect(serverId: String) {
        lifecycleMutex.withLock {
            intentionallyStopped = false
            reconnectJob?.cancel()
            reconnectJob = null

            val settings = settingsRepository.getCurrentSettings()
            val resolved = when (val result = serverRepository.resolveServerForConnection(serverId)) {
                is AppResult.Error -> {
                    publishState(
                        VpnConnectionState(
                            phase = ConnectionPhase.ERROR,
                            errorMessage = result.message
                        ),
                        settings.showConnectionNotifications
                    )
                    platformAdapter.onSessionStopped()
                    return
                }
                is AppResult.Success -> result.data
            }

            activeServerId = resolved.profile.id
            activeServerName = resolved.profile.name

            publishState(
                VpnConnectionState(
                    phase = ConnectionPhase.CONNECTING,
                    activeServerId = resolved.profile.id,
                    activeServerName = resolved.profile.name,
                    tunnelVerification = TunnelVerificationState.UNVERIFIED
                ),
                settings.showConnectionNotifications
            )

            // Tear down any previous session cleanly before establishing the new tunnel.
            stopEngineAndJobsLocked()
            closeTunLocked()

            val tunSpec = tunConfigurator.buildSpec(settings, resolved.profile.name)
            val tun = platformAdapter.establishTun(tunSpec)
            if (tun == null || tun.fd < 0) {
                SafeLogger.e(TAG, "Failed to establish Android TUN interface")
                publishState(
                    VpnConnectionState(
                        phase = ConnectionPhase.ERROR,
                        activeServerId = resolved.profile.id,
                        activeServerName = resolved.profile.name,
                        errorMessage = "Android denied or failed to create the VPN TUN interface."
                    ),
                    settings.showConnectionNotifications
                )
                platformAdapter.onSessionStopped()
                return
            }
            activeTun = tun
            platformAdapter.syncUnderlyingNetwork()

            val started = startNativeEngineLocked(
                tun = tun,
                resolved = resolved,
                settings = settings
            )

            if (!started) {
                closeTunLocked()
                platformAdapter.onSessionStopped()
                return
            }

            serverRepository.markLastConnected(resolved.profile.id, System.currentTimeMillis())
            startNetworkObserverLocked()
        }
    }

    suspend fun disconnect(reason: String? = null) {
        lifecycleMutex.withLock {
            intentionallyStopped = true
            reconnectJob?.cancel()
            reconnectJob = null
            networkObserverJob?.cancel()
            networkObserverJob = null

            val settings = settingsRepository.getCurrentSettings()
            publishState(
                stateHolder.connectionState.value.copy(phase = ConnectionPhase.DISCONNECTING),
                settings.showConnectionNotifications
            )

            stopEngineAndJobsLocked()
            closeTunLocked()

            activeServerId = null
            activeServerName = null
            lastObservedNetworkHandle = null

            publishState(
                VpnConnectionState(
                    phase = ConnectionPhase.DISCONNECTED,
                    errorMessage = reason
                ),
                settings.showConnectionNotifications
            )
            platformAdapter.onSessionStopped()
        }
    }

    fun destroy() {
        scope.cancel()
    }

    private suspend fun startNativeEngineLocked(
        tun: TunInterfaceHandle,
        resolved: ResolvedServerProfile,
        settings: AppSettings
    ): Boolean {
        val key = resolved.accessKey
        val config = EngineTunnelConfig(
            host = key.host,
            port = key.port,
            cipher = key.cipher.wireName,
            passwordUtf8 = key.password.toByteArray(StandardCharsets.UTF_8),
            prefixBytes = key.prefixBytes.copyOf(),
            dnsServer = settings.primaryDnsServer,
            mtu = VpnTunConfigurator.DEFAULT_MTU,
            allowIPv6 = false,
            forceTcpDns = settings.forceTcpDns
        )

        val protector = SocketProtectionCallback { fd ->
            platformAdapter.protectSocket(fd)
        }

        val listener = object : EngineEventCallback {
            override fun onConnected() {
                SafeLogger.i(TAG, "Outline native engine reported connected")
            }

            override fun onDisconnected(reason: String) {
                SafeLogger.i(TAG, "Outline native engine disconnected: $reason")
            }

            override fun onError(code: String, message: String) {
                SafeLogger.e(TAG, "Outline engine error [$code]: $message")
                if (!intentionallyStopped) {
                    scheduleReconnect(triggerReason = "Tunnel error ($code)")
                }
            }
        }

        val startResult = engineBridge.start(
            tunFd = tun.fd,
            config = config,
            protector = protector,
            listener = listener
        )

        if (startResult.isFailure) {
            val errMsg = startResult.exceptionOrNull()?.message ?: "Failed to start Outline tunnel"
            SafeLogger.e(TAG, "Native engine start failed: $errMsg")
            publishState(
                VpnConnectionState(
                    phase = ConnectionPhase.ERROR,
                    activeServerId = resolved.profile.id,
                    activeServerName = resolved.profile.name,
                    errorMessage = errMsg
                ),
                settings.showConnectionNotifications
            )
            return false
        }

        val connectedAt = System.currentTimeMillis()
        publishState(
            VpnConnectionState(
                phase = ConnectionPhase.CONNECTED,
                activeServerId = resolved.profile.id,
                activeServerName = resolved.profile.name,
                connectedSinceEpochMs = connectedAt,
                tunnelVerification = TunnelVerificationState.VERIFYING,
                dnsProtected = true,
                ipv6FailClosedActive = true
            ),
            settings.showConnectionNotifications
        )

        startStatsPollingLocked(settings.showConnectionNotifications)
        startTunnelVerificationLocked(resolved, settings.showConnectionNotifications)
        return true
    }

    private fun startStatsPollingLocked(showDetailedNotification: Boolean) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && !intentionallyStopped) {
                delay(STATS_POLL_INTERVAL_MS)
                val engineStats = engineBridge.getStats()
                val current = stateHolder.connectionState.value
                if (current.phase == ConnectionPhase.CONNECTED) {
                    val updated = current.copy(
                        stats = TrafficStats(
                            bytesUploaded = engineStats.bytesUploaded,
                            bytesDownloaded = engineStats.bytesDownloaded,
                            droppedIPv6Packets = engineStats.droppedIPv6Packets,
                            dnsQueriesRouted = engineStats.dnsQueriesRouted
                        )
                    )
                    stateHolder.setConnection(updated)
                } else if (current.phase == ConnectionPhase.DISCONNECTED) {
                    break
                }
            }
            if (!showDetailedNotification) {
                SafeLogger.d(TAG, "Stats polling loop exited")
            }
        }
    }

    private fun startTunnelVerificationLocked(
        resolved: ResolvedServerProfile,
        showDetailedNotification: Boolean
    ) {
        verificationJob?.cancel()
        verificationJob = scope.launch {
            // Brief settle time for Android routing tables to apply the TUN routes.
            delay(VERIFY_SETTLE_DELAY_MS)
            if (intentionallyStopped) return@launch

            val latency = engineBridge.measureServerLatencyMs(
                host = resolved.accessKey.host,
                port = resolved.accessKey.port,
                protector = SocketProtectionCallback { fd -> platformAdapter.protectSocket(fd) }
            ).getOrNull()

            val exitProbe = runCatching { verifyExitIp() }.getOrNull()

            lifecycleMutex.withLock {
                if (intentionallyStopped) return@withLock
                val current = stateHolder.connectionState.value
                if (current.phase != ConnectionPhase.CONNECTED) return@withLock

                val verified = exitProbe != null &&
                    exitProbe.reachableOverTunnel &&
                    !exitProbe.ipv4Address.isNullOrBlank()

                val updated = current.copy(
                    latencyMs = latency,
                    exitIpv4 = exitProbe?.ipv4Address,
                    tunnelVerification = if (verified) {
                        TunnelVerificationState.VERIFIED
                    } else {
                        TunnelVerificationState.FAILED
                    },
                    ipv6FailClosedActive = exitProbe?.ipv6Address == null
                )
                publishState(updated, showDetailedNotification)
            }
        }
    }

    private fun startNetworkObserverLocked() {
        networkObserverJob?.cancel()
        networkObserverJob = scope.launch {
            underlyingNetworkFlow.collect { netState ->
                if (intentionallyStopped) return@collect

                if (!netState.isAvailable) {
                    SafeLogger.w(TAG, "Underlying network unavailable; holding TUN fail-closed")
                    val settings = settingsRepository.getCurrentSettings()
                    lifecycleMutex.withLock {
                        if (intentionallyStopped) return@withLock
                        val current = stateHolder.connectionState.value
                        if (current.phase == ConnectionPhase.CONNECTED) {
                            publishState(
                                current.copy(
                                    phase = ConnectionPhase.RECONNECTING,
                                    tunnelVerification = TunnelVerificationState.UNVERIFIED
                                ),
                                settings.showConnectionNotifications
                            )
                        }
                    }
                    return@collect
                }

                val previousHandle = lastObservedNetworkHandle
                lastObservedNetworkHandle = netState.networkHandle

                val currentPhase = stateHolder.connectionState.value.phase
                val handleChanged = previousHandle != null &&
                    netState.networkHandle != null &&
                    previousHandle != netState.networkHandle

                if (handleChanged || currentPhase == ConnectionPhase.RECONNECTING) {
                    SafeLogger.i(TAG, "Underlying network transition detected (${netState.transport}); rebinding engine")
                    scheduleReconnect(triggerReason = "Network switched to ${netState.transport}")
                }
            }
        }
    }

    private fun scheduleReconnect(triggerReason: String) {
        if (intentionallyStopped) return
        if (reconnectJob?.isActive == true) return

        reconnectJob = scope.launch {
            val settings = settingsRepository.getCurrentSettings()
            if (!settings.autoReconnect) {
                SafeLogger.i(TAG, "Auto-reconnect disabled; disconnecting after: $triggerReason")
                disconnect(reason = triggerReason)
                return@launch
            }

            val serverId = activeServerId ?: return@launch
            val serverName = activeServerName

            lifecycleMutex.withLock {
                if (intentionallyStopped) return@withLock
                publishState(
                    stateHolder.connectionState.value.copy(
                        phase = ConnectionPhase.RECONNECTING,
                        activeServerId = serverId,
                        activeServerName = serverName,
                        tunnelVerification = TunnelVerificationState.UNVERIFIED
                    ),
                    settings.showConnectionNotifications
                )
            }

            var attempt = 0
            while (isActive && !intentionallyStopped && attempt < MAX_RECONNECT_ATTEMPTS) {
                val backoffMs = (BASE_RECONNECT_DELAY_MS * (1L shl attempt.coerceAtMost(4)))
                    .coerceAtMost(MAX_RECONNECT_DELAY_MS)
                if (attempt > 0) {
                    delay(backoffMs)
                }
                attempt++

                val reconnected = lifecycleMutex.withLock {
                    if (intentionallyStopped) return@withLock true
                    val tun = activeTun ?: return@withLock false
                    val resolved = when (val res = serverRepository.resolveServerForConnection(serverId)) {
                        is AppResult.Success -> res.data
                        is AppResult.Error -> return@withLock false
                    }
                    val currentSettings = settingsRepository.getCurrentSettings()
                    stopEngineAndJobsLocked()
                    platformAdapter.syncUnderlyingNetwork()
                    startNativeEngineLocked(tun, resolved, currentSettings)
                }

                if (reconnected) {
                    SafeLogger.i(TAG, "VPN reconnected cleanly on attempt #$attempt")
                    return@launch
                }
            }

            if (!intentionallyStopped) {
                lifecycleMutex.withLock {
                    stopEngineAndJobsLocked()
                    closeTunLocked()
                    publishState(
                        VpnConnectionState(
                            phase = ConnectionPhase.ERROR,
                            activeServerId = serverId,
                            activeServerName = serverName,
                            errorMessage = "Unable to reconnect after network interruption."
                        ),
                        settings.showConnectionNotifications
                    )
                    platformAdapter.onSessionStopped()
                }
            }
        }
    }

    private suspend fun stopEngineAndJobsLocked() {
        statsJob?.cancel()
        statsJob = null
        verificationJob?.cancel()
        verificationJob = null
        runCatching { engineBridge.stop() }
    }

    private fun closeTunLocked() {
        val current = activeTun
        activeTun = null
        runCatching { current?.close() }
    }

    private fun publishState(state: VpnConnectionState, showDetailedNotification: Boolean) {
        stateHolder.setConnection(state)
        platformAdapter.onStateChanged(state, showDetailedNotification)
    }

    companion object {
        private const val TAG = "VpnLifecycleManager"
        private const val STATS_POLL_INTERVAL_MS = 1_000L
        private const val VERIFY_SETTLE_DELAY_MS = 450L
        private const val BASE_RECONNECT_DELAY_MS = 1_000L
        private const val MAX_RECONNECT_DELAY_MS = 15_000L
        private const val MAX_RECONNECT_ATTEMPTS = 6
    }
}
