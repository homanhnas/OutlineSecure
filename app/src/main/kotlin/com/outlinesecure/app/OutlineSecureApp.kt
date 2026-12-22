package com.outlinesecure.app

import android.app.Application
import android.util.Log
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.vpn.VpnDependencies
import com.outlinesecure.vpn.VpnServiceHostProvider

class OutlineSecureApp : Application(), VpnServiceHostProvider {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        configureLogging()
        container = AppContainer(this)
    }

    override fun provideVpnDependencies(): VpnDependencies = container.vpnDependencies

    private fun configureLogging() {
        SafeLogger.enabled = BuildConfig.DEBUG
        if (BuildConfig.DEBUG) {
            SafeLogger.sink = { level, tag, message ->
                when (level) {
                    SafeLogger.Level.DEBUG -> Log.d(tag, message)
                    SafeLogger.Level.INFO -> Log.i(tag, message)
                    SafeLogger.Level.WARN -> Log.w(tag, message)
                    SafeLogger.Level.ERROR -> Log.e(tag, message)
                }
            }
        } else {
            SafeLogger.sink = { _, _, _ -> }
        }
    }
}
