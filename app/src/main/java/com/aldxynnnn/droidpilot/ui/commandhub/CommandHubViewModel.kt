package com.aldxynnnn.droidpilot.ui.commandhub

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.core.data.local.dao.RoutineDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.RoutineEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.util.DevicePermissionsState
import com.aldxynnnn.droidpilot.util.PermissionChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class CommandHubUiState(
    val commandText: String = "",
    val permissions: DevicePermissionsState = DevicePermissionsState(),
    val settings: AppSettings = AppSettings(),
    val routines: List<RoutineEntity> = emptyList(),
    val latestTaskRun: TaskRunEntity? = null,
)

class CommandHubViewModel(
    private val appContext: Context,
    settingsRepository: SettingsRepository,
    routineDao: RoutineDao,
    taskRunDao: TaskRunDao,
) : ViewModel() {

    private val commandTextFlow = MutableStateFlow("")
    private val permissionsFlow = MutableStateFlow(PermissionChecker.readState(appContext))

    val uiState: StateFlow<CommandHubUiState> = combine(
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

    fun applyRoutine(routine: RoutineEntity) {
        commandTextFlow.update { routine.prompt }
    }

    class Factory(
        private val appContext: Context,
        private val settingsRepository: SettingsRepository,
        private val routineDao: RoutineDao,
        private val taskRunDao: TaskRunDao,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CommandHubViewModel(
                appContext = appContext.applicationContext,
                settingsRepository = settingsRepository,
                routineDao = routineDao,
                taskRunDao = taskRunDao,
            ) as T
        }
    }
}
