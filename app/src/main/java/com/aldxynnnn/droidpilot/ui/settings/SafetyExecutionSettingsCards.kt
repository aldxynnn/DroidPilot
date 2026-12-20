package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlin.math.roundToInt

@Composable
internal fun ExecutionLimitsCard(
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
                    tint = colors.accentSecondary,
                    containerColor = colors.accentSecondary.copy(alpha = 0.16f),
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
                Text("Maksimal Langkah per Tugas", style = MaterialTheme.typography.bodyMedium)
                Surface(color = colors.runningContainer, shape = RoundedCornerShape(8.dp)) {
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
                Text("Jeda Antar Langkah", style = MaterialTheme.typography.bodyMedium)
                Surface(color = colors.runningContainer, shape = RoundedCornerShape(8.dp)) {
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
internal fun AppBlocklistCard(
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
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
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
