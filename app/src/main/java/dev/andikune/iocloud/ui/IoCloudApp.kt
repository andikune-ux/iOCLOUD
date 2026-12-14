package dev.andikune.iocloud.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.andikune.iocloud.ui.components.DeveloperSelectionToastHost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.andikune.iocloud.data.preferences.DeveloperModePreferences
import dev.andikune.iocloud.data.telegram.TelegramEngine
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.andikune.iocloud.ui.screens.FilesScreen
import dev.andikune.iocloud.ui.screens.HomeScreen
import dev.andikune.iocloud.ui.screens.SettingsScreen
import dev.andikune.iocloud.ui.screens.TransferScreen

private data class Destination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val destinations = listOf(
    Destination("home", "Beranda", Icons.Outlined.Cloud),
    Destination("files", "File", Icons.Outlined.Folder),
    Destination("transfer", "Transfer", Icons.Outlined.SwapVert),
    Destination("settings", "Pengaturan", Icons.Outlined.Settings)
)

@Composable
fun IoCloudApp() {
    val context = LocalContext.current
    var developerToastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) {
        // Restore the encrypted Telegram session at app startup, not only when Settings opens.
        TelegramEngine.connect(context)
    }
    var developerModeEnabled by remember { mutableStateOf(DeveloperModePreferences.isEnabled(context)) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                destinations.forEach { destination ->
                    val selected = currentRoute == destination.route || (destination.route == "files" && currentRoute?.startsWith("files/") == true)
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            selectedTextColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            indicatorColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("home") { HomeScreen(developerModeEnabled = developerModeEnabled, onOpenFiles = { navController.navigate("files") }, onOpenCategory = { category -> navController.navigate("files/$category") }, onOpenSettings = { navController.navigate("settings") }) }
            composable("files") { FilesScreen(developerModeEnabled = developerModeEnabled) }
            composable("files/{category}", arguments = listOf(navArgument("category") { type = NavType.StringType })) { entry ->
                FilesScreen(developerModeEnabled = developerModeEnabled, initialCategory = entry.arguments?.getString("category") ?: "Semua")
            }
            composable("transfer") { TransferScreen(developerModeEnabled = developerModeEnabled) }
            composable("settings") { SettingsScreen(developerModeEnabled = developerModeEnabled, onDeveloperModeChanged = { enabled ->
                DeveloperModePreferences.setEnabled(context, enabled)
                developerModeEnabled = enabled
            }, onShowToast = { message -> developerToastMessage = message }) }
        }
    }
    DeveloperSelectionToastHost(
        enabled = developerModeEnabled,
        message = developerToastMessage,
        onDismiss = { developerToastMessage = null }
    )
    }
}
