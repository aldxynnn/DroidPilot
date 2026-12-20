package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialSlider
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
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
    val strings = DroidPilotTheme.strings

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(strings.executionLimitsSection)
            SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.maxStepsLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = strings.stepsCount(maxSteps),
                            style = MonoLabelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    SpatialSlider(
                        value = maxSteps.toFloat(),
                        onValueChange = { onMaxStepsChanged(it.roundToInt()) },
                        valueRange = AppSettings.MIN_MAX_STEPS.toFloat()..AppSettings.MAX_MAX_STEPS.toFloat(),
                        stepSize = 1f,
                    )

                    HorizontalDivider(color = colors.hairline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.stepDelayLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = "${stepDelayMs}ms",
                            style = MonoLabelMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    SpatialSlider(
                        value = stepDelayMs.toFloat(),
                        onValueChange = {
                            val snapped = ((it / 100f).roundToInt() * 100L)
                            onStepDelayChanged(snapped)
                        },
                        valueRange = AppSettings.MIN_STEP_DELAY_MS.toFloat()..AppSettings.MAX_STEP_DELAY_MS.toFloat(),
                        stepSize = 100f,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(strings.blockedAppsSection(blockedPackages.size))
            SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.blockedAppsHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onResetDefaults) {
                            Text(strings.reset, color = colors.accent, fontWeight = FontWeight.Medium)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = newPackageInput,
                            onValueChange = onNewPackageInputChanged,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.deepSurface,
                                unfocusedContainerColor = colors.deepSurface,
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = colors.hairline,
                                focusedTextColor = colors.inkPrimary,
                                unfocusedTextColor = colors.inkPrimary,
                            ),
                            placeholder = { Text("com.example.bank") },
                            singleLine = true,
                        )
                        // Pixel-aligned height matching OutlinedTextField
                        val canAdd = newPackageInput.isNotBlank()
                        Surface(
                            onClick = onAddPackage,
                            enabled = canAdd,
                            modifier = Modifier
                                .height(54.dp)
                                .size(width = 54.dp, height = 54.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = if (canAdd) colors.accentSoft else colors.deepSurface,
                            border = spatialSpecularBorder(if (canAdd) colors.accent else null),
                            tonalElevation = 0.dp,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add package",
                                    tint = if (canAdd) colors.accent else colors.inkTertiary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        blockedPackages.forEach { pkg ->
                            val isDefaultLocked = pkg.trim().lowercase() in DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
                            Surface(
                                color = colors.deepSurface,
                                shape = CircleShape,
                                border = spatialSpecularBorder(),
                                tonalElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = 11.dp,
                                        end = if (isDefaultLocked) 10.dp else 6.dp,
                                        top = 6.dp,
                                        bottom = 6.dp,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = pkg,
                                        style = MonoCaption,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isDefaultLocked) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = "Protected system blocklist",
                                            modifier = Modifier.size(12.dp),
                                            tint = colors.inkTertiary,
                                        )
                                    } else {
                                        Surface(
                                            onClick = { onRemovePackage(pkg) },
                                            shape = CircleShape,
                                            color = colors.elevated,
                                            modifier = Modifier.size(18.dp),
                                            tonalElevation = 0.dp,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Remove $pkg",
                                                    modifier = Modifier.size(11.dp),
                                                    tint = colors.inkSecondary,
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
    }
}
