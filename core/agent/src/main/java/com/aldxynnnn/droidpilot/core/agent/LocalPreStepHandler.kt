package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import kotlinx.coroutines.delay

internal enum class LocalStepResult { PROCEED, CONTINUE_LOOP, STOP_TASK }

/**
 * Menjalankan normalisasi layar awal dan intersep pop-up jinak secara lokal (0-token)
 * sebelum langkah perencanaan LLM dieksekusi.
 */
internal class LocalPreStepHandler(
    private val actionExecutor: UiActionExecutor,
    private val startStateNormalizer: StartStateNormalizer,
    private val popupInterceptor: LocalPopupInterceptor,
    private val safetyGateHandler: SafetyGateHandler,
    private val clock: () -> Long,
    private val updateUiState: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
) {
    suspend fun tryStartNormalization(
        session: LoopSession,
        screen: CompressedScreen,
        liveSettings: AppSettings,
        stepStartMs: Long,
        recordActionStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?, Long, Boolean) -> Unit,
        onLocalStepFinished: suspend (CompressedScreen, AgentAction, String?, Int?, BrainGraphNode, Result<Unit>, Long, AppSettings) -> Unit,
    ): LocalStepResult {
        val localStartAction = when (
            val decision = startStateNormalizer.evaluate(session.goal, screen, liveSettings.blockedPackages)
        ) {
            is StartNormalizationDecision.LaunchTargetApp -> decision.action
            is StartNormalizationDecision.ReturnHome -> decision.action
            StartNormalizationDecision.AlreadyNormalized -> null
        } ?: return LocalStepResult.PROCEED

        val summary = formatActionSummary(localStartAction, null)
        session.zeroTokenSteps++
        updateUiState {
            it.copy(
                phase = AgentPhase.FAST_LOCAL,
                zeroTokenSteps = session.zeroTokenSteps,
                lastThought = localStartAction.thought,
                lastActionSummary = "Fast Local • $summary",
            )
        }
        val execResult = actionExecutor.execute(localStartAction)
        val blockedStart = execResult.exceptionOrNull() as? BlockedPackageLaunchException
        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
        recordActionStep(
            screen,
            localStartAction,
            null,
            if (blockedStart != null) "BLOCKED_BY_SAFETY" else "FAST_LOCAL_NORMALIZER",
            execResult.isSuccess,
            execResult.exceptionOrNull()?.message,
            durationMs,
            false,
        )
        if (blockedStart != null) {
            safetyGateHandler.handleBlockedLaunch(session.currentTaskRun, session.currentStep, blockedStart.message)
            return LocalStepResult.STOP_TASK
        }
        onLocalStepFinished(
            screen,
            localStartAction,
            localStartAction.text,
            null,
            BrainGraphNode.START_NORMALIZER,
            execResult,
            durationMs,
            liveSettings,
        )
        return LocalStepResult.CONTINUE_LOOP
    }

    suspend fun tryPopupInterception(
        session: LoopSession,
        screen: CompressedScreen,
        liveSettings: AppSettings,
        stepStartMs: Long,
        recordActionStep: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?, Long, Boolean) -> Unit,
        onLocalStepFinished: suspend (CompressedScreen, AgentAction, String?, Int?, BrainGraphNode, Result<Unit>, Long, AppSettings) -> Unit,
    ): LocalStepResult = when (val popupResult = popupInterceptor.inspect(screen, session.dismissedPopupKeys)) {
        is PopupInterceptResult.DismissLocally -> {
            val popupAction = popupResult.action
            session.zeroTokenSteps++
            session.dismissedPopupKeys += "${screen.screenHash}:${popupResult.targetNodeId}"
            updateUiState {
                it.copy(
                    phase = AgentPhase.FAST_LOCAL,
                    zeroTokenSteps = session.zeroTokenSteps,
                    lastThought = popupAction.thought,
                    lastActionSummary = "Fast Local • Tutup '${popupResult.matchedLabel}'",
                )
            }
            val execResult = actionExecutor.execute(popupAction)
            val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
            recordActionStep(
                screen,
                popupAction,
                popupResult.matchedLabel,
                "FAST_LOCAL_POPUP",
                execResult.isSuccess,
                execResult.exceptionOrNull()?.message,
                durationMs,
                false,
            )
            onLocalStepFinished(
                screen,
                popupAction,
                popupResult.matchedLabel,
                popupResult.targetNodeId,
                BrainGraphNode.POPUP_GUARD,
                execResult,
                durationMs,
                liveSettings,
            )
            LocalStepResult.CONTINUE_LOOP
        }
        is PopupInterceptResult.RequireSafetyPause -> {
            val approved = safetyGateHandler.awaitUserConfirmation(
                popupResult.action, popupResult.reason, popupResult.matchedKeyword, popupResult.targetLabel,
            )
            if (!approved) {
                safetyGateHandler.handleConfirmationDenied(
                    popupResult.action, screen, popupResult.targetLabel,
                    session.currentTaskRun, session.taskRunId, session.currentStep, stepStartMs,
                )
                LocalStepResult.STOP_TASK
            } else {
                screen.nodes.forEach { session.dismissedPopupKeys += "${screen.screenHash}:${it.id}" }
                LocalStepResult.PROCEED
            }
        }
        PopupInterceptResult.None -> LocalStepResult.PROCEED
    }
}
