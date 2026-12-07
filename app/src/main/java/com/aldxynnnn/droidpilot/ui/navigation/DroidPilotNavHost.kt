package com.aldxynnnn.droidpilot.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aldxynnnn.droidpilot.di.AppContainer
import com.aldxynnnn.droidpilot.ui.commandhub.CommandHubScreen
import com.aldxynnnn.droidpilot.ui.commandhub.CommandHubViewModel
import com.aldxynnnn.droidpilot.ui.history.HistoryScreen
import com.aldxynnnn.droidpilot.ui.history.HistoryViewModel
import com.aldxynnnn.droidpilot.ui.history.TaskDetailScreen
import com.aldxynnnn.droidpilot.ui.history.TaskDetailViewModel
import com.aldxynnnn.droidpilot.ui.settings.SettingsScreen
import com.aldxynnnn.droidpilot.ui.settings.SettingsViewModel
import com.aldxynnnn.droidpilot.ui.skills.SkillsScreen
import com.aldxynnnn.droidpilot.ui.skills.SkillsViewModel
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlinx.coroutines.launch

enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    COMMAND_HUB("command_hub", "Hub", Icons.Rounded.Home),
    SKILLS("skills", "Skills", Icons.Rounded.Bolt),
    HISTORY("history", "History", Icons.Rounded.History),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings),
}

private const val TASK_DETAIL_ROUTE = "history/{taskRunId}"

@Composable
fun DroidPilotApp(
    container: AppContainer,
    requestedTab: String? = null,
    requestedTabTrigger: Int = 0,
) {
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

    LaunchedEffect(requestedTabTrigger) {
        if (requestedTabTrigger > 0 && !requestedTab.isNullOrBlank()) {
            val destination = TopDestination.entries.firstOrNull {
                it.route.equals(requestedTab, ignoreCase = true)
            }
            if (destination != null) {
                navigateTopLevel(destination)
            }
        }
    }

    val showBottomBar = currentRoute?.startsWith("history/") != true
    val colors = DroidPilotTheme.colors

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.cardBorder,
                    )
                    NavigationBar(
                        containerColor = colors.cardSurface,
                        tonalElevation = 0.dp,
                    ) {
                        TopDestination.entries.forEach { destination ->
                            val selected = currentRoute == destination.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(destination) },
                                icon = {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = destination.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = destination.label,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.accentCyan,
                                    selectedTextColor = colors.accentCyan,
                                    indicatorColor = colors.accentCyan.copy(alpha = 0.14f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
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
                        agentOrchestrator = container.agentOrchestrator,
                        screenGuardianMonitor = container.screenGuardianMonitor,
                        liveVoiceSessionController = container.liveVoiceSessionController,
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
                    onOpenTaskDetail = { taskRunId ->
                        navController.navigate("history/$taskRunId")
                    },
                )
            }

            composable(TopDestination.SKILLS.route) {
                val skillsViewModel: SkillsViewModel = viewModel(
                    factory = SkillsViewModel.Factory(
                        appContext = context,
                        skillDao = container.database.skillDao(),
                        skillRecorder = container.skillRecorder,
                        agentOrchestrator = container.agentOrchestrator,
                    ),
                )
                SkillsScreen(
                    viewModel = skillsViewModel,
                    onShowMessage = { msg ->
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                )
            }

            composable(TopDestination.HISTORY.route) {
                val historyViewModel: HistoryViewModel = viewModel(
                    factory = HistoryViewModel.Factory(
                        taskRunDao = container.database.taskRunDao(),
                    ),
                )
                HistoryScreen(
                    viewModel = historyViewModel,
                    onTaskClick = { taskRunId ->
                        navController.navigate("history/$taskRunId")
                    },
                )
            }

            composable(
                route = TASK_DETAIL_ROUTE,
                arguments = listOf(
                    navArgument("taskRunId") { type = NavType.LongType },
                ),
            ) { entry ->
                val taskRunId = entry.arguments?.getLong("taskRunId") ?: 0L
                val taskDetailViewModel: TaskDetailViewModel = viewModel(
                    factory = TaskDetailViewModel.Factory(
                        taskRunId = taskRunId,
                        taskRunDao = container.database.taskRunDao(),
                        actionStepDao = container.database.actionStepDao(),
                    ),
                )
                TaskDetailScreen(
                    viewModel = taskDetailViewModel,
                    onBack = { navController.popBackStack() },
                    onShowMessage = { msg ->
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                )
            }

            composable(TopDestination.SETTINGS.route) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(
                        settingsRepository = container.settingsRepository,
                        llmClient = container.llmClient,
                        missionControlBridge = container.missionControlBridge,
                        screenGuardianMonitor = container.screenGuardianMonitor,
                    ),
                )
                SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
