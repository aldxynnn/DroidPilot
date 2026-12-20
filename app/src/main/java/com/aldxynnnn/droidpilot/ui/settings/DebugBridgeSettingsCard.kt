package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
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
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.components.SurfaceGroup
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.copyTextToClipboard

@Composable
internal fun DebugBridgeSettingsSection(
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Debug Bridge")
        SurfaceGroup(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Loopback WebSocket (Read-Only)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Binds to 127.0.0.1 for ADB-forwarded Web Inspector",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                        ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        label = if (bridgeStatus.isRunning) {
                            "Online · ${bridgeStatus.bindHost}:${bridgeStatus.port}"
                        } else {
                            "Offline"
                        },
                        containerColor = if (bridgeStatus.isRunning) colors.successSoft else colors.elevated,
                        contentColor = if (bridgeStatus.isRunning) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        dotColor = if (bridgeStatus.isRunning) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bridgeStatus.isRunning) {
                        Text(
                            text = "${bridgeStatus.connectedClients} ${if (bridgeStatus.connectedClients == 1) "client" else "clients"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                        )
                    }
                }

                OutlinedTextField(
                    value = portInput,
                    onValueChange = onPortChanged,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.deepSurface,
                        unfocusedContainerColor = colors.deepSurface,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.hairline,
                    ),
                    label = { Text("Local port (default 8765)") },
                    placeholder = { Text("8765") },
                    isError = isPortInvalid,
                    supportingText = if (isPortInvalid) {
                        { Text("Use a port between 1024 and 65535.") }
                    } else {
                        null
                    },
                    singleLine = true,
                )

                Surface(
                    color = colors.deepSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.hairline),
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
                                text = "192-bit session token",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(
                                    onClick = { tokenVisible = !tokenVisible },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle token visibility",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        context.copyTextToClipboard("DroidPilot Token", bridgeStatus.sessionToken)
                                        copiedNotice = "Session token copied."
                                    },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy token", modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        onRegenerateToken()
                                        copiedNotice = "Rotated session token."
                                    },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Rotate token", modifier = Modifier.size(16.dp))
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

                        HorizontalDivider(color = colors.hairline)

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
                                    copiedNotice = "ADB forward command copied."
                                },
                            ) {
                                Text("Copy", color = colors.accent, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                bridgeStatus.lastError?.let { err ->
                    Text("Bridge error: $err", style = MaterialTheme.typography.labelSmall, color = colors.danger)
                }
                copiedNotice?.let { notice ->
                    Text(notice, style = MaterialTheme.typography.labelSmall, color = colors.success)
                }
            }
        }
    }
}
