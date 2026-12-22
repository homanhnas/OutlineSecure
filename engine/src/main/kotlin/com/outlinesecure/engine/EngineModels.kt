package com.outlinesecure.engine

import java.util.Arrays

/**
 * Validated configuration passed into the native Outline engine.
 * Uses mutable ByteArrays for sensitive material so callers can wipe memory
 * immediately after handoff to native code.
 */
class EngineTunnelConfig(
    val host: String,
    val port: Int,
    val cipher: String,
    val passwordUtf8: ByteArray,
    val prefixBytes: ByteArray = ByteArray(0),
    val dnsServer: String = "1.1.1.1",
    val mtu: Int = 1500,
    val allowIPv6: Boolean = false,
    val forceTcpDns: Boolean = false
) {
    /**
     * Overwrites sensitive credential bytes in heap memory.
     */
    fun wipe() {
        Arrays.fill(passwordUtf8, 0.toByte())
        Arrays.fill(prefixBytes, 0.toByte())
    }
}

data class EngineTrafficStats(
    val bytesUploaded: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val droppedIPv6Packets: Long = 0L,
    val dnsQueriesRouted: Long = 0L,
    val isActive: Boolean = false
)

fun interface SocketProtectionCallback {
    fun protect(fd: Int): Boolean
}

interface EngineEventCallback {
    fun onConnected()
    fun onDisconnected(reason: String)
    fun onError(code: String, message: String)
}
