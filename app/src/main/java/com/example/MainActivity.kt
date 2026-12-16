package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.configureAppCheck
import com.example.ui.SwiCoreViewModel
import com.example.ui.screens.CommandScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.GovernanceScreen
import com.example.ui.screens.LocalModelsScreen
import com.example.ui.screens.LocalWorkspaceScreen
import com.example.ui.screens.RecoveryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VisionScreen
import com.example.ui.theme.SwiCoreTheme

private const val ROUTE_COMMAND = "command"
private const val ROUTE_VISION = "vision"
private const val ROUTE_DASHBOARD = "dashboard"
private const val ROUTE_GOVERNANCE = "governance"
private const val ROUTE_RECOVERY = "recovery"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_WORKSPACE = "workspace"
private const val ROUTE_LOCAL_MODELS = "local_models"

private data class SwiNavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val navDestinations = listOf(
    SwiNavDestination(
        route = ROUTE_COMMAND,
        labelRes = R.string.nav_assistant,
        selectedIcon = Icons.Filled.Forum,
        unselectedIcon = Icons.Outlined.Forum,
        testTag = "nav_tab_command"
    ),
    SwiNavDestination(
        route = ROUTE_VISION,
        labelRes = R.string.nav_vision,
        selectedIcon = Icons.Filled.CameraAlt,
        unselectedIcon = Icons.Outlined.CameraAlt,
        testTag = "nav_tab_vision"
    ),
    SwiNavDestination(
        route = ROUTE_DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_tab_dashboard"
    ),
    SwiNavDestination(
        route = ROUTE_GOVERNANCE,
        labelRes = R.string.nav_governance,
        selectedIcon = Icons.Filled.Security,
        unselectedIcon = Icons.Outlined.Security,
        testTag = "nav_tab_governance"
    ),
    SwiNavDestination(
        route = ROUTE_RECOVERY,
        labelRes = R.string.nav_recovery,
        selectedIcon = Icons.Filled.Build,
        unselectedIcon = Icons.Outlined.Build,
        testTag = "nav_tab_recovery"
    )
)

class MainActivity : FragmentActivity() {
    private val sharedTextState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure App Check with launch intent before any UI or ViewModel/Firebase access
        configureAppCheck(this, intent)
        extractSharedText(intent)?.let { sharedTextState.value = it }
        enableEdgeToEdge()

        setContent {
            val viewModel: SwiCoreViewModel = viewModel()
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val sharedText = sharedTextState.value

            LaunchedEffect(sharedText) {
                sharedText?.let { text ->
                    sharedTextState.value = null
                    viewModel.ingestSharedTextFromApp(text)
                }
            }

            SwiCoreTheme(darkTheme = prefs.darkThemeEnabled) {
                SwiCoreAppShell(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedText(intent)?.let { shared ->
            sharedTextState.value = shared
        }
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        }
        return null
    }
}

@Composable
private fun SwiCoreAppShell(viewModel: SwiCoreViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_COMMAND

    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        navDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_COMMAND,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_COMMAND) {
                        CommandScreen(
                            viewModel = viewModel,
                            onNavigateToVision = { navigateTo(ROUTE_VISION) },
                            onNavigateToSettings = { navController.navigate(ROUTE_SETTINGS) }
                        )
                    }
                    composable(ROUTE_VISION) {
                        VisionScreen(
                            viewModel = viewModel,
                            onFrameSentToCommand = { navigateTo(ROUTE_COMMAND) }
                        )
                    }
                    composable(ROUTE_DASHBOARD) {
                        DashboardScreen(viewModel = viewModel)
                    }
                    composable(ROUTE_GOVERNANCE) {
                        GovernanceScreen(
                            viewModel = viewModel,
                            onOpenWorkspace = { navController.navigate(ROUTE_WORKSPACE) },
                            onOpenLocalModels = { navController.navigate(ROUTE_LOCAL_MODELS) }
                        )
                    }
                    composable(ROUTE_RECOVERY) {
                        RecoveryScreen(viewModel = viewModel)
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenWorkspace = { navController.navigate(ROUTE_WORKSPACE) },
                            onOpenLocalModels = { navController.navigate(ROUTE_LOCAL_MODELS) }
                        )
                    }
                    composable(ROUTE_WORKSPACE) {
                        LocalWorkspaceScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(ROUTE_LOCAL_MODELS) {
                        LocalModelsScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
