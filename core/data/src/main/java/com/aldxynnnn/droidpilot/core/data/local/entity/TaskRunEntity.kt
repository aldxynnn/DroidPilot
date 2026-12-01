package com.aldxynnnn.droidpilot.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.TaskStatus

@Entity(tableName = "task_runs")
data class TaskRunEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val goal: String,
    val status: TaskStatus,
    val summary: String? = null,
    val errorMessage: String? = null,
    val stepCount: Int = 0,
    val maxSteps: Int,
    val modeUsed: LlmMode,
    val startedAt: Long,
    val finishedAt: Long? = null,
)
