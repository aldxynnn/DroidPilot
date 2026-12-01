package com.aldxynnnn.droidpilot.core.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.aldxynnnn.droidpilot.core.model.AgentActionType

@Entity(
    tableName = "action_steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskRunId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["taskRunId"])],
)
data class ActionStepEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskRunId: Long,
    val stepNumber: Int,
    val packageName: String,
    val screenHash: String,
    val thought: String,
    val actionType: AgentActionType,
    val targetNodeId: Int? = null,
    val targetLabel: String? = null,
    val inputText: String? = null,
    val requiresConfirmation: Boolean = false,
    val safetyStatus: String = "ALLOWED",
    val succeeded: Boolean = true,
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
)
