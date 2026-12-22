package com.outlinesecure.core.network

import com.outlinesecure.domain.usecase.ExitProbeResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URL

/**
 * Verifies real outbound traffic through the active VPN tunnel by querying lightweight,
 * HTTPS-only plain-text IP echo endpoints.
 * Because OutlineSecure does NOT exclude itself from VpnService (only engine outbound
 * sockets are protected), these HTTPS calls traverse the real TUN interface.
 */
class ExitIpVerifier(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val ipv4Endpoints = listOf(
        "https://api.ipify.org",
        "https://ipv4.icanhazip.com"
    )

    private val ipv6Endpoints = listOf(
        "https://api6.ipify.org",
        "https://ipv6.icanhazip.com"
    )

    suspend fun verify(): ExitProbeResult = withContext(ioDispatcher) {
        val ipv4 = queryFirstValidIp(ipv4Endpoints, expectIpv6 = false)
        val ipv6 = queryFirstValidIp(ipv6Endpoints, expectIpv6 = true)
        ExitProbeResult(
            ipv4Address = ipv4,
            ipv6Address = ipv6,
            reachableOverTunnel = ipv4 != null
        )
    }

    private fun queryFirstValidIp(endpoints: List<String>, expectIpv6: Boolean): String? {
        for (endpoint in endpoints) {
            val candidate = fetchText(endpoint)?.trim() ?: continue
            if (isValidIp(candidate, expectIpv6)) {
                return candidate
            }
        }
        return null
    }

    private fun fetchText(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "OutlineSecure-Probe/1.0")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                reader.readLine()?.trim()
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun isValidIp(text: String, expectIpv6: Boolean): Boolean {
        if (text.isBlank() || text.length > 45) return false
        return runCatching {
            val addr = InetAddress.getByName(text)
            if (expectIpv6) addr is Inet6Address else addr is Inet4Address
        }.getOrDefault(false)
    }

    companion object {
        private const val TIMEOUT_MS = 4_500
    }
}
