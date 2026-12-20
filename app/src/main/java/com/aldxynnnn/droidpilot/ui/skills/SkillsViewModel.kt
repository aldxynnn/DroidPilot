package com.aldxynnnn.droidpilot.ui.skills

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.core.accessibility.skills.PendingRecordedSkill
import com.aldxynnnn.droidpilot.core.accessibility.skills.RecordedSkillStep
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecorder
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SkillsUiState(
    val skills: List<SkillWithSteps> = emptyList(),
    val permissions: DevicePermissionsState = DevicePermissionsState(),
    val recordingState: SkillRecordingState = SkillRecordingState(),
    val pendingDraft: PendingRecordedSkill? = null,
    val agentRunState: AgentRunUiState = AgentRunUiState(),
)

class SkillsViewModel(
    private val appContext: Context,
    private val skillDao: SkillDao,
    private val skillRecorder: SkillRecorder,
    agentOrchestrator: AgentOrchestrator,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(DevicePermissionsState())

    init {
        refreshPermissions()
    }

    val uiState: StateFlow<SkillsUiState> = combine(
        skillDao.observeAllSkillsWithSteps(),
        permissionsFlow,
        skillRecorder.state,
        skillRecorder.pendingRecordedSkill,
        agentOrchestrator.uiState,
    ) { skills, permissions, recordingState, pendingDraft, agentRunState ->
        SkillsUiState(
            skills = skills,
            permissions = permissions,
            recordingState = recordingState,
            pendingDraft = pendingDraft,
            agentRunState = agentRunState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SkillsUiState(),
    )

    fun refreshPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            permissionsFlow.value = PermissionChecker.readState(appContext)
        }
    }

    fun exportSkillJson(skillWithSteps: SkillWithSteps): String {
        return SkillJsonCodec.exportToJson(skillWithSteps)
    }

    fun importSkillJson(
        rawJson: String,
        onResult: (Result<String>) -> Unit,
    ) {
        val parsed = SkillJsonCodec.importFromJson(rawJson)
        parsed.onFailure { err ->
            onResult(Result.failure(err))
            return
        }
        val (skill, steps) = parsed.getOrThrow()
        viewModelScope.launch {
            runCatching {
                skillDao.saveSkillWithSteps(skill, steps)
                skill.name
            }.let(onResult)
        }
    }

    fun updateSkillMetadata(
        skill: SkillEntity,
        name: String,
        description: String,
        onUpdated: () -> Unit,
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val cleanDesc = description.trim()
        viewModelScope.launch {
            skillDao.updateSkill(skill.copy(name = cleanName, description = cleanDesc))
            onUpdated()
        }
    }

    fun saveRecordedDraft(
        name: String,
        description: String,
        targetPackage: String,
        steps: List<RecordedSkillStep>,
        onSaved: (String) -> Unit,
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || steps.isEmpty()) return
        val cleanDesc = description.trim().ifBlank {
            "Recorded via Teach-by-Showing (${steps.size} steps)."
        }

        val entity = SkillEntity(
            name = cleanName,
            description = cleanDesc,
            targetPackage = targetPackage.trim(),
            createdAt = System.currentTimeMillis(),
        )
        val stepEntities = steps.mapIndexed { index, step ->
            val cleanParamKey = if (step.actionType == AgentActionType.TYPE && step.isParameterized) {
                SkillParameterUtils.sanitizeKey(step.parameterKey ?: "input")
            } else {
                null
            }
            val resolvedInput = when {
                step.actionType == AgentActionType.TYPE && cleanParamKey != null -> {
                    SkillParameterUtils.formatPlaceholder(cleanParamKey)
                }
                step.actionType == AgentActionType.TYPE -> step.rawInputText ?: step.inputText
                else -> step.inputText
            }
            SkillStepEntity(
                skillId = 0L,
                orderIndex = index,
                actionType = step.actionType,
                semanticSelectorJson = SkillJsonCodec.encodeSelector(step.selector),
                inputText = resolvedInput,
                parameterKey = cleanParamKey,
                isSensitive = step.isSensitive,
            )
        }

        viewModelScope.launch {
            skillDao.saveSkillWithSteps(entity, stepEntities)
            skillRecorder.clearPendingDraft()
            onSaved(cleanName)
        }
    }

    fun discardRecordedDraft() {
        skillRecorder.clearPendingDraft()
    }

    fun deleteSkill(skillId: Long) {
        viewModelScope.launch {
            skillDao.deleteSkill(skillId)
        }
    }

    class Factory(
        private val appContext: Context,
        private val skillDao: SkillDao,
        private val skillRecorder: SkillRecorder,
        private val agentOrchestrator: AgentOrchestrator,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SkillsViewModel(
                appContext = appContext.applicationContext,
                skillDao = skillDao,
                skillRecorder = skillRecorder,
                agentOrchestrator = agentOrchestrator,
            ) as T
        }
    }
}
