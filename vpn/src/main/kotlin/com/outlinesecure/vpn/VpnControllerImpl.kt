package com.outlinesecure.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.outlinesecure.core.common.AppResult
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.core.security.LockdownInspector
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.VpnConnectionState
import com.outlinesecure.domain.repository.VpnController
import kotlinx.coroutines.flow.StateFlow

class VpnControllerImpl(
    private val context: Context,
    private val stateHolder: VpnStateHolder,
    private val lockdownInspector: LockdownInspector
) : VpnController {

    private val appContext = context.applicationContext

    override val connectionState: StateFlow<VpnConnectionState> = stateHolder.connectionState
    override val lockdownStatus: StateFlow<LockdownStatus> = stateHolder.lockdownStatus

    override suspend fun connect(serverId: String): AppResult<Unit> {
        val prepareIntent = VpnService.prepare(appContext)
        if (prepareIntent != null) {
            return AppResult.Error(
                code = ERROR_VPN_PERMISSION_REQUIRED,
                message = "Android VPN permission is required before connecting."
            )
        }

        return try {
            val intent = Intent(appContext, OutlineVpnService::class.java).apply {
                action = OutlineVpnService.ACTION_CONNECT
                putExtra(OutlineVpnService.EXTRA_SERVER_ID, serverId)
            }
            ContextCompat.startForegroundService(appContext, intent)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Unable to start OutlineVpnService", t::class.simpleName)
            AppResult.Error(
                code = "VPN_SERVICE_START_FAILED",
                message = "Unable to start the Android VPN service.",
                cause = t
            )
        }
    }

    override suspend fun disconnect(): AppResult<Unit> {
        return try {
            val intent = Intent(appContext, OutlineVpnService::class.java).apply {
                action = OutlineVpnService.ACTION_DISCONNECT
            }
            appContext.startService(intent)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Unable to send disconnect command to OutlineVpnService", t::class.simpleName)
            AppResult.Error(
                code = "VPN_SERVICE_STOP_FAILED",
                message = "Unable to stop the Android VPN service.",
                cause = t
            )
        }
    }

    override suspend fun refreshSecurityState() {
        stateHolder.setLockdown(lockdownInspector.inspect())
    }

    companion object {
        private const val TAG = "VpnControllerImpl"
        const val ERROR_VPN_PERMISSION_REQUIRED = "VPN_PERMISSION_REQUIRED"
    }
}
