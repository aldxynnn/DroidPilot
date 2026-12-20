package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.SkillReplayResult
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import kotlinx.coroutines.delay

internal data class StartNormOutcome(val screen: CompressedScreen, val blockedReason: String? = null)
internal data class PopupLoopOutcome(val screen: CompressedScreen, val cancelled: Boolean = false)

/**
 * Helper pra-langkah (normalisasi layar awal, intersep pop-up jinak) dan pembentuk event telemetri
 * untuk [SkillReplayEngine].
 */
internal class SkillPreStepHelper(
    private val actionExecutor: UiActionExecutor,
    private val startStateNormalizer: StartStateNormalizer,
    private val popupInterceptor: LocalPopupInterceptor,
    private val observeScreenWithRetry: suspend () -> CompressedScreen?,
    private val clock: () -> Long,
) {
    suspend fun tryNormalizeStart(
        firstActionType: AgentActionType,
        targetPackage: String,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        stepDelayMs: Long,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        logStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?) -> Unit,
    ): StartNormOutcome {
        if (firstActionType == AgentActionType.OPEN_APP || targetPackage.isBlank()) return StartNormOutcome(screen)
        val startAction = when (val decision = startStateNormalizer.evaluate("buka $targetPackage", screen, blockedPackages)) {
            is StartNormalizationDecision.LaunchTargetApp -> decision.action
            is StartNormalizationDecision.ReturnHome -> decision.action
            StartNormalizationDecision.AlreadyNormalized -> null
        } ?: return StartNormOutcome(screen)

        onUiStateUpdate {
            it.copy(phase = AgentPhase.FAST_LOCAL, lastThought = startAction.thought, lastActionSummary = "0-Token • Buka $targetPackage")
        }
        val exec = actionExecutor.execute(startAction)
        val blocked = exec.exceptionOrNull() as? BlockedPackageLaunchException
        logStep(
            screen,
            startAction,
            targetPackage,
            if (blocked != null) "BLOCKED_BY_SAFETY" else "FAST_LOCAL_NORMALIZER",
            exec.isSuccess,
            exec.exceptionOrNull()?.message,
        )
        if (blocked != null) return StartNormOutcome(screen, blocked.message)
        if (stepDelayMs > 0L) delay(stepDelayMs)
        return StartNormOutcome(observeScreenWithRetry() ?: screen)
    }

    suspend fun handleLocalPopups(
        initialScreen: CompressedScreen,
        dismissedPopupKeys: MutableSet<String>,
        stepDelayMs: Long,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        logStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?) -> Unit,
    ): PopupLoopOutcome {
        var screen = initialScreen
        var attempts = 0
        while (attempts < MAX_POPUP_DISMISSALS_PER_STEP) {
            when (val popupResult = popupInterceptor.inspect(screen, dismissedPopupKeys)) {
                is PopupInterceptResult.DismissLocally -> {
                    attempts++
                    dismissedPopupKeys += "${screen.screenHash}:${popupResult.targetNodeId}"
                    onUiStateUpdate {
                        it.copy(
                            phase = AgentPhase.FAST_LOCAL,
                            lastThought = popupResult.action.thought,
                            lastActionSummary = "0-Token • Tutup '${popupResult.matchedLabel}'",
                        )
                    }
                    val exec = actionExecutor.execute(popupResult.action)
                    logStep(screen, popupResult.action, popupResult.matchedLabel, "FAST_LOCAL_POPUP", exec.isSuccess, exec.exceptionOrNull()?.message)
                    if (stepDelayMs > 0L) delay(stepDelayMs)
                    screen = observeScreenWithRetry() ?: break
                }
                is PopupInterceptResult.RequireSafetyPause -> {
                    val approved = awaitUserConfirmation(
                        popupResult.action, popupResult.reason, popupResult.matchedKeyword, popupResult.targetLabel,
                    )
                    if (!approved) return PopupLoopOutcome(screen, cancelled = true)
                    screen.nodes.forEach { dismissedPopupKeys += "${screen.screenHash}:${it.id}" }
                    break
                }
                PopupInterceptResult.None -> break
            }
        }
        return PopupLoopOutcome(screen)
    }

    fun buildStepEvent(
        taskRunId: Long,
        taskGoalLabel: String,
        recordedLogStepNumber: Int,
        completedSteps: Int,
        totalSteps: Int,
        zeroTokenSteps: Int,
        healedByAiSteps: Int,
        visionFallbackSteps: Int,
        action: AgentAction,
        targetLabel: String?,
        safetyStatus: String,
        succeeded: Boolean,
        durationMs: Long,
    ): MissionControlEvent = MissionControlEvent(
        type = MissionControlEventType.STEP_LOG,
        timestamp = clock(),
        taskRunId = taskRunId.takeIf { it > 0L },
        goal = taskGoalLabel,
        activeNode = when {
            safetyStatus.contains("NORMALIZER") -> BrainGraphNode.START_NORMALIZER
            safetyStatus.contains("POPUP") -> BrainGraphNode.POPUP_GUARD
            safetyStatus.contains("VISION") -> BrainGraphNode.VISION_FALLBACK
            safetyStatus.contains("SELF_HEAL") -> BrainGraphNode.AI_PLAN
            else -> BrainGraphNode.FAST_REPLAY
        },
        targetLabel = targetLabel,
        thought = action.thought,
        actionType = action.action,
        stepSource = when {
            safetyStatus.contains("VISION") -> StepTelemetrySource.VISION_SOM
            safetyStatus.contains("SELF_HEAL") -> StepTelemetrySource.AI_HEALED
            safetyStatus.startsWith("CONFIRMED") -> StepTelemetrySource.SAFETY
            else -> StepTelemetrySource.ZERO_TOKEN
        },
        stepNumber = recordedLogStepNumber,
        durationMs = durationMs,
        succeeded = succeeded,
        metrics = MissionControlMetrics(
            currentStep = completedSteps,
            maxSteps = totalSteps,
            zeroTokenSteps = zeroTokenSteps,
            healedSteps = healedByAiSteps,
            visionSteps = visionFallbackSteps,
        ),
    )

    fun failMissingSkill(
        skillId: Long,
        message: String,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        skillName: String = "Skill #$skillId",
    ): SkillReplayResult {
        onUiStateUpdate { it.copy(status = AgentState.FAILED, phase = AgentPhase.FAILED, errorMessage = message) }
        return SkillReplayResult(
            skillId = skillId,
            skillName = skillName,
            succeeded = false,
            totalSteps = 0,
            completedSteps = 0,
            zeroTokenSteps = 0,
            healedByAiSteps = 0,
            durationMs = 0L,
            errorMessage = message,
        )
    }

    companion object {
        private const val MAX_POPUP_DISMISSALS_PER_STEP = 2
    }
}
