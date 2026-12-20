package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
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
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SurfaceGroup
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SafetyGuardrailsSettingsSection(
    maxSteps: Int,
    stepDelayMs: Long,
    blockedPackages: List<String>,
    newPackageInput: String,
    onMaxStepsChanged: (Int) -> Unit,
    onStepDelayChanged: (Long) -> Unit,
    onNewPackageInputChanged: (String) -> Unit,
    onAddPackage: () -> Unit,
    onRemovePackage: (String) -> Unit,
    onResetDefaults: () -> Unit,
) {
    val colors = DroidPilotTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Safety & Guardrails")
        SurfaceGroup(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Max steps per task", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "$maxSteps steps",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = maxSteps.toFloat(),
                    onValueChange = { onMaxStepsChanged(it.roundToInt()) },
                    valueRange = AppSettings.MIN_MAX_STEPS.toFloat()..AppSettings.MAX_MAX_STEPS.toFloat(),
                    steps = AppSettings.MAX_MAX_STEPS - AppSettings.MIN_MAX_STEPS - 1,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.hairline,
                    ),
                )

                HorizontalDivider(color = colors.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Delay between steps", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${stepDelayMs}ms",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = stepDelayMs.toFloat(),
                    onValueChange = {
                        val snapped = ((it / 100f).roundToInt() * 100L)
                        onStepDelayChanged(snapped)
                    },
                    valueRange = AppSettings.MIN_STEP_DELAY_MS.toFloat()..AppSettings.MAX_STEP_DELAY_MS.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.hairline,
                    ),
                )

                HorizontalDivider(color = colors.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App blocklist (${blockedPackages.size})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Agent halts automatically on blocked apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onResetDefaults) {
                        Text("Reset", color = colors.accent)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newPackageInput,
                        onValueChange = onNewPackageInputChanged,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.deepSurface,
                            unfocusedContainerColor = colors.deepSurface,
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.hairline,
                        ),
                        placeholder = { Text("com.example.bank") },
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = onAddPackage,
                        enabled = newPackageInput.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (newPackageInput.isNotBlank()) colors.accent else colors.hairline,
                        ),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add package", modifier = Modifier.size(18.dp))
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    blockedPackages.forEach { pkg ->
                        Surface(
                            color = colors.elevated,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, colors.hairline),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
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
                                    color = colors.surface,
                                    modifier = Modifier.size(18.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove $pkg",
                                            modifier = Modifier.size(11.dp),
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
}
