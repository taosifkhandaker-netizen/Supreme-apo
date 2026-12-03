package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.BatteryScreen
import com.example.ui.screens.BatterySessionDetailScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UsageScreen
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.theme.SupremeOnTheme
import com.example.ui.viewmodel.SupremeViewModel
import java.net.URLDecoder
import java.net.URLEncoder

object SupremeRoutes {
    const val HOME = "home"
    const val USAGE = "usage"
    const val BATTERY = "battery"
    const val NETWORK = "network"
    const val DEVICES = "devices"
    const val SETTINGS = "settings"
    const val APP_DETAIL = "app_detail/{packageName}"
    const val SESSION_DETAIL = "session_detail/{sessionId}"

    fun appDetail(packageName: String): String =
        "app_detail/${URLEncoder.encode(packageName, "UTF-8")}"

    fun sessionDetail(sessionId: Long): String = "session_detail/$sessionId"
}

data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

val primaryDestinations = listOf(
    NavDestinationItem(SupremeRoutes.HOME, "Home", Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
    NavDestinationItem(SupremeRoutes.USAGE, "Usage", Icons.Rounded.Timeline, Icons.Outlined.Timeline),
    NavDestinationItem(SupremeRoutes.BATTERY, "Battery", Icons.Rounded.BatteryChargingFull, Icons.Outlined.BatteryStd),
    NavDestinationItem(SupremeRoutes.NETWORK, "Network", Icons.Rounded.DataUsage, Icons.Outlined.DataUsage),
    NavDestinationItem(SupremeRoutes.DEVICES, "Devices", Icons.Rounded.Usb, Icons.Outlined.Usb),
    NavDestinationItem(SupremeRoutes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: SupremeViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }
            SupremeOnTheme(darkTheme = darkTheme) {
                SupremeOnShell(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun SupremeOnShell(viewModel: SupremeViewModel) {
    val ext = LocalSupremeColors.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: SupremeRoutes.HOME
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val actionStatus by viewModel.actionStatusMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var openWizardOnSettings by remember { mutableStateOf(false) }

    LaunchedEffect(actionStatus) {
        val msg = actionStatus ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshNetworkNow(lookbackHours = 48)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isPrimaryRoute = primaryDestinations.any { it.route == currentRoute }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(innerPadding)
        ) {
            val useRail = maxWidth >= 720.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && isPrimaryRoute) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        primaryDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    val spinAngle by animateFloatAsState(
                        targetValue = if (isRefreshing) 360f else 0f,
                        animationSpec = tween(durationMillis = 450, easing = LinearEasing),
                        label = "refresh_spin"
                    )
                    if (isPrimaryRoute) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 820.dp)
                                .align(Alignment.CenterHorizontally)
                                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SUPREME ON",
                                style = MaterialTheme.typography.labelLarge,
                                color = ext.cyanAccent
                            )
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("global_refresh_button"),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, ext.cyanAccent.copy(alpha = 0.5f)),
                                shadowElevation = 4.dp
                            ) {
                                IconButton(onClick = { viewModel.manualRefreshVisibleData() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Refresh telemetry",
                                        tint = ext.cyanAccent,
                                        modifier = Modifier.rotate(spinAngle)
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = SupremeRoutes.HOME,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 820.dp)
                        ) {
                            composable(SupremeRoutes.HOME) {
                                HomeScreen(
                                    viewModel = viewModel,
                                    onNavigateToUsage = { navigateToTab(SupremeRoutes.USAGE) },
                                    onNavigateToAppDetail = { pkg -> navController.navigate(SupremeRoutes.appDetail(pkg)) },
                                    onNavigateToSettingsWizard = {
                                        openWizardOnSettings = true
                                        navigateToTab(SupremeRoutes.SETTINGS)
                                    }
                                )
                            }
                            composable(SupremeRoutes.USAGE) {
                                UsageScreen(
                                    viewModel = viewModel,
                                    onOpenAppDetail = { pkg -> navController.navigate(SupremeRoutes.appDetail(pkg)) }
                                )
                            }
                            composable(SupremeRoutes.BATTERY) {
                                BatteryScreen(
                                    viewModel = viewModel,
                                    onOpenSessionDetail = { id -> navController.navigate(SupremeRoutes.sessionDetail(id)) },
                                    onOpenAppDetail = { pkg -> navController.navigate(SupremeRoutes.appDetail(pkg)) }
                                )
                            }
                            composable(SupremeRoutes.NETWORK) {
                                NetworkScreen(
                                    viewModel = viewModel,
                                    onOpenAppDetail = { pkg -> navController.navigate(SupremeRoutes.appDetail(pkg)) }
                                )
                            }
                            composable(SupremeRoutes.DEVICES) {
                                DevicesScreen(viewModel = viewModel)
                            }
                            composable(SupremeRoutes.SETTINGS) {
                                SettingsScreen(
                                    viewModel = viewModel,
                                    openWizardInitially = openWizardOnSettings,
                                    onWizardDismissed = { openWizardOnSettings = false }
                                )
                            }
                            composable(
                                route = SupremeRoutes.APP_DETAIL,
                                arguments = listOf(navArgument("packageName") { type = NavType.StringType })
                            ) { entry ->
                                val rawPkg = entry.arguments?.getString("packageName").orEmpty()
                                val pkg = runCatching { URLDecoder.decode(rawPkg, "UTF-8") }.getOrDefault(rawPkg)
                                AppDetailScreen(
                                    packageName = pkg,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                            composable(
                                route = SupremeRoutes.SESSION_DETAIL,
                                arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
                            ) { entry ->
                                val id = entry.arguments?.getLong("sessionId") ?: 0L
                                BatterySessionDetailScreen(
                                    sessionId = id,
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }

                        // Modern Floating Bottom Navigation Bar
                        if (!useRail && isPrimaryRoute) {
                            FloatingBottomNavBar(
                                currentRoute = currentRoute,
                                onSelect = navigateToTab,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingBottomNavBar(
    currentRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .testTag("floating_bottom_nav"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, ext.cardBorder),
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            primaryDestinations.forEach { dest ->
                val selected = currentRoute == dest.route
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (selected) ext.cyanAccent.copy(alpha = 0.16f) else Color.Transparent
                        )
                        .clickable { onSelect(dest.route) }
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                        .testTag("nav_${dest.route}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = dest.label,
                        tint = if (selected) ext.cyanAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) ext.cyanAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
