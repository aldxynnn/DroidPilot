package com.aldxynnnn.droidpilot.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val description: String,
    val prompt: String,
    val iconName: String = "bolt",
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
