package com.aldxynnnn.droidpilot.ui.commandhub

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.voice.LiveVoiceSessionController
import com.aldxynnnn.droidpilot.core.data.local.dao.RoutineDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianMonitor
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianStatus
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommandHubUiState(
    val commandText: String = "",
    val selectedRunMode: AgentRunMode = AgentRunMode.AUTO_ACT,
    val permissions: DevicePermissionsState = DevicePermissionsState(),
    val settings: AppSettings = AppSettings(),
    val routines: List<RoutineEntity> = emptyList(),
    val latestTaskRun: TaskRunEntity? = null,
    val agentRunState: AgentRunUiState = AgentRunUiState(),
    val guardianStatus: ScreenGuardianStatus = ScreenGuardianStatus(),
) {
    val effectiveRemainingQuota: Int?
        get() = agentRunState.remainingDailyQuota ?: settings.remainingDailyQuota
}

class CommandHubViewModel(
    private val appContext: Context,
    settingsRepository: SettingsRepository,
    private val routineDao: RoutineDao,
    taskRunDao: TaskRunDao,
    private val agentOrchestrator: AgentOrchestrator,
    private val screenGuardianMonitor: ScreenGuardianMonitor? = null,
    private val liveVoiceSessionController: LiveVoiceSessionController? = null,
) : ViewModel() {

    private val commandTextFlow = MutableStateFlow("")
    private val selectedRunModeFlow = MutableStateFlow(AgentRunMode.AUTO_ACT)
    private val permissionsFlow = MutableStateFlow(PermissionChecker.readState(appContext))

    private val baseStateFlow = combine(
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

    val uiState: StateFlow<CommandHubUiState> = combine(
        baseStateFlow,
        selectedRunModeFlow,
        agentOrchestrator.uiState,
        screenGuardianMonitor?.status ?: MutableStateFlow(ScreenGuardianStatus()),
    ) { baseState, runMode, agentRunState, guardianStatus ->
        baseState.copy(
            selectedRunMode = runMode,
            agentRunState = agentRunState,
            guardianStatus = guardianStatus.copy(isEnabled = baseState.settings.screenGuardianEnabled),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CommandHubUiState(permissions = PermissionChecker.readState(appContext)),
    )

    fun refreshPermissions() {
        permissionsFlow.value = PermissionChecker.readState(appContext)
    }

    fun onCommandTextChanged(newText: String) {
        commandTextFlow.value = newText
    }

    fun onRunModeSelected(mode: AgentRunMode) {
        selectedRunModeFlow.value = mode
    }

    fun applyRoutine(routine: RoutineEntity) {
        commandTextFlow.update { routine.prompt }
    }

    fun addCustomRoutine(
        title: String,
        description: String,
        prompt: String,
        iconName: String,
    ) {
        val cleanTitle = title.trim()
        val cleanPrompt = prompt.trim()
        val cleanDescription = description.trim().ifBlank { cleanPrompt }
        if (cleanTitle.isEmpty() || cleanPrompt.isEmpty()) return

        viewModelScope.launch {
            routineDao.insertRoutine(
                RoutineEntity(
                    title = cleanTitle,
                    description = cleanDescription,
                    prompt = cleanPrompt,
                    iconName = iconName.ifBlank { "bolt" },
                    isBuiltIn = false,
                ),
            )
        }
    }

    fun deleteRoutine(id: Long) {
        viewModelScope.launch {
            routineDao.deleteRoutine(id)
        }
    }

    fun stopActiveTask() {
        AgentForegroundService.stopTask(appContext)
        agentOrchestrator.cancelTask()
    }

    fun triggerVoiceBargeInCorrection(fallbackMockCorrection: String? = null): Boolean {
        val controller = liveVoiceSessionController ?: return false
        if (!controller.state.value.isLiveModeEnabled) return false
        if (!PermissionChecker.isRecordAudioGranted(appContext)) {
            controller.reportError("Izin mikrofon (RECORD_AUDIO) diperlukan untuk Potong & Koreksi.")
            return false
        }
        val startedMic = controller.beginBargeInCapture()
        if (!startedMic && !fallbackMockCorrection.isNullOrBlank()) {
            return controller.submitSpokenCorrection(fallbackMockCorrection) != null
        }
        return startedMic
    }

    fun dismissCompletedBanner() {
        agentOrchestrator.resetToIdle()
    }

    class Factory(
        private val appContext: Context,
        private val settingsRepository: SettingsRepository,
        private val routineDao: RoutineDao,
        private val taskRunDao: TaskRunDao,
        private val agentOrchestrator: AgentOrchestrator,
        private val screenGuardianMonitor: ScreenGuardianMonitor? = null,
        private val liveVoiceSessionController: LiveVoiceSessionController? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CommandHubViewModel(
                appContext = appContext.applicationContext,
                settingsRepository = settingsRepository,
                routineDao = routineDao,
                taskRunDao = taskRunDao,
                agentOrchestrator = agentOrchestrator,
                screenGuardianMonitor = screenGuardianMonitor,
                liveVoiceSessionController = liveVoiceSessionController,
            ) as T
        }
    }
}
