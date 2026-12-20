package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CompletableDeferred

/**
 * Mengelola evaluasi 3-lapis [SafetyEvaluator], jeda konfirmasi pengguna pada perangkat,
 * serta pencatatan status blokir/pembatalan pada layer persistensi dan UI state.
 */
internal class SafetyGateHandler(
    private val safetyEvaluator: SafetyEvaluator,
    private val persistence: AgentPersistence,
    private val clock: () -> Long,
    private val updateUiState: ((AgentRunUiState) -> AgentRunUiState) -> Unit,
) {
    @Volatile
    private var pendingConfirmationDeferred: CompletableDeferred<Boolean>? = null

    fun confirmPendingAction() {
        pendingConfirmationDeferred?.complete(true)
    }

    fun denyPendingAction() {
        pendingConfirmationDeferred?.complete(false)
    }

    fun cancelPending() {
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
    }

    fun evaluateScreen(
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        currentStep: Int,
        maxSteps: Int,
        recentScreenHashes: List<String>,
    ): SafetyVerdict = safetyEvaluator.evaluateScreen(
        screen = screen,
        blockedPackages = blockedPackages,
        currentStep = currentStep,
        maxSteps = maxSteps,
        recentScreenHashes = recentScreenHashes,
    )

    fun evaluateAction(
        action: AgentAction,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        visionMarks: List<SetOfMarkItem>,
    ): SafetyVerdict = if (safetyEvaluator is SafetyGuard) {
        safetyEvaluator.evaluateAction(
            action = action,
            screen = screen,
            blockedPackages = blockedPackages,
            visionMarks = visionMarks,
        )
    } else {
        safetyEvaluator.evaluateAction(action = action, screen = screen)
    }

    suspend fun awaitUserConfirmation(
        action: AgentAction,
        reason: String,
        matchedKeyword: String?,
        targetLabel: String?,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingConfirmationDeferred = deferred
        updateUiState {
            it.copy(
                status = AgentState.WAITING_CONFIRMATION,
                phase = AgentPhase.SAFETY_PAUSE,
                pendingConfirmation = PendingConfirmation(
                    action = action,
                    reason = reason,
                    matchedKeyword = matchedKeyword,
                    targetLabel = targetLabel,
                    isFromSafetyGate = matchedKeyword != null,
                ),
            )
        }

        return try {
            val approved = deferred.await()
            updateUiState {
                it.copy(
                    status = if (approved) AgentState.RUNNING else it.status,
                    phase = if (approved) AgentPhase.OBSERVING else it.phase,
                    pendingConfirmation = null,
                )
            }
            approved
        } finally {
            if (pendingConfirmationDeferred === deferred) {
                pendingConfirmationDeferred = null
            }
        }
    }

    suspend fun handleBlockedLaunch(
        currentTaskRun: TaskRunEntity,
        currentStep: Int,
        message: String,
    ) {
        persistence.updateTaskRun(
            currentTaskRun.copy(
                status = TaskStatus.BLOCKED_BY_SAFETY,
                errorMessage = message,
                stepCount = currentStep,
                finishedAt = clock(),
            ),
        )
        updateUiState {
            it.copy(
                status = AgentState.BLOCKED_BY_SAFETY,
                phase = AgentPhase.SAFETY_PAUSE,
                currentStep = currentStep,
                errorMessage = message,
                pendingConfirmation = null,
            )
        }
    }

    suspend fun handleScreenSafetyBlock(
        screen: CompressedScreen,
        screenVerdict: SafetyVerdict.Block,
        currentTaskRun: TaskRunEntity,
        taskRunId: Long,
        currentStep: Int,
        maxSteps: Int,
        stepStartMs: Long,
    ) {
        val isBlocklistHit = screenVerdict.blockedPackage != null
        val finalTaskStatus = if (isBlocklistHit) TaskStatus.BLOCKED_BY_SAFETY else TaskStatus.FAILED
        val finalAgentState = if (isBlocklistHit) AgentState.BLOCKED_BY_SAFETY else AgentState.FAILED

        if (currentStep <= maxSteps) {
            val safetyLabel = if (isBlocklistHit) "BLOCKED_APP" else "BLOCKED_STUCK"
            persistence.insertActionStep(
                ActionStepEntity(
                    taskRunId = taskRunId,
                    stepNumber = currentStep,
                    packageName = screen.packageName,
                    screenHash = screen.screenHash,
                    thought = screenVerdict.reason,
                    actionType = AgentActionType.FAIL,
                    safetyStatus = safetyLabel,
                    succeeded = false,
                    errorMessage = screenVerdict.reason,
                    durationMs = (clock() - stepStartMs).coerceAtLeast(0L),
                    createdAt = clock(),
                ),
            )
        }

        val recordedStepCount = if (currentStep <= maxSteps) currentStep else maxSteps
        persistence.updateTaskRun(
            currentTaskRun.copy(
                status = finalTaskStatus,
                errorMessage = screenVerdict.reason,
                stepCount = recordedStepCount,
                finishedAt = clock(),
            ),
        )
        updateUiState {
            it.copy(
                status = finalAgentState,
                phase = if (isBlocklistHit) AgentPhase.SAFETY_PAUSE else AgentPhase.FAILED,
                currentStep = recordedStepCount,
                lastThought = screenVerdict.reason,
                lastActionSummary = if (isBlocklistHit) "Diblokir SafetyGuard" else "Dihentikan SafetyGuard",
                errorMessage = screenVerdict.reason,
                pendingConfirmation = null,
            )
        }
    }

    suspend fun handleConfirmationDenied(
        action: AgentAction,
        screen: CompressedScreen,
        targetLabel: String?,
        currentTaskRun: TaskRunEntity,
        taskRunId: Long,
        currentStep: Int,
        stepStartMs: Long,
    ) {
        val cancelReason = "Aksi dibatalkan oleh pengguna pada dialog konfirmasi."
        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
        persistence.insertActionStep(
            ActionStepEntity(
                taskRunId = taskRunId,
                stepNumber = currentStep,
                packageName = screen.packageName,
                screenHash = screen.screenHash,
                thought = action.thought,
                actionType = action.action,
                targetNodeId = action.targetNodeId,
                targetLabel = targetLabel,
                inputText = action.text,
                requiresConfirmation = true,
                safetyStatus = "DENIED_BY_USER",
                succeeded = false,
                errorMessage = cancelReason,
                durationMs = durationMs,
                createdAt = clock(),
            ),
        )
        persistence.updateTaskRun(
            currentTaskRun.copy(
                status = TaskStatus.CANCELLED,
                errorMessage = cancelReason,
                stepCount = currentStep,
                finishedAt = clock(),
            ),
        )
        updateUiState {
            it.copy(
                status = AgentState.CANCELLED,
                phase = AgentPhase.IDLE,
                currentStep = currentStep,
                errorMessage = cancelReason,
                pendingConfirmation = null,
            )
        }
    }
}
