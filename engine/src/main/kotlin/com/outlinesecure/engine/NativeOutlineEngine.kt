package com.outlinesecure.engine

import com.outlinesecure.nativeengine.outlineengine.Outlineengine
import com.outlinesecure.nativeengine.outlineengine.SocketProtector
import com.outlinesecure.nativeengine.outlineengine.Tunnel
import com.outlinesecure.nativeengine.outlineengine.TunnelConfig
import com.outlinesecure.nativeengine.outlineengine.TunnelEventListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

/**
 * Production implementation backed by the gomobile-compiled Outline SDK AAR.
 * Requires engine/scripts/build_aar.sh to have generated engine/libs/outline_engine.aar.
 */
class NativeOutlineEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : OutlineEngineBridge {

    private val lifecycleMutex = Mutex()
    private val activeTunnel = AtomicReference<Tunnel?>(null)

    override suspend fun start(
        tunFd: Int,
        config: EngineTunnelConfig,
        protector: SocketProtectionCallback,
        listener: EngineEventCallback
    ): Result<Unit> = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            try {
                stopInternal()

                val nativeConfig = TunnelConfig().apply {
                    host = config.host
                    port = config.port
                    cipher = config.cipher
                    password = String(config.passwordUtf8, StandardCharsets.UTF_8)
                    prefixBytes = config.prefixBytes.copyOf()
                    dnsServer = config.dnsServer
                    mtu = config.mtu
                    allowIPv6 = config.allowIPv6
                    forceTcpDns = config.forceTcpDns
                }

                val nativeProtector = SocketProtector { fd ->
                    protector.protect(fd)
                }

                val nativeListener = object : TunnelEventListener {
                    override fun onConnected() {
                        listener.onConnected()
                    }

                    override fun onDisconnected(reason: String?) {
                        listener.onDisconnected(reason.orEmpty())
                    }

                    override fun onError(code: String?, message: String?) {
                        listener.onError(
                            code = code ?: "ENGINE_ERROR",
                            message = message ?: "Unexpected native engine error"
                        )
                    }
                }

                val tunnel = Outlineengine.startTunnel(
                    tunFd,
                    nativeConfig,
                    nativeProtector,
                    nativeListener
                )
                activeTunnel.set(tunnel)
                Result.success(Unit)
            } catch (t: Throwable) {
                activeTunnel.set(null)
                Result.failure(
                    IllegalStateException(
                        "Failed to start Outline native engine: ${t.message ?: "unknown error"}",
                        t
                    )
                )
            } finally {
                config.wipe()
            }
        }
    }

    override suspend fun stop() = withContext(ioDispatcher) {
        lifecycleMutex.withLock {
            stopInternal()
        }
    }

    private fun stopInternal() {
        val current = activeTunnel.getAndSet(null) ?: return
        runCatching { current.stop() }
    }

    override fun getStats(): EngineTrafficStats {
        val current = activeTunnel.get() ?: return EngineTrafficStats()
        return runCatching {
            val stats = current.stats
            EngineTrafficStats(
                bytesUploaded = stats.bytesUploaded,
                bytesDownloaded = stats.bytesDownloaded,
                droppedIPv6Packets = stats.droppedIPv6Packets,
                dnsQueriesRouted = stats.dnsQueriesRouted,
                isActive = stats.active
            )
        }.getOrElse { EngineTrafficStats() }
    }

    override fun updateDns(dnsServer: String) {
        activeTunnel.get()?.let { tunnel ->
            runCatching { tunnel.updateDns(dnsServer) }
        }
    }

    override suspend fun measureServerLatencyMs(
        host: String,
        port: Int,
        protector: SocketProtectionCallback,
        timeoutMs: Int
    ): Result<Long> = withContext(ioDispatcher) {
        runCatching {
            val nativeProtector = SocketProtector { fd -> protector.protect(fd) }
            Outlineengine.checkServerReachability(host, port, nativeProtector, timeoutMs)
        }
    }

    override fun isRunning(): Boolean {
        val current = activeTunnel.get() ?: return false
        return runCatching { current.stats.active }.getOrDefault(false)
    }
}
