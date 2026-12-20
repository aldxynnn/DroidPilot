package com.aldxynnnn.droidpilot.ui.skills

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

@Composable
internal fun SkillParameterInputDialog(
    skillWithSteps: SkillWithSteps,
    onDismiss: () -> Unit,
    onRun: (Map<String, String>) -> Unit,
) {
    val paramKeys = remember(skillWithSteps) { skillWithSteps.parameterKeys }
    val values = remember(skillWithSteps) {
        mutableStateMapOf<String, String>().apply {
            paramKeys.forEach { key -> put(key, "") }
        }
    }
    val allFilled = paramKeys.all { key -> !values[key].isNullOrBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Isi Parameter Skill", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Skill '${skillWithSteps.skill.name}' menggunakan variabel dinamis. Masukkan nilai untuk dijalankan:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                paramKeys.forEach { key ->
                    OutlinedTextField(
                        value = values[key].orEmpty(),
                        onValueChange = { values[key] = it },
                        label = { Text(SkillParameterUtils.formatPlaceholder(key)) },
                        placeholder = {
                            Text(
                                when (key.lowercase()) {
                                    "query" -> "Contoh: Battery, Wi-Fi, Bluetooth"
                                    "penerima" -> "Nama kontak / tujuan"
                                    "pesan" -> "Isi pesan yang ingin dikirim"
                                    else -> "Masukkan nilai $key"
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onRun(values.mapValues { it.value.trim() }) },
                enabled = allFilled,
            ) {
                Text("Jalankan Skill")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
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
    var name by remember(draft) { mutableStateOf(draft.suggestedName) }
    var description by remember(draft) { mutableStateOf(draft.suggestedDescription) }
    var editableSteps by remember(draft) { mutableStateOf(draft.steps) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simpan Semantic Skill", fontWeight = FontWeight.Bold) },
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
                    label = { Text("Nama Skill") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Deskripsi singkat") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )

                HorizontalDivider(color = colors.cardBorder)
                Text(
                    text = "Langkah Terekam (${editableSteps.size}) & Auto-Parameterization",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.accentCyan,
                )

                editableSteps.forEachIndexed { idx, step ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.deepSurface,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${idx + 1}. ${step.summaryLabel()}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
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
                                    Text("Jadikan variabel dinamis {{var}}", style = MaterialTheme.typography.labelSmall)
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
                                        label = { Text("Nama parameter (mis. query, penerima, pesan)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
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
            ) {
                Text("Simpan Skill")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Buang") }
        },
    )
}
