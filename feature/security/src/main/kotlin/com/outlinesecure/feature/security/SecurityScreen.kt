package com.outlinesecure.feature.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outlinesecure.core.security.LockdownInspector
import com.outlinesecure.domain.model.TunnelVerificationState
import com.outlinesecure.domain.model.VerificationStatus
import com.outlinesecure.feature.diagnostics.DiagnosticsPanel
import com.outlinesecure.feature.diagnostics.DiagnosticsViewModel

@Composable
fun SecurityScreen(
    viewModel: SecurityViewModel,
    diagnosticsViewModel: DiagnosticsViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val vpn = state.vpnState

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Security & Leak Protection",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Status Overview
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Verified Protection Matrix",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                StatusLine(
                    title = "VPN Tunnel",
                    value = when {
                        !vpn.isConnected -> "Disconnected (Unprotected)"
                        vpn.tunnelVerification == TunnelVerificationState.VERIFIED -> "Verified Active"
                        vpn.tunnelVerification == TunnelVerificationState.VERIFYING -> "Active — Verifying"
                        else -> "Active — Unverified Exit"
                    },
                    isGood = vpn.isConnected && vpn.tunnelVerification == TunnelVerificationState.VERIFIED
                )

                StatusLine(
                    title = "IPv4 Routing",
                    value = if (vpn.isConnected) "0.0.0.0/0 Captured via TUN" else "Direct ISP",
                    isGood = vpn.isConnected
                )

                StatusLine(
                    title = "IPv6 Policy",
                    value = if (vpn.isConnected && vpn.ipv6FailClosedActive) {
                        "Fail-Closed (::/0 Blocked • ${vpn.stats.droppedIPv6Packets} dropped)"
                    } else if (vpn.isConnected) {
                        "Unverified"
                    } else {
                        "Direct ISP"
                    },
                    isGood = vpn.isConnected && vpn.ipv6FailClosedActive
                )

                StatusLine(
                    title = "DNS Protection",
                    value = if (vpn.isConnected && vpn.dnsProtected) {
                        "Tunnel DNS (${state.settings.primaryDnsServer})"
                    } else {
                        "Inactive"
                    },
                    isGood = vpn.isConnected && vpn.dnsProtected
                )

                StatusLine(
                    title = "Always-on VPN",
                    value = verificationLabel(state.lockdownStatus.alwaysOnStatus),
                    isGood = state.lockdownStatus.alwaysOnStatus == VerificationStatus.VERIFIED_PROTECTED
                )

                StatusLine(
                    title = "Block Without VPN",
                    value = verificationLabel(state.lockdownStatus.lockdownStatus),
                    isGood = state.lockdownStatus.lockdownStatus == VerificationStatus.VERIFIED_PROTECTED
                )
            }
        }

        // Android OS Lockdown Guidance
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Android OS Kill Switch (Lockdown)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Text(
                    text = "An app cannot block device traffic if Android terminates the VPN process. True kill-switch protection requires enabling Android's system Lockdown mode:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "1. Open Android VPN Settings below.\n" +
                        "2. Tap the gear icon next to OutlineSecure.\n" +
                        "3. Enable \"Always-on VPN\".\n" +
                        "4. Enable \"Block connections without VPN\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = { LockdownInspector.openSystemVpnSettings(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Android VPN Settings")
                }
            }
        }

        // Live Diagnostics Panel
        DiagnosticsPanel(viewModel = diagnosticsViewModel)
    }
}

@Composable
private fun StatusLine(
    title: String,
    value: String,
    isGood: Boolean
) {
    val valueColor = if (isGood) Color(0xFF1B8A5A) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = valueColor,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun verificationLabel(status: VerificationStatus): String = when (status) {
    VerificationStatus.VERIFIED_PROTECTED -> "Verified Enabled"
    VerificationStatus.PROTECTED_FAIL_CLOSED -> "Fail-Closed Active"
    VerificationStatus.UNPROTECTED -> "Disabled"
    VerificationStatus.UNVERIFIED -> "Unverified"
    VerificationStatus.CHECKING -> "Checking..."
}
