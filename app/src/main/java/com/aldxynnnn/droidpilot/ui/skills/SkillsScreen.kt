package com.aldxynnnn.droidpilot.ui.skills

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TintedIconBox
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.util.copyTextToClipboard
import com.aldxynnnn.droidpilot.util.minimizeAppToBackground
import com.aldxynnnn.droidpilot.util.readTextFromClipboard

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
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION ||
        state.recordingState.isRecording

    fun launchSkillReplay(skillWithSteps: SkillWithSteps, params: Map<String, String>) {
        val freshPerms = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        when {
            !freshPerms.accessibilityEnabled ->
                onShowMessage("Aktifkan izin AccessibilityService terlebih dahulu.")
            !freshPerms.overlayGranted ->
                onShowMessage("Aktifkan izin Display Over Other Apps (Overlay) terlebih dahulu.")
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                AgentForegroundService.startSkillReplay(
                    context = context,
                    skillId = skillWithSteps.skill.id,
                    parameters = params,
                ).onSuccess {
                    context.minimizeAppToBackground()
                }.onFailure { err ->
                    onShowMessage("Gagal memulai replay skill: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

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
                        onShowMessage("Skill '$savedName' disimpan dan siap diputar ulang secara deterministik.")
                    },
                )
            },
        )
    }

    exportedSkillDialog?.let { (skillName, jsonText) ->
        ExportSkillJsonDialog(
            skillName = skillName,
            jsonText = jsonText,
            onCopy = {
                context.copyTextToClipboard("DroidPilot Skill: $skillName", jsonText)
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

    if (showImportDialog) {
        ImportSkillJsonDialog(
            onReadClipboard = { context.readTextFromClipboard() },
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
                            .background(colors.runningContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = colors.accentCyan,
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
                            text = "Teach-by-Showing • Replay Deterministik • AI Self-Healing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            val freshPerms = PermissionChecker.readState(context)
                            viewModel.refreshPermissions()
                            when {
                                !freshPerms.accessibilityEnabled ->
                                    onShowMessage("Aktifkan izin AccessibilityService untuk merekam Skill.")
                                !freshPerms.overlayGranted ->
                                    onShowMessage("Aktifkan izin Overlay agar tombol rekam tampil.")
                                else -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    AgentForegroundService.startSkillRecording(context)
                                        .onSuccess { context.minimizeAppToBackground() }
                                        .onFailure { err ->
                                            onShowMessage("Gagal memulai rekaman skill: ${err.message ?: err.javaClass.simpleName}")
                                        }
                                }
                            }
                        },
                        enabled = !isAgentBusy,
                        modifier = Modifier
                            .weight(1.35f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentCyan,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = colors.elevatedSurface,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Icon(Icons.Rounded.FiberManualRecord, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rekam Skill Baru", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = colors.accentCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import JSON", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }

        if (state.skills.isEmpty()) {
            item {
                DroidPilotCard(modifier = Modifier.fillMaxWidth()) {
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
                            containerColor = colors.runningContainer,
                            boxSize = 48.dp,
                            iconSize = 24.dp,
                        )
                        Text("Belum ada Semantic Skill", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Tekan 'Rekam Skill Baru' untuk merekam urutan aksi sekali saja, lalu putar ulang secara deterministik di perangkat dengan fallback AI saat selector berubah.",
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
                        if (skillWithSteps.parameterKeys.isNotEmpty()) {
                            skillAwaitingParams = skillWithSteps
                        } else {
                            launchSkillReplay(skillWithSteps, emptyMap())
                        }
                    },
                    onExportClick = {
                        val json = viewModel.exportSkillJson(skillWithSteps)
                        context.copyTextToClipboard("DroidPilot Skill: ${skillWithSteps.skill.name}", json)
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
