@file:OptIn(ExperimentalSerializationApi::class)

package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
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
    PING_MESH,
    RUN_SKILL,
}

/**
 * Amplop perintah JSON masuk dari Web Mission Control / GhostOS Cross-Device Mesh (v3.1).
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
    val skillId: Long? = null,
    val skillName: String? = null,
    val parameters: Map<String, String> = emptyMap(),
    val correlationId: String? = null,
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
 * Ringkasan skill tersimpan untuk katalog [MeshHandshakePayload] (`PING_MESH` -> `MESH_HANDSHAKE`).
 */
@Serializable
data class MeshSkillSummary(
    val id: Long,
    val name: String,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val parameterKeys: List<String> = emptyList(),
)

/**
 * Payload respons `MESH_HANDSHAKE` (protokol v3.1) untuk orkestrasi lintas perangkat GhostOS.
 */
@Serializable
data class MeshHandshakePayload(
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val device: String = "android",
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val appVersion: String = "3.0.0",
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val protocolVersion: String = "3.1",
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val accessibilityReady: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val guardianEnabled: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val availableSkills: List<MeshSkillSummary> = emptyList(),
)

/**
 * Status terminal misi remote dalam event `MESH_ARTIFACT`.
 */
@Serializable
enum class MeshArtifactStatus {
    SUCCESS,
    CANCELLED,
    FAILED,
}

/**
 * Payload terstruktur JSON (`structuredPayloadJson`) di dalam [MeshArtifactPayload].
 * Seluruh teks bebas di dalamnya wajib disanitasi oleh `GuardianSanitizer` sebelum dikirim.
 */
@Serializable
data class MeshArtifactStructuredPayload(
    val kind: String,
    val taskRunId: Long? = null,
    val goal: String? = null,
    val skillId: Long? = null,
    val skillName: String? = null,
    val agentState: String,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val totalSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val completedSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val zeroTokenSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val healedByAiSteps: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val visionFallbackSteps: Int = 0,
    val durationMs: Long? = null,
    val topPick: ResearchFinding? = null,
    val researchComparison: ResearchComparisonReport? = null,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val stepSummaries: List<String> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Payload event `MESH_ARTIFACT` yang dikirim otomatis saat misi remote (`START_MISSION` / `RUN_SKILL`)
 * selesai, dibatalkan, atau gagal.
 */
@Serializable
data class MeshArtifactPayload(
    val correlationId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val sourceDevice: String = "android",
    val mode: String,
    val status: MeshArtifactStatus,
    val summary: String,
    val structuredPayloadJson: String,
    val timestampMs: Long,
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
    MESH_HANDSHAKE,
    MESH_ARTIFACT,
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
    val protocolVersion: String? = null,
    val correlationId: String? = null,
    val meshHandshake: MeshHandshakePayload? = null,
    val meshArtifact: MeshArtifactPayload? = null,
)
