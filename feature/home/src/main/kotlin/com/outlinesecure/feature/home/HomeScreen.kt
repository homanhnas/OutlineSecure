package com.outlinesecure.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outlinesecure.domain.model.ConnectionPhase
import com.outlinesecure.domain.model.TunnelVerificationState
import com.outlinesecure.domain.model.VerificationStatus

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onRequestConnect: (serverId: String?) -> Unit,
    onNavigateToServers: () -> Unit,
    onNavigateToSecurity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val vpn = state.vpnState

    val accentColor by animateColorAsState(
        targetValue = when (vpn.phase) {
            ConnectionPhase.CONNECTED -> Color(0xFF1B8A5A)
            ConnectionPhase.CONNECTING,
            ConnectionPhase.RECONNECTING -> Color(0xFFD97706)
            ConnectionPhase.ERROR -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        },
        label = "vpnAccentColor"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "OutlineSecure",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = statusSubtitle(vpn.phase, vpn.tunnelVerification),
                    style = MaterialTheme.typography.bodySmall,
                    color = accentColor,
                    fontWeight = FontWeight.Medium
                )
            }
            StatusPill(phase = vpn.phase, color = accentColor)
        }

        // Error or transient banner
        val alertText = state.transientMessage ?: vpn.errorMessage
        if (!alertText.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = alertText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // Large Connect / Disconnect Control
        Surface(
            onClick = {
                when {
                    vpn.isConnected || vpn.isTransitioning -> viewModel.disconnect()
                    state.selectedServer == null -> onNavigateToServers()
                    else -> onRequestConnect(state.selectedServer?.id)
                }
            },
            shape = CircleShape,
            color = accentColor.copy(alpha = 0.14f),
            border = BorderStroke(3.dp, accentColor),
            modifier = Modifier.size(180.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (vpn.isTransitioning) {
                    CircularProgressIndicator(
                        color = accentColor,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(164.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = "Connect or disconnect VPN",
                        tint = accentColor,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            vpn.isConnected -> "DISCONNECT"
                            vpn.phase == ConnectionPhase.CONNECTING -> "CONNECTING"
                            vpn.phase == ConnectionPhase.RECONNECTING -> "RECONNECTING"
                            vpn.phase == ConnectionPhase.DISCONNECTING -> "STOPPING"
                            state.selectedServer == null -> "ADD SERVER"
                            else -> "CONNECT"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                    if (vpn.isConnected) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = formatDuration(state.elapsedSeconds),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Selected Server Card
        OutlinedCard(
            onClick = onNavigateToServers,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Selected Server",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = state.selectedServer?.name ?: "No Outline key configured",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.selectedServer != null) {
                        Text(
                            text = "${state.selectedServer!!.hostPreview}:${state.selectedServer!!.port} • ${state.selectedServer!!.cipher.wireName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onNavigateToServers) {
                    Text(if (state.totalServers == 0) "Import" else "Change")
                }
            }
        }

        // Live Connection Telemetry Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                icon = Icons.Rounded.Public,
                label = "VPN Exit IP",
                value = when {
                    !vpn.isConnected -> "Not connected"
                    vpn.tunnelVerification == TunnelVerificationState.VERIFYING -> "Verifying..."
                    !vpn.exitIpv4.isNullOrBlank() -> vpn.exitIpv4!!
                    else -> "Unverified"
                },
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Rounded.Speed,
                label = "Latency",
                value = when {
                    !vpn.isConnected -> "—"
                    vpn.latencyMs != null -> "${vpn.latencyMs} ms"
                    else -> "Measuring..."
                },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                icon = Icons.Rounded.Shield,
                label = "Uploaded",
                value = formatBytes(vpn.stats.bytesUploaded),
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Rounded.Shield,
                label = "Downloaded",
                value = formatBytes(vpn.stats.bytesDownloaded),
                modifier = Modifier.weight(1f)
            )
        }

        // Security Indicators Card (never claims enabled unless actually verified)
        OutlinedCard(
            onClick = onNavigateToSecurity,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Live Protection Status",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                SecurityIndicatorRow(
                    icon = Icons.Rounded.Dns,
                    label = "DNS Protection",
                    statusText = when {
                        !vpn.isConnected -> "Inactive (VPN Off)"
                        vpn.dnsProtected && vpn.tunnelVerification == TunnelVerificationState.VERIFIED ->
                            "Active via Tunnel"
                        vpn.dnsProtected -> "Configured (Verifying)"
                        else -> "Unverified"
                    },
                    isHealthy = vpn.isConnected && vpn.dnsProtected
                )
                SecurityIndicatorRow(
                    icon = Icons.Rounded.Lock,
                    label = "Kill Switch / Lockdown",
                    statusText = when (state.lockdownStatus.lockdownStatus) {
                        VerificationStatus.VERIFIED_PROTECTED -> "OS Lockdown Verified"
                        VerificationStatus.UNPROTECTED -> "OS Lockdown OFF"
                        else -> "Unverified (Configure in OS)"
                    },
                    isHealthy = state.lockdownStatus.lockdownStatus == VerificationStatus.VERIFIED_PROTECTED
                )
            }
        }
    }
}

@Composable
private fun StatusPill(phase: ConnectionPhase, color: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = phase.name,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SecurityIndicatorRow(
    icon: ImageVector,
    label: String,
    statusText: String,
    isHealthy: Boolean
) {
    val badgeColor = if (isHealthy) Color(0xFF1B8A5A) else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = badgeColor
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = badgeColor,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun statusSubtitle(
    phase: ConnectionPhase,
    verification: TunnelVerificationState
): String = when (phase) {
    ConnectionPhase.CONNECTED -> when (verification) {
        TunnelVerificationState.VERIFIED -> "Full-device tunnel verified"
        TunnelVerificationState.VERIFYING -> "Tunnel active — verifying exit route..."
        TunnelVerificationState.FAILED -> "Tunnel active — exit probe unverified"
        TunnelVerificationState.UNVERIFIED -> "Tunnel active"
    }
    ConnectionPhase.CONNECTING -> "Establishing Outline encrypted tunnel..."
    ConnectionPhase.RECONNECTING -> "Holding TUN closed while reconnecting..."
    ConnectionPhase.DISCONNECTING -> "Closing VPN session..."
    ConnectionPhase.ERROR -> "Connection failed — review status"
    ConnectionPhase.DISCONNECTED -> "Not protected"
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.2f MB".format(mb)
    val gb = mb / 1024.0
    return "%.2f GB".format(gb)
}
