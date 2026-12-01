package com.aldxynnnn.droidpilot.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aldxynnnn.droidpilot.di.AppContainer
import com.aldxynnnn.droidpilot.ui.commandhub.CommandHubScreen
import com.aldxynnnn.droidpilot.ui.commandhub.CommandHubViewModel
import com.aldxynnnn.droidpilot.ui.history.HistoryScreen
import com.aldxynnnn.droidpilot.ui.history.HistoryViewModel
import com.aldxynnnn.droidpilot.ui.settings.SettingsScreen
import com.aldxynnnn.droidpilot.ui.settings.SettingsViewModel
import kotlinx.coroutines.launch

enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    COMMAND_HUB("command_hub", "Command Hub", Icons.Rounded.Home),
    HISTORY("history", "History", Icons.Rounded.History),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings),
}

@Composable
fun DroidPilotApp(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    fun navigateTopLevel(destination: TopDestination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = { navigateTopLevel(destination) },
                        icon = {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopDestination.COMMAND_HUB.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopDestination.COMMAND_HUB.route) {
                val commandHubViewModel: CommandHubViewModel = viewModel(
                    factory = CommandHubViewModel.Factory(
                        appContext = context,
                        settingsRepository = container.settingsRepository,
                        routineDao = container.database.routineDao(),
                        taskRunDao = container.database.taskRunDao(),
                    ),
                )
                CommandHubScreen(
                    viewModel = commandHubViewModel,
                    onShowMessage = { msg ->
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                    onNavigateToSettings = {
                        navigateTopLevel(TopDestination.SETTINGS)
                    },
                )
            }

            composable(TopDestination.HISTORY.route) {
                val historyViewModel: HistoryViewModel = viewModel(
                    factory = HistoryViewModel.Factory(
                        taskRunDao = container.database.taskRunDao(),
                    ),
                )
                HistoryScreen(viewModel = historyViewModel)
            }

            composable(TopDestination.SETTINGS.route) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        connectionTester = container.connectionTester,
                    ),
                )
                SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
