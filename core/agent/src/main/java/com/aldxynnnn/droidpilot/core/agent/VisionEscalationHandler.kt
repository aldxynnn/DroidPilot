package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload

internal data class PlannedStepResult(
    val action: AgentAction,
    val targetLabel: String?,
    val usedVisionFallback: Boolean,
    val visionMarks: List<SetOfMarkItem>,
    val remainingDailyQuota: Int?,
)

/**
 * Menangani keputusan eskalasi ke Set-of-Mark (SoM) Vision fallback (API 30+),
 * pemanggilan [AgentPlanner] teks/multimodal, resolusi koordinat marker,
 * dan pembaruan label target serta sisa kuota harian.
 */
internal class VisionEscalationHandler(
    private val planner: AgentPlanner,
    private val settingsProvider: AgentSettingsProvider,
    private val visionCapturer: VisionScreenCapturer?,
    private val visionFallbackPolicy: VisionFallbackPolicy,
    private val updatePhase: (AgentPhase) -> Unit,
    private val updateUiState: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
) {
    suspend fun planStep(
        liveSettings: AppSettings,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
        consecutiveTextFailures: Int,
    ): PlannedStepResult {
        val visionDecision = visionFallbackPolicy.evaluate(
            screen = screen,
            consecutiveTextFailures = consecutiveTextFailures,
        )
        val visionPayload = if (visionDecision.shouldTrigger && visionCapturer != null) {
            updateUiState {
                it.copy(
                    phase = AgentPhase.VISION_FALLBACK,
                    lastThought = visionDecision.reason,
                    lastActionSummary = "Analyzing screen with Vision SoM...",
                )
            }
            visionCapturer.captureAnnotatedScreen(screen, visionDecision.reason)
        } else {
            null
        }

        val usedVisionFallback = visionPayload != null
        if (!usedVisionFallback) {
            updatePhase(AgentPhase.AI_PLANNING)
            updateUiState { state ->
                if (state.status == com.aldxynnnn.droidpilot.core.model.AgentState.RUNNING) {
                    state.copy(lastActionSummary = "Waiting for AI response...")
                } else {
                    state
                }
            }
        }

        val planResponse = if (visionPayload != null) {
            planner.planNextActionWithVision(
                config = liveSettings.llmConfig,
                goal = goal,
                screen = screen,
                visionPayload = visionPayload,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
                failureContext = failureContext,
            )
        } else {
            planner.planNextActionWithContext(
                config = liveSettings.llmConfig,
                goal = goal,
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
                failureContext = failureContext,
            )
        }

        if (planResponse.remainingDailyQuota != null) {
            settingsProvider.updateRemainingDailyQuota(planResponse.remainingDailyQuota)
        }

        val action = if (visionPayload != null) {
            visionFallbackPolicy.resolveActionFromMarks(
                action = planResponse.action,
                screen = screen,
                visionPayload = visionPayload,
            )
        } else {
            planResponse.action
        }

        val targetLabel = resolvePlannedTargetLabel(
            action = action,
            screen = screen,
            visionPayload = visionPayload,
            usedVisionFallback = usedVisionFallback,
        )

        return PlannedStepResult(
            action = action,
            targetLabel = targetLabel,
            usedVisionFallback = usedVisionFallback,
            visionMarks = visionPayload?.marks.orEmpty(),
            remainingDailyQuota = planResponse.remainingDailyQuota,
        )
    }

    private fun resolvePlannedTargetLabel(
        action: AgentAction,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload?,
        usedVisionFallback: Boolean,
    ): String? = when {
        action.isSyntheticMark -> {
            val markId = action.targetMarkId
            val markLabel = action.targetMarkLabel?.takeIf { it.isNotBlank() }
                ?: markId?.let { id -> visionPayload?.marks?.firstOrNull { it.markId == id }?.label }
                ?: "Visual Target"
            if (markId != null) "[$markId] $markLabel" else markLabel
        }
        else -> resolveTargetLabel(screen, action.targetNodeId)
            ?: if (usedVisionFallback) {
                val markId = action.targetMarkId ?: action.targetNodeId
                val markLabel = action.targetMarkLabel?.takeIf { it.isNotBlank() }
                    ?: markId?.let { id -> visionPayload?.marks?.firstOrNull { it.markId == id }?.label }
                    ?: "Visual Target"
                if (markId != null) "[$markId] $markLabel" else markLabel
            } else {
                null
            }
    }
}
