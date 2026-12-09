package com.aldxynnnn.droidpilot.ui.skills

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.accessibility.skills.PendingRecordedSkill
import com.aldxynnnn.droidpilot.core.accessibility.skills.RecordedSkillStep
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.PermissionChecker

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillsScreen(
    viewModel: SkillsViewModel,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = DroidPilotTheme.colors

    var skillAwaitingParams by remember { mutableStateOf<SkillWithSteps?>(null) }
    var exportedSkillDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    val isAgentBusy = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.GUIDING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION ||
        state.recordingState.isRecording

    fun launchSkillReplay(skillWithSteps: SkillWithSteps, params: Map<String, String>) {
        val freshPerms = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        when {
            !freshPerms.accessibilityEnabled -> {
                onShowMessage("Aktifkan izin AccessibilityService terlebih dahulu.")
            }
            !freshPerms.overlayGranted -> {
                onShowMessage("Aktifkan izin Display Over Other Apps (Overlay) terlebih dahulu.")
            }
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                AgentForegroundService.startSkillReplay(
                    context = context,
                    skillId = skillWithSteps.skill.id,
                    parameters = params,
                ).onSuccess {
                    minimizeAppToBackground(context)
                }.onFailure { err ->
                    onShowMessage("Gagal memulai replay skill: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    // Dialog input parameter {{var}} sebelum menjalankan skill berparameter
    skillAwaitingParams?.let { targetSkill ->
        SkillParameterInputDialog(
            skillWithSteps = targetSkill,
            onDismiss = { skillAwaitingParams = null },
            onRun = { paramValues ->
                skillAwaitingParams = null
                launchSkillReplay(targetSkill, paramValues)
            },
        )
    }

    // Dialog Simpan Rekaman Teach-by-Showing + editor Auto-Parameterization
    state.pendingDraft?.let { draft ->
        SaveRecordedSkillDialog(
            draft = draft,
            onDismiss = { viewModel.discardRecordedDraft() },
            onSave = { name, description, editedSteps ->
                viewModel.saveRecordedDraft(
                    name = name,
                    description = description,
                    targetPackage = draft.targetPackage,
                    steps = editedSteps,
                    onSaved = { savedName ->
                        onShowMessage("Skill '$savedName' disimpan & siap diputar 0-Token.")
                    },
                )
            },
        )
    }

    // Dialog Export JSON
    exportedSkillDialog?.let { (skillName, jsonText) ->
        ExportSkillJsonDialog(
            skillName = skillName,
            jsonText = jsonText,
            onCopy = {
                copyToClipboard(context, "DroidPilot Skill: $skillName", jsonText)
                onShowMessage("JSON Skill '$skillName' disalin ke clipboard.")
            },
            onShare = {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, "DroidPilot Skill: $skillName")
                    putExtra(Intent.EXTRA_TEXT, jsonText)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, "Bagikan Skill JSON"))
                }
            },
            onDismiss = { exportedSkillDialog = null },
        )
    }

    // Dialog Import JSON
    if (showImportDialog) {
        ImportSkillJsonDialog(
            onReadClipboard = { readFromClipboard(context) },
            onImport = { rawJson, onError ->
                viewModel.importSkillJson(rawJson) { result ->
                    result.onSuccess { importedName ->
                        showImportDialog = false
                        onShowMessage("Skill '$importedName' berhasil diimpor.")
                    }.onFailure { err ->
                        onError(err.message ?: "Format Skill JSON tidak valid.")
                    }
                }
            },
            onDismiss = { showImportDialog = false },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(colors.accentCyan, colors.accentIndigo),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Semantic Skills",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Teach-by-Showing • Fast-Replay 0-Token • AI Self-Healing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Baris aksi utama: Rekam Skill Baru & Import JSON
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val recordBrush = if (!isAgentBusy) {
                        Brush.horizontalGradient(listOf(colors.accentCyan, colors.accentIndigo))
                    } else {
                        Brush.horizontalGradient(listOf(colors.elevatedSurface, colors.elevatedSurface))
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.35f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(recordBrush)
                            .clickable(enabled = !isAgentBusy) {
                                val freshPerms = PermissionChecker.readState(context)
                                viewModel.refreshPermissions()
                                when {
                                    !freshPerms.accessibilityEnabled -> {
                                        onShowMessage("Aktifkan izin AccessibilityService untuk merekam Skill.")
                                    }
                                    !freshPerms.overlayGranted -> {
                                        onShowMessage("Aktifkan izin Overlay agar Dynamic Pill REC tampil.")
                                    }
                                    else -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        AgentForegroundService.startSkillRecording(context)
                                            .onSuccess { minimizeAppToBackground(context) }
                                            .onFailure { err ->
                                                onShowMessage("Gagal memulai rekaman skill: ${err.message ?: err.javaClass.simpleName}")
                                            }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FiberManualRecord,
                                contentDescription = null,
                                tint = if (isAgentBusy) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Rekam Skill Baru",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isAgentBusy) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            tint = colors.accentCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Import JSON",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (state.skills.isEmpty()) {
            item {
                DroidPilotCard(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TintedIconBox(
                            icon = Icons.Rounded.AutoFixHigh,
                            tint = colors.accentCyan,
                            containerColor = colors.accentCyan.copy(alpha = 0.14f),
                            boxSize = 48.dp,
                            iconSize = 24.dp,
                        )
                        Text(
                            text = "Belum ada Semantic Skill",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Tekan 'Rekam Skill Baru' untuk mendemonstrasikan tugas sekali saja, lalu putar ulang kapan saja dengan 0 token AI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(state.skills, key = { it.skill.id }) { skillWithSteps ->
                SkillLibraryCard(
                    skillWithSteps = skillWithSteps,
                    isAgentBusy = isAgentBusy,
                    onRunClick = {
                        val params = skillWithSteps.parameterKeys
                        if (params.isNotEmpty()) {
                            skillAwaitingParams = skillWithSteps
                        } else {
                            launchSkillReplay(skillWithSteps, emptyMap())
                        }
                    },
                    onExportClick = {
                        val json = viewModel.exportSkillJson(skillWithSteps)
                        copyToClipboard(context, "DroidPilot Skill: ${skillWithSteps.skill.name}", json)
                        exportedSkillDialog = skillWithSteps.skill.name to json
                    },
                    onDeleteClick = {
                        viewModel.deleteSkill(skillWithSteps.skill.id)
                        onShowMessage("Skill '${skillWithSteps.skill.name}' dihapus.")
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkillLibraryCard(
    skillWithSteps: SkillWithSteps,
    isAgentBusy: Boolean,
    onRunClick: () -> Unit,
    onExportClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val skill = skillWithSteps.skill
    val steps = skillWithSteps.orderedSteps
    val parameterKeys = skillWithSteps.parameterKeys
    val friendlyApp = skill.targetPackage
        .substringAfterLast('.')
        .replaceFirstChar { it.uppercase() }
        .ifBlank { "Multi-App" }

    val successRateText = skill.successRatePercent?.let { "$it% (${skill.successCount}/${skill.runCount})" }
        ?: "Siap diuji"

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TintedIconBox(
                        icon = if (parameterKeys.isNotEmpty()) Icons.Rounded.Tune else Icons.Rounded.Bolt,
                        tint = colors.accentCyan,
                        containerColor = colors.accentCyan.copy(alpha = 0.14f),
                        boxSize = 40.dp,
                        iconSize = 20.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = skill.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$friendlyApp • ${skill.targetPackage.ifBlank { "auto" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus Skill",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (skill.description.isNotBlank()) {
                Text(
                    text = skill.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Badges: 0-Token, jumlah langkah, dan parameter dinamis {{var}}
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    label = "0-Token",
                    containerColor = colors.successContainer,
                    contentColor = colors.success,
                    icon = Icons.Rounded.Bolt,
                )
                StatusPill(
                    label = "${steps.size} langkah",
                    containerColor = colors.elevatedSurface,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                parameterKeys.forEach { key ->
                    StatusPill(
                        label = SkillParameterUtils.formatPlaceholder(key),
                        containerColor = colors.accentCyan.copy(alpha = 0.14f),
                        contentColor = colors.accentCyan,
                    )
                }
            }

            // Statistik: Success Rate & Self-Healed
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.deepSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MetricItem(
                        label = "Success Rate",
                        value = successRateText,
                        valueColor = if (skill.successRatePercent != null) colors.success else MaterialTheme.colorScheme.onSurface,
                    )
                    MetricItem(
                        label = "0-Token Steps",
                        value = "${skill.totalZeroTokenSteps}",
                        valueColor = colors.accentCyan,
                    )
                    MetricItem(
                        label = "Self-Healed",
                        value = "${skill.totalHealedSteps}",
                        valueColor = if (skill.totalHealedSteps > 0) colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Tombol Jalankan & Export JSON
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRunClick,
                    enabled = !isAgentBusy,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentCyan,
                        contentColor = Color(0xFF042F49),
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (parameterKeys.isNotEmpty()) "Jalankan…" else "Jalankan",
                        fontWeight = FontWeight.Bold,
                    )
                }

                OutlinedButton(
                    onClick = onExportClick,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.cardBorder),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Export JSON",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricItem(
    label: String,
    value: String,
    valueColor: Color,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = valueColor,
        )
    }
}

@Composable
private fun SkillParameterInputDialog(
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
        title = {
            Text(
                text = "Isi Parameter Skill",
                fontWeight = FontWeight.Bold,
            )
        },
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
                Text("Jalankan 0-Token")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

@Composable
private fun SaveRecordedSkillDialog(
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
        title = {
            Text(
                text = "Simpan Semantic Skill",
                fontWeight = FontWeight.Bold,
            )
        },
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
                                    Text(
                                        text = "Jadikan variabel dinamis {{var}}",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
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
            TextButton(onClick = onDismiss) {
                Text("Buang")
            }
        },
    )
}

@Composable
private fun ExportSkillJsonDialog(
    skillName: String,
    jsonText: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Export Skill JSON",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "JSON untuk '$skillName' sudah disalin ke clipboard dan siap dibagikan:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.deepSurface,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                ) {
                    Text(
                        text = jsonText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onCopy) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Salin")
                }
                Button(onClick = onShare) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bagikan")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        },
    )
}

@Composable
private fun ImportSkillJsonDialog(
    onReadClipboard: () -> String?,
    onImport: (String, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var rawJson by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Import Skill JSON",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Tempel dokumen JSON DroidPilot Skill:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val clip = onReadClipboard()
                            if (!clip.isNullOrBlank()) {
                                rawJson = clip
                                errorMessage = null
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Tempel", style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = {
                        rawJson = it
                        errorMessage = null
                    },
                    minLines = 5,
                    maxLines = 9,
                    placeholder = { Text("{\"schemaVersion\":1, \"name\":\"...\", \"steps\":[...]}") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(),
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onImport(rawJson) { err -> errorMessage = err }
                },
                enabled = rawJson.trim().isNotEmpty(),
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

private fun readFromClipboard(context: Context): String? {
    return runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        clip.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()
}

private fun minimizeAppToBackground(context: Context) {
    val activity = context.findActivity()
    if (activity != null) {
        activity.moveTaskToBack(true)
    } else {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(homeIntent) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
