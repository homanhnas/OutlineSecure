package com.outlinesecure.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.outlinesecure.domain.model.ConnectionPhase
import com.outlinesecure.domain.model.VpnConnectionState

/**
 * Builds privacy-safe foreground service notifications.
 * Never includes server IP addresses, ports, passwords, or raw access keys.
 */
class VpnNotificationManager(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannelsCreated() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val standardChannel = NotificationChannel(
            CHANNEL_ID_STANDARD,
            "VPN Connection Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows active OutlineSecure VPN connection status."
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val minimalChannel = NotificationChannel(
            CHANNEL_ID_MINIMAL,
            "VPN Background Service",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Minimal required Android foreground service notification."
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

        notificationManager.createNotificationChannel(standardChannel)
        notificationManager.createNotificationChannel(minimalChannel)
    }

    fun buildNotification(
        state: VpnConnectionState,
        showDetailedNotification: Boolean
    ): Notification {
        val channelId = if (showDetailedNotification) CHANNEL_ID_STANDARD else CHANNEL_ID_MINIMAL
        val serverLabel = state.activeServerName?.take(32) ?: "Outline Server"

        val title = when (state.phase) {
            ConnectionPhase.CONNECTING -> "Connecting to $serverLabel"
            ConnectionPhase.CONNECTED -> "Protected — $serverLabel"
            ConnectionPhase.RECONNECTING -> "Reconnecting — $serverLabel"
            ConnectionPhase.DISCONNECTING -> "Disconnecting..."
            ConnectionPhase.ERROR -> "VPN Connection Interrupted"
            ConnectionPhase.DISCONNECTED -> "OutlineSecure Disconnected"
        }

        val subtitle = if (!showDetailedNotification) {
            "VPN tunnel active"
        } else {
            when (state.phase) {
                ConnectionPhase.CONNECTED -> {
                    val dnsLabel = if (state.dnsProtected) "DNS protected" else "DNS check pending"
                    val ipv6Label = if (state.ipv6FailClosedActive) "IPv6 fail-closed" else "IPv6 standard"
                    "$dnsLabel • $ipv6Label"
                }
                ConnectionPhase.RECONNECTING ->
                    "Network changed — holding tunnel closed while reconnecting"
                ConnectionPhase.CONNECTING ->
                    "Establishing encrypted Outline tunnel..."
                ConnectionPhase.ERROR ->
                    state.errorMessage ?: "Tap to review connection status"
                else -> "Full-device VPN protection"
            }
        }

        val launchPendingIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ?.let { launchIntent ->
                PendingIntent.getActivity(
                    context,
                    REQ_OPEN_APP,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

        val disconnectIntent = Intent(context, OutlineVpnService::class.java).apply {
            action = OutlineVpnService.ACTION_DISCONNECT
        }
        val disconnectPendingIntent = PendingIntent.getService(
            context,
            REQ_DISCONNECT,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(state.phase != ConnectionPhase.DISCONNECTED)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(
                if (showDetailedNotification) {
                    NotificationCompat.PRIORITY_LOW
                } else {
                    NotificationCompat.PRIORITY_MIN
                }
            )
            .setContentIntent(launchPendingIntent)

        if (state.phase == ConnectionPhase.CONNECTED ||
            state.phase == ConnectionPhase.CONNECTING ||
            state.phase == ConnectionPhase.RECONNECTING
        ) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Disconnect",
                disconnectPendingIntent
            )
        }

        return builder.build()
    }

    fun updateNotification(state: VpnConnectionState, showDetailedNotification: Boolean) {
        val notification = buildNotification(state, showDetailedNotification)
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    fun cancelNotification() {
        runCatching {
            notificationManager.cancel(NOTIFICATION_ID)
        }
    }

    companion object {
        const val NOTIFICATION_ID = 4109
        private const val CHANNEL_ID_STANDARD = "outlinesecure_vpn_status"
        private const val CHANNEL_ID_MINIMAL = "outlinesecure_vpn_minimal"
        private const val REQ_OPEN_APP = 1001
        private const val REQ_DISCONNECT = 1002
    }
}
