package com.outlinesecure.app

import android.content.Context
import com.outlinesecure.core.crypto.KeystoreCipher
import com.outlinesecure.core.network.DnsLeakProbe
import com.outlinesecure.core.network.ExitIpVerifier
import com.outlinesecure.core.network.NetworkMonitor
import com.outlinesecure.core.security.LockdownInspector
import com.outlinesecure.data.keystore.AndroidKeystoreManager
import com.outlinesecure.data.local.EncryptedProfileStorage
import com.outlinesecure.data.local.SettingsDataStore
import com.outlinesecure.data.repository.ServerRepositoryImpl
import com.outlinesecure.data.repository.SettingsRepositoryImpl
import com.outlinesecure.domain.repository.ServerRepository
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.repository.VpnController
import com.outlinesecure.domain.usecase.ConnectVpnUseCase
import com.outlinesecure.domain.usecase.ManageServersUseCase
import com.outlinesecure.domain.usecase.ParseOutlineKeyUseCase
import com.outlinesecure.domain.usecase.RunSecurityDiagnosticsUseCase
import com.outlinesecure.engine.NativeOutlineEngine
import com.outlinesecure.engine.OutlineEngineBridge
import com.outlinesecure.vpn.VpnControllerImpl
import com.outlinesecure.vpn.VpnDependencies
import com.outlinesecure.vpn.VpnStateHolder

/**
 * Auditable manual dependency injection container.
 * Eliminates annotation-processing magic so the entire security graph is explicit.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    // Core security & crypto
    val keystoreManager = AndroidKeystoreManager()
    val keystoreCipher = KeystoreCipher(keystoreManager)
    val lockdownInspector = LockdownInspector()

    // Local encrypted storage & preferences (both stored in noBackupFilesDir)
    val encryptedProfileStorage = EncryptedProfileStorage(
        storageDirectory = appContext.noBackupFilesDir,
        cipher = keystoreCipher
    )
    val settingsDataStore = SettingsDataStore(appContext)

    // Repositories
    val serverRepository: ServerRepository = ServerRepositoryImpl(encryptedProfileStorage)
    val settingsRepository: SettingsRepository = SettingsRepositoryImpl(settingsDataStore)

    // Network & Engine
    val networkMonitor = NetworkMonitor(appContext)
    val exitIpVerifier = ExitIpVerifier()
    val engineBridge: OutlineEngineBridge = NativeOutlineEngine()
    val vpnStateHolder = VpnStateHolder()

    val vpnController: VpnController = VpnControllerImpl(
        context = appContext,
        stateHolder = vpnStateHolder,
        lockdownInspector = lockdownInspector
    )

    val dnsLeakProbe = DnsLeakProbe(
        context = appContext,
        settingsRepository = settingsRepository,
        exitIpVerifier = exitIpVerifier,
        lockdownInspector = lockdownInspector
    )

    // UseCases
    val parseOutlineKeyUseCase = ParseOutlineKeyUseCase()

    val manageServersUseCase = ManageServersUseCase(
        serverRepository = serverRepository,
        settingsRepository = settingsRepository,
        vpnController = vpnController,
        parseOutlineKey = parseOutlineKeyUseCase
    )

    val connectVpnUseCase = ConnectVpnUseCase(
        vpnController = vpnController,
        settingsRepository = settingsRepository
    )

    val runSecurityDiagnosticsUseCase = RunSecurityDiagnosticsUseCase(
        vpnController = vpnController,
        diagnosticProbe = dnsLeakProbe
    )

    val vpnDependencies: VpnDependencies = VpnDependencies(
        serverRepository = serverRepository,
        settingsRepository = settingsRepository,
        engineBridge = engineBridge,
        networkMonitor = networkMonitor,
        exitIpVerifier = exitIpVerifier,
        lockdownInspector = lockdownInspector,
        stateHolder = vpnStateHolder
    )
}
