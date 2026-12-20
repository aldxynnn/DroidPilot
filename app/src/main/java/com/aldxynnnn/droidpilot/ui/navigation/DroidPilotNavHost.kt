package com.aldxynnnn.droidpilot.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.aldxynnnn.droidpilot.ui.components.SpatialBackdrop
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
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    COMMAND_HUB("command_hub", "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    SKILLS("skills", "Skills", Icons.Rounded.Bolt, Icons.Outlined.Bolt),
    HISTORY("history", "History", Icons.Rounded.History, Icons.Outlined.History),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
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

    SpatialBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = colors.elevatedOpaque,
                        contentColor = colors.inkPrimary,
                        actionColor = colors.accent,
                    )
                }
            },
            bottomBar = {
                if (showBottomBar) {
                    NativeBottomNavBar(
                        currentRoute = currentRoute,
                        onSelect = ::navigateTopLevel,
                    )
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = TopDestination.COMMAND_HUB.route,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(innerPadding),
            ) {
                composable(TopDestination.COMMAND_HUB.route) {
                    val commandHubViewModel: CommandHubViewModel = viewModel(
                        factory = CommandHubViewModel.Factory(
                            appContext = context,
                            settingsRepository = container.settingsRepository,
                            routineDao = container.database.routineDao(),
                            skillDao = container.database.skillDao(),
                            taskRunDao = container.database.taskRunDao(),
                            agentOrchestrator = container.agentOrchestrator,
                            missionControlBridge = container.missionControlBridge,
                        ),
                    )
                    CommandHubScreen(
                        viewModel = commandHubViewModel,
                        onShowMessage = { msg ->
                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                        onNavigateToSettings = { navigateTopLevel(TopDestination.SETTINGS) },
                        onNavigateToSkills = { navigateTopLevel(TopDestination.SKILLS) },
                        onOpenTaskDetail = { taskRunId -> navController.navigate("history/$taskRunId") },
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
                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                    )
                }

                composable(TopDestination.HISTORY.route) {
                    val historyViewModel: HistoryViewModel = viewModel(
                        factory = HistoryViewModel.Factory(
                            taskRunDao = container.database.taskRunDao(),
                            agentOrchestrator = container.agentOrchestrator,
                        ),
                    )
                    HistoryScreen(
                        viewModel = historyViewModel,
                        onTaskClick = { taskRunId -> navController.navigate("history/$taskRunId") },
                    )
                }

                composable(
                    route = TASK_DETAIL_ROUTE,
                    arguments = listOf(navArgument("taskRunId") { type = NavType.LongType }),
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
                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                    )
                }

                composable(TopDestination.SETTINGS.route) {
                    val settingsViewModel: SettingsViewModel = viewModel(
                        factory = SettingsViewModel.Factory(
                            settingsRepository = container.settingsRepository,
                            llmClient = container.llmClient,
                            missionControlBridge = container.missionControlBridge,
                        ),
                    )
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onPreviewFloatingHud = {
                            container.floatingHudManager.showInteractivePreview()
                        },
                        onShowMessage = { msg ->
                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NativeBottomNavBar(
    currentRoute: String?,
    onSelect: (TopDestination) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val barBg = if (colors.isDark) {
        colors.surfaceOpaque.copy(alpha = 0.94f)
    } else {
        colors.surfaceOpaque.copy(alpha = 0.94f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = colors.hairline,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopDestination.entries.forEach { destination ->
                val label = when (destination) {
                    TopDestination.COMMAND_HUB -> strings.navHome
                    TopDestination.SKILLS -> strings.navSkills
                    TopDestination.HISTORY -> strings.navHistory
                    TopDestination.SETTINGS -> strings.navSettings
                }
                val selected = currentRoute == destination.route
                val tint by animateColorAsState(
                    targetValue = if (selected) colors.accent else colors.inkSecondary,
                    label = "navTint",
                )
                val pillBg by animateColorAsState(
                    targetValue = if (selected) colors.accentSoft else Color.Transparent,
                    label = "navPillBg",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(destination) },
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
