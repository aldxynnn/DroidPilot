package com.aldxynnnn.droidpilot.ui.settings

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.assist.AssistOverlayActivity
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.ThemeMode
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SpatialCircleButton
import com.aldxynnnn.droidpilot.ui.components.SpatialDrillDownRow
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialSegmentedControl
import com.aldxynnnn.droidpilot.ui.inspector.LiveUiTreeInspectorDialog
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingsSubPage {
    ROOT,
    AI_ENGINE,
    SAFETY,
    SYSTEM,
    DEBUG_BRIDGE,
    DEVELOPER,
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onPreviewFloatingHud: () -> Boolean = { false },
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var activePage by rememberSaveable { mutableStateOf(SettingsSubPage.ROOT) }
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var showInspectorDialog by rememberSaveable { mutableStateOf(false) }
    var permissions by remember { mutableStateOf(DevicePermissionsState()) }

    BackHandler(enabled = activePage != SettingsSubPage.ROOT) {
        activePage = SettingsSubPage.ROOT
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        coroutineScope.launch {
            permissions = withContext(Dispatchers.IO) {
                PermissionChecker.readState(context)
            }
        }
    }

    if (showInspectorDialog) {
        LiveUiTreeInspectorDialog(onDismiss = { showInspectorDialog = false })
    }

    val pageTitle = when (activePage) {
        SettingsSubPage.ROOT -> strings.settingsTitle
        SettingsSubPage.AI_ENGINE -> strings.aiEngineTitle
        SettingsSubPage.SAFETY -> strings.safetyLimitsTitle
        SettingsSubPage.SYSTEM -> strings.permissionsRowTitle
        SettingsSubPage.DEBUG_BRIDGE -> strings.debugBridgeTitle
        SettingsSubPage.DEVELOPER -> strings.developerToolsTitle
    }
    val pageSubtitle = when (activePage) {
        SettingsSubPage.ROOT -> null
        SettingsSubPage.AI_ENGINE -> strings.aiEngineSubtitle
        SettingsSubPage.SAFETY -> strings.safetyLimitsSubtitle
        SettingsSubPage.SYSTEM -> strings.permissionsPageSubtitle
        SettingsSubPage.DEBUG_BRIDGE -> strings.debugBridgePageSubtitle
        SettingsSubPage.DEVELOPER -> strings.developerToolsPageSubtitle
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (activePage != SettingsSubPage.ROOT) {
                SpatialCircleButton(
                    onClick = { activePage = SettingsSubPage.ROOT },
                    size = 38.dp,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = strings.back,
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.inkPrimary,
                )
                pageSubtitle?.let { sub ->
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                    )
                }
            }
        }

        AnimatedContent(
            targetState = activePage,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "settingsSubPage",
            modifier = Modifier.weight(1f),
        ) { page ->
            when (page) {
                SettingsSubPage.ROOT -> SettingsRootOverview(
                    state = state,
                    permissions = permissions,
                    onThemeModeSelected = viewModel::onThemeModeSelected,
                    onLanguageSelected = viewModel::onLanguageSelected,
                    onOpenPage = { activePage = it },
                )

                SettingsSubPage.AI_ENGINE -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        AiProviderSettingsSection(
                            state = state,
                            apiKeyVisible = apiKeyVisible,
                            onToggleApiKeyVisibility = { apiKeyVisible = !apiKeyVisible },
                            onToggleHybridMode = viewModel::selectHybridMode,
                            onSelectByokProvider = viewModel::selectMode,
                            onProxyUrlChanged = viewModel::onProxyUrlChanged,
                            onResetProxyUrl = viewModel::resetProxyUrlToDefault,
                            onApiKeyChanged = viewModel::onApiKeyChanged,
                            onBaseUrlChanged = viewModel::onBaseUrlChanged,
                            onModelNameChanged = viewModel::onModelNameChanged,
                            onApplyEmulatorOllamaPreset = viewModel::applyEmulatorOllamaPreset,
                            onTestConnection = viewModel::testConnection,
                        )
                    }
                }

                SettingsSubPage.SAFETY -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        SafetyGuardrailsSettingsSection(
                            maxSteps = state.maxSteps,
                            stepDelayMs = state.stepDelayMs,
                            blockedPackages = state.blockedPackages.toList(),
                            newPackageInput = state.newPackageInput,
                            onMaxStepsChanged = viewModel::onMaxStepsChanged,
                            onStepDelayChanged = viewModel::onStepDelayChanged,
                            onNewPackageInputChanged = viewModel::onNewPackageInputChanged,
                            onAddPackage = viewModel::addBlockedPackage,
                            onRemovePackage = viewModel::removeBlockedPackage,
                            onResetDefaults = viewModel::resetBlockedPackagesToDefault,
                        )
                    }
                }

                SettingsSubPage.SYSTEM -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        SystemAssistantSettingsSection(
                            permissions = permissions,
                            onOpenAccessibility = { PermissionChecker.openAccessibilitySettings(context) },
                            onOpenOverlay = { PermissionChecker.openOverlaySettings(context) },
                            onOpenDefaultAssistant = { PermissionChecker.openDefaultAssistantSettings(context) },
                            onTestOverlay = {
                                context.startActivity(Intent(context, AssistOverlayActivity::class.java))
                            },
                            onPreviewFloatingHud = {
                                val shown = onPreviewFloatingHud()
                                if (!shown) {
                                    onShowMessage(strings.previewHudOverlayNeededToast)
                                }
                            },
                        )
                    }
                }

                SettingsSubPage.DEBUG_BRIDGE -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        DebugBridgeSettingsSection(
                            enabled = state.missionControlEnabled,
                            portInput = state.missionControlPortInput,
                            bridgeStatus = state.missionControlBridgeStatus,
                            onToggleEnabled = viewModel::onMissionControlEnabledChanged,
                            onPortChanged = viewModel::onMissionControlPortInputChanged,
                            onRegenerateToken = viewModel::regenerateMissionControlToken,
                        )
                    }
                }

                SettingsSubPage.DEVELOPER -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        DeveloperToolsSettingsSection(
                            useMockAiInDebug = state.useMockAiInDebug,
                            onUseMockAiChanged = viewModel::onUseMockAiInDebugChanged,
                            onOpenLiveInspector = { showInspectorDialog = true },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRootOverview(
    state: SettingsUiState,
    permissions: DevicePermissionsState,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onLanguageSelected: (AppLanguage) -> Unit,
    onOpenPage: (SettingsSubPage) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    val aiSummary = when {
        BuildConfig.DEBUG && state.useMockAiInDebug -> strings.offlineSimulationMode
        state.mode == LlmMode.MANAGED_PROXY -> {
            val quota = state.remainingDailyQuota?.let { "$it${strings.leftTodaySuffix}" } ?: strings.runsPerDayDefault
            "${strings.modeManaged} · $quota"
        }
        state.mode == LlmMode.BYOK_GEMINI -> "Gemini · ${state.modelName}"
        else -> "${strings.modeCustomApi} · ${state.modelName}"
    }

    val safetySummary = strings.safetySummary(state.maxSteps, state.blockedPackages.size)

    val permissionsStatus = if (permissions.allGranted) strings.activeLabel else strings.setupLabel
    val bridgeStatusLabel = if (state.missionControlBridgeStatus.isRunning) {
        "Port ${state.missionControlBridgeStatus.port}"
    } else {
        strings.offLabel
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(strings.appearanceSection)
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SpatialSegmentedControl(
                            options = listOf(
                                ThemeMode.SYSTEM to strings.themeSystem,
                                ThemeMode.DARK to strings.themeDark,
                                ThemeMode.LIGHT to strings.themeLight,
                            ),
                            selected = state.themeMode,
                            onSelect = onThemeModeSelected,
                        )
                        Text(
                            text = when (state.themeMode) {
                                ThemeMode.SYSTEM -> strings.themeSystemDesc
                                ThemeMode.DARK -> strings.themeDarkDesc
                                ThemeMode.LIGHT -> strings.themeLightDesc
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(strings.languageSection)
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        SpatialSegmentedControl(
                            options = listOf(
                                AppLanguage.INDONESIAN to strings.languageIndo,
                                AppLanguage.ENGLISH to strings.languageEnglish,
                            ),
                            selected = state.language,
                            onSelect = onLanguageSelected,
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(strings.automationSection)
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    SpatialDrillDownRow(
                        icon = Icons.Rounded.Memory,
                        title = strings.aiEngineTitle,
                        subtitle = aiSummary,
                        onClick = { onOpenPage(SettingsSubPage.AI_ENGINE) },
                    )
                    HorizontalDivider(
                        color = colors.hairline,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    SpatialDrillDownRow(
                        icon = Icons.Rounded.Shield,
                        title = strings.safetyLimitsTitle,
                        subtitle = safetySummary,
                        onClick = { onOpenPage(SettingsSubPage.SAFETY) },
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(strings.systemSection)
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    SpatialDrillDownRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = strings.permissionsRowTitle,
                        subtitle = strings.permissionsRowSubtitle,
                        iconTint = if (permissions.allGranted) colors.inkSecondary else colors.warning,
                        trailingText = permissionsStatus,
                        trailingTextColor = if (permissions.allGranted) colors.inkSecondary else colors.warning,
                        onClick = { onOpenPage(SettingsSubPage.SYSTEM) },
                    )
                    HorizontalDivider(
                        color = colors.hairline,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    SpatialDrillDownRow(
                        icon = Icons.Rounded.Hub,
                        title = strings.debugBridgeTitle,
                        subtitle = strings.debugBridgeRowSubtitle,
                        trailingText = bridgeStatusLabel,
                        trailingTextColor = if (state.missionControlBridgeStatus.isRunning) {
                            colors.accent
                        } else {
                            colors.inkTertiary
                        },
                        onClick = { onOpenPage(SettingsSubPage.DEBUG_BRIDGE) },
                    )
                    if (BuildConfig.DEBUG) {
                        HorizontalDivider(
                            color = colors.hairline,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        SpatialDrillDownRow(
                            icon = Icons.Rounded.Terminal,
                            title = strings.developerToolsTitle,
                            subtitle = if (state.useMockAiInDebug) strings.developerToolsRowMock else strings.developerToolsRowIdle,
                            onClick = { onOpenPage(SettingsSubPage.DEVELOPER) },
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "DroidPilot ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            )
        }
    }
}
