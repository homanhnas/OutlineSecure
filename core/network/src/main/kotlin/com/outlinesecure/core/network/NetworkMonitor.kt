package com.outlinesecure.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.outlinesecure.core.common.SafeLogger
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class UnderlyingTransport {
    NONE,
    WIFI,
    CELLULAR,
    ETHERNET,
    OTHER
}

data class UnderlyingNetworkState(
    val isAvailable: Boolean,
    val transport: UnderlyingTransport,
    val networkHandle: Long?
)

/**
 * Monitors real non-VPN underlying networks (Wi-Fi <-> Cellular transitions)
 * so OutlineVpnService can rebind sockets and avoid silent stalls or transition leaks.
 */
class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun observeUnderlyingNetwork(): Flow<UnderlyingNetworkState> = callbackFlow {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = connectivityManager.getNetworkCapabilities(network)
                val state = UnderlyingNetworkState(
                    isAvailable = true,
                    transport = mapTransport(caps),
                    networkHandle = network.networkHandle
                )
                SafeLogger.i(TAG, "Underlying network available: ${state.transport}")
                trySend(state)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                val state = UnderlyingNetworkState(
                    isAvailable = true,
                    transport = mapTransport(networkCapabilities),
                    networkHandle = network.networkHandle
                )
                trySend(state)
            }

            override fun onLost(network: Network) {
                val active = findBestUnderlyingNetwork()
                val state = if (active != null) {
                    val caps = connectivityManager.getNetworkCapabilities(active)
                    UnderlyingNetworkState(
                        isAvailable = true,
                        transport = mapTransport(caps),
                        networkHandle = active.networkHandle
                    )
                } else {
                    UnderlyingNetworkState(
                        isAvailable = false,
                        transport = UnderlyingTransport.NONE,
                        networkHandle = null
                    )
                }
                SafeLogger.w(TAG, "Underlying network lost; fallback=${state.transport}")
                trySend(state)
            }
        }

        trySend(currentState())
        connectivityManager.registerNetworkCallback(request, callback)

        awaitClose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    fun findBestUnderlyingNetwork(): Network? {
        @Suppress("DEPRECATION")
        val networks = connectivityManager.allNetworks
        return networks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }

    fun currentState(): UnderlyingNetworkState {
        val net = findBestUnderlyingNetwork() ?: return UnderlyingNetworkState(
            isAvailable = false,
            transport = UnderlyingTransport.NONE,
            networkHandle = null
        )
        val caps = connectivityManager.getNetworkCapabilities(net)
        return UnderlyingNetworkState(
            isAvailable = true,
            transport = mapTransport(caps),
            networkHandle = net.networkHandle
        )
    }

    private fun mapTransport(caps: NetworkCapabilities?): UnderlyingTransport {
        if (caps == null) return UnderlyingTransport.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> UnderlyingTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> UnderlyingTransport.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> UnderlyingTransport.ETHERNET
            else -> UnderlyingTransport.OTHER
        }
    }

    companion object {
        private const val TAG = "NetworkMonitor"
    }
}
