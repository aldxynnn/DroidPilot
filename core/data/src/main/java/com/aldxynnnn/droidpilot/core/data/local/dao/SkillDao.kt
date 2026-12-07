package com.aldxynnnn.droidpilot.core.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import kotlinx.coroutines.flow.Flow

/**
 * Relasi agregat satu [SkillEntity] beserta seluruh langkah [SkillStepEntity]-nya.
 */
data class SkillWithSteps(
    @Embedded val skill: SkillEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "skillId",
    )
    val steps: List<SkillStepEntity>,
) {
    val orderedSteps: List<SkillStepEntity>
        get() = steps.sortedBy { it.orderIndex }

    /**
     * Daftar nama parameter unik (mis. `query`, `penerima`, `pesan`) yang diperlukan sebelum replay.
     */
    val parameterKeys: List<String>
        get() {
            val keys = linkedSetOf<String>()
            for (step in orderedSteps) {
                step.parameterKey?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += it }
                keys += SkillParameterUtils.extractPlaceholders(step.inputText)
            }
            return keys.toList()
        }
}

@Dao
interface SkillDao {
    @Transaction
    @Query("SELECT * FROM skills ORDER BY createdAt DESC, id DESC")
    fun observeAllSkillsWithSteps(): Flow<List<SkillWithSteps>>

    @Transaction
    @Query("SELECT * FROM skills WHERE id = :skillId")
    suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps?

    @Query("SELECT * FROM skills WHERE id = :skillId")
    suspend fun getSkillById(skillId: Long): SkillEntity?

    @Query("SELECT * FROM skill_steps WHERE skillId = :skillId ORDER BY orderIndex ASC")
    suspend fun getStepsForSkill(skillId: Long): List<SkillStepEntity>

    @Query("SELECT COUNT(*) FROM skills")
    suspend fun getSkillCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkill(skill: SkillEntity): Long

    @Update
    suspend fun updateSkill(skill: SkillEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSteps(steps: List<SkillStepEntity>)

    @Update
    suspend fun updateStep(step: SkillStepEntity)

    @Query("UPDATE skill_steps SET semanticSelectorJson = :semanticSelectorJson WHERE id = :stepId")
    suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String)

    @Query(
        """
        UPDATE skills
        SET runCount = runCount + 1,
            successCount = successCount + :successDelta,
            totalZeroTokenSteps = totalZeroTokenSteps + :zeroTokenSteps,
            totalHealedSteps = totalHealedSteps + :healedSteps
        WHERE id = :skillId
        """,
    )
    suspend fun recordSkillRunMetrics(
        skillId: Long,
        successDelta: Int,
        zeroTokenSteps: Int,
        healedSteps: Int,
    )

    @Query("DELETE FROM skills WHERE id = :skillId")
    suspend fun deleteSkill(skillId: Long)

    @Transaction
    suspend fun saveSkillWithSteps(
        skill: SkillEntity,
        steps: List<SkillStepEntity>,
    ): Long {
        val insertedSkillId = insertSkill(skill)
        val normalizedSteps = steps.mapIndexed { index, step ->
            step.copy(
                id = 0L,
                skillId = insertedSkillId,
                orderIndex = index,
            )
        }
        if (normalizedSteps.isNotEmpty()) {
            insertSteps(normalizedSteps)
        }
        return insertedSkillId
    }
}
