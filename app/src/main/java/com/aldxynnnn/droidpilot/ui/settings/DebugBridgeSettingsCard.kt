package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.bridge.MissionControlBridgeStatus
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.copyTextToClipboard

@Composable
internal fun DebugBridgeCard(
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
                        text = "Debug Bridge (Read-Only)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Loopback 127.0.0.1 • ADB Forward",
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
                            text = "Token Sesi 192-bit (Wajib Auth)",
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
                                    contentDescription = "Tampilkan atau sembunyikan token",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    context.copyTextToClipboard("DroidPilot Token", bridgeStatus.sessionToken)
                                    copiedNotice = "Session token disalin."
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin token", modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    onRegenerateToken()
                                    copiedNotice = "Token sesi baru dibuat; klien lama diputus."
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Putar ulang token", modifier = Modifier.size(16.dp))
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
                                context.copyTextToClipboard("ADB Forward Command", adbCmd)
                                copiedNotice = "Perintah ADB forward disalin."
                            },
                        ) {
                            Text("Salin ADB", color = colors.accentCyan, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            Text(
                text = "Read-only: hanya mengalirkan telemetri langkah, snapshot UI tree terkompresi, dan status Safety Gate melalui loopback 127.0.0.1.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            bridgeStatus.lastError?.let { err ->
                Text("Error bridge: $err", style = MaterialTheme.typography.labelSmall, color = colors.danger)
            }
            copiedNotice?.let { notice ->
                Text(notice, style = MaterialTheme.typography.labelSmall, color = colors.success)
            }
        }
    }
}
