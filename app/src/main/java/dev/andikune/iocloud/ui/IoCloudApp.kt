package dev.andikune.iocloud.ui

import dev.andikune.iocloud.ui.components.clayButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.MaterialTheme
import dev.andikune.iocloud.data.preferences.DeveloperModePreferences
import dev.andikune.iocloud.data.telegram.TelegramEngine
import dev.andikune.iocloud.data.telegram.TelegramConnectionService
import dev.andikune.iocloud.data.storage.TrashCleanupScheduler
import dev.andikune.iocloud.ui.components.DeveloperSelectionToastHost
import dev.andikune.iocloud.ui.components.claySurface
import dev.andikune.iocloud.ui.screens.FilesScreen
import dev.andikune.iocloud.ui.screens.HomeScreen
import dev.andikune.iocloud.ui.screens.IOGalleryScreen
import dev.andikune.iocloud.ui.screens.SettingsScreen
import dev.andikune.iocloud.ui.screens.StartupSyncScreen
import dev.andikune.iocloud.ui.screens.TransferScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

private data class Destination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val destinations = listOf(
    Destination("iogallery", "iOGaleri", Icons.Outlined.PhotoLibrary),
    Destination("home", "Beranda", Icons.Outlined.Home),
    Destination("files", "File", Icons.Outlined.Folder),
    Destination("transfer", "Transfer", Icons.Outlined.SwapVert),
    Destination("settings", "Pengaturan", Icons.Outlined.Settings)
)

@UnstableApi
@Composable
fun IoCloudApp() {
    val context = LocalContext.current
    var developerToastMessage by remember { mutableStateOf<String?>(null) }
    val telegramState by TelegramEngine.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasLeftForeground by remember { mutableStateOf(false) }
    var resumeRequiresStartup by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, telegramState.hasLoginHistory) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> hasLeftForeground = true
                Lifecycle.Event.ON_START -> {
                    if (hasLeftForeground && telegramState.hasLoginHistory) resumeRequiresStartup = true
                    hasLeftForeground = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(context) {
        TrashCleanupScheduler.ensureScheduled(context)
        TelegramEngine.connect(context)
    }
    LaunchedEffect(telegramState.hasLoginHistory, telegramState.startupResolved, telegramState.stage) {
        if (telegramState.hasLoginHistory && telegramState.startupResolved &&
            telegramState.stage in setOf(TelegramEngine.AuthStage.READY, TelegramEngine.AuthStage.INITIALIZING)
        ) {
            TelegramConnectionService.start(context)
        }
    }
    LaunchedEffect(telegramState.stage, telegramState.channelConnected, telegramState.initialFileSyncComplete) {
        if (telegramState.stage == TelegramEngine.AuthStage.READY &&
            telegramState.channelConnected && telegramState.initialFileSyncComplete
        ) {
            while (true) {
                delay(60_000)
                TelegramEngine.refreshChannelFiles(limit = 100, reconciliationOnly = true)
            }
        }
    }

    var developerModeEnabled by remember { mutableStateOf(DeveloperModePreferences.isEnabled(context)) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val allSyncComplete = telegramState.stage == TelegramEngine.AuthStage.READY &&
        telegramState.networkConnected && telegramState.channelConnected &&
        telegramState.initialFileSyncComplete
    var successDisplayFinished by remember { mutableStateOf(false) }
    LaunchedEffect(resumeRequiresStartup, allSyncComplete) {
        if (resumeRequiresStartup && allSyncComplete) resumeRequiresStartup = false
    }
    LaunchedEffect(allSyncComplete) {
        if (allSyncComplete) {
            resumeRequiresStartup = false
            delay(1400)
            successDisplayFinished = true
        } else {
            successDisplayFinished = false
        }
    }
    val shouldShowStartupSync = telegramState.startupResolved &&
        telegramState.hasLoginHistory &&
        telegramState.stage in setOf(
            TelegramEngine.AuthStage.READY,
            TelegramEngine.AuthStage.INITIALIZING,
            TelegramEngine.AuthStage.ERROR
        ) && (resumeRequiresStartup || !allSyncComplete || !successDisplayFinished)

    Box(Modifier.fillMaxSize()) {
        when {
            !telegramState.startupResolved -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            shouldShowStartupSync -> {
                StartupSyncScreen(
                    state = telegramState,
                    onRetry = { TelegramEngine.connect(context) }
                )
            }
            else -> {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                                .claySurface(Color(0xFFFFFFFF), RoundedCornerShape(30.dp), 10.dp)
                                .clip(RoundedCornerShape(30.dp)),
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp
                        ) {
                            destinations.forEach { destination ->
                                val selected = currentRoute == destination.route ||
                                    (destination.route == "files" && currentRoute?.startsWith("files/") == true)
                                NavigationBarItem(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), 
                                    selected = selected,
                                    onClick = {
                                        if (destination.route == "iogallery") {
                                            navController.navigate("iogallery") {
                                                popUpTo("iogallery") { inclusive = false; saveState = false }
                                                launchSingleTop = true
                                                restoreState = false
                                            }
                                        } else {
                                            navController.navigate(destination.route) {
                                                popUpTo("iogallery") {
                                                    inclusive = false
                                                    saveState = false
                                                }
                                                launchSingleTop = true
                                                restoreState = false
                                            }
                                        }
                                    },
                                    icon = { Icon(destination.icon, contentDescription = destination.label) },
                                    label = {
                                        androidx.compose.material3.Text(
                                            text = destination.label,
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                            letterSpacing = (-0.2).sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = Color(0xFFFFD6E7)
                                    )
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "iogallery",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("iogallery") {
                            IOGalleryScreen(developerModeEnabled = developerModeEnabled)
                        }
                        composable("home") {
                            HomeScreen(
                                developerModeEnabled = developerModeEnabled,
                                onOpenFiles = { navController.navigate("files") },
                                onOpenCategory = { category -> navController.navigate("files/$category") },
                                onOpenSettings = { navController.navigate("settings") }
                            )
                        }
                        composable("files") { FilesScreen(developerModeEnabled = developerModeEnabled) }
                        composable("files/{category}", arguments = listOf(navArgument("category") { type = NavType.StringType })) { entry ->
                            FilesScreen(
                                developerModeEnabled = developerModeEnabled,
                                initialCategory = entry.arguments?.getString("category") ?: "Semua"
                            )
                        }
                        composable("transfer") { TransferScreen(developerModeEnabled = developerModeEnabled) }
                        composable("settings") {
                            SettingsScreen(
                                developerModeEnabled = developerModeEnabled,
                                onDeveloperModeChanged = { enabled ->
                                    DeveloperModePreferences.setEnabled(context, enabled)
                                    developerModeEnabled = enabled
                                },
                                onShowToast = { message -> developerToastMessage = message }
                            )
                        }
                    }
                }
                DeveloperSelectionToastHost(
                    enabled = developerModeEnabled,
                    message = developerToastMessage,
                    onDismiss = { developerToastMessage = null }
                )
            }
        }
    }
}
