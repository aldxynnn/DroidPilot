package com.aldxynnnn.droidpilot.core.agent.mesh

import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.guardian.GuardianSanitizer
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.MeshArtifactPayload
import com.aldxynnnn.droidpilot.core.model.MeshArtifactStatus
import com.aldxynnnn.droidpilot.core.model.MeshArtifactStructuredPayload
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.SkillReplayResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Factory tunggal untuk menyusun dan menyanitasi event `MESH_ARTIFACT` (protokol v3.1).
 *
 * Seluruh `summary`, `goal`, dan `structuredPayloadJson` wajib melewati [GuardianSanitizer]
 * agar tidak pernah membocorkan kode OTP, PIN, CVV, maupun nomor kartu ke WebSocket.
 */
object MeshArtifactFactory {

    const val SOURCE_DEVICE_ANDROID = "android"
    const val APP_VERSION = "3.0.1"
    const val PROTOCOL_VERSION = "3.1"
    const val MODE_SKILL_REPLAY = "SKILL_REPLAY"
    private const val MAX_STEP_SUMMARIES = 50

    private val payloadJson: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun createArtifactEvent(
        correlationId: String?,
        mode: String,
        status: MeshArtifactStatus,
        summary: String,
        structuredPayloadJson: String,
        timestampMs: Long = System.currentTimeMillis(),
        deviceModel: String? = null,
        taskRunId: Long? = null,
        goal: String? = null,
        runMode: AgentRunMode? = null,
        metrics: MissionControlMetrics? = null,
    ): MissionControlEvent {
        val cleanCorrelationId = correlationId?.trim()?.takeIf { it.isNotEmpty() }
        val safeSummary = GuardianSanitizer.sanitizeMetadata(summary)
        val safePayloadJson = GuardianSanitizer.sanitizeJson(structuredPayloadJson)
        val safeGoal = goal?.takeIf { it.isNotBlank() }?.let { GuardianSanitizer.sanitizeMetadata(it) }

        val payload = MeshArtifactPayload(
            correlationId = cleanCorrelationId,
            sourceDevice = SOURCE_DEVICE_ANDROID,
            mode = mode,
            status = status,
            summary = safeSummary,
            structuredPayloadJson = safePayloadJson,
            timestampMs = timestampMs,
        )

        return MissionControlEvent(
            type = MissionControlEventType.MESH_ARTIFACT,
            timestamp = timestampMs,
            appVersion = APP_VERSION,
            deviceModel = deviceModel,
            taskRunId = taskRunId,
            goal = safeGoal,
            runMode = runMode,
            status = status.name,
            activeNode = BrainGraphNode.VERIFY,
            succeeded = status == MeshArtifactStatus.SUCCESS,
            metrics = metrics,
            finalSummary = safeSummary,
            protocolVersion = PROTOCOL_VERSION,
            correlationId = cleanCorrelationId,
            meshArtifact = payload,
        )
    }

    fun sanitizeArtifactEvent(
        event: MissionControlEvent,
        fallbackDeviceModel: String? = null,
    ): MissionControlEvent {
        val rawArtifact = event.meshArtifact ?: return event.copy(
            deviceModel = event.deviceModel ?: fallbackDeviceModel,
        )
        val safeSummary = GuardianSanitizer.sanitizeMetadata(rawArtifact.summary)
        val safePayloadJson = GuardianSanitizer.sanitizeJson(rawArtifact.structuredPayloadJson)
        val cleanCorrelationId = (rawArtifact.correlationId ?: event.correlationId)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val safeArtifact = rawArtifact.copy(
            correlationId = cleanCorrelationId,
            sourceDevice = SOURCE_DEVICE_ANDROID,
            summary = safeSummary,
            structuredPayloadJson = safePayloadJson,
        )
        return event.copy(
            protocolVersion = event.protocolVersion ?: PROTOCOL_VERSION,
            deviceModel = event.deviceModel ?: fallbackDeviceModel,
            goal = event.goal?.let { GuardianSanitizer.sanitizeMetadata(it) },
            finalSummary = safeSummary,
            errorMessage = event.errorMessage?.let { GuardianSanitizer.sanitizeMetadata(it) },
            correlationId = cleanCorrelationId,
            meshArtifact = safeArtifact,
        )
    }

    fun fromMissionOutcome(
        correlationId: String?,
        goal: String,
        mode: AgentRunMode,
        startedAtMs: Long,
        finishedAtMs: Long,
        cancelled: Boolean,
        finalState: AgentRunUiState,
        stepHistory: List<StepHistoryItem>,
    ): MissionControlEvent {
        val artifactStatus = when {
            cancelled || finalState.status == AgentState.CANCELLED -> MeshArtifactStatus.CANCELLED
            finalState.status == AgentState.COMPLETED -> MeshArtifactStatus.SUCCESS
            else -> MeshArtifactStatus.FAILED
        }
        val effectiveAgentState = if (cancelled && finalState.status != AgentState.CANCELLED) {
            AgentState.CANCELLED.name
        } else {
            finalState.status.name
        }
        val report = finalState.researchComparison
        val kind = if (mode == AgentRunMode.RESEARCH_COMPARE || report != null) {
            AgentRunMode.RESEARCH_COMPARE.name
        } else {
            "MISSION"
        }
        val durationMs = (finishedAtMs - startedAtMs).coerceAtLeast(0L)
        val stepSummaries = stepHistory.takeLast(MAX_STEP_SUMMARIES).map { item ->
            val outcomeSuffix = if (item.succeeded) "" else " [FAILED]"
            val detail = item.text?.takeIf { it.isNotBlank() }?.let { " '${it.take(80)}'" }.orEmpty()
            "Step ${item.stepNumber}: ${item.action.name}$detail$outcomeSuffix"
        }
        val structured = MeshArtifactStructuredPayload(
            kind = kind,
            taskRunId = finalState.taskRunId,
            goal = goal,
            agentState = effectiveAgentState,
            totalSteps = finalState.maxSteps,
            completedSteps = finalState.currentStep,
            zeroTokenSteps = finalState.zeroTokenSteps,
            healedByAiSteps = finalState.healedSteps,
            visionFallbackSteps = finalState.visionSteps,
            durationMs = durationMs,
            topPick = report?.topPick,
            researchComparison = report,
            stepSummaries = stepSummaries,
            errorMessage = finalState.errorMessage,
        )
        val rawSummary = when (artifactStatus) {
            MeshArtifactStatus.SUCCESS ->
                finalState.finalSummary?.takeIf { it.isNotBlank() }
                    ?: report?.recommendationSummary?.takeIf { it.isNotBlank() }
                    ?: "Misi '$goal' selesai (${finalState.currentStep} langkah)."
            MeshArtifactStatus.CANCELLED ->
                finalState.errorMessage?.takeIf { it.isNotBlank() }
                    ?: "Misi '$goal' dibatalkan."
            MeshArtifactStatus.FAILED ->
                finalState.errorMessage?.takeIf { it.isNotBlank() }
                    ?: "Misi '$goal' gagal (${effectiveAgentState})."
        }
        val encodedStructured = payloadJson.encodeToString(structured)
        return createArtifactEvent(
            correlationId = correlationId,
            mode = mode.name,
            status = artifactStatus,
            summary = rawSummary,
            structuredPayloadJson = encodedStructured,
            timestampMs = finishedAtMs,
            taskRunId = finalState.taskRunId,
            goal = goal,
            runMode = mode,
            metrics = MissionControlMetrics(
                currentStep = finalState.currentStep,
                maxSteps = finalState.maxSteps,
                zeroTokenSteps = finalState.zeroTokenSteps,
                healedSteps = finalState.healedSteps,
                visionSteps = finalState.visionSteps,
            ),
        )
    }

    fun fromSkillReplayOutcome(
        correlationId: String?,
        skillId: Long,
        startedAtMs: Long,
        finishedAtMs: Long,
        cancelled: Boolean,
        replayResult: SkillReplayResult?,
        finalState: AgentRunUiState,
        stepSummaries: List<String>,
    ): MissionControlEvent {
        val artifactStatus = when {
            cancelled || finalState.status == AgentState.CANCELLED -> MeshArtifactStatus.CANCELLED
            replayResult?.succeeded == true || finalState.status == AgentState.COMPLETED -> MeshArtifactStatus.SUCCESS
            else -> MeshArtifactStatus.FAILED
        }
        val effectiveAgentState = if (cancelled && finalState.status != AgentState.CANCELLED) {
            AgentState.CANCELLED.name
        } else {
            finalState.status.name
        }
        val resolvedSkillName = replayResult?.skillName
            ?: finalState.activeSkillName
            ?: "Skill #$skillId"
        val resolvedGoal = finalState.goal.takeIf { it.isNotBlank() } ?: "[Skill] $resolvedSkillName"
        val totalSteps = replayResult?.totalSteps ?: finalState.maxSteps
        val completedSteps = replayResult?.completedSteps ?: finalState.currentStep
        val zeroTokenSteps = replayResult?.zeroTokenSteps ?: finalState.zeroTokenSteps
        val healedByAiSteps = replayResult?.healedByAiSteps ?: finalState.healedSteps
        val visionFallbackSteps = replayResult?.visionFallbackSteps ?: finalState.visionSteps
        val durationMs = replayResult?.durationMs ?: (finishedAtMs - startedAtMs).coerceAtLeast(0L)
        val errorMessage = replayResult?.errorMessage ?: finalState.errorMessage

        val structured = MeshArtifactStructuredPayload(
            kind = MODE_SKILL_REPLAY,
            taskRunId = finalState.taskRunId,
            goal = resolvedGoal,
            skillId = replayResult?.skillId ?: skillId,
            skillName = resolvedSkillName,
            agentState = effectiveAgentState,
            totalSteps = totalSteps,
            completedSteps = completedSteps,
            zeroTokenSteps = zeroTokenSteps,
            healedByAiSteps = healedByAiSteps,
            visionFallbackSteps = visionFallbackSteps,
            durationMs = durationMs,
            stepSummaries = stepSummaries.takeLast(MAX_STEP_SUMMARIES),
            errorMessage = errorMessage,
        )
        val rawSummary = when (artifactStatus) {
            MeshArtifactStatus.SUCCESS ->
                replayResult?.summary?.takeIf { it.isNotBlank() }
                    ?: finalState.finalSummary?.takeIf { it.isNotBlank() }
                    ?: "Skill '$resolvedSkillName' selesai ($completedSteps/$totalSteps langkah)."
            MeshArtifactStatus.CANCELLED ->
                errorMessage?.takeIf { it.isNotBlank() }
                    ?: "Skill '$resolvedSkillName' dibatalkan."
            MeshArtifactStatus.FAILED ->
                errorMessage?.takeIf { it.isNotBlank() }
                    ?: "Skill '$resolvedSkillName' gagal ($effectiveAgentState)."
        }
        val encodedStructured = payloadJson.encodeToString(structured)
        return createArtifactEvent(
            correlationId = correlationId,
            mode = MODE_SKILL_REPLAY,
            status = artifactStatus,
            summary = rawSummary,
            structuredPayloadJson = encodedStructured,
            timestampMs = finishedAtMs,
            taskRunId = finalState.taskRunId,
            goal = resolvedGoal,
            runMode = AgentRunMode.AUTO_ACT,
            metrics = MissionControlMetrics(
                currentStep = completedSteps,
                maxSteps = totalSteps,
                zeroTokenSteps = zeroTokenSteps,
                healedSteps = healedByAiSteps,
                visionSteps = visionFallbackSteps,
            ),
        )
    }
}
