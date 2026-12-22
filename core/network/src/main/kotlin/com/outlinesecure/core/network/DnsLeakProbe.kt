package com.outlinesecure.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.outlinesecure.core.security.LockdownInspector
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.repository.SettingsRepository
import com.outlinesecure.domain.usecase.DnsProbeResult
import com.outlinesecure.domain.usecase.ExitProbeResult
import com.outlinesecure.domain.usecase.SecurityDiagnosticProbe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress

/**
 * Verifies that Android's active VPN network advertises the configured protected DNS
 * servers and that live name resolution succeeds through the tunnel.
 */
class DnsLeakProbe(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val exitIpVerifier: ExitIpVerifier,
    private val lockdownInspector: LockdownInspector,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SecurityDiagnosticProbe {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override suspend fun inspectExitIp(): ExitProbeResult = exitIpVerifier.verify()

    override fun inspectLockdownStatus(): LockdownStatus = lockdownInspector.inspect()

    override suspend fun inspectDnsRouting(): DnsProbeResult = withContext(ioDispatcher) {
        val settings = settingsRepository.getCurrentSettings()
        val expectedServers = setOf(
            settings.primaryDnsServer.trim(),
            settings.secondaryDnsServer.trim()
        ).filter { it.isNotEmpty() }.toSet()

        @Suppress("DEPRECATION")
        val vpnNetwork = connectivityManager.allNetworks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net)
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }

        val activeVpnDns = vpnNetwork
            ?.let { connectivityManager.getLinkProperties(it)?.dnsServers }
            ?.mapNotNull { it.hostAddress }
            ?: emptyList()

        val matchesExpected = activeVpnDns.isNotEmpty() &&
            activeVpnDns.all { it in expectedServers }

        val resolved = runCatching {
            val addresses = if (vpnNetwork != null) {
                vpnNetwork.getAllByName(DNS_TEST_DOMAIN)
            } else {
                InetAddress.getAllByName(DNS_TEST_DOMAIN)
            }
            addresses.isNotEmpty()
        }.getOrDefault(false)

        DnsProbeResult(
            activeVpnDnsServers = activeVpnDns,
            dnsQuerySucceeded = resolved,
            matchesConfiguredTunnelDns = matchesExpected
        )
    }

    companion object {
        private const val DNS_TEST_DOMAIN = "one.one.one.one"
    }
}
