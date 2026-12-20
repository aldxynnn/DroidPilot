package com.aldxynnnn.droidpilot.ui.commandhub

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.bridge.MissionControlBridge
import com.aldxynnnn.droidpilot.bridge.MissionControlBridgeStatus
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.data.local.dao.RoutineDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CommandHubUiState(
    val commandText: String = "",
    val permissions: DevicePermissionsState = DevicePermissionsState(),
    val settings: AppSettings = AppSettings(),
    val routines: List<RoutineEntity> = emptyList(),
    val skills: List<SkillWithSteps> = emptyList(),
    val latestTaskRun: TaskRunEntity? = null,
    val bridgeStatus: MissionControlBridgeStatus = MissionControlBridgeStatus(),
    val agentRunState: AgentRunUiState = AgentRunUiState(),
) {
    val effectiveRemainingQuota: Int?
        get() = agentRunState.remainingDailyQuota ?: settings.remainingDailyQuota
}

class CommandHubViewModel(
    private val appContext: Context,
    settingsRepository: SettingsRepository,
    routineDao: RoutineDao,
    skillDao: SkillDao,
    taskRunDao: TaskRunDao,
    private val agentOrchestrator: AgentOrchestrator,
    missionControlBridge: MissionControlBridge? = null,
) : ViewModel() {

    private val commandTextFlow = MutableStateFlow("")
    private val permissionsFlow = MutableStateFlow(DevicePermissionsState())

    init {
        refreshPermissions()
    }

    private val coreStateFlow = combine(
        commandTextFlow,
        permissionsFlow,
        settingsRepository.settingsFlow,
        routineDao.observeAllRoutines(),
        taskRunDao.observeLatestTaskRun(),
    ) { commandText, permissions, settings, routines, latestTaskRun ->
        CommandHubUiState(
            commandText = commandText,
            permissions = permissions,
            settings = settings,
            routines = routines,
            latestTaskRun = latestTaskRun,
        )
    }

    private val liveSignalsFlow = combine(
        skillDao.observeAllSkillsWithSteps(),
        missionControlBridge?.status ?: flowOf(MissionControlBridgeStatus()),
        agentOrchestrator.uiState,
    ) { skills, bridgeStatus, agentRunState ->
        Triple(skills, bridgeStatus, agentRunState)
    }

    val uiState: StateFlow<CommandHubUiState> = combine(
        coreStateFlow,
        liveSignalsFlow,
    ) { baseState, (skills, bridgeStatus, agentRunState) ->
        baseState.copy(
            skills = skills,
            bridgeStatus = bridgeStatus,
            agentRunState = agentRunState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CommandHubUiState(),
    )

    fun refreshPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            permissionsFlow.value = PermissionChecker.readState(appContext)
        }
    }

    fun onCommandTextChanged(newText: String) {
        commandTextFlow.value = newText
    }

    fun stopActiveTask() {
        AgentForegroundService.stopTask(appContext)
        agentOrchestrator.cancelTask()
    }

    fun confirmPendingAction() {
        agentOrchestrator.confirmPendingAction()
    }

    fun denyPendingAction() {
        agentOrchestrator.denyPendingAction()
    }

    fun dismissCompletedBanner() {
        agentOrchestrator.resetToIdle()
    }

    class Factory(
        private val appContext: Context,
        private val settingsRepository: SettingsRepository,
        private val routineDao: RoutineDao,
        private val skillDao: SkillDao,
        private val taskRunDao: TaskRunDao,
        private val agentOrchestrator: AgentOrchestrator,
        private val missionControlBridge: MissionControlBridge? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CommandHubViewModel(
                appContext = appContext.applicationContext,
                settingsRepository = settingsRepository,
                routineDao = routineDao,
                skillDao = skillDao,
                taskRunDao = taskRunDao,
                agentOrchestrator = agentOrchestrator,
                missionControlBridge = missionControlBridge,
            ) as T
        }
    }
}
