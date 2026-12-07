package com.aldxynnnn.droidpilot.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entitas Room untuk Teach-by-Showing Semantic Skill v1.5.
 * Menyimpan metadata skill, paket target, serta metrik eksekusi 0-token & AI self-healing.
 */
@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val description: String,
    val targetPackage: String,
    val createdAt: Long = System.currentTimeMillis(),
    val runCount: Int = 0,
    val successCount: Int = 0,
    val totalZeroTokenSteps: Int = 0,
    val totalHealedSteps: Int = 0,
) {
    val successRatePercent: Int?
        get() = if (runCount <= 0) null else ((successCount * 100.0) / runCount).toInt().coerceIn(0, 100)
}
