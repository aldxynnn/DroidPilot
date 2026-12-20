package com.aldxynnnn.droidpilot.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class HistoryViewModel(
    taskRunDao: TaskRunDao,
    agentOrchestrator: AgentOrchestrator? = null,
) : ViewModel() {

    val taskRuns: StateFlow<List<TaskRunEntity>> = if (agentOrchestrator != null) {
        combine(
            taskRunDao.observeAllTaskRuns(),
            agentOrchestrator.uiState,
        ) { runs, activeState ->
            val liveRunId = if (
                activeState.status == AgentState.RUNNING ||
                activeState.status == AgentState.PAUSED ||
                activeState.status == AgentState.WAITING_CONFIRMATION
            ) {
                activeState.taskRunId
            } else {
                null
            }
            runs.map { run ->
                if (run.status == TaskStatus.RUNNING && run.id != liveRunId) {
                    run.copy(status = TaskStatus.CANCELLED)
                } else {
                    run
                }
            }
        }
    } else {
        taskRunDao.observeAllTaskRuns()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    class Factory(
        private val taskRunDao: TaskRunDao,
        private val agentOrchestrator: AgentOrchestrator? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(
                taskRunDao = taskRunDao,
                agentOrchestrator = agentOrchestrator,
            ) as T
        }
    }
}
