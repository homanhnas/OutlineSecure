package com.outlinesecure.vpn

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.core.network.UnderlyingNetworkState
import com.outlinesecure.core.network.UnderlyingTransport
import com.outlinesecure.domain.model.AppSettings
import com.outlinesecure.domain.model.AppThemeMode
import com.outlinesecure.domain.model.ConnectionPhase
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.OutlineCipher
import com.outlinesecure.domain.model.ResolvedServerProfile
import com.outlinesecure.domain.model.ServerProfile
import com.outlinesecure.domain.model.TunnelVerificationState
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.usecase.ExitProbeResult
import com.outlinesecure.engine.EngineEventCallback
import com.outlinesecure.engine.EngineTrafficStats
import com.outlinesecure.engine.EngineTunnelConfig
import com.outlinesecure.engine.OutlineEngineBridge
import com.outlinesecure.engine.SocketProtectionCallback
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VpnLifecycleManagerTest {

    @Test
    fun `connects verifies exit IP invokes protect and cleanly disconnects`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val networkFlow = MutableSharedFlow<UnderlyingNetworkState>(replay = 1)
        networkFlow.tryEmit(UnderlyingNetworkState(true, UnderlyingTransport.WIFI, 100L))

        val fakeEngine = FakeOutlineEngine()
        val fakePlatform = FakePlatformAdapter()
        val stateHolder = VpnStateHolder()

        val manager = VpnLifecycleManager(
            serverRepository = FakeServerRepository(),
            settingsRepository = FakeSettingsRepository(AppSettings(autoReconnect = true)),
            engineBridge = fakeEngine,
            tunConfigurator = VpnTunConfigurator(),
            stateHolder = stateHolder,
            underlyingNetworkFlow = networkFlow,
            verifyExitIp = {
                ExitProbeResult(
                    ipv4Address = "198.51.100.200",
                    ipv6Address = null,
                    reachableOverTunnel = true
                )
            },
            platformAdapter = fakePlatform,
            ioDispatcher = dispatcher
        )

        manager.connect("srv-1")
        advanceTimeBy(600L)
        runCurrent()

        val connectedState = stateHolder.connectionState.value
        assertEquals(ConnectionPhase.CONNECTED, connectedState.phase)
        assertEquals("198.51.100.200", connectedState.exitIpv4)
        assertEquals(TunnelVerificationState.VERIFIED, connectedState.tunnelVerification)
        assertTrue(connectedState.dnsProtected)
        assertTrue(connectedState.ipv6FailClosedActive)
        assertTrue("Engine must invoke protectSocket to prevent routing loops", fakePlatform.protectCallCount > 0)
        assertEquals(1, fakeEngine.startCount)

        manager.disconnect()
        runCurrent()

        assertEquals(ConnectionPhase.DISCONNECTED, stateHolder.connectionState.value.phase)
        assertTrue("TUN must be closed on disconnect", fakePlatform.lastTun!!.closed)
        manager.destroy()
    }

    @Test
    fun `holds TUN closed during network loss and reconnects on WiFi to Cellular switch`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val networkFlow = MutableSharedFlow<UnderlyingNetworkState>(replay = 1)
        networkFlow.tryEmit(UnderlyingNetworkState(true, UnderlyingTransport.WIFI, 101L))

        val fakeEngine = FakeOutlineEngine()
        val fakePlatform = FakePlatformAdapter()
        val stateHolder = VpnStateHolder()

        val manager = VpnLifecycleManager(
            serverRepository = FakeServerRepository(),
            settingsRepository = FakeSettingsRepository(AppSettings(autoReconnect = true)),
            engineBridge = fakeEngine,
            tunConfigurator = VpnTunConfigurator(),
            stateHolder = stateHolder,
            underlyingNetworkFlow = networkFlow,
            verifyExitIp = { ExitProbeResult("198.51.100.200", null, true) },
            platformAdapter = fakePlatform,
            ioDispatcher = dispatcher
        )

        manager.connect("srv-1")
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(ConnectionPhase.CONNECTED, stateHolder.connectionState.value.phase)

        // Simulate temporary loss of connectivity
        networkFlow.emit(UnderlyingNetworkState(false, UnderlyingTransport.NONE, null))
        runCurrent()
        assertEquals(ConnectionPhase.RECONNECTING, stateHolder.connectionState.value.phase)
        assertFalse("TUN must stay open during transition to prevent ISP leaks", fakePlatform.lastTun!!.closed)

        // Switch to Cellular network with a new handle
        networkFlow.emit(UnderlyingNetworkState(true, UnderlyingTransport.CELLULAR, 202L))
        advanceTimeBy(1_500L)
        runCurrent()

        assertEquals(ConnectionPhase.CONNECTED, stateHolder.connectionState.value.phase)
        assertTrue("Engine should restart on network transition", fakeEngine.startCount >= 2)

        manager.disconnect()
        manager.destroy()
    }

    @Test
    fun `triggers reconnect when native engine reports tunnel failure`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val networkFlow = MutableSharedFlow<UnderlyingNetworkState>(replay = 1)
        networkFlow.tryEmit(UnderlyingNetworkState(true, UnderlyingTransport.WIFI, 303L))

        val fakeEngine = FakeOutlineEngine()
        val fakePlatform = FakePlatformAdapter()
        val stateHolder = VpnStateHolder()

        val manager = VpnLifecycleManager(
            serverRepository = FakeServerRepository(),
            settingsRepository = FakeSettingsRepository(AppSettings(autoReconnect = true)),
            engineBridge = fakeEngine,
            tunConfigurator = VpnTunConfigurator(),
            stateHolder = stateHolder,
            underlyingNetworkFlow = networkFlow,
            verifyExitIp = { ExitProbeResult("198.51.100.200", null, true) },
            platformAdapter = fakePlatform,
            ioDispatcher = dispatcher
        )

        manager.connect("srv-1")
        advanceTimeBy(500L)
        runCurrent()

        // Simulate native tunnel read/write error
        fakeEngine.lastListener?.onError("TUN_READ_ERROR", "Simulated disconnect")
        advanceTimeBy(1_500L)
        runCurrent()

        assertTrue("Reconnect must restart engine after tunnel error", fakeEngine.startCount >= 2)
        assertEquals(ConnectionPhase.CONNECTED, stateHolder.connectionState.value.phase)

        manager.disconnect()
        manager.destroy()
    }

    private class FakeTunHandle(override val fd: Int) : TunInterfaceHandle {
        var closed: Boolean = false
        override fun close() {
            closed = true
        }
    }

    private class FakePlatformAdapter : VpnServicePlatformAdapter {
        var lastTun: FakeTunHandle? = null
        var protectCallCount: Int = 0
        var sessionStoppedCalls: Int = 0

        override fun establishTun(spec: TunConfigurationSpec): TunInterfaceHandle {
            return FakeTunHandle(fd = 42).also { lastTun = it }
        }

        override fun protectSocket(fd: Int): Boolean {
            protectCallCount++
            return true
        }

        override fun syncUnderlyingNetwork() = Unit
        override fun onStateChanged(state: VpnConnectionState, showDetailedNotification: Boolean) = Unit
        override fun onSessionStopped() {
            sessionStoppedCalls++
        }
    }

    private class FakeOutlineEngine : OutlineEngineBridge {
        var startCount = 0
        var lastListener: EngineEventCallback? = null
        private var running = false

        override suspend fun start(
            tunFd: Int,
            config: EngineTunnelConfig,
            protector: SocketProtectionCallback,
            listener: EngineEventCallback
        ): Result<Unit> {
            startCount++
            lastListener = listener
            protector.protect(10) // Verify routing loop protection callback
            running = true
            listener.onConnected()
            config.wipe()
            return Result.success(Unit)
        }

        override suspend fun stop() {
            running = false
        }

        override fun getStats(): EngineTrafficStats = EngineTrafficStats(
            bytesUploaded = 1024L,
            bytesDownloaded = 2048L,
            droppedIPv6Packets = 3L,
            dnsQueriesRouted = 5L,
            isActive = running
        )

        override fun updateDns(dnsServer: String) = Unit

        override suspend fun measureServerLatencyMs(
            host: String,
            port: Int,
            protector: SocketProtectionCallback,
            timeoutMs: Int
        ): Result<Long> {
            protector.protect(11)
            return Result.success(48L)
        }

        override fun isRunning(): Boolean = running
    }

    private class FakeServerRepository : ServerRepository {
        private val profile = ServerProfile(
            id = "srv-1",
            name = "Test Outline",
            hostPreview = "198.51.*.*",
            port = 443,
            cipher = OutlineCipher.CHACHA20_IETF_POLY1305,
            hasPrefix = false,
            createdAtEpochMs = 1L
        )
        private val key = OutlineAccessKey(
            host = "198.51.100.10",
            port = 443,
            cipher = OutlineCipher.CHACHA20_IETF_POLY1305,
            password = "test-password"
        )

        override fun observeServers(): Flow<List<ServerProfile>> = MutableStateFlow(listOf(profile))
        override suspend fun addServer(customName: String, accessKey: OutlineAccessKey) = AppResult.Success(profile)
        override suspend fun renameServer(serverId: String, newName: String) = AppResult.Success(Unit)
        override suspend fun deleteServer(serverId: String) = AppResult.Success(Unit)
        override suspend fun resolveServerForConnection(serverId: String) =
            AppResult.Success(ResolvedServerProfile(profile, key))
        override suspend fun markLastConnected(serverId: String, epochMs: Long) = Unit
    }

    private class FakeSettingsRepository(initial: AppSettings) : SettingsRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeSettings(): Flow<AppSettings> = flow
        override suspend fun getCurrentSettings(): AppSettings = flow.value
        override suspend fun setAutoReconnect(enabled: Boolean) { flow.value = flow.value.copy(autoReconnect = enabled) }
        override suspend fun setShowNotifications(enabled: Boolean) { flow.value = flow.value.copy(showConnectionNotifications = enabled) }
        override suspend fun setThemeMode(mode: AppThemeMode) { flow.value = flow.value.copy(themeMode = mode) }
        override suspend fun setSelectedServerId(serverId: String?) { flow.value = flow.value.copy(selectedServerId = serverId) }
        override suspend fun setForceTcpDns(enabled: Boolean) { flow.value = flow.value.copy(forceTcpDns = enabled) }
        override suspend fun setDnsServers(primary: String, secondary: String) {
            flow.value = flow.value.copy(primaryDnsServer = primary, secondaryDnsServer = secondary)
        }
    }
}
