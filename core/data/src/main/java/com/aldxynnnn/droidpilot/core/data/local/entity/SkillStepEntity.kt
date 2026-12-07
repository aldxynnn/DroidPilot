package com.aldxynnnn.droidpilot.core.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.aldxynnnn.droidpilot.core.model.AgentActionType

/**
 * Satu langkah terekam dalam Semantic Skill yang memiliki [semanticSelectorJson]
 * dan mendukung auto-parameterization (`{{var}}`) melalui [parameterKey].
 */
@Entity(
    tableName = "skill_steps",
    foreignKeys = [
        ForeignKey(
            entity = SkillEntity::class,
            parentColumns = ["id"],
            childColumns = ["skillId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["skillId"])],
)
data class SkillStepEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val skillId: Long,
    val orderIndex: Int,
    val actionType: AgentActionType,
    val semanticSelectorJson: String,
    val inputText: String? = null,
    val parameterKey: String? = null,
    val isSensitive: Boolean = false,
)
