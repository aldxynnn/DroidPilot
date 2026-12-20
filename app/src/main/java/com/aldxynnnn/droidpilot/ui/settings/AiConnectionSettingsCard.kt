package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

@Composable
internal fun AiModeCard(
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
                    text = "Menggunakan Managed Proxy tanpa API key di APK. Rate limit harian dihitung per perangkat.",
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
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset URL default")
                        }
                    },
                )
                val shortDeviceId = state.deviceId.take(8).ifBlank { "menyiapkan..." }
                val quotaInfo = state.remainingDailyQuota?.let { " • Sisa kuota: $it/hari" }.orEmpty()
                Surface(color = colors.deepSurface, shape = RoundedCornerShape(10.dp)) {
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
                    visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = onToggleApiKeyVisibility) {
                            Icon(
                                imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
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
                                label = { Text("Emulator Ollama (10.0.2.2:11434)", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { onBaseUrlChanged(LlmProviderConfig.DEFAULT_OPENAI_BASE_URL) },
                                label = { Text("Groq Cloud", style = MaterialTheme.typography.labelSmall) },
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
                    listOf("gemini-2.5-flash", "gemini-2.5-pro")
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
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accentCyan, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) {
                if (state.connectionTestState is ConnectionTestUiState.Testing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Menguji Koneksi...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.WifiTethering, contentDescription = null, modifier = Modifier.size(18.dp))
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
        Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SegmentedOption("Mode Siap Pakai", !isByokSelected, { onSelect(false) }, Modifier.weight(1f))
            SegmentedOption("Mode BYOK", isByokSelected, { onSelect(true) }, Modifier.weight(1f))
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
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
    }
}
