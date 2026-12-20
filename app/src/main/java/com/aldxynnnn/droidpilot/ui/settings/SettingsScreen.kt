package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.util.PermissionChecker

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var isDefaultAssistant by rememberSaveable {
        mutableStateOf(PermissionChecker.isDefaultAssistant(context))
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isDefaultAssistant = PermissionChecker.isDefaultAssistant(context)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Pengaturan & Keamanan",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Konfigurasi model AI, asisten sistem, debug bridge, dan App Blocklist",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SystemAssistantSettingsCard(
                isDefaultAssistant = isDefaultAssistant,
                onOpenDefaultAssistantSettings = {
                    PermissionChecker.openDefaultAssistantSettings(context)
                },
            )
        }

        item {
            AiModeCard(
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
            DebugBridgeCard(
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
                EmulatorDevKitCard(
                    useMockAiInDebug = state.useMockAiInDebug,
                    onUseMockAiChanged = viewModel::onUseMockAiInDebugChanged,
                )
            }
        }

        item {
            ExecutionLimitsCard(
                maxSteps = state.maxSteps,
                stepDelayMs = state.stepDelayMs,
                onMaxStepsChanged = viewModel::onMaxStepsChanged,
                onStepDelayChanged = viewModel::onStepDelayChanged,
            )
        }

        item {
            AppBlocklistCard(
                blockedPackages = state.blockedPackages.toList(),
                newPackageInput = state.newPackageInput,
                onNewPackageInputChanged = viewModel::onNewPackageInputChanged,
                onAddPackage = viewModel::addBlockedPackage,
                onRemovePackage = viewModel::removeBlockedPackage,
                onResetDefaults = viewModel::resetBlockedPackagesToDefault,
            )
        }
    }
}
