package com.outlinesecure.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.outlinesecure.core.common.SafeLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Best-effort auto-reconnect helper on device reboot or app update.
 *
 * Security note: True boot-time traffic blocking is enforced ONLY by Android's
 * Always-on VPN + "Block connections without VPN" (Lockdown) system settings.
 * This receiver does not claim to prevent pre-boot or early-boot leaks.
 */
class VpnBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val provider = context.applicationContext as? VpnServiceHostProvider ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val deps = provider.provideVpnDependencies()
                val settings = deps.settingsRepository.getCurrentSettings()
                val serverId = settings.selectedServerId

                if (!settings.autoReconnect || serverId.isNullOrBlank()) {
                    return@launch
                }

                if (VpnService.prepare(context.applicationContext) != null) {
                    SafeLogger.w(TAG, "Skipping boot auto-reconnect: VPN permission not granted")
                    return@launch
                }

                val serviceIntent = Intent(context.applicationContext, OutlineVpnService::class.java).apply {
                    this.action = OutlineVpnService.ACTION_CONNECT
                    putExtra(OutlineVpnService.EXTRA_SERVER_ID, serverId)
                }
                ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
                SafeLogger.i(TAG, "Requested OutlineVpnService start after $action")
            } catch (t: Throwable) {
                SafeLogger.e(TAG, "Boot auto-reconnect failed", t::class.simpleName)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "VpnBootReceiver"
    }
}
