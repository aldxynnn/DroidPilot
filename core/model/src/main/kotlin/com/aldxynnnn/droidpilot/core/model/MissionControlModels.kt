package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Jenis perintah remote yang dapat diterima oleh Android `MissionControlBridge`
 * dari Web Mission Control (`ws://127.0.0.1:8765?token=...`).
 */
@Serializable
enum class MissionControlCommandType {
    START_MISSION,
    PAUSE,
    RESUME,
    STOP,
    APPROVE_SAFETY,
    IMPORT_SKILL,
    VOICE_INTERRUPT,
    GUARDIAN_ACTION,
    PING,
}

/**
 * Amplop perintah JSON masuk dari Web Mission Control.
 */
@Serializable
data class MissionControlCommand(
    val type: MissionControlCommandType,
    val goal: String? = null,
    val mode: AgentRunMode = AgentRunMode.AUTO_ACT,
    val approved: Boolean = true,
    val skillJson: String? = null,
    val correctionText: String? = null,
    val guardianAction: String? = null,
    val requestId: String? = null,
)

/**
 * Node visual pada Live AI Brain Graph di Web Mission Control.
 */
@Serializable
enum class BrainGraphNode {
    OBSERVE,
    START_NORMALIZER,
    POPUP_GUARD,
    FAST_REPLAY,
    AI_PLAN,
    VISION_FALLBACK,
    VOICE_INTERRUPT,
    SCREEN_GUARDIAN,
    SAFETY_GATE,
    VERIFY,
}

/**
 * Sumber eksekusi langkah untuk pengelompokan metrik real-time (0-Token vs AI-Healed vs Vision).
 */
@Serializable
enum class StepTelemetrySource {
    ZERO_TOKEN,
    AI_PLAN,
    AI_HEALED,
    VISION_SOM,
    VOICE_INTERRUPT,
    GUARDIAN_LOCAL,
    SAFETY,
    RESEARCH,
}

@Serializable
data class PendingSafetyPayload(
    val reason: String,
    val matchedKeyword: String? = null,
    val targetLabel: String? = null,
    val actionType: AgentActionType? = null,
)

@Serializable
data class MissionControlMetrics(
    val currentStep: Int = 0,
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    val zeroTokenSteps: Int = 0,
    val healedSteps: Int = 0,
    val visionSteps: Int = 0,
)

/**
 * Jenis event real-time yang disiarkan oleh Android `MissionControlBridge` ke klien WebSocket.
 */
@Serializable
enum class MissionControlEventType {
    HELLO,
    STATE_UPDATE,
    STEP_LOG,
    RESEARCH_RESULT,
    VOICE_INTERRUPT,
    GUARDIAN_ALERT,
    COMMAND_ACK,
    PONG,
}

/**
 * Payload event JSON real-time dari Android menuju Web Mission Control.
 */
@Serializable
data class MissionControlEvent(
    val type: MissionControlEventType,
    val timestamp: Long = System.currentTimeMillis(),
    val appVersion: String = "3.0.0",
    val deviceModel: String? = null,
    val taskRunId: Long? = null,
    val goal: String? = null,
    val runMode: AgentRunMode? = null,
    val status: String? = null,
    val phase: String? = null,
    val activeNode: BrainGraphNode? = null,
    val targetLabel: String? = null,
    val thought: String? = null,
    val actionSummary: String? = null,
    val actionType: AgentActionType? = null,
    val stepSource: StepTelemetrySource? = null,
    val stepNumber: Int? = null,
    val durationMs: Long? = null,
    val succeeded: Boolean? = null,
    val metrics: MissionControlMetrics? = null,
    val pendingSafety: PendingSafetyPayload? = null,
    val researchComparison: ResearchComparisonReport? = null,
    val voiceInterrupt: VoiceInterruptPayload? = null,
    val guardianAlert: GuardianAlertPayload? = null,
    val finalSummary: String? = null,
    val errorMessage: String? = null,
    val command: MissionControlCommandType? = null,
    val accepted: Boolean? = null,
    val message: String? = null,
    val requestId: String? = null,
)
