package com.aldxynnnn.droidpilot.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.formatSkillDisplayTitle
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.JetBrainsMonoFamily
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SkillDetailBottomSheet(
    skillWithSteps: SkillWithSteps,
    isAgentBusy: Boolean,
    onRunClick: () -> Unit,
    onSaveEdit: (name: String, description: String) -> Unit,
    onExportClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val skill = skillWithSteps.skill
    val steps = skillWithSteps.orderedSteps

    var isEditing by remember(skill.id) { mutableStateOf(false) }
    var editName by remember(skill.id) { mutableStateOf(skill.name) }
    var editDesc by remember(skill.id) { mutableStateOf(skill.description) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.deepSurface,
        unfocusedContainerColor = colors.deepSurface,
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.hairline,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceOpaque,
        contentColor = colors.inkPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isEditing) {
                Text(strings.editSkillTitle, style = MaterialTheme.typography.titleLarge, color = colors.inkPrimary)
                OutlinedTextField(
                    value = editName,
                    onValueChange = { editName = it },
                    label = { Text(strings.skillNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                )
                OutlinedTextField(
                    value = editDesc,
                    onValueChange = { editDesc = it },
                    label = { Text(strings.descriptionLabel) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            editName = skill.name
                            editDesc = skill.description
                            isEditing = false
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        border = spatialSpecularBorder(),
                    ) { Text(strings.cancel, color = colors.inkPrimary) }
                    Button(
                        onClick = {
                            onSaveEdit(editName, editDesc)
                            isEditing = false
                        },
                        enabled = editName.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) { Text(strings.save) }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = formatSkillDisplayTitle(skill.name),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = skill.targetPackage.ifBlank { "Multi-app" },
                            style = MonoCaption,
                            color = colors.inkSecondary,
                        )
                    }
                    IconButton(onClick = { isEditing = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit skill",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                if (skill.description.isNotBlank()) {
                    Text(
                        text = skill.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                    )
                }

                SpatialGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = colors.deepSurface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MetricColumn(strings.metricSuccess, skill.successRatePercent?.let { "$it%" } ?: strings.metricNew)
                        MetricColumn(strings.metricSteps, "${steps.size}")
                        MetricColumn(strings.metricFast, "${skill.totalZeroTokenSteps}")
                        MetricColumn(strings.metricHealed, "${skill.totalHealedSteps}")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            onDismiss()
                            onRunClick()
                        },
                        enabled = !isAgentBusy,
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.run)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onExportClick()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        border = spatialSpecularBorder(),
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.inkPrimary)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.exportLabel, color = colors.inkPrimary)
                    }
                }

                TextButton(
                    onClick = {
                        onDismiss()
                        onDeleteClick()
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = colors.danger,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(strings.deleteSkill, color = colors.danger)
                }
            }
        }
    }
}

@Composable
private fun MetricColumn(label: String, value: String) {
    val colors = DroidPilotTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MonoCaption, color = colors.inkTertiary)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = colors.inkPrimary,
        )
    }
}
