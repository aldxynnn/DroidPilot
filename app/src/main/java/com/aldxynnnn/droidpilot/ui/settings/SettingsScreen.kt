package com.aldxynnnn.droidpilot.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.bridge.MissionControlBridgeStatus
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianStatus
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.util.UiSnapshotExporter
import kotlin.math.roundToInt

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
                    text = "Konfigurasi model AI, asisten sistem, suara, dan App Blocklist",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            AssistantVoiceCard(
                isDefaultAssistant = isDefaultAssistant,
                voiceSummaryEnabled = state.voiceSummaryEnabled,
                liveVoiceBargeInEnabled = state.liveVoiceBargeInEnabled,
                onOpenDefaultAssistantSettings = {
                    PermissionChecker.openDefaultAssistantSettings(context)
                },
                onVoiceSummaryChanged = viewModel::onVoiceSummaryEnabledChanged,
                onLiveVoiceBargeInChanged = viewModel::onLiveVoiceBargeInEnabledChanged,
            )
        }

        item {
            ScreenGuardianCard(
                enabled = state.screenGuardianEnabled,
                guardianStatus = state.screenGuardianStatus,
                onToggleEnabled = viewModel::onScreenGuardianEnabledChanged,
                onTriggerDebugSimulation = if (BuildConfig.DEBUG) {
                    viewModel::triggerGuardianDebugSimulation
                } else {
                    null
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
            MissionControlBridgeCard(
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

@Composable
private fun AssistantVoiceCard(
    isDefaultAssistant: Boolean,
    voiceSummaryEnabled: Boolean,
    liveVoiceBargeInEnabled: Boolean,
    onOpenDefaultAssistantSettings: () -> Unit,
    onVoiceSummaryChanged: (Boolean) -> Unit,
    onLiveVoiceBargeInChanged: (Boolean) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.Assistant,
                    tint = colors.accentIndigo,
                    containerColor = colors.accentIndigo.copy(alpha = 0.16f),
                )
                Column {
                    Text(
                        text = "Asisten Sistem & Respon Suara",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Tahan Home/Power, Quick Settings Tile, & Text-to-Speech",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isDefaultAssistant) {
                            "Default Digital Assistant: Aktif"
                        } else {
                            "Atur Sebagai Default Digital Assistant"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Panggil DroidPilot dari layar mana pun dengan menahan tombol Home atau Power.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onOpenDefaultAssistantSettings,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.5f)),
                ) {
                    Text(
                        text = if (isDefaultAssistant) "Ubah" else "Buka",
                        color = colors.accentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            HorizontalDivider(color = colors.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = colors.accentCyan,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice Summary (Text-to-Speech)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Bacakan ringkasan hasil akhir secara singkat saat tugas selesai (DONE).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = voiceSummaryEnabled,
                    onCheckedChange = onVoiceSummaryChanged,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = colors.accentCyan,
                    ),
                )
            }

            HorizontalDivider(color = colors.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = colors.accentCyan,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "True Jarvis Mid-Flight Voice Interrupt",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Potong dan koreksi arah agen di tengah eksekusi lewat Dynamic Pill HUD tanpa mengulang dari nol.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = liveVoiceBargeInEnabled,
                    onCheckedChange = onLiveVoiceBargeInChanged,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = colors.accentCyan,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ScreenGuardianCard(
    enabled: Boolean,
    guardianStatus: ScreenGuardianStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onTriggerDebugSimulation: (() -> Unit)?,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        borderColor = if (enabled) colors.success.copy(alpha = 0.5f) else colors.cardBorder,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.Shield,
                    tint = if (enabled) colors.success else colors.accentCyan,
                    containerColor = if (enabled) colors.successContainer else colors.runningContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zero-Token Screen Guardian",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Perisai Anti-Scam APK, OTP/PIN & Transfer Mendesak",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = colors.success,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = if (enabled) colors.successContainer else colors.deepSurface,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (enabled) colors.success.copy(alpha = 0.4f) else colors.cardBorder,
                    ),
                ) {
                    Text(
                        text = if (enabled) {
                            "AKTIF • 100% LOKAL • 0 TOKEN"
                        } else {
                            "OPT-IN NONAKTIF • 0 DATA CLOUD"
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (guardianStatus.alertsDetectedCount > 0) {
                    Text(
                        text = "${guardianStatus.alertsDetectedCount} deteksi • ${guardianStatus.safeReturnsCount} aman",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.accentCyan,
                    )
                }
            }

            Text(
                text = "Memantau pola instalasi .apk dari chat/browser, permintaan paksa OTP/PIN/CVV, dan desakan transfer mencurigakan sepenuhnya di perangkat. Kode sensitif tidak pernah dicatat ke log atau dikirim ke server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (onTriggerDebugSimulation != null) {
                OutlinedButton(
                    onClick = onTriggerDebugSimulation,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = "Simulasi Kartu Peringatan Guardian (DEBUG)",
                        color = colors.accentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiModeCard(
    state: SettingsUiState,
    apiKeyVisible: Boolean,
    onToggleApiKeyVisibility: () -> Unit,
    onToggleHybridMode: (useByok: Boolean) -> Unit,
    onSelectByokProvider: (LlmMode) -> Unit,
    onProxyUrlChanged: (String) -> Unit,
    onResetProxyUrl: () -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onBaseUrlChanged: (String) -> Unit,
    onModelNameChanged: (String) -> Unit,
    onApplyEmulatorOllamaPreset: () -> Unit,
    onTestConnection: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.deepSurface,
        unfocusedContainerColor = colors.deepSurface,
        focusedBorderColor = colors.accentCyan,
        unfocusedBorderColor = colors.cardBorder,
    )

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.AutoAwesome,
                    tint = colors.accentCyan,
                    containerColor = colors.runningContainer,
                )
                Column {
                    Text(
                        text = "Koneksi AI (Hybrid)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (state.mode.isByok) "Bring Your Own Key" else "Managed Cloud Proxy",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HybridSegmentedToggle(
                isByokSelected = state.mode.isByok,
                onSelect = onToggleHybridMode,
            )

            if (!state.mode.isByok) {
                Text(
                    text = "Menggunakan Managed Proxy tanpa perlu API key di APK. Rate limit harian dihitung per perangkat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.proxyUrl,
                    onValueChange = onProxyUrlChanged,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    label = { Text("URL Cloudflare Worker Proxy") },
                    placeholder = { Text("https://droidpilot-proxy.<subdomain>.workers.dev") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = onResetProxyUrl) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reset URL default",
                            )
                        }
                    },
                )
                val shortDeviceId = state.deviceId.take(8).ifBlank { "menyiapkan..." }
                val quotaInfo = state.remainingDailyQuota?.let { " • Sisa kuota: $it/hari" }.orEmpty()
                Surface(
                    color = colors.deepSurface,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "X-Device-Id: $shortDeviceId...$quotaInfo",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = "API Key disimpan terenkripsi menggunakan Android Keystore (AES-256-GCM).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.mode == LlmMode.BYOK_GEMINI,
                        onClick = { onSelectByokProvider(LlmMode.BYOK_GEMINI) },
                        label = { Text("Google Gemini") },
                    )
                    FilterChip(
                        selected = state.mode == LlmMode.BYOK_OPENAI_COMPATIBLE,
                        onClick = { onSelectByokProvider(LlmMode.BYOK_OPENAI_COMPATIBLE) },
                        label = { Text("OpenAI-Compatible") },
                    )
                }

                OutlinedTextField(
                    value = state.apiKey,
                    onValueChange = onApiKeyChanged,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    label = {
                        Text(
                            when {
                                state.mode == LlmMode.BYOK_GEMINI -> "Gemini API Key"
                                LlmProviderConfig.isLocalEmulatorEndpoint(state.baseUrl) ->
                                    "API Key (Opsional untuk 10.0.2.2 / Ollama lokal)"
                                else -> "Groq / OpenRouter API Key"
                            },
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (apiKeyVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = onToggleApiKeyVisibility) {
                            Icon(
                                imageVector = if (apiKeyVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = "Toggle visibilitas API key",
                            )
                        }
                    },
                )

                if (state.mode == LlmMode.BYOK_OPENAI_COMPATIBLE) {
                    OutlinedTextField(
                        value = state.baseUrl,
                        onValueChange = onBaseUrlChanged,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        label = { Text("Base URL") },
                        placeholder = { Text(LlmProviderConfig.EMULATOR_OLLAMA_BASE_URL) },
                        singleLine = true,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = onApplyEmulatorOllamaPreset,
                                label = {
                                    Text(
                                        text = "Emulator Ollama (10.0.2.2:11434)",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { onBaseUrlChanged(LlmProviderConfig.DEFAULT_OPENAI_BASE_URL) },
                                label = {
                                    Text(
                                        text = "Groq Cloud",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.modelName,
                    onValueChange = onModelNameChanged,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    label = { Text("Nama Model") },
                    singleLine = true,
                )

                val presets = if (state.mode == LlmMode.BYOK_GEMINI) {
                    listOf("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-pro")
                } else {
                    listOf("openai/gpt-oss-20b", "qwen2.5:7b", "llama-3.3-70b-versatile")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(presets) { preset ->
                        AssistChip(
                            onClick = { onModelNameChanged(preset) },
                            label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            Button(
                onClick = onTestConnection,
                enabled = state.connectionTestState !is ConnectionTestUiState.Testing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                if (state.connectionTestState is ConnectionTestUiState.Testing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Menguji Koneksi...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.WifiTethering,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Uji Koneksi", fontWeight = FontWeight.Bold)
                }
            }

            if (state.connectionTestState is ConnectionTestUiState.Completed) {
                ConnectionResultBanner(result = state.connectionTestState.result)
            }
        }
    }
}

@Composable
private fun HybridSegmentedToggle(
    isByokSelected: Boolean,
    onSelect: (useByok: Boolean) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Surface(
        color = colors.deepSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SegmentedOption(
                label = "Mode Siap Pakai",
                selected = !isByokSelected,
                onClick = { onSelect(false) },
                modifier = Modifier.weight(1f),
            )
            SegmentedOption(
                label = "Mode BYOK",
                selected = isByokSelected,
                onClick = { onSelect(true) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SegmentedOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.elevatedSurface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.accentCyan else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConnectionResultBanner(result: ConnectionTestResult) {
    val colors = DroidPilotTheme.colors
    val isSuccess = result is ConnectionTestResult.Success
    val bg = if (isSuccess) colors.successContainer else colors.dangerContainer
    val fg = if (isSuccess) colors.success else colors.danger
    val icon = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline
    val text = when (result) {
        is ConnectionTestResult.Success -> "${result.message} (${result.latencyMs} ms)"
        is ConnectionTestResult.Failure -> result.message
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ExecutionLimitsCard(
    maxSteps: Int,
    stepDelayMs: Long,
    onMaxStepsChanged: (Int) -> Unit,
    onStepDelayChanged: (Long) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.Tune,
                    tint = colors.accentIndigo,
                    containerColor = colors.accentIndigo.copy(alpha = 0.16f),
                )
                Text(
                    text = "Batas Eksekusi",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Maksimal Langkah per Tugas",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    color = colors.runningContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "$maxSteps langkah",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentCyan,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Slider(
                value = maxSteps.toFloat(),
                onValueChange = { onMaxStepsChanged(it.roundToInt()) },
                valueRange = AppSettings.MIN_MAX_STEPS.toFloat()..AppSettings.MAX_MAX_STEPS.toFloat(),
                steps = AppSettings.MAX_MAX_STEPS - AppSettings.MIN_MAX_STEPS - 1,
                colors = SliderDefaults.colors(
                    thumbColor = colors.accentCyan,
                    activeTrackColor = colors.accentCyan,
                    inactiveTrackColor = colors.cardBorder,
                ),
            )

            HorizontalDivider(color = colors.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Jeda Antar Langkah",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    color = colors.runningContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "$stepDelayMs ms",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.accentCyan,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Slider(
                value = stepDelayMs.toFloat(),
                onValueChange = {
                    val snapped = ((it / 100f).roundToInt() * 100L)
                    onStepDelayChanged(snapped)
                },
                valueRange = AppSettings.MIN_STEP_DELAY_MS.toFloat()..AppSettings.MAX_STEP_DELAY_MS.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = colors.accentCyan,
                    activeTrackColor = colors.accentCyan,
                    inactiveTrackColor = colors.cardBorder,
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppBlocklistCard(
    blockedPackages: List<String>,
    newPackageInput: String,
    onNewPackageInputChanged: (String) -> Unit,
    onAddPackage: () -> Unit,
    onRemovePackage: (String) -> Unit,
    onResetDefaults: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TintedIconBox(
                        icon = Icons.Rounded.Security,
                        tint = colors.warning,
                        containerColor = colors.warningContainer,
                    )
                    Text(
                        text = "App Blocklist (${blockedPackages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(onClick = onResetDefaults) {
                    Text("Reset Default", color = colors.accentCyan)
                }
            }

            Text(
                text = "Agen otomatis berhenti (BLOCKED_BY_SAFETY) jika layar aktif berasal dari paket berikut.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newPackageInput,
                    onValueChange = onNewPackageInputChanged,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.deepSurface,
                        unfocusedContainerColor = colors.deepSurface,
                        focusedBorderColor = colors.accentCyan,
                        unfocusedBorderColor = colors.cardBorder,
                    ),
                    label = { Text("Nama Paket Aplikasi") },
                    placeholder = { Text("com.example.bank") },
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = onAddPackage,
                    enabled = newPackageInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (newPackageInput.isNotBlank()) colors.accentCyan else colors.cardBorder,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tambah")
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                blockedPackages.forEach { pkg ->
                    Surface(
                        color = colors.deepSurface,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = pkg,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                onClick = { onRemovePackage(pkg) },
                                shape = CircleShape,
                                color = colors.elevatedSurface,
                                modifier = Modifier.size(20.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Hapus $pkg",
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MissionControlBridgeCard(
    enabled: Boolean,
    portInput: String,
    bridgeStatus: MissionControlBridgeStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onPortChanged: (String) -> Unit,
    onRegenerateToken: () -> Unit,
) {
    val context = LocalContext.current
    val colors = DroidPilotTheme.colors
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var copiedNotice by rememberSaveable { mutableStateOf<String?>(null) }

    val parsedPort = portInput.toIntOrNull()
    val isPortInvalid = portInput.isNotBlank() &&
        (parsedPort == null || parsedPort !in AppSettings.MIN_MISSION_CONTROL_PORT..AppSettings.MAX_MISSION_CONTROL_PORT)

    val effectivePort = if (bridgeStatus.isRunning) {
        bridgeStatus.port
    } else {
        parsedPort?.takeIf { it in AppSettings.MIN_MISSION_CONTROL_PORT..AppSettings.MAX_MISSION_CONTROL_PORT }
            ?: AppSettings.DEFAULT_MISSION_CONTROL_PORT
    }

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        borderColor = if (bridgeStatus.isRunning) colors.accentCyan.copy(alpha = 0.45f) else colors.cardBorder,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.Hub,
                    tint = colors.accentCyan,
                    containerColor = colors.runningContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mission Control Bridge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "WebSocket lokal 127.0.0.1 • ADB Forward",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = colors.accentCyan,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val statusLabel = if (bridgeStatus.isRunning) {
                    "ONLINE • ${bridgeStatus.bindHost}:${bridgeStatus.port}"
                } else {
                    "OFFLINE • Loopback Only"
                }
                Surface(
                    color = if (bridgeStatus.isRunning) colors.successContainer else colors.deepSurface,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (bridgeStatus.isRunning) colors.success.copy(alpha = 0.4f) else colors.cardBorder,
                    ),
                ) {
                    Text(
                        text = statusLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (bridgeStatus.isRunning) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (bridgeStatus.isRunning) {
                    Text(
                        text = "${bridgeStatus.connectedClients} klien terhubung",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            OutlinedTextField(
                value = portInput,
                onValueChange = onPortChanged,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.deepSurface,
                    unfocusedContainerColor = colors.deepSurface,
                    focusedBorderColor = colors.accentCyan,
                    unfocusedBorderColor = colors.cardBorder,
                ),
                label = { Text("Port WebSocket Lokal (default 8765)") },
                placeholder = { Text("8765") },
                isError = isPortInvalid,
                supportingText = if (isPortInvalid) {
                    { Text("Gunakan port antara 1024 hingga 65535.") }
                } else {
                    null
                },
                singleLine = true,
            )

            Surface(
                color = colors.deepSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Session Token (Wajib Auth)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentCyan,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { tokenVisible = !tokenVisible },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Tampilkan/sembunyikan token",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    copyTextToClipboard(context, "DroidPilot Token", bridgeStatus.sessionToken)
                                    copiedNotice = "Session token disalin."
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Salin token",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    onRegenerateToken()
                                    copiedNotice = "Token sesi baru dibuat; klien lama diputus."
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Putar ulang token",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    val displayToken = if (tokenVisible) {
                        bridgeStatus.sessionToken.ifBlank { "—" }
                    } else {
                        bridgeStatus.sessionToken.take(6).let { prefix ->
                            if (prefix.isEmpty()) "—" else "$prefix••••••••••••••••"
                        }
                    }
                    Text(
                        text = displayToken,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    HorizontalDivider(color = colors.cardBorder)

                    val adbCmd = "adb forward tcp:$effectivePort tcp:$effectivePort"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = adbCmd,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                copyTextToClipboard(context, "ADB Forward Command", adbCmd)
                                copiedNotice = "Perintah ADB forward disalin."
                            },
                        ) {
                            Text("Salin ADB", color = colors.accentCyan, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Text(
                text = "Keamanan: Bridge hanya mengikat loopback 127.0.0.1 (tidak dapat diakses via Wi-Fi) dan seluruh perintah remote tetap melewati SafetyGuard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            bridgeStatus.lastError?.let { err ->
                Text(
                    text = "Error bridge: $err",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.danger,
                )
            }

            copiedNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.success,
                )
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, value: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    }
}

@Composable
private fun EmulatorDevKitCard(
    useMockAiInDebug: Boolean,
    onUseMockAiChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val colors = DroidPilotTheme.colors
    var snapshotStatus by rememberSaveable { mutableStateOf<String?>(null) }

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        borderColor = colors.accentCyan.copy(alpha = 0.35f),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TintedIconBox(
                    icon = Icons.Rounded.BugReport,
                    tint = colors.accentCyan,
                    containerColor = colors.runningContainer,
                )
                Column {
                    Text(
                        text = "Emulator Dev Kit (DEBUG)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Alat uji offline anti-limit kuota & dump UI tree JSON",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MockAiProvider (0 Kuota API)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Aktifkan untuk menguji HUD, AR Guidance Overlay, Pop-up Interceptor, dan Action Verification tanpa memanggil API LLM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = useMockAiInDebug,
                    onCheckedChange = onUseMockAiChanged,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = colors.accentCyan,
                    ),
                )
            }

            HorizontalDivider(color = colors.cardBorder)

            OutlinedButton(
                onClick = {
                    val service = AgentAccessibilityService.getInstance()
                    if (service == null) {
                        snapshotStatus = "AccessibilityService belum aktif. Aktifkan di Android Settings terlebih dahulu."
                        return@OutlinedButton
                    }
                    val screen = service.captureScreen()
                    if (screen == null) {
                        snapshotStatus = "Gagal menangkap layar aktif."
                        return@OutlinedButton
                    }
                    UiSnapshotExporter.saveSnapshot(context, screen)
                        .onSuccess { file ->
                            snapshotStatus = "Tersimpan (${screen.nodes.size} node): ${file.absolutePath}"
                        }
                        .onFailure { err ->
                            snapshotStatus = "Gagal menyimpan snapshot: ${err.message}"
                        }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.45f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SaveAlt,
                    contentDescription = null,
                    tint = colors.accentCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Save UI Snapshot (JSON)",
                    color = colors.accentCyan,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            snapshotStatus?.let { msg ->
                Surface(
                    color = colors.deepSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
