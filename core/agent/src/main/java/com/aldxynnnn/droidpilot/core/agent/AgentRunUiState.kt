package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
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
 * State reaktif lengkap yang diekspos oleh [AgentOrchestrator] untuk diamati oleh UI & Floating HUD.
 */
data class AgentRunUiState(
    val taskRunId: Long? = null,
    val goal: String = "",
    val status: AgentState = AgentState.IDLE,
    val currentStep: Int = 0,
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    val lastThought: String = "",
    val lastActionSummary: String = "",
    val pendingConfirmation: PendingConfirmation? = null,
    val remainingDailyQuota: Int? = null,
    val finalSummary: String? = null,
    val errorMessage: String? = null,
)
