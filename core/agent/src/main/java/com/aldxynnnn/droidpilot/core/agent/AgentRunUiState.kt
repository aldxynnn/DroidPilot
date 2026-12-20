package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings

/**
 * Detail aksi yang menunggu persetujuan manual pengguna di Floating HUD atau UI aplikasi.
 */
data class PendingConfirmation(
    val action: AgentAction,
    val reason: String,
    val matchedKeyword: String? = null,
    val targetLabel: String? = null,
    val isFromSafetyGate: Boolean = false,
)

/**
 * State reaktif yang diekspos oleh [AgentOrchestrator] untuk diamati oleh UI,
 * Floating HUD, dan Loopback Debug Bridge.
 */
data class AgentRunUiState(
    val taskRunId: Long? = null,
    val goal: String = "",
    val status: AgentState = AgentState.IDLE,
    val phase: AgentPhase = AgentPhase.IDLE,
    val currentStep: Int = 0,
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    val lastThought: String = "",
    val lastActionSummary: String = "",
    val activeSkillName: String? = null,
    val zeroTokenSteps: Int = 0,
    val healedSteps: Int = 0,
    val visionSteps: Int = 0,
    val pendingConfirmation: PendingConfirmation? = null,
    val remainingDailyQuota: Int? = null,
    val finalSummary: String? = null,
    val errorMessage: String? = null,
)
