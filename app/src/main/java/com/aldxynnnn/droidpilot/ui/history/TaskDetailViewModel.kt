package com.aldxynnnn.droidpilot.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class TaskDetailUiState(
    val taskRun: TaskRunEntity? = null,
    val steps: List<ActionStepEntity> = emptyList(),
    val isLoading: Boolean = true,
)

class TaskDetailViewModel(
    taskRunId: Long,
    taskRunDao: TaskRunDao,
    actionStepDao: ActionStepDao,
) : ViewModel() {

    val uiState: StateFlow<TaskDetailUiState> = combine(
        taskRunDao.observeTaskRunById(taskRunId),
        actionStepDao.observeStepsForTask(taskRunId),
    ) { taskRun, steps ->
        TaskDetailUiState(
            taskRun = taskRun,
            steps = steps,
            isLoading = false,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TaskDetailUiState(),
    )

    class Factory(
        private val taskRunId: Long,
        private val taskRunDao: TaskRunDao,
        private val actionStepDao: ActionStepDao,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TaskDetailViewModel(
                taskRunId = taskRunId,
                taskRunDao = taskRunDao,
                actionStepDao = actionStepDao,
            ) as T
        }
    }
}
