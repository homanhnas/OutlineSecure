package com.outlinesecure.domain.model

enum class ConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTING,
    ERROR
}

enum class TunnelVerificationState {
    UNVERIFIED,
    VERIFYING,
    VERIFIED,
    FAILED
}

data class TrafficStats(
    val bytesUploaded: Long = 0L,
    val bytesDownloaded: Long = 0L,
    val droppedIPv6Packets: Long = 0L,
    val dnsQueriesRouted: Long = 0L
)

data class VpnConnectionState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val activeServerId: String? = null,
    val activeServerName: String? = null,
    val connectedSinceEpochMs: Long? = null,
    val exitIpv4: String? = null,
    val latencyMs: Long? = null,
    val stats: TrafficStats = TrafficStats(),
    val tunnelVerification: TunnelVerificationState = TunnelVerificationState.UNVERIFIED,
    val dnsProtected: Boolean = false,
    val ipv6FailClosedActive: Boolean = false,
    val errorMessage: String? = null
) {
    val isConnected: Boolean get() = phase == ConnectionPhase.CONNECTED
    val isTransitioning: Boolean get() =
        phase == ConnectionPhase.CONNECTING ||
            phase == ConnectionPhase.RECONNECTING ||
            phase == ConnectionPhase.DISCONNECTING
}
