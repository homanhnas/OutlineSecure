package com.outlinesecure.vpn

import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.outlinesecure.domain.model.AppSettings

data class TunRouteSpec(
    val address: String,
    val prefixLength: Int
)

/**
 * Explicit, auditable TUN configuration specification.
 * Separating this spec from Android's VpnService.Builder allows deterministic
 * automated security verification of IPv4, IPv6 fail-closed, DNS, and bypass rules.
 */
data class TunConfigurationSpec(
    val sessionName: String,
    val mtu: Int,
    val ipv4Address: TunRouteSpec,
    val ipv4Routes: List<TunRouteSpec>,
    val ipv6Address: TunRouteSpec,
    val ipv6Routes: List<TunRouteSpec>,
    val dnsServers: List<String>,
    val allowBypass: Boolean,
    val excludeSelfPackage: Boolean,
    val blockingMode: Boolean
)

/**
 * Configures the Android VpnService.Builder for full-device traffic capture.
 *
 * Security guarantees:
 * - Captures 0.0.0.0/0 (IPv4) and ::/0 (IPv6) into TUN so zero packets bypass to the ISP.
 * - Routes configured DNS servers explicitly through TUN.
 * - Does NOT exclude OutlineSecure itself; only native engine sockets use VpnService.protect().
 * - Never calls allowBypass() so apps cannot opt out of VPN routing.
 */
class VpnTunConfigurator {

    fun buildSpec(settings: AppSettings, serverName: String): TunConfigurationSpec {
        val dnsList = buildList {
            val primary = settings.primaryDnsServer.trim()
            if (primary.isNotEmpty()) add(primary)
            val secondary = settings.secondaryDnsServer.trim()
            if (secondary.isNotEmpty() && secondary != primary) add(secondary)
            if (isEmpty()) add(AppSettings.DEFAULT_PRIMARY_DNS)
        }

        return TunConfigurationSpec(
            sessionName = "OutlineSecure - ${serverName.take(32)}",
            mtu = DEFAULT_MTU,
            ipv4Address = TunRouteSpec(TUN_IPV4_ADDRESS, TUN_IPV4_PREFIX),
            ipv4Routes = listOf(TunRouteSpec("0.0.0.0", 0)),
            ipv6Address = TunRouteSpec(TUN_IPV6_ULA_ADDRESS, TUN_IPV6_PREFIX),
            ipv6Routes = listOf(TunRouteSpec("::", 0)),
            dnsServers = dnsList,
            allowBypass = false,
            excludeSelfPackage = false,
            blockingMode = true
        )
    }

    fun establishTun(
        builder: VpnService.Builder,
        spec: TunConfigurationSpec
    ): ParcelFileDescriptor? {
        builder
            .setSession(spec.sessionName)
            .setMtu(spec.mtu)
            .setBlocking(spec.blockingMode)
            .addAddress(spec.ipv4Address.address, spec.ipv4Address.prefixLength)
            .addAddress(spec.ipv6Address.address, spec.ipv6Address.prefixLength)

        spec.ipv4Routes.forEach { route ->
            builder.addRoute(route.address, route.prefixLength)
        }
        spec.ipv6Routes.forEach { route ->
            builder.addRoute(route.address, route.prefixLength)
        }
        spec.dnsServers.forEach { dns ->
            builder.addDnsServer(dns)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        return builder.establish()
    }

    companion object {
        const val DEFAULT_MTU = 1500
        const val TUN_IPV4_ADDRESS = "10.111.222.1"
        const val TUN_IPV4_PREFIX = 24
        const val TUN_IPV6_ULA_ADDRESS = "fd00:1:fd00:1:fd00:1:fd00:1"
        const val TUN_IPV6_PREFIX = 128
    }
}
