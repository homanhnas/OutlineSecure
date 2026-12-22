package com.outlinesecure.core.security

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.VerificationStatus

/**
 * Tracks OS-verified Always-on VPN and Lockdown ("Block connections without VPN") status.
 *
 * Security principle: Never claim Lockdown or Kill Switch is active unless the Android OS
 * explicitly confirms it via VpnService.isAlwaysOn() / VpnService.isLockdownEnabled() (API 29+).
 */
class LockdownInspector {

    @Volatile
    private var lastObservedAlwaysOn: Boolean? = null

    @Volatile
    private var lastObservedLockdown: Boolean? = null

    fun recordServiceSnapshot(isAlwaysOn: Boolean?, isLockdownEnabled: Boolean?) {
        lastObservedAlwaysOn = isAlwaysOn
        lastObservedLockdown = isLockdownEnabled
    }

    fun clearSnapshot() {
        lastObservedAlwaysOn = null
        lastObservedLockdown = null
    }

    fun inspect(): LockdownStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return LockdownStatus(
                alwaysOnStatus = VerificationStatus.UNVERIFIED,
                lockdownStatus = VerificationStatus.UNVERIFIED,
                supportedByOs = false,
                detail = "Android 8-9 does not allow apps to verify Lockdown status programmatically. Enable 'Always-on VPN' and 'Block connections without VPN' manually in Android VPN settings."
            )
        }

        val alwaysOn = lastObservedAlwaysOn
        val lockdown = lastObservedLockdown

        if (alwaysOn == null || lockdown == null) {
            return LockdownStatus(
                alwaysOnStatus = VerificationStatus.UNVERIFIED,
                lockdownStatus = VerificationStatus.UNVERIFIED,
                supportedByOs = true,
                detail = "Connect VPN once to read verified Android Always-on & Lockdown status, or configure it directly in Android VPN Settings."
            )
        }

        val alwaysOnState = if (alwaysOn) {
            VerificationStatus.VERIFIED_PROTECTED
        } else {
            VerificationStatus.UNPROTECTED
        }

        val lockdownState = if (lockdown) {
            VerificationStatus.VERIFIED_PROTECTED
        } else {
            VerificationStatus.UNPROTECTED
        }

        val detail = when {
            alwaysOn && lockdown ->
                "OS Kill Switch verified active: Android Always-on VPN and 'Block connections without VPN' are both enabled."
            alwaysOn && !lockdown ->
                "Always-on VPN is enabled, but 'Block connections without VPN' is OFF. Enable Lockdown in Android VPN settings to block leaks if the app stops."
            else ->
                "Android Lockdown is OFF. An app-level kill switch cannot protect traffic if the OS terminates the VPN process. Enable 'Always-on VPN' + 'Block connections without VPN'."
        }

        return LockdownStatus(
            alwaysOnStatus = alwaysOnState,
            lockdownStatus = lockdownState,
            supportedByOs = true,
            detail = detail
        )
    }

    companion object {
        fun createSystemVpnSettingsIntent(): Intent {
            return Intent(Settings.ACTION_VPN_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        fun openSystemVpnSettings(context: Context): Boolean {
            return runCatching {
                context.startActivity(createSystemVpnSettingsIntent())
                true
            }.getOrDefault(false)
        }
    }
}
