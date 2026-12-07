package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.GuidanceHighlight
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import com.aldxynnnn.droidpilot.core.model.ResearchComparisonReport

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
 * State reaktif lengkap yang diekspos oleh [AgentOrchestrator] untuk diamati oleh UI,
 * Floating Dynamic Pill HUD, AR Guidance Overlay, dan Floating Comparison Card.
 */
data class AgentRunUiState(
    val taskRunId: Long? = null,
    val goal: String = "",
    val runMode: AgentRunMode = AgentRunMode.AUTO_ACT,
    val status: AgentState = AgentState.IDLE,
    val phase: AgentPhase = AgentPhase.IDLE,
    val currentStep: Int = 0,
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    val lastThought: String = "",
    val lastActionSummary: String = "",
    val activeGuidance: GuidanceHighlight? = null,
    val researchComparison: ResearchComparisonReport? = null,
    val activeSkillName: String? = null,
    val zeroTokenSteps: Int = 0,
    val healedSteps: Int = 0,
    val visionSteps: Int = 0,
    val voiceInterruptCount: Int = 0,
    val activeCorrection: LiveCorrectionContext? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val remainingDailyQuota: Int? = null,
    val finalSummary: String? = null,
    val errorMessage: String? = null,
)
