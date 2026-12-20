package com.aldxynnnn.droidpilot.ui.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.accessibility.skills.PendingRecordedSkill
import com.aldxynnnn.droidpilot.core.accessibility.skills.RecordedSkillStep
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import com.aldxynnnn.droidpilot.ui.components.formatSkillDisplayTitle
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium

@Composable
internal fun SkillParameterInputDialog(
    skillWithSteps: SkillWithSteps,
    onDismiss: () -> Unit,
    onRun: (Map<String, String>) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val paramKeys = remember(skillWithSteps) { skillWithSteps.parameterKeys }
    val values = remember(skillWithSteps) {
        mutableStateMapOf<String, String>().apply {
            paramKeys.forEach { key -> put(key, "") }
        }
    }
    val allFilled = paramKeys.all { key -> !values[key].isNullOrBlank() }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.deepSurface,
        unfocusedContainerColor = colors.deepSurface,
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.hairline,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceOpaque,
        titleContentColor = colors.inkPrimary,
        textContentColor = colors.inkPrimary,
        title = { Text(strings.skillParamsTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = strings.skillParamsPrompt(formatSkillDisplayTitle(skillWithSteps.skill.name)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
                paramKeys.forEach { key ->
                    OutlinedTextField(
                        value = values[key].orEmpty(),
                        onValueChange = { values[key] = it },
                        label = { Text(key) },
                        placeholder = {
                            Text(
                                when (key.lowercase()) {
                                    "query" -> "e.g., Battery, Wi-Fi, Bluetooth"
                                    "recipient", "penerima" -> "Contact name or address"
                                    "message", "pesan" -> "Message text"
                                    else -> "Value for $key"
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onRun(values.mapValues { it.value.trim() }) },
                enabled = allFilled,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text(strings.runSkillButton)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel, color = colors.inkSecondary) }
        },
    )
}

@Composable
internal fun SaveRecordedSkillDialog(
    draft: PendingRecordedSkill,
    onDismiss: () -> Unit,
    onSave: (String, String, List<RecordedSkillStep>) -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    var name by remember(draft) { mutableStateOf(draft.suggestedName) }
    var description by remember(draft) { mutableStateOf(draft.suggestedDescription) }
    var editableSteps by remember(draft) { mutableStateOf(draft.steps) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.deepSurface,
        unfocusedContainerColor = colors.deepSurface,
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.hairline,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceOpaque,
        titleContentColor = colors.inkPrimary,
        textContentColor = colors.inkPrimary,
        title = { Text(strings.saveRecordedSkillTitle, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.skillNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(strings.shortDescriptionLabel) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                )

                HorizontalDivider(color = colors.hairline)
                Text(
                    text = strings.recordedStepsHeader(editableSteps.size),
                    style = MonoLabelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                )

                editableSteps.forEachIndexed { idx, step ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.deepSurface,
                        border = spatialSpecularBorder(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${idx + 1}. ${step.summaryLabel()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.inkPrimary,
                            )
                            if (step.actionType == AgentActionType.TYPE) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Checkbox(
                                        checked = step.isParameterized,
                                        onCheckedChange = { checked ->
                                            editableSteps = editableSteps.toMutableList().also { list ->
                                                val key = step.parameterKey ?: "input"
                                                list[idx] = step.copy(
                                                    isParameterized = checked,
                                                    parameterKey = if (checked) key else null,
                                                    inputText = if (checked) {
                                                        SkillParameterUtils.formatPlaceholder(key)
                                                    } else {
                                                        step.rawInputText ?: step.inputText
                                                    },
                                                )
                                            }
                                        },
                                    )
                                    Text("Use dynamic input variable", style = MaterialTheme.typography.labelSmall, color = colors.inkSecondary)
                                }
                                if (step.isParameterized) {
                                    OutlinedTextField(
                                        value = step.parameterKey.orEmpty(),
                                        onValueChange = { newKey ->
                                            editableSteps = editableSteps.toMutableList().also { list ->
                                                list[idx] = step.copy(
                                                    parameterKey = newKey,
                                                    inputText = SkillParameterUtils.formatPlaceholder(newKey),
                                                )
                                            }
                                        },
                                        label = { Text("Parameter name (e.g., query, message)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = fieldColors,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, description, editableSteps) },
                enabled = name.trim().isNotEmpty() && editableSteps.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text(strings.saveSkillButton)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.discardButton, color = colors.inkSecondary) }
        },
    )
}
