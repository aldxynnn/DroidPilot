package com.aldxynnnn.droidpilot.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.assist.AssistOverlayActivity
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colors = DroidPilotTheme.colors
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var permissions by remember { mutableStateOf(DevicePermissionsState()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        coroutineScope.launch {
            permissions = withContext(Dispatchers.IO) {
                PermissionChecker.readState(context)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "AI engine, safety limits, system integration, and diagnostics",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = colors.hairline)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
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

            item {
                SystemAssistantSettingsSection(
                    permissions = permissions,
                    onOpenAccessibility = { PermissionChecker.openAccessibilitySettings(context) },
                    onOpenOverlay = { PermissionChecker.openOverlaySettings(context) },
                    onOpenDefaultAssistant = { PermissionChecker.openDefaultAssistantSettings(context) },
                    onTestOverlay = {
                        context.startActivity(Intent(context, AssistOverlayActivity::class.java))
                    },
                )
            }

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

            if (BuildConfig.DEBUG) {
                item {
                    DeveloperToolsSettingsSection(
                        useMockAiInDebug = state.useMockAiInDebug,
                        onUseMockAiChanged = viewModel::onUseMockAiInDebugChanged,
                    )
                }
            }
        }
    }
}
