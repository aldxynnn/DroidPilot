package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AppSettings

/**
 * Abstraksi persistensi real-time untuk [TaskRunEntity] dan [ActionStepEntity].
 */
interface AgentPersistence {
    suspend fun insertTaskRun(taskRun: TaskRunEntity): Long
    suspend fun updateTaskRun(taskRun: TaskRunEntity)
    suspend fun insertActionStep(step: ActionStepEntity): Long
}

class RoomAgentPersistence(
    private val taskRunDao: TaskRunDao,
    private val actionStepDao: ActionStepDao,
) : AgentPersistence {
    override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long =
        taskRunDao.insertTaskRun(taskRun)

    override suspend fun updateTaskRun(taskRun: TaskRunEntity) {
        taskRunDao.updateTaskRun(taskRun)
    }

    override suspend fun insertActionStep(step: ActionStepEntity): Long =
        actionStepDao.insertStep(step)
}

/**
 * Abstraksi pembacaan konfigurasi dan pembaruan sisa kuota harian untuk [AgentOrchestrator].
 */
interface AgentSettingsProvider {
    suspend fun ensureInitialized()
    suspend fun getSettings(): AppSettings
    suspend fun updateRemainingDailyQuota(remaining: Int?)
}

class RepositoryAgentSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : AgentSettingsProvider {
    override suspend fun ensureInitialized() {
        settingsRepository.ensureInitialized()
    }

    override suspend fun getSettings(): AppSettings = settingsRepository.getSettings()

    override suspend fun updateRemainingDailyQuota(remaining: Int?) {
        settingsRepository.updateRemainingDailyQuota(remaining)
    }
}
