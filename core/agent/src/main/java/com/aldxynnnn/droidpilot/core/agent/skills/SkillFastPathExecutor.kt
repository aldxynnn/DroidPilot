package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.skills.SemanticMatcher
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.RecoveryPlan
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.delay

internal sealed interface FastStepOutcome {
    data class Succeeded(val nextScreen: CompressedScreen?) : FastStepOutcome
    data class NeedsSelfHealing(val latestScreen: CompressedScreen, val reason: String) : FastStepOutcome
    data class Blocked(val reason: String) : FastStepOutcome
    data class Cancelled(val reason: String) : FastStepOutcome
}

internal sealed interface ActionSafetyOutcome {
    data class Approved(val safetyStatus: String) : ActionSafetyOutcome
    data class Blocked(val reason: String) : ActionSafetyOutcome
    data class Denied(val reason: String) : ActionSafetyOutcome
}

/**
 * Menjalankan langkah replay Skill secara deterministik (0-token) melalui [SemanticMatcher],
 * menegakkan gerbang keamanan [SafetyEvaluator], dan memverifikasi diff layar pasca-aksi.
 */
internal class SkillFastPathExecutor(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val safetyEvaluator: SafetyEvaluator,
    private val semanticMatcher: SemanticMatcher,
    private val actionVerificationEngine: ActionVerificationEngine,
    private val loadingToleranceDelayMs: Long,
) {
    suspend fun attemptFastDeterministicStep(
        step: SkillStepEntity,
        stepPosition: Int,
        totalSteps: Int,
        selector: SemanticSelector,
        resolvedText: String?,
        skillTargetPackage: String,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        stepDelayMs: Long,
        dismissedPopupKeys: MutableSet<String>,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        logStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?) -> Unit,
    ): FastStepOutcome {
        val requiresElement = when (step.actionType) {
            AgentActionType.CLICK,
            AgentActionType.TYPE,
            -> true
            AgentActionType.SCROLL_DOWN,
            AgentActionType.SCROLL_UP,
            -> !selector.isEmpty
            else -> false
        }

        if (!requiresElement) {
            return executeNonElementStep(
                step, stepPosition, totalSteps, resolvedText, skillTargetPackage,
                screen, blockedPackages, stepDelayMs, onUiStateUpdate, awaitUserConfirmation, logStep,
            )
        }

        val match = semanticMatcher.findBestMatch(
            selector = selector,
            screen = screen,
            expectedAction = step.actionType,
        ) ?: return FastStepOutcome.NeedsSelfHealing(
            latestScreen = screen,
            reason = "Elemen '${selector.humanLabel()}' tidak ditemukan oleh SemanticMatcher di ${screen.packageName}.",
        )

        val matchedLabel = resolveSkillTargetLabel(screen, match.node.id) ?: selector.humanLabel()
        val fastAction = AgentAction(
            thought = "Fast Replay (0-Token, skor=${match.score.toInt()}): ${step.actionType.name} pada '$matchedLabel'.",
            action = step.actionType,
            targetNodeId = match.node.id,
            text = if (step.actionType == AgentActionType.TYPE) resolvedText.orEmpty() else null,
            requiresConfirmation = step.isSensitive,
        )

        val safety = evaluateActionWithSafetyGate(fastAction, screen, blockedPackages, awaitUserConfirmation)
        return when (safety) {
            is ActionSafetyOutcome.Blocked -> FastStepOutcome.Blocked(safety.reason)
            is ActionSafetyOutcome.Denied -> FastStepOutcome.Cancelled(safety.reason)
            is ActionSafetyOutcome.Approved -> {
                onUiStateUpdate {
                    it.copy(
                        phase = AgentPhase.FAST_LOCAL,
                        lastThought = fastAction.thought,
                        lastActionSummary = "0-Token • ${step.actionType.name} '$matchedLabel'",
                    )
                }
                val exec = actionExecutor.execute(fastAction)
                logStep(
                    screen,
                    fastAction,
                    matchedLabel,
                    if (safety.safetyStatus == "ALLOWED") "SKILL_FAST_LOCAL" else safety.safetyStatus,
                    exec.isSuccess,
                    exec.exceptionOrNull()?.message,
                )
                if (exec.isFailure) {
                    return FastStepOutcome.NeedsSelfHealing(
                        latestScreen = screen,
                        reason = "Eksekusi deterministik pada '$matchedLabel' gagal: ${exec.exceptionOrNull()?.message ?: "error"}",
                    )
                }
                if (stepDelayMs > 0L) delay(stepDelayMs)
                verifyPostAction(fastAction, matchedLabel, screen, stepDelayMs, dismissedPopupKeys, awaitUserConfirmation)
            }
        }
    }

    private suspend fun executeNonElementStep(
        step: SkillStepEntity,
        stepPosition: Int,
        totalSteps: Int,
        resolvedText: String?,
        skillTargetPackage: String,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        stepDelayMs: Long,
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        logStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?) -> Unit,
    ): FastStepOutcome {
        val actionText = when (step.actionType) {
            AgentActionType.OPEN_APP -> resolvedText?.takeIf { it.isNotBlank() } ?: skillTargetPackage
            else -> resolvedText
        }
        val directAction = AgentAction(
            thought = "Fast Replay (0-Token) langkah $stepPosition/$totalSteps: ${step.actionType.name}",
            action = step.actionType,
            text = actionText,
            requiresConfirmation = step.isSensitive,
        )
        return when (val safety = evaluateActionWithSafetyGate(directAction, screen, blockedPackages, awaitUserConfirmation)) {
            is ActionSafetyOutcome.Blocked -> FastStepOutcome.Blocked(safety.reason)
            is ActionSafetyOutcome.Denied -> FastStepOutcome.Cancelled(safety.reason)
            is ActionSafetyOutcome.Approved -> {
                onUiStateUpdate {
                    it.copy(
                        phase = AgentPhase.FAST_LOCAL,
                        lastThought = directAction.thought,
                        lastActionSummary = "0-Token • ${directAction.action.name} ${actionText.orEmpty()}".trim(),
                    )
                }
                val exec = actionExecutor.execute(directAction)
                val blockedDirect = exec.exceptionOrNull() as? BlockedPackageLaunchException
                logStep(
                    screen,
                    directAction,
                    actionText,
                    when {
                        blockedDirect != null -> "BLOCKED_BY_SAFETY"
                        safety.safetyStatus == "ALLOWED" -> "SKILL_FAST_LOCAL"
                        else -> safety.safetyStatus
                    },
                    exec.isSuccess,
                    exec.exceptionOrNull()?.message,
                )
                if (blockedDirect != null) return FastStepOutcome.Blocked(blockedDirect.message)
                if (exec.isFailure) {
                    return FastStepOutcome.NeedsSelfHealing(
                        latestScreen = screen,
                        reason = "Aksi ${step.actionType.name} gagal: ${exec.exceptionOrNull()?.message ?: "error"}",
                    )
                }
                if (stepDelayMs > 0L) delay(stepDelayMs)
                FastStepOutcome.Succeeded(screenObserver.captureScreen())
            }
        }
    }

    private suspend fun verifyPostAction(
        fastAction: AgentAction,
        matchedLabel: String,
        screen: CompressedScreen,
        stepDelayMs: Long,
        dismissedPopupKeys: MutableSet<String>,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
    ): FastStepOutcome {
        if (!actionVerificationEngine.requiresScreenMutation(fastAction.action)) {
            return FastStepOutcome.Succeeded(screenObserver.captureScreen())
        }
        var postScreen = screenObserver.captureScreen() ?: return FastStepOutcome.Succeeded(null)
        var diff = actionVerificationEngine.diff(screen, postScreen)
        if (!diff.changed && loadingToleranceDelayMs > 0L) {
            delay(loadingToleranceDelayMs)
            postScreen = screenObserver.captureScreen() ?: postScreen
            diff = actionVerificationEngine.diff(screen, postScreen)
        }
        if (diff.changed) return FastStepOutcome.Succeeded(postScreen)

        val recoveryPlan = actionVerificationEngine.evaluatePostAction(
            action = fastAction,
            beforeScreen = screen,
            afterScreen = postScreen,
            dismissedPopupKeys = dismissedPopupKeys,
            allowLocalScrollRecovery = false,
        )
        return when (recoveryPlan) {
            is RecoveryPlan.VerifiedChanged -> FastStepOutcome.Succeeded(postScreen)
            is RecoveryPlan.DismissBlockingPopup -> {
                dismissedPopupKeys += "${postScreen.screenHash}:${recoveryPlan.targetNodeId}"
                actionExecutor.execute(recoveryPlan.action)
                if (stepDelayMs > 0L) delay(stepDelayMs)
                val refreshed = screenObserver.captureScreen() ?: postScreen
                FastStepOutcome.NeedsSelfHealing(
                    latestScreen = refreshed,
                    reason = "Pop-up '${recoveryPlan.matchedLabel}' sempat menghalangi aksi pada '$matchedLabel'.",
                )
            }
            is RecoveryPlan.PauseForSensitivePopup -> {
                val approved = awaitUserConfirmation(
                    recoveryPlan.pause.action,
                    recoveryPlan.pause.reason,
                    recoveryPlan.pause.matchedKeyword,
                    recoveryPlan.pause.targetLabel,
                )
                if (!approved) {
                    FastStepOutcome.Cancelled("Dibatalkan oleh pengguna pada dialog sensitif pasca-aksi.")
                } else {
                    dismissedPopupKeys += "${postScreen.screenHash}:${recoveryPlan.pause.targetNodeId}"
                    postScreen.nodes.forEach { node ->
                        dismissedPopupKeys += "${postScreen.screenHash}:${node.id}"
                    }
                    FastStepOutcome.Succeeded(postScreen)
                }
            }
            is RecoveryPlan.TrySelectiveScroll,
            is RecoveryPlan.ReplanWithFailureContext,
            -> FastStepOutcome.NeedsSelfHealing(
                latestScreen = postScreen,
                reason = "ActionVerificationEngine mendeteksi layar tidak berubah setelah ${fastAction.action.name} pada '$matchedLabel'.",
            )
        }
    }

    suspend fun evaluateActionWithSafetyGate(
        action: AgentAction,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        visionMarks: List<SetOfMarkItem> = emptyList(),
    ): ActionSafetyOutcome {
        val verdict = if (safetyEvaluator is SafetyGuard) {
            safetyEvaluator.evaluateAction(action, screen, blockedPackages, visionMarks)
        } else {
            safetyEvaluator.evaluateAction(action, screen)
        }

        return when (verdict) {
            SafetyVerdict.Allow -> ActionSafetyOutcome.Approved("ALLOWED")
            is SafetyVerdict.Block -> ActionSafetyOutcome.Blocked(verdict.reason)
            is SafetyVerdict.RequireConfirmation -> {
                val targetLabel = if (action.isSyntheticMark) {
                    action.targetMarkLabel?.takeIf { it.isNotBlank() }
                        ?: action.targetMarkId?.let { "Marker [$it]" }
                } else {
                    resolveSkillTargetLabel(screen, action.targetNodeId)
                        ?: action.targetMarkLabel?.takeIf { it.isNotBlank() }
                }
                val approved = awaitUserConfirmation(action, verdict.reason, verdict.matchedKeyword, targetLabel)
                if (approved) {
                    val tag = if (verdict.matchedKeyword != null) "CONFIRMED_KEYWORD_GATE" else "CONFIRMED_BY_USER"
                    ActionSafetyOutcome.Approved(tag)
                } else {
                    ActionSafetyOutcome.Denied("Aksi sensitif dibatalkan oleh pengguna di Safety Gate.")
                }
            }
        }
    }

    fun resolveStepInputText(step: SkillStepEntity, parameters: Map<String, String>): String? {
        val paramKey = step.parameterKey?.trim()?.takeIf { it.isNotEmpty() }
        val rawInput = step.inputText
        if (rawInput != null) {
            val substituted = SkillParameterUtils.substitute(rawInput, parameters)
            if (substituted != rawInput) return substituted
        }
        if (paramKey != null) {
            val directMatch = parameters.entries.firstOrNull { it.key.equals(paramKey, ignoreCase = true) }?.value
            if (!directMatch.isNullOrEmpty()) return directMatch
        }
        return rawInput
    }
}

internal fun resolveSkillTargetLabel(screen: CompressedScreen, targetNodeId: Int?): String? {
    if (targetNodeId == null) return null
    val node = screen.nodes.firstOrNull { it.id == targetNodeId } ?: return null
    return node.text?.takeIf { it.isNotBlank() }
        ?: node.desc?.takeIf { it.isNotBlank() }
        ?: node.role
}
