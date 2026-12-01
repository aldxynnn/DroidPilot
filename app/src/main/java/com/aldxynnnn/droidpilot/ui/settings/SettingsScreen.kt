package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.ui.theme.StatusDanger
import com.aldxynnnn.droidpilot.ui.theme.StatusDangerContainer
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccess
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccessContainer
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                text = "Safety & Model Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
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
                onTestConnection = viewModel::testConnection,
            )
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
    onTestConnection: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Koneksi AI (Hybrid)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !state.mode.isByok,
                    onClick = { onToggleHybridMode(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) {
                    Text("Mode Siap Pakai")
                }
                SegmentedButton(
                    selected = state.mode.isByok,
                    onClick = { onToggleHybridMode(true) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) {
                    Text("Mode BYOK")
                }
            }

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
                    label = { Text("URL Cloudflare Worker Proxy") },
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
                val shortDeviceId = state.deviceId.take(8).ifBlank { "generating..." }
                val quotaInfo = state.remainingDailyQuota?.let { " • Sisa kuota: $it/hari" }.orEmpty()
                Text(
                    text = "X-Device-Id: $shortDeviceId...$quotaInfo",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    label = {
                        Text(
                            if (state.mode == LlmMode.BYOK_GEMINI) {
                                "Gemini API Key"
                            } else {
                                "Groq / OpenRouter API Key"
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
                        label = { Text("Base URL") },
                        placeholder = { Text(LlmProviderConfig.DEFAULT_OPENAI_BASE_URL) },
                        singleLine = true,
                    )
                }

                OutlinedTextField(
                    value = state.modelName,
                    onValueChange = onModelNameChanged,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model Name") },
                    singleLine = true,
                )

                val presets = if (state.mode == LlmMode.BYOK_GEMINI) {
                    listOf("gemini-2.5-flash", "gemini-2.5-pro")
                } else {
                    listOf("llama-3.3-70b-versatile", "openai/gpt-4o-mini")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(presets) { preset ->
                        AssistChip(
                            onClick = { onModelNameChanged(preset) },
                            label = { Text(preset) },
                        )
                    }
                }
            }

            Button(
                onClick = onTestConnection,
                enabled = state.connectionTestState !is ConnectionTestUiState.Testing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.connectionTestState is ConnectionTestUiState.Testing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Menguji Koneksi...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.WifiTethering,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test Connection")
                }
            }

            if (state.connectionTestState is ConnectionTestUiState.Completed) {
                ConnectionResultBanner(result = state.connectionTestState.result)
            }
        }
    }
}

@Composable
private fun ConnectionResultBanner(result: ConnectionTestResult) {
    val isSuccess = result is ConnectionTestResult.Success
    val bg = if (isSuccess) StatusSuccessContainer else StatusDangerContainer
    val fg = if (isSuccess) StatusSuccess else StatusDanger
    val icon = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline
    val text = when (result) {
        is ConnectionTestResult.Success -> "${result.message} (${result.latencyMs} ms)"
        is ConnectionTestResult.Failure -> result.message
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null)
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
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Batas Eksekusi",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = "Maksimal Langkah per Tugas: $maxSteps",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = maxSteps.toFloat(),
                onValueChange = { onMaxStepsChanged(it.roundToInt()) },
                valueRange = AppSettings.MIN_MAX_STEPS.toFloat()..AppSettings.MAX_MAX_STEPS.toFloat(),
                steps = AppSettings.MAX_MAX_STEPS - AppSettings.MIN_MAX_STEPS - 1,
            )

            HorizontalDivider()

            Text(
                text = "Jeda Antar Langkah: $stepDelayMs ms",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = stepDelayMs.toFloat(),
                onValueChange = {
                    val snapped = ((it / 100f).roundToInt() * 100L)
                    onStepDelayChanged(snapped)
                },
                valueRange = AppSettings.MIN_STEP_DELAY_MS.toFloat()..AppSettings.MAX_STEP_DELAY_MS.toFloat(),
            )
        }
    }
}

@Composable
private fun AppBlocklistCard(
    blockedPackages: List<String>,
    newPackageInput: String,
    onNewPackageInputChanged: (String) -> Unit,
    onAddPackage: () -> Unit,
    onRemovePackage: (String) -> Unit,
    onResetDefaults: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "App Blocklist (${blockedPackages.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                TextButton(onClick = onResetDefaults) {
                    Text("Reset Default")
                }
            }

            Text(
                text = "Agen akan otomatis berhenti (BLOCKED_BY_SAFETY) jika layar aktif berasal dari paket berikut.",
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
                    label = { Text("Package name") },
                    placeholder = { Text("com.example.bank") },
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = onAddPackage,
                    enabled = newPackageInput.isNotBlank(),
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

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                blockedPackages.forEach { pkg ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = pkg,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onRemovePackage(pkg) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Hapus $pkg",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
