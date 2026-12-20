package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class LoopSession(
    val goal: String,
    val maxSteps: Int,
    var currentTaskRun: TaskRunEntity,
    val history: MutableList<StepHistoryItem> = mutableListOf(),
    val recentScreenHashes: MutableList<String> = mutableListOf(),
    val dismissedPopupKeys: MutableSet<String> = mutableSetOf(),
    val scrollRecoveredHashes: MutableSet<String> = mutableSetOf(),
    var currentStep: Int = 0,
    var zeroTokenSteps: Int = 0,
    var visionSteps: Int = 0,
    var consecutiveTextFailures: Int = 0,
    var startNormalized: Boolean = false,
    var cachedNextScreen: CompressedScreen? = null,
    var pendingFailureContext: String? = null,
) {
    val taskRunId: Long get() = currentTaskRun.id
}

/**
 * Mengoordinasikan satu sesi loop Observe -> Safety -> LocalPreStep -> Plan -> Act -> Recover.
 */
internal class StepExecutionCoordinator(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val settingsProvider: AgentSettingsProvider,
    private val persistence: AgentPersistence,
    startStateNormalizer: StartStateNormalizer,
    popupInterceptor: LocalPopupInterceptor,
    actionVerificationEngine: ActionVerificationEngine,
    private val safetyGateHandler: SafetyGateHandler,
    private val visionEscalationHandler: VisionEscalationHandler,
    private val clock: () -> Long,
    private val observeRetryDelayMs: Long,
    loadingToleranceDelayMs: Long,
    private val awaitIfPaused: suspend () -> Unit,
    private val onResetPauseFlag: () -> Unit,
    private val updatePhase: (AgentPhase) -> Unit,
    private val updateUiState: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
    private val emitTelemetry: (MissionControlEvent) -> Unit,
) {
    private val localPreStepHandler = LocalPreStepHandler(
        actionExecutor, startStateNormalizer, popupInterceptor, safetyGateHandler, clock, updateUiState,
    )
    private val postActionRecoveryHandler = PostActionRecoveryHandler(
        screenObserver, actionExecutor, actionVerificationEngine, safetyGateHandler, loadingToleranceDelayMs, updatePhase, updateUiState,
    )

    suspend fun executeTaskLoop(goal: String) {
        settingsProvider.ensureInitialized()
        val initialSettings = settingsProvider.getSettings()
        var currentTaskRun = TaskRunEntity(
            goal = goal,
            status = TaskStatus.RUNNING,
            stepCount = 0,
            maxSteps = initialSettings.maxSteps,
            modeUsed = initialSettings.llmConfig.mode,
            startedAt = clock(),
        )
        currentTaskRun = currentTaskRun.copy(id = persistence.insertTaskRun(currentTaskRun))
        val session = LoopSession(goal, initialSettings.maxSteps, currentTaskRun)

        updateUiState {
            AgentRunUiState(
                taskRunId = session.taskRunId,
                goal = goal,
                status = AgentState.RUNNING,
                phase = AgentPhase.OBSERVING,
                currentStep = 0,
                maxSteps = initialSettings.maxSteps,
                remainingDailyQuota = initialSettings.remainingDailyQuota,
            )
        }

        try {
            while (true) {
                if (!runSingleStep(session)) return
            }
        } catch (cancelled: CancellationException) {
            handleCancellation(session.currentTaskRun)
            throw cancelled
        } catch (unexpected: Throwable) {
            finishTaskWithFailure(
                session.currentTaskRun,
                session.currentTaskRun.stepCount,
                unexpected.message ?: unexpected.javaClass.simpleName,
            )
        }
    }

    private suspend fun runSingleStep(session: LoopSession): Boolean {
        awaitIfPaused()
        session.currentStep += 1
        val stepStartMs = clock()
        val liveSettings = settingsProvider.getSettings()

        updatePhase(AgentPhase.OBSERVING)
        val screen = session.cachedNextScreen?.also { session.cachedNextScreen = null }
            ?: observeScreenWithRetry()
        if (screen == null) {
            finishTaskWithFailure(
                session.currentTaskRun,
                session.currentStep - 1,
                "Tidak dapat membaca layar aktif. Pastikan AccessibilityService DroidPilot aktif.",
            )
            return false
        }
        emitUiTreeSnapshot(session, screen)

        val screenVerdict = safetyGateHandler.evaluateScreen(
            screen, liveSettings.blockedPackages, session.currentStep, session.maxSteps, session.recentScreenHashes,
        )
        if (screenVerdict is SafetyVerdict.Block) {
            safetyGateHandler.handleScreenSafetyBlock(
                screen, screenVerdict, session.currentTaskRun, session.taskRunId,
                session.currentStep, session.maxSteps, stepStartMs,
            )
            return false
        }
        updateUiState { it.copy(currentStep = session.currentStep, maxSteps = session.maxSteps) }

        val recorder: suspend (CompressedScreen, AgentAction, String?, String, Boolean, String?, Long, Boolean) -> Unit =
            { s, a, lbl, safety, ok, err, dur, reqConfirm ->
                recordActionStep(session, s, a, lbl, safety, ok, err, dur, reqConfirm)
            }
        val finisher: suspend (CompressedScreen, AgentAction, String?, Int?, BrainGraphNode, Result<Unit>, Long, AppSettings) -> Unit =
            { s, a, lbl, nodeId, node, exec, dur, settings ->
                finishLocalStep(session, s, a, lbl, nodeId, node, exec, dur, settings)
            }

        if (!session.startNormalized) {
            session.startNormalized = true
            when (localPreStepHandler.tryStartNormalization(session, screen, liveSettings, stepStartMs, recorder, finisher)) {
                LocalStepResult.STOP_TASK -> return false
                LocalStepResult.CONTINUE_LOOP -> return true
                LocalStepResult.PROCEED -> Unit
            }
        }
        when (localPreStepHandler.tryPopupInterception(session, screen, liveSettings, stepStartMs, recorder, finisher)) {
            LocalStepResult.STOP_TASK -> return false
            LocalStepResult.CONTINUE_LOOP -> return true
            LocalStepResult.PROCEED -> Unit
        }

        awaitIfPaused()
        val failureContextForStep = session.pendingFailureContext?.takeIf { it.isNotBlank() }
        session.pendingFailureContext = null
        val planned = try {
            visionEscalationHandler.planStep(
                liveSettings, session.goal, screen, session.history,
                session.currentStep, session.maxSteps, failureContextForStep, session.consecutiveTextFailures,
            )
        } catch (quotaError: LlmClientException.QuotaExceededException) {
            settingsProvider.updateRemainingDailyQuota(0)
            updateUiState { it.copy(remainingDailyQuota = 0) }
            finishTaskWithFailure(session.currentTaskRun, session.currentStep - 1, quotaError.message)
            return false
        } catch (llmError: LlmClientException) {
            finishTaskWithFailure(session.currentTaskRun, session.currentStep - 1, llmError.message)
            return false
        }

        if (planned.usedVisionFallback) session.visionSteps++
        val action = planned.action
        val targetLabel = planned.targetLabel
        val actionSummary = formatActionSummary(action, targetLabel)
        updateUiState {
            it.copy(
                visionSteps = session.visionSteps,
                lastThought = action.thought,
                lastActionSummary = if (planned.usedVisionFallback) "Vision SoM • $actionSummary" else actionSummary,
                remainingDailyQuota = planned.remainingDailyQuota ?: it.remainingDailyQuota,
            )
        }
        if (handleTerminalAction(session, screen, action, targetLabel, stepStartMs)) return false

        val safetyStatus = evaluateAndGateAction(session, screen, liveSettings, planned, stepStartMs) ?: return false
        awaitIfPaused()

        val executionResult = if (action.action == AgentActionType.ASK_CONFIRMATION) {
            Result.success(Unit)
        } else {
            actionExecutor.execute(action)
        }
        val blockedLaunch = executionResult.exceptionOrNull() as? BlockedPackageLaunchException
        val succeeded = executionResult.isSuccess
        val errorMessage = executionResult.exceptionOrNull()?.message
        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)

        if (blockedLaunch != null) {
            recordActionStep(
                session, screen, action, targetLabel, "BLOCKED_BY_SAFETY", false,
                blockedLaunch.message, durationMs, action.requiresConfirmation,
            )
            safetyGateHandler.handleBlockedLaunch(session.currentTaskRun, session.currentStep, blockedLaunch.message)
            return false
        }

        recordActionStep(
            session, screen, action, targetLabel, safetyStatus, succeeded,
            errorMessage, durationMs, action.requiresConfirmation || safetyStatus != "ALLOWED",
        )
        session.currentTaskRun = session.currentTaskRun.copy(stepCount = session.currentStep)
        persistence.updateTaskRun(session.currentTaskRun)

        emitStepTelemetry(
            session,
            if (planned.usedVisionFallback) BrainGraphNode.VISION_FALLBACK else BrainGraphNode.AI_PLAN,
            when {
                planned.usedVisionFallback -> StepTelemetrySource.VISION_SOM
                safetyStatus.startsWith("CONFIRMED") -> StepTelemetrySource.SAFETY
                else -> StepTelemetrySource.AI_PLAN
            },
            action, targetLabel, succeeded, durationMs,
        )
        session.recentScreenHashes += screen.screenHash
        session.history += StepHistoryItem(
            session.currentStep, screen.screenHash, screen.packageName, action.thought,
            action.action, action.targetNodeId, action.text, succeeded, errorMessage,
        )

        return postActionRecoveryHandler.verifyAndRecover(
            session, screen, action, liveSettings, succeeded, errorMessage, stepStartMs,
        )
    }

    private suspend fun finishLocalStep(
        session: LoopSession,
        screen: CompressedScreen,
        action: AgentAction,
        targetLabel: String?,
        targetNodeId: Int?,
        activeNode: BrainGraphNode,
        execResult: Result<Unit>,
        durationMs: Long,
        liveSettings: AppSettings,
    ) {
        session.currentTaskRun = session.currentTaskRun.copy(stepCount = session.currentStep)
        persistence.updateTaskRun(session.currentTaskRun)
        emitStepTelemetry(session, activeNode, StepTelemetrySource.ZERO_TOKEN, action, targetLabel, execResult.isSuccess, durationMs)
        session.history += StepHistoryItem(
            session.currentStep, screen.screenHash, screen.packageName, action.thought,
            action.action, targetNodeId, action.text, execResult.isSuccess, execResult.exceptionOrNull()?.message,
        )
        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
    }

    private suspend fun handleTerminalAction(
        session: LoopSession,
        screen: CompressedScreen,
        action: AgentAction,
        targetLabel: String?,
        stepStartMs: Long,
    ): Boolean {
        if (action.action == AgentActionType.DONE) {
            val summary = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
            recordActionStep(session, screen, action.copy(text = summary), targetLabel, "ALLOWED", true, null, (clock() - stepStartMs).coerceAtLeast(0L), false)
            persistence.updateTaskRun(session.currentTaskRun.copy(status = TaskStatus.DONE, summary = summary, stepCount = session.currentStep, finishedAt = clock()))
            updateUiState {
                it.copy(status = AgentState.COMPLETED, phase = AgentPhase.COMPLETED, currentStep = session.currentStep, finalSummary = summary, pendingConfirmation = null)
            }
            return true
        }
        if (action.action == AgentActionType.FAIL) {
            val reason = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
            recordActionStep(session, screen, action.copy(text = reason), targetLabel, "ALLOWED", false, reason, (clock() - stepStartMs).coerceAtLeast(0L), false)
            finishTaskWithFailure(session.currentTaskRun, session.currentStep, reason)
            return true
        }
        return false
    }

    private suspend fun evaluateAndGateAction(
        session: LoopSession,
        screen: CompressedScreen,
        liveSettings: AppSettings,
        planned: PlannedStepResult,
        stepStartMs: Long,
    ): String? {
        val verdict = safetyGateHandler.evaluateAction(planned.action, screen, liveSettings.blockedPackages, planned.visionMarks)
        return when (verdict) {
            is SafetyVerdict.Block -> {
                recordActionStep(session, screen, planned.action, planned.targetLabel, "BLOCKED_BY_SAFETY", false, verdict.reason, (clock() - stepStartMs).coerceAtLeast(0L), planned.action.requiresConfirmation)
                safetyGateHandler.handleBlockedLaunch(session.currentTaskRun, session.currentStep, verdict.reason)
                null
            }
            is SafetyVerdict.RequireConfirmation -> {
                val approved = safetyGateHandler.awaitUserConfirmation(planned.action, verdict.reason, verdict.matchedKeyword, planned.targetLabel)
                if (!approved) {
                    safetyGateHandler.handleConfirmationDenied(planned.action, screen, planned.targetLabel, session.currentTaskRun, session.taskRunId, session.currentStep, stepStartMs)
                    null
                } else if (verdict.matchedKeyword != null) "CONFIRMED_KEYWORD_GATE" else "CONFIRMED_BY_USER"
            }
            SafetyVerdict.Allow -> if (planned.usedVisionFallback) "VISION_FALLBACK" else "ALLOWED"
        }
    }

    private suspend fun recordActionStep(
        session: LoopSession,
        screen: CompressedScreen,
        action: AgentAction,
        targetLabel: String?,
        safetyStatus: String,
        succeeded: Boolean,
        errorMessage: String?,
        durationMs: Long,
        requiresConfirmation: Boolean,
    ) {
        persistence.insertActionStep(
            ActionStepEntity(
                taskRunId = session.taskRunId, stepNumber = session.currentStep, packageName = screen.packageName,
                screenHash = screen.screenHash, thought = action.thought, actionType = action.action,
                targetNodeId = action.targetNodeId, targetLabel = targetLabel, inputText = action.text,
                requiresConfirmation = requiresConfirmation, safetyStatus = safetyStatus, succeeded = succeeded,
                errorMessage = errorMessage, durationMs = durationMs, createdAt = clock(),
            ),
        )
    }

    private suspend fun handleCancellation(currentTaskRun: TaskRunEntity) = withContext(NonCancellable) {
        safetyGateHandler.cancelPending()
        onResetPauseFlag()
        val cancelMsg = "Tugas dihentikan oleh pengguna."
        persistence.updateTaskRun(currentTaskRun.copy(status = TaskStatus.CANCELLED, errorMessage = cancelMsg, finishedAt = clock()))
        updateUiState { it.copy(status = AgentState.CANCELLED, phase = AgentPhase.IDLE, pendingConfirmation = null, errorMessage = cancelMsg) }
    }

    private suspend fun finishTaskWithFailure(taskRun: TaskRunEntity, stepCount: Int, errorMessage: String) {
        persistence.updateTaskRun(taskRun.copy(status = TaskStatus.FAILED, errorMessage = errorMessage, stepCount = stepCount, finishedAt = clock()))
        updateUiState { it.copy(status = AgentState.FAILED, phase = AgentPhase.FAILED, currentStep = stepCount, errorMessage = errorMessage, pendingConfirmation = null) }
    }

    private suspend fun observeScreenWithRetry(): CompressedScreen? {
        repeat(MAX_OBSERVE_ATTEMPTS) { attempt ->
            screenObserver.captureScreen()?.let { return it }
            if (attempt < MAX_OBSERVE_ATTEMPTS - 1 && observeRetryDelayMs > 0L) delay(observeRetryDelayMs)
        }
        return null
    }

    private fun emitUiTreeSnapshot(session: LoopSession, screen: CompressedScreen) {
        emitTelemetry(
            MissionControlEvent(
                type = MissionControlEventType.UI_TREE_SNAPSHOT, timestamp = clock(),
                taskRunId = session.taskRunId, goal = session.goal, stepNumber = session.currentStep, uiTreeSnapshot = screen,
            ),
        )
    }

    private fun emitStepTelemetry(
        session: LoopSession,
        activeNode: BrainGraphNode,
        source: StepTelemetrySource,
        action: AgentAction,
        targetLabel: String?,
        succeeded: Boolean,
        durationMs: Long,
    ) {
        emitTelemetry(
            MissionControlEvent(
                type = MissionControlEventType.STEP_LOG, timestamp = clock(), taskRunId = session.taskRunId,
                goal = session.goal, activeNode = activeNode, targetLabel = targetLabel, thought = action.thought,
                actionType = action.action, stepSource = source, stepNumber = session.currentStep,
                durationMs = durationMs, succeeded = succeeded,
                metrics = MissionControlMetrics(session.currentStep, session.maxSteps, session.zeroTokenSteps, 0, session.visionSteps),
            ),
        )
    }

    companion object {
        private const val MAX_OBSERVE_ATTEMPTS = 3
    }
}
