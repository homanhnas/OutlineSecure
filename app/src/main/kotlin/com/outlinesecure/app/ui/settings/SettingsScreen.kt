package com.outlinesecure.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.outlinesecure.app.BuildConfig
import com.outlinesecure.domain.model.AppThemeMode

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings

    var primaryDns by remember { mutableStateOf(settings.primaryDnsServer) }
    var secondaryDns by remember { mutableStateOf(settings.secondaryDnsServer) }

    LaunchedEffect(settings.primaryDnsServer, settings.secondaryDnsServer) {
        primaryDns = settings.primaryDnsServer
        secondaryDns = settings.secondaryDnsServer
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Connection preferences
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "VPN Behavior",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                SettingSwitchRow(
                    title = "Auto-Reconnect",
                    subtitle = "Hold TUN closed and reconnect automatically on Wi-Fi / mobile switches.",
                    checked = settings.autoReconnect,
                    onCheckedChange = viewModel::setAutoReconnect
                )
                SettingSwitchRow(
                    title = "Detailed Connection Notifications",
                    subtitle = "Show tunnel & DNS protection status in the foreground notification.",
                    checked = settings.showConnectionNotifications,
                    onCheckedChange = viewModel::setShowNotifications
                )
                SettingSwitchRow(
                    title = "Force DNS over Shadowsocks TCP",
                    subtitle = "Use TCP inside the VPN tunnel for DNS if your network blocks UDP.",
                    checked = settings.forceTcpDns,
                    onCheckedChange = viewModel::setForceTcpDns
                )
            }
        }

        // Custom Tunnel DNS
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Tunnel DNS Servers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = primaryDns,
                    onValueChange = { primaryDns = it },
                    label = { Text("Primary DNS (IPv4)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = secondaryDns,
                    onValueChange = { secondaryDns = it },
                    label = { Text("Secondary DNS (IPv4, optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                state.dnsError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                state.dnsSavedMessage?.let { ok ->
                    Text(ok, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Button(
                    onClick = { viewModel.updateDnsServers(primaryDns, secondaryDns) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save DNS Settings")
                }
            }
        }

        // Appearance
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Theme",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    mode.name.lowercase().replaceFirstChar { it.uppercase() }
                                )
                            }
                        )
                    }
                }
            }
        }

        // Privacy Information
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Privacy by Design",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "• Zero accounts, zero proprietary backend, zero telemetry or ad SDKs.\n" +
                        "• Access keys are encrypted locally using Android Keystore (AES-256-GCM) and excluded from cloud backups.\n" +
                        "• OutlineSecure never transmits your access keys or browsing history to any third party.\n" +
                        "• Exit IP verification only runs on connection or manual diagnostics via HTTPS through your active VPN tunnel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE}) • Min Android 8.0 (API 26)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
