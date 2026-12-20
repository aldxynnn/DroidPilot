package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialSegmentedControl
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium

@Composable
internal fun AiProviderSettingsSection(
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
    val strings = DroidPilotTheme.strings
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.deepSurface,
        unfocusedContainerColor = colors.deepSurface,
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(strings.connectionSection)
        SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SpatialSegmentedControl(
                    options = listOf(false to strings.modeManaged, true to strings.modeCustomApi),
                    selected = state.mode.isByok,
                    onSelect = onToggleHybridMode,
                )

                if (!state.mode.isByok) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = strings.proxyUrlLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkSecondary,
                        )
                        OutlinedTextField(
                            value = state.proxyUrl,
                            onValueChange = onProxyUrlChanged,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            placeholder = { Text("https://droidpilot-proxy.<subdomain>.workers.dev") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = onResetProxyUrl) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Reset default URL",
                                        tint = colors.inkSecondary,
                                    )
                                }
                            },
                        )
                    }

                    val shortDeviceId = state.deviceId.take(8).ifBlank { "..." }
                    val quotaText = state.remainingDailyQuota?.let { " · $it${strings.leftTodaySuffix}" }.orEmpty()
                    Text(
                        text = "${strings.deviceIdPrefix}$shortDeviceId$quotaText",
                        style = MonoCaption,
                        color = colors.inkSecondary,
                    )
                } else {
                    SpatialSegmentedControl(
                        options = listOf(
                            LlmMode.BYOK_GEMINI to "Google Gemini",
                            LlmMode.BYOK_OPENAI_COMPATIBLE to "OpenAI-Compatible",
                        ),
                        selected = state.mode,
                        onSelect = onSelectByokProvider,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = when {
                                state.mode == LlmMode.BYOK_GEMINI -> "Gemini API Key"
                                LlmProviderConfig.isLocalEmulatorEndpoint(state.baseUrl) ->
                                    "API Key (optional for local host)"
                                else -> "Provider API Key"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkSecondary,
                        )
                        OutlinedTextField(
                            value = state.apiKey,
                            onValueChange = onApiKeyChanged,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            placeholder = { Text("Paste API key") },
                            supportingText = {
                                Text(
                                    text = "Encrypted via Android Keystore (AES-256-GCM)",
                                    style = MonoCaption,
                                    color = colors.inkTertiary,
                                )
                            },
                            singleLine = true,
                            visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = onToggleApiKeyVisibility) {
                                    Icon(
                                        imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle API key visibility",
                                        tint = colors.inkSecondary,
                                    )
                                }
                            },
                        )
                    }

                    if (state.mode == LlmMode.BYOK_OPENAI_COMPATIBLE) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Base URL",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.inkSecondary,
                            )
                            OutlinedTextField(
                                value = state.baseUrl,
                                onValueChange = onBaseUrlChanged,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                placeholder = { Text(LlmProviderConfig.EMULATOR_OLLAMA_BASE_URL) },
                                singleLine = true,
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                PresetGlassChip("Emulator Ollama", onApplyEmulatorOllamaPreset)
                            }
                            item {
                                PresetGlassChip("Groq Cloud") {
                                    onBaseUrlChanged(LlmProviderConfig.DEFAULT_OPENAI_BASE_URL)
                                    if (state.modelName == LlmProviderConfig.EMULATOR_OLLAMA_MODEL) {
                                        onModelNameChanged(LlmProviderConfig.DEFAULT_OPENAI_MODEL)
                                    }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Model",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.inkSecondary,
                        )
                        OutlinedTextField(
                            value = state.modelName,
                            onValueChange = onModelNameChanged,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            singleLine = true,
                        )
                    }
                    val presets = if (state.mode == LlmMode.BYOK_GEMINI) {
                        listOf("gemini-3.8-flash", "gemini-3-flash-preview", "gemini-2.5-flash")
                    } else {
                        listOf("openai/gpt-oss-20b", "qwen2.5:7b", "llama-3.3-70b-versatile")
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(presets) { preset ->
                            PresetGlassChip(preset) { onModelNameChanged(preset) }
                        }
                    }
                }

                Surface(
                    onClick = onTestConnection,
                    enabled = state.connectionTestState !is ConnectionTestUiState.Testing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.accent,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (state.connectionTestState is ConnectionTestUiState.Testing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.onAccent,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = strings.testingConnection,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onAccent,
                            )
                        } else {
                            Text(
                                text = strings.testConnection,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onAccent,
                            )
                        }
                    }
                }

                if (state.connectionTestState is ConnectionTestUiState.Completed) {
                    ConnectionResultBanner(result = state.connectionTestState.result)
                }
            }
        }
    }
}

@Composable
private fun PresetGlassChip(
    label: String,
    onClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = colors.elevated,
        border = spatialSpecularBorder(),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = label,
            style = MonoLabelMedium,
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ConnectionResultBanner(result: ConnectionTestResult) {
    val colors = DroidPilotTheme.colors
    val isSuccess = result is ConnectionTestResult.Success
    val bg = if (isSuccess) colors.successSoft else colors.dangerSoft
    val fg = if (isSuccess) colors.success else colors.danger
    val icon = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline
    val text = when (result) {
        is ConnectionTestResult.Success -> "${result.message} (${result.latencyMs}ms)"
        is ConnectionTestResult.Failure -> result.message
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}
