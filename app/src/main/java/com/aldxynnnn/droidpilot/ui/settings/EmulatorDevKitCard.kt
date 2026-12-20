package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.UiSnapshotExporter

@Composable
internal fun EmulatorDevKitCard(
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
                        text = "Uji offline tanpa kuota API & ekspor snapshot UI JSON",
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
                        text = "Uji HUD, Pop-up Interceptor, Skill Replay, dan Action Verification tanpa memanggil API LLM.",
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
                Icon(Icons.Rounded.SaveAlt, contentDescription = null, tint = colors.accentCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save UI Snapshot (JSON)", color = colors.accentCyan, fontWeight = FontWeight.SemiBold)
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
