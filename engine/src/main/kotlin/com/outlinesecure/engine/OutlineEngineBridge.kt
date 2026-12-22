package com.outlinesecure.engine

/**
 * Abstraction over the native Outline Go engine.
 * Enables deterministic unit testing in :vpn without requiring JNI/NDK libraries.
 */
interface OutlineEngineBridge {

    suspend fun start(
        tunFd: Int,
        config: EngineTunnelConfig,
        protector: SocketProtectionCallback,
        listener: EngineEventCallback
    ): Result<Unit>

    suspend fun stop()

    fun getStats(): EngineTrafficStats

    fun updateDns(dnsServer: String)

    suspend fun measureServerLatencyMs(
        host: String,
        port: Int,
        protector: SocketProtectionCallback,
        timeoutMs: Int = 5_000
    ): Result<Long>

    fun isRunning(): Boolean
}
