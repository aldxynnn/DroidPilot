package com.aldxynnnn.droidpilot.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskRunDao {
    @Query("SELECT * FROM task_runs ORDER BY startedAt DESC")
    fun observeAllTaskRuns(): Flow<List<TaskRunEntity>>

    @Query("SELECT * FROM task_runs ORDER BY startedAt DESC LIMIT 1")
    fun observeLatestTaskRun(): Flow<TaskRunEntity?>

    @Query("SELECT * FROM task_runs WHERE id = :id")
    fun observeTaskRunById(id: Long): Flow<TaskRunEntity?>

    @Query("SELECT * FROM task_runs WHERE id = :id")
    suspend fun getTaskRunById(id: Long): TaskRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskRun(taskRun: TaskRunEntity): Long

    @Update
    suspend fun updateTaskRun(taskRun: TaskRunEntity)

    @Query("UPDATE task_runs SET status = 'CANCELLED', finishedAt = :now WHERE status = 'RUNNING'")
    suspend fun markOrphanedRunningAsCancelled(now: Long)

    @Query("DELETE FROM task_runs WHERE id = :id")
    suspend fun deleteTaskRun(id: Long)

    @Query("DELETE FROM task_runs")
    suspend fun clearAll()
}
