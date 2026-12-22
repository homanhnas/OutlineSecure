package com.outlinesecure.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.outlinesecure.app.ui.settings.SettingsScreen
import com.outlinesecure.app.ui.settings.SettingsViewModel
import com.outlinesecure.feature.diagnostics.DiagnosticsViewModel
import com.outlinesecure.feature.home.HomeScreen
import com.outlinesecure.feature.home.HomeViewModel
import com.outlinesecure.feature.security.SecurityScreen
import com.outlinesecure.feature.security.SecurityViewModel
import com.outlinesecure.feature.servers.ServersScreen
import com.outlinesecure.feature.servers.ServersViewModel

private enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME("home", "Home", Icons.Rounded.Home),
    SERVERS("servers", "Servers", Icons.Rounded.Storage),
    SECURITY("security", "Security", Icons.Rounded.Security),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

@Composable
fun OutlineSecureRoot(
    homeViewModel: HomeViewModel,
    serversViewModel: ServersViewModel,
    securityViewModel: SecurityViewModel,
    diagnosticsViewModel: DiagnosticsViewModel,
    settingsViewModel: SettingsViewModel,
    onRequestConnect: (serverId: String?) -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = { navigateTopLevel(destination.route) },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopDestination.HOME.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(TopDestination.HOME.route) {
                HomeScreen(
                    viewModel = homeViewModel,
                    onRequestConnect = onRequestConnect,
                    onNavigateToServers = { navigateTopLevel(TopDestination.SERVERS.route) },
                    onNavigateToSecurity = { navigateTopLevel(TopDestination.SECURITY.route) }
                )
            }
            composable(TopDestination.SERVERS.route) {
                ServersScreen(
                    viewModel = serversViewModel,
                    onConnectServer = { serverId ->
                        onRequestConnect(serverId)
                        navigateTopLevel(TopDestination.HOME.route)
                    }
                )
            }
            composable(TopDestination.SECURITY.route) {
                SecurityScreen(
                    viewModel = securityViewModel,
                    diagnosticsViewModel = diagnosticsViewModel
                )
            }
            composable(TopDestination.SETTINGS.route) {
                SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
