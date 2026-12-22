package com.outlinesecure.core.security

import android.app.Activity
import android.view.WindowManager

/**
 * Prevents screenshots, screen recordings, and Android Recents thumbnails
 * from capturing sensitive Outline access keys.
 */
object ScreenSecurity {

    fun setSecureFlag(activity: Activity?, enabled: Boolean) {
        val window = activity?.window ?: return
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
