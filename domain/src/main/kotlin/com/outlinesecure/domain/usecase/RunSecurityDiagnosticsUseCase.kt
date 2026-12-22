package com.outlinesecure.domain.usecase

import com.outlinesecure.domain.model.DiagnosticCheckItem
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.SecurityDiagnosticsReport
import com.outlinesecure.domain.model.VerificationStatus
import com.outlinesecure.domain.repository.VpnController

data class ExitProbeResult(
    val ipv4Address: String?,
    val ipv6Address: String?,
    val reachableOverTunnel: Boolean
)

data class DnsProbeResult(
    val activeVpnDnsServers: List<String>,
    val dnsQuerySucceeded: Boolean,
    val matchesConfiguredTunnelDns: Boolean
)

interface SecurityDiagnosticProbe {
    suspend fun inspectExitIp(): ExitProbeResult
    suspend fun inspectDnsRouting(): DnsProbeResult
    fun inspectLockdownStatus(): LockdownStatus
}

class RunSecurityDiagnosticsUseCase(
    private val vpnController: VpnController,
    private val diagnosticProbe: SecurityDiagnosticProbe
) {
    suspend operator fun invoke(): SecurityDiagnosticsReport {
        val vpnState = vpnController.connectionState.value
        val lockdown = diagnosticProbe.inspectLockdownStatus()
        val exitProbe = diagnosticProbe.inspectExitIp()
        val dnsProbe = diagnosticProbe.inspectDnsRouting()

        val tunnelStatus = when {
            !vpnState.isConnected -> VerificationStatus.UNPROTECTED
            exitProbe.reachableOverTunnel && !exitProbe.ipv4Address.isNullOrBlank() ->
                VerificationStatus.VERIFIED_PROTECTED
            else -> VerificationStatus.UNVERIFIED
        }

        val ipv6Status = when {
            !vpnState.isConnected -> VerificationStatus.UNPROTECTED
            vpnState.ipv6FailClosedActive && exitProbe.ipv6Address == null ->
                VerificationStatus.PROTECTED_FAIL_CLOSED
            exitProbe.ipv6Address != null -> VerificationStatus.UNVERIFIED
            else -> VerificationStatus.UNVERIFIED
        }

        val dnsStatus = when {
            !vpnState.isConnected -> VerificationStatus.UNPROTECTED
            dnsProbe.dnsQuerySucceeded && dnsProbe.matchesConfiguredTunnelDns ->
                VerificationStatus.VERIFIED_PROTECTED
            dnsProbe.matchesConfiguredTunnelDns -> VerificationStatus.UNVERIFIED
            else -> VerificationStatus.UNPROTECTED
        }

        val checks = listOf(
            DiagnosticCheckItem(
                id = "vpn_tunnel",
                title = "Full-Device VPN Tunnel",
                status = tunnelStatus,
                detail = if (tunnelStatus == VerificationStatus.VERIFIED_PROTECTED) {
                    "Verified active tunnel traffic. Exit IPv4: ${exitProbe.ipv4Address}"
                } else if (!vpnState.isConnected) {
                    "VPN is currently disconnected."
                } else {
                    "Tunnel is up but external exit IP probe could not be verified."
                }
            ),
            DiagnosticCheckItem(
                id = "dns_protection",
                title = "DNS Routing Protection",
                status = dnsStatus,
                detail = when (dnsStatus) {
                    VerificationStatus.VERIFIED_PROTECTED ->
                        "DNS queries verified through tunnel DNS (${dnsProbe.activeVpnDnsServers.joinToString()})"
                    VerificationStatus.UNPROTECTED ->
                        "DNS is not routed through the Outline VPN tunnel."
                    else ->
                        "Tunnel DNS configured (${dnsProbe.activeVpnDnsServers.joinToString()}), live resolution unverified."
                }
            ),
            DiagnosticCheckItem(
                id = "ipv6_policy",
                title = "IPv6 Leak Protection",
                status = ipv6Status,
                detail = when (ipv6Status) {
                    VerificationStatus.PROTECTED_FAIL_CLOSED ->
                        "Fail-closed active: ::/0 captured and IPv6 packets dropped (${vpnState.stats.droppedIPv6Packets} blocked). Zero direct ISP IPv6 exposure."
                    VerificationStatus.UNPROTECTED ->
                        "VPN disconnected — device uses ISP IPv6 routing."
                    else ->
                        "IPv6 reachability detected or unverified; inspect network configuration."
                }
            ),
            DiagnosticCheckItem(
                id = "android_lockdown",
                title = "OS Kill Switch (Android Lockdown)",
                status = lockdown.lockdownStatus,
                detail = lockdown.detail
            )
        )

        return SecurityDiagnosticsReport(
            timestampEpochMs = System.currentTimeMillis(),
            vpnActive = vpnState.isConnected,
            tunnelTrafficVerified = tunnelStatus,
            exitIpv4 = exitProbe.ipv4Address,
            ipv6Status = ipv6Status,
            dnsStatus = dnsStatus,
            activeDnsServers = dnsProbe.activeVpnDnsServers,
            lockdown = lockdown,
            checks = checks
        )
    }
}
