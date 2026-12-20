package com.aldxynnnn.droidpilot.ui.skills

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.ui.components.SpatialCircleButton
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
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
    val strings = DroidPilotTheme.strings

    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var selectedSkillId by rememberSaveable { mutableStateOf<Long?>(null) }
    var skillAwaitingParams by remember { mutableStateOf<SkillWithSteps?>(null) }
    var exportedSkillDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }

    val selectedSkill = remember(state.skills, selectedSkillId) {
        selectedSkillId?.let { id -> state.skills.firstOrNull { it.skill.id == id } }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    val isAgentBusy = state.agentRunState.status == AgentState.RUNNING ||
        state.agentRunState.status == AgentState.PAUSED ||
        state.agentRunState.status == AgentState.WAITING_CONFIRMATION ||
        state.recordingState.isRecording

    fun startRecording() {
        val freshPerms = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        when {
            !freshPerms.accessibilityEnabled ->
                onShowMessage(strings.enableAccessibilityFirstToast)
            !freshPerms.overlayGranted ->
                onShowMessage(strings.enableOverlayFirstToast)
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                AgentForegroundService.startSkillRecording(context)
                    .onSuccess { context.minimizeAppToBackground() }
                    .onFailure { err ->
                        onShowMessage("Could not start recording: ${err.message ?: err.javaClass.simpleName}")
                    }
            }
        }
    }

    fun launchSkillReplay(skillWithSteps: SkillWithSteps, params: Map<String, String>) {
        val freshPerms = PermissionChecker.readState(context)
        viewModel.refreshPermissions()
        when {
            !freshPerms.accessibilityEnabled ->
                onShowMessage(strings.enableAccessibilityFirstToast)
            !freshPerms.overlayGranted ->
                onShowMessage(strings.enableOverlayFirstToast)
            else -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                AgentForegroundService.startSkillReplay(
                    context = context,
                    skillId = skillWithSteps.skill.id,
                    parameters = params,
                ).onSuccess {
                    context.minimizeAppToBackground()
                }.onFailure { err ->
                    onShowMessage("Could not run skill: ${err.message ?: err.javaClass.simpleName}")
                }
            }
        }
    }

    fun triggerSkill(skillWithSteps: SkillWithSteps) {
        if (skillWithSteps.parameterKeys.isNotEmpty()) {
            skillAwaitingParams = skillWithSteps
        } else {
            launchSkillReplay(skillWithSteps, emptyMap())
        }
    }

    if (showAddSheet) {
        AddSkillBottomSheet(
            isAgentBusy = isAgentBusy,
            onRecordClick = ::startRecording,
            onImportClick = { showImportDialog = true },
            onDismiss = { showAddSheet = false },
        )
    }

    selectedSkill?.let { skillWithSteps ->
        SkillDetailBottomSheet(
            skillWithSteps = skillWithSteps,
            isAgentBusy = isAgentBusy,
            onRunClick = { triggerSkill(skillWithSteps) },
            onSaveEdit = { newName, newDesc ->
                viewModel.updateSkillMetadata(skillWithSteps.skill, newName, newDesc) {
                    onShowMessage("Skill updated.")
                }
            },
            onExportClick = {
                val json = viewModel.exportSkillJson(skillWithSteps)
                context.copyTextToClipboard("DroidPilot Skill: ${skillWithSteps.skill.name}", json)
                exportedSkillDialog = skillWithSteps.skill.name to json
            },
            onDeleteClick = {
                viewModel.deleteSkill(skillWithSteps.skill.id)
                onShowMessage("Deleted '${skillWithSteps.skill.name}'.")
            },
            onDismiss = { selectedSkillId = null },
        )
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
                        onShowMessage("Saved '$savedName'.")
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
                onShowMessage("Copied JSON for '$skillName'.")
            },
            onShare = {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, "DroidPilot Skill: $skillName")
                    putExtra(Intent.EXTRA_TEXT, jsonText)
                }
                runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share skill")) }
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
                        onShowMessage("Imported '$importedName'.")
                    }.onFailure { err ->
                        onError(err.message ?: "Invalid skill JSON format.")
                    }
                }
            },
            onDismiss = { showImportDialog = false },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.skillsTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.inkPrimary,
                )
                Text(
                    text = if (state.skills.isEmpty()) {
                        strings.skillsEmptySubtitle
                    } else {
                        strings.skillsSavedCount(state.skills.size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            SpatialCircleButton(
                onClick = { showAddSheet = true },
                size = 40.dp,
                emphasized = true,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add skill",
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (state.skills.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SpatialCircleButton(
                            onClick = ::startRecording,
                            enabled = !isAgentBusy,
                            size = 48.dp,
                            emphasized = true,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Text(
                            text = strings.skillsEmptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = strings.skillsEmptyBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = ::startRecording,
                                enabled = !isAgentBusy,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.onAccent,
                                ),
                            ) {
                                Text(strings.recordSkill)
                            }
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                border = spatialSpecularBorder(),
                            ) {
                                Text(strings.importJson, color = colors.inkPrimary)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                        state.skills.forEachIndexed { index, skillWithSteps ->
                            SkillListRow(
                                skillWithSteps = skillWithSteps,
                                isAgentBusy = isAgentBusy,
                                onRowClick = { selectedSkillId = skillWithSteps.skill.id },
                                onRunClick = { triggerSkill(skillWithSteps) },
                            )
                            if (index < state.skills.lastIndex) {
                                HorizontalDivider(
                                    color = colors.hairline,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
