package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.skills.SemanticMatcher
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmClientException
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import kotlinx.coroutines.delay

internal sealed interface SelfHealOutcome {
    data class Healed(
        val healedStepId: Long?,
        val usedVision: Boolean,
        val nextScreen: CompressedScreen?,
    ) : SelfHealOutcome

    data class Aborted(
        val reason: String,
        val finalStatus: AgentState = AgentState.FAILED,
        val taskStatus: TaskStatus = TaskStatus.FAILED,
        val phase: AgentPhase = if (finalStatus == AgentState.BLOCKED_BY_SAFETY) AgentPhase.SAFETY_PAUSE else AgentPhase.FAILED,
    ) : SelfHealOutcome
}

/**
 * Menangani pemulihan AI Self-Healing (termasuk eskalasi Vision SoM) saat selector Skill
 * mengalami UI drift, memvalidasi aksi lewat Safety Gate, lalu menyimpan selector baru ke store.
 */
internal class SkillSelfHealer(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val planner: AgentPlanner,
    private val settingsProvider: AgentSettingsProvider,
    private val skillStore: SkillStore,
    private val fastPathExecutor: SkillFastPathExecutor,
    private val visionCapturer: VisionScreenCapturer?,
    private val visionFallbackPolicy: VisionFallbackPolicy,
) {
    private data class HealAttemptResult(
        val planResponse: LlmPlanResponse,
        val action: AgentAction,
        val isVisionAttempt: Boolean,
        val visionMarks: List<SetOfMarkItem>,
    )

    suspend fun healStep(
        skillName: String,
        step: SkillStepEntity,
        stepPosition: Int,
        totalSteps: Int,
        selector: SemanticSelector,
        resolvedText: String?,
        healScreen: CompressedScreen,
        initialReason: String,
        liveSettings: AppSettings,
        history: List<StepHistoryItem>,
        initialConsecutiveTextFailures: Int,
        onConsecutiveTextFailuresChanged: (Int) -> Unit,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        logStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?) -> Unit,
    ): SelfHealOutcome {
        val healingContext = buildSelfHealingContext(skillName, stepPosition, totalSteps, step, selector, resolvedText, initialReason)
        val healingGoal = buildSelfHealingGoal(skillName, step, selector, resolvedText)
        val maxAttemptsForStep = if (visionCapturer != null) 3 else 1
        var consecutiveTextFailures = initialConsecutiveTextFailures
        var lastHealFailureReason = initialReason

        for (attempt in 1..maxAttemptsForStep) {
            val attemptResult = try {
                requestHealedAction(
                    attempt = attempt,
                    selector = selector,
                    healScreen = healScreen,
                    healReason = initialReason,
                    lastHealFailureReason = lastHealFailureReason,
                    healingGoal = healingGoal,
                    healingContext = healingContext,
                    stepPosition = stepPosition,
                    totalSteps = totalSteps,
                    liveSettings = liveSettings,
                    history = history,
                    consecutiveTextFailures = consecutiveTextFailures,
                    onUiStateUpdate = onUiStateUpdate,
                )
            } catch (quotaError: LlmClientException.QuotaExceededException) {
                settingsProvider.updateRemainingDailyQuota(0)
                onUiStateUpdate { it.copy(remainingDailyQuota = 0) }
                return SelfHealOutcome.Aborted(reason = quotaError.message)
            } catch (llmError: LlmClientException) {
                return SelfHealOutcome.Aborted(reason = "Self-Healing gagal: ${llmError.message}")
            }

            if (attemptResult.planResponse.remainingDailyQuota != null) {
                settingsProvider.updateRemainingDailyQuota(attemptResult.planResponse.remainingDailyQuota)
            }

            val healedAction = applyStepConstraints(step, attemptResult.action, resolvedText)
            if (healedAction.action == AgentActionType.FAIL) {
                val failReason = healedAction.text?.takeIf { it.isNotBlank() } ?: healedAction.thought
                lastHealFailureReason = failReason
                if (!attemptResult.isVisionAttempt) {
                    consecutiveTextFailures++
                    onConsecutiveTextFailuresChanged(consecutiveTextFailures)
                    if (attempt < maxAttemptsForStep) continue
                }
                return SelfHealOutcome.Aborted(reason = "Self-Healing AI tidak menemukan pengganti: $failReason")
            }

            if (healedAction.action == AgentActionType.DONE) {
                onConsecutiveTextFailuresChanged(0)
                logStep(
                    healScreen, healedAction, null,
                    if (attemptResult.isVisionAttempt) "SKILL_VISION_FALLBACK" else "SKILL_SELF_HEALED",
                    true, null,
                )
                onUiStateUpdate {
                    it.copy(remainingDailyQuota = attemptResult.planResponse.remainingDailyQuota ?: it.remainingDailyQuota)
                }
                return SelfHealOutcome.Healed(healedStepId = null, usedVision = attemptResult.isVisionAttempt, nextScreen = null)
            }

            val safetyCheck = fastPathExecutor.evaluateActionWithSafetyGate(
                action = healedAction,
                screen = healScreen,
                blockedPackages = liveSettings.blockedPackages,
                awaitUserConfirmation = awaitUserConfirmation,
                visionMarks = attemptResult.visionMarks,
            )
            when (safetyCheck) {
                is ActionSafetyOutcome.Blocked -> return SelfHealOutcome.Aborted(
                    reason = safetyCheck.reason,
                    finalStatus = AgentState.BLOCKED_BY_SAFETY,
                    taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                )
                is ActionSafetyOutcome.Denied -> return SelfHealOutcome.Aborted(
                    reason = safetyCheck.reason,
                    finalStatus = AgentState.CANCELLED,
                    taskStatus = TaskStatus.CANCELLED,
                    phase = AgentPhase.IDLE,
                )
                is ActionSafetyOutcome.Approved -> Unit
            }

            val healedTargetLabel = resolveHealedTargetLabel(healScreen, healedAction)
            onUiStateUpdate {
                it.copy(
                    phase = if (attemptResult.isVisionAttempt) AgentPhase.VISION_FALLBACK else AgentPhase.RECOVERING,
                    lastThought = healedAction.thought,
                    lastActionSummary = if (attemptResult.isVisionAttempt) {
                        "Vision SoM • ${healedAction.action.name} ${healedTargetLabel ?: ""}".trim()
                    } else {
                        "Self-Healed • ${healedAction.action.name} ${healedTargetLabel ?: ""}".trim()
                    },
                    remainingDailyQuota = attemptResult.planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                )
            }

            val execResult = actionExecutor.execute(healedAction)
            val blockedHeal = execResult.exceptionOrNull() as? BlockedPackageLaunchException
            logStep(
                healScreen,
                healedAction,
                healedTargetLabel,
                when {
                    blockedHeal != null -> "BLOCKED_BY_SAFETY"
                    attemptResult.isVisionAttempt -> "SKILL_VISION_FALLBACK"
                    else -> "SKILL_SELF_HEALED"
                },
                execResult.isSuccess,
                execResult.exceptionOrNull()?.message,
            )

            if (blockedHeal != null) {
                return SelfHealOutcome.Aborted(
                    reason = blockedHeal.message,
                    finalStatus = AgentState.BLOCKED_BY_SAFETY,
                    taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                )
            }
            if (execResult.isFailure) {
                val err = execResult.exceptionOrNull()?.message ?: "eksekusi self-healing gagal"
                lastHealFailureReason = err
                if (!attemptResult.isVisionAttempt) {
                    consecutiveTextFailures++
                    onConsecutiveTextFailuresChanged(consecutiveTextFailures)
                    if (attempt < maxAttemptsForStep) continue
                }
                return SelfHealOutcome.Aborted(reason = "Langkah $stepPosition gagal dieksekusi setelah Self-Healing: $err")
            }

            val healedStepId = persistUpdatedSelectorIfPossible(step.id, healScreen, healedAction)
            onConsecutiveTextFailuresChanged(0)
            if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
            return SelfHealOutcome.Healed(
                healedStepId = healedStepId,
                usedVision = attemptResult.isVisionAttempt,
                nextScreen = screenObserver.captureScreen(),
            )
        }

        return SelfHealOutcome.Aborted(reason = "Self-Healing gagal pada langkah $stepPosition: $lastHealFailureReason")
    }

    private suspend fun requestHealedAction(
        attempt: Int,
        selector: SemanticSelector,
        healScreen: CompressedScreen,
        healReason: String,
        lastHealFailureReason: String,
        healingGoal: String,
        healingContext: String,
        stepPosition: Int,
        totalSteps: Int,
        liveSettings: AppSettings,
        history: List<StepHistoryItem>,
        consecutiveTextFailures: Int,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
    ): HealAttemptResult {
        val visionDecision = visionFallbackPolicy.evaluate(healScreen, consecutiveTextFailures)
        if (visionDecision.shouldTrigger && visionCapturer != null) {
            onUiStateUpdate {
                it.copy(
                    phase = AgentPhase.VISION_FALLBACK,
                    lastThought = "Vision SoM: ${visionDecision.reason}",
                    lastActionSummary = "Vision • Set-of-Mark '${selector.humanLabel()}'",
                )
            }
            val visionPayload = visionCapturer.captureAnnotatedScreen(healScreen, visionDecision.reason)
            if (visionPayload != null) {
                val resp = planner.planNextActionWithVision(
                    liveSettings.llmConfig, healingGoal, healScreen, visionPayload,
                    history, stepPosition, totalSteps, healingContext,
                )
                val resolved = visionFallbackPolicy.resolveActionFromMarks(resp.action, healScreen, visionPayload)
                return HealAttemptResult(resp, resolved, true, visionPayload.marks)
            }
        }

        onUiStateUpdate {
            it.copy(
                phase = AgentPhase.RECOVERING,
                lastThought = "Self-Healing AI: $healReason",
                lastActionSummary = "Recovering • AI mencari '${selector.humanLabel()}'",
            )
        }
        val context = if (attempt > 1) {
            "$healingContext (Retry #$attempt after text self-heal failure: $lastHealFailureReason)"
        } else {
            healingContext
        }
        val resp = planner.planNextActionWithContext(
            liveSettings.llmConfig, healingGoal, healScreen, history, stepPosition, totalSteps, context,
        )
        return HealAttemptResult(resp, resp.action, false, emptyList())
    }

    private suspend fun persistUpdatedSelectorIfPossible(
        stepId: Long,
        healScreen: CompressedScreen,
        healedAction: AgentAction,
    ): Long? {
        val healedNode = if (healedAction.isSyntheticMark) {
            null
        } else {
            healedAction.targetNodeId?.let { id -> healScreen.nodes.firstOrNull { it.id == id } }
        } ?: return null
        val updatedSelector = SemanticMatcher.buildSelector(node = healedNode, packageName = healScreen.packageName)
        skillStore.updateStepSelector(stepId, SkillJsonCodec.encodeSelector(updatedSelector))
        return stepId
    }

    private fun applyStepConstraints(step: SkillStepEntity, action: AgentAction, resolvedText: String?): AgentAction {
        val forceText = step.actionType == AgentActionType.TYPE &&
            action.action == AgentActionType.TYPE &&
            !resolvedText.isNullOrBlank()
        return action.copy(
            text = if (forceText) resolvedText else action.text,
            requiresConfirmation = action.requiresConfirmation || step.isSensitive,
        )
    }

    private fun resolveHealedTargetLabel(healScreen: CompressedScreen, healedAction: AgentAction): String? = when {
        healedAction.isSyntheticMark -> {
            val markId = healedAction.targetMarkId
            val markLabel = healedAction.targetMarkLabel?.takeIf { it.isNotBlank() } ?: "Visual Target"
            if (markId != null) "[$markId] $markLabel" else markLabel
        }
        else -> resolveSkillTargetLabel(healScreen, healedAction.targetNodeId)
            ?: healedAction.targetMarkId?.let { markId ->
                val markLabel = healedAction.targetMarkLabel?.takeIf { it.isNotBlank() } ?: "Visual Target"
                "[$markId] $markLabel"
            }
            ?: healedAction.targetNodeId?.let { "Marker [$it]" }
    }

    private fun buildSelfHealingGoal(
        skillName: String,
        step: SkillStepEntity,
        selector: SemanticSelector,
        resolvedText: String?,
    ): String = buildString {
        append("Self-heal skill '$skillName': find replacement element for ")
        append(step.actionType.name)
        append(" target '").append(selector.humanLabel()).append("'")
        if (step.actionType == AgentActionType.TYPE && !resolvedText.isNullOrBlank()) {
            append(" and type '").append(resolvedText).append("'")
        }
    }

    private fun buildSelfHealingContext(
        skillName: String,
        stepPosition: Int,
        totalSteps: Int,
        step: SkillStepEntity,
        selector: SemanticSelector,
        resolvedText: String?,
        reason: String,
    ): String = buildString {
        append("[SKILL_SELF_HEAL] ")
        append("Skill='$skillName' step=$stepPosition/$totalSteps expectedAction=${step.actionType.name}. ")
        append("Original selector: resourceId=${selector.resourceId ?: "none"}, ")
        append("text=${selector.text ?: "none"}, desc=${selector.contentDescription ?: "none"}, ")
        append("class=${selector.className ?: "none"}. ")
        if (!resolvedText.isNullOrBlank()) {
            append("Required inputText='$resolvedText'. ")
        }
        append("Failure reason: $reason ")
        append("Select the best matching replacement targetNodeId on the current screen so DroidPilot can update its stored selector.")
    }
}
