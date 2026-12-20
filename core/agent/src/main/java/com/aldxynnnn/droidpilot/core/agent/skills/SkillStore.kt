package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.data.local.dao.SkillDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps

/**
 * Abstraksi penyimpanan Skill untuk [SkillReplayEngine] (memudahkan pengujian unit JVM & integrasi Room).
 */
interface SkillStore {
    suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps?
    suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String)
    suspend fun recordSkillRunMetrics(
        skillId: Long,
        succeeded: Boolean,
        zeroTokenSteps: Int,
        healedSteps: Int,
    )
}

class RoomSkillStore(
    private val skillDao: SkillDao,
) : SkillStore {
    override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps? =
        skillDao.getSkillWithSteps(skillId)

    override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) {
        skillDao.updateStepSelector(stepId, semanticSelectorJson)
    }

    override suspend fun recordSkillRunMetrics(
        skillId: Long,
        succeeded: Boolean,
        zeroTokenSteps: Int,
        healedSteps: Int,
    ) {
        skillDao.recordSkillRunMetrics(
            skillId = skillId,
            successDelta = if (succeeded) 1 else 0,
            zeroTokenSteps = zeroTokenSteps,
            healedSteps = healedSteps,
        )
    }
}
