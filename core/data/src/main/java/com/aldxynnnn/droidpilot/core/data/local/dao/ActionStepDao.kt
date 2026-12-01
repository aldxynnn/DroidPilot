package com.aldxynnnn.droidpilot.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ActionStepDao {
    @Query("SELECT * FROM action_steps WHERE taskRunId = :taskRunId ORDER BY stepNumber ASC, id ASC")
    fun observeStepsForTask(taskRunId: Long): Flow<List<ActionStepEntity>>

    @Query("SELECT * FROM action_steps WHERE taskRunId = :taskRunId ORDER BY stepNumber ASC, id ASC")
    suspend fun getStepsForTask(taskRunId: Long): List<ActionStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: ActionStepEntity): Long
}
