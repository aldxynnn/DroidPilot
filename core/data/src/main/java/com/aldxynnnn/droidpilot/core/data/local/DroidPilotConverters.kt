package com.aldxynnnn.droidpilot.core.data.local

import androidx.room.TypeConverter
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.TaskStatus

class DroidPilotConverters {
    @TypeConverter
    fun fromTaskStatus(value: TaskStatus): String = value.name

    @TypeConverter
    fun toTaskStatus(value: String): TaskStatus =
        enumValues<TaskStatus>().firstOrNull { it.name == value } ?: TaskStatus.FAILED

    @TypeConverter
    fun fromAgentActionType(value: AgentActionType): String = value.name

    @TypeConverter
    fun toAgentActionType(value: String): AgentActionType =
        enumValues<AgentActionType>().firstOrNull { it.name == value } ?: AgentActionType.WAIT

    @TypeConverter
    fun fromLlmMode(value: LlmMode): String = value.name

    @TypeConverter
    fun toLlmMode(value: String): LlmMode =
        enumValues<LlmMode>().firstOrNull { it.name == value } ?: LlmMode.MANAGED_PROXY
}
