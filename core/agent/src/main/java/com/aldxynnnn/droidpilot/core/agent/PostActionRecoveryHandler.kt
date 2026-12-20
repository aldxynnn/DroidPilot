package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.RecoveryPlan
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import kotlinx.coroutines.delay

/**
 * Memverifikasi mutasi layar pasca-aksi melalui [ActionVerificationEngine] dan menjalankan
 * pemulihan selektif (loading tolerance, penutupan pop-up baru, jeda pop-up sensitif,
 * scroll selektif, atau eskalasi re-plan dengan konteks kegagalan).
 */
internal class PostActionRecoveryHandler(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val actionVerificationEngine: ActionVerificationEngine,
    private val safetyGateHandler: SafetyGateHandler,
    private val loadingToleranceDelayMs: Long,
    private val updatePhase: (AgentPhase) -> Unit,
    private val updateUiState: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
) {
    suspend fun verifyAndRecover(
        session: LoopSession,
        screen: CompressedScreen,
        action: AgentAction,
        liveSettings: AppSettings,
        succeeded: Boolean,
        errorMessage: String?,
        stepStartMs: Long,
    ): Boolean {
        if (action.action == AgentActionType.WAIT || action.action == AgentActionType.ASK_CONFIRMATION) return true
        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)

        if (!succeeded) {
            session.consecutiveTextFailures++
            session.pendingFailureContext =
                "PREVIOUS ACTION EXECUTION FAILED: ${action.action.name} failed with error '${errorMessage ?: "unknown"}'. Choose a different approach."
            return true
        }
        if (!actionVerificationEngine.requiresScreenMutation(action.action)) {
            session.consecutiveTextFailures = 0
            return true
        }

        var postScreen = screenObserver.captureScreen() ?: return true
        var diff = actionVerificationEngine.diff(screen, postScreen)
        if (!diff.changed && loadingToleranceDelayMs > 0L) {
            updatePhase(AgentPhase.RECOVERING)
            delay(loadingToleranceDelayMs)
            postScreen = screenObserver.captureScreen() ?: postScreen
            diff = actionVerificationEngine.diff(screen, postScreen)
        }
        if (diff.changed) {
            session.consecutiveTextFailures = 0
            session.cachedNextScreen = postScreen
            return true
        }

        updatePhase(AgentPhase.RECOVERING)
        val plan = actionVerificationEngine.evaluatePostAction(
            action, screen, postScreen, session.dismissedPopupKeys, session.scrollRecoveredHashes,
        )
        return applyRecoveryPlan(session, postScreen, plan, liveSettings, stepStartMs)
    }

    private suspend fun applyRecoveryPlan(
        session: LoopSession,
        postScreen: CompressedScreen,
        plan: RecoveryPlan,
        liveSettings: AppSettings,
        stepStartMs: Long,
    ): Boolean {
        when (plan) {
            is RecoveryPlan.VerifiedChanged -> {
                session.consecutiveTextFailures = 0
                session.cachedNextScreen = postScreen
            }
            is RecoveryPlan.DismissBlockingPopup -> {
                session.dismissedPopupKeys += "${postScreen.screenHash}:${plan.targetNodeId}"
                updateUiState {
                    it.copy(
                        phase = AgentPhase.RECOVERING,
                        lastThought = plan.action.thought,
                        lastActionSummary = "Recovering • Tutup '${plan.matchedLabel}'",
                    )
                }
                actionExecutor.execute(plan.action)
                if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                session.cachedNextScreen = screenObserver.captureScreen()
            }
            is RecoveryPlan.PauseForSensitivePopup -> {
                val approved = safetyGateHandler.awaitUserConfirmation(
                    plan.pause.action, plan.pause.reason, plan.pause.matchedKeyword, plan.pause.targetLabel,
                )
                if (!approved) {
                    safetyGateHandler.handleConfirmationDenied(
                        plan.pause.action, postScreen, plan.pause.targetLabel,
                        session.currentTaskRun, session.taskRunId, session.currentStep, stepStartMs,
                    )
                    return false
                }
                postScreen.nodes.forEach { session.dismissedPopupKeys += "${postScreen.screenHash}:${it.id}" }
                session.cachedNextScreen = postScreen
            }
            is RecoveryPlan.TrySelectiveScroll -> {
                session.scrollRecoveredHashes += postScreen.screenHash
                updateUiState {
                    it.copy(
                        phase = AgentPhase.RECOVERING,
                        lastThought = plan.action.thought,
                        lastActionSummary = "Recovering • Scroll selektif",
                    )
                }
                actionExecutor.execute(plan.action)
                if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                session.cachedNextScreen = screenObserver.captureScreen()
            }
            is RecoveryPlan.ReplanWithFailureContext -> {
                session.consecutiveTextFailures++
                session.pendingFailureContext = plan.failureContext
                updateUiState { it.copy(phase = AgentPhase.RECOVERING, lastActionSummary = "Recovering • Re-plan AI") }
                session.cachedNextScreen = postScreen
            }
        }
        return true
    }
}
