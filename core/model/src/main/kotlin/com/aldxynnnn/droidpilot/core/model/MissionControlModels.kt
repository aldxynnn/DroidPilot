@file:OptIn(ExperimentalSerializationApi::class)

package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Jenis perintah read-only yang diterima oleh Loopback WebSocket Debug Bridge
 * (`ws://127.0.0.1:8765?token=...`).
 */
@Serializable
enum class MissionControlCommandType {
    PING,
    GET_UI_SNAPSHOT,
}

/**
 * Amplop perintah JSON read-only dari klien debug lokal.
 */
@Serializable
data class MissionControlCommand(
    val type: MissionControlCommandType,
    val requestId: String? = null,
)

/**
 * Node visual pada grafik alur eksekusi di debug console.
 */
@Serializable
enum class BrainGraphNode {
    OBSERVE,
    START_NORMALIZER,
    POPUP_GUARD,
    FAST_REPLAY,
    AI_PLAN,
    VISION_FALLBACK,
    SAFETY_GATE,
    VERIFY,
}

/**
 * Sumber eksekusi langkah untuk pengelompokan telemetri step.
 */
@Serializable
enum class StepTelemetrySource {
    ZERO_TOKEN,
    AI_PLAN,
    AI_HEALED,
    VISION_SOM,
    SAFETY,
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
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val currentStep: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val zeroTokenSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val healedSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val visionSteps: Int = 0,
)

/**
 * Jenis event real-time yang disiarkan oleh Debug Bridge ke klien WebSocket terautentikasi.
 */
@Serializable
enum class MissionControlEventType {
    HELLO,
    STATE_UPDATE,
    STEP_LOG,
    UI_TREE_SNAPSHOT,
    COMMAND_ACK,
    PONG,
}

/**
 * Payload event JSON real-time dari Android menuju klien debug lokal.
 */
@Serializable
data class MissionControlEvent(
    val type: MissionControlEventType,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val timestamp: Long = System.currentTimeMillis(),
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val appVersion: String = "1.0.0",
    val deviceModel: String? = null,
    val taskRunId: Long? = null,
    val goal: String? = null,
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
    val uiTreeSnapshot: CompressedScreen? = null,
    val finalSummary: String? = null,
    val errorMessage: String? = null,
    val command: MissionControlCommandType? = null,
    val accepted: Boolean? = null,
    val message: String? = null,
    val requestId: String? = null,
)
