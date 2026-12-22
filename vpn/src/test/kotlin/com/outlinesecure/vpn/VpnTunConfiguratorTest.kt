package com.outlinesecure.vpn

import com.outlinesecure.domain.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnTunConfiguratorTest {

    private val configurator = VpnTunConfigurator()

    @Test
    fun `captures full IPv4 and fail-closed IPv6 routes without bypass or self-exclusion`() {
        val settings = AppSettings(
            primaryDnsServer = "1.1.1.1",
            secondaryDnsServer = "9.9.9.9"
        )

        val spec = configurator.buildSpec(settings, "Test Server")

        // IPv4 full capture
        assertTrue(spec.ipv4Routes.contains(TunRouteSpec("0.0.0.0", 0)))
        // IPv6 full capture (fail-closed inside Go engine)
        assertTrue(spec.ipv6Routes.contains(TunRouteSpec("::", 0)))
        // Explicit DNS servers routed inside TUN
        assertEquals(listOf("1.1.1.1", "9.9.9.9"), spec.dnsServers)
        // Security invariants
        assertFalse("Bypass must never be allowed", spec.allowBypass)
        assertFalse("App must not exclude itself; engine uses protect()", spec.excludeSelfPackage)
        assertTrue("TUN must operate in blocking mode", spec.blockingMode)
    }
}
