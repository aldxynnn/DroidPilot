package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.skills.SemanticMatcher
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SkillReplayResult
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Mesin **Hybrid Deterministic Fast-Replay + Persistent AI Self-Healing**.
 * Mendelegasikan pra-langkah ke [SkillPreStepHelper], langkah 0-token ke [SkillFastPathExecutor],
 * dan pemulihan AI/Vision SoM ke [SkillSelfHealer].
 */
class SkillReplayEngine(
    private val screenObserver: ScreenObserver,
    actionExecutor: UiActionExecutor,
    planner: AgentPlanner,
    private val safetyEvaluator: SafetyEvaluator,
    private val settingsProvider: AgentSettingsProvider,
    private val skillStore: SkillStore,
    private val persistence: AgentPersistence? = null,
    semanticMatcher: SemanticMatcher = SemanticMatcher(),
    startStateNormalizer: StartStateNormalizer = StartStateNormalizer(),
    popupInterceptor: LocalPopupInterceptor = LocalPopupInterceptor(),
    actionVerificationEngine: ActionVerificationEngine = ActionVerificationEngine(popupInterceptor),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val observeRetryDelayMs: Long = DEFAULT_OBSERVE_RETRY_DELAY_MS,
    loadingToleranceDelayMs: Long = if (observeRetryDelayMs == 0L) 0L else ActionVerificationEngine.DEFAULT_LOADING_TOLERANCE_MS,
    visionCapturer: VisionScreenCapturer? = null,
    visionFallbackPolicy: VisionFallbackPolicy = VisionFallbackPolicy(),
) {
    private val preStepHelper = SkillPreStepHelper(
        actionExecutor, startStateNormalizer, popupInterceptor, ::observeScreenWithRetry, clock,
    )
    private val fastPathExecutor = SkillFastPathExecutor(
        screenObserver, actionExecutor, safetyEvaluator, semanticMatcher, actionVerificationEngine, loadingToleranceDelayMs,
    )
    private val selfHealer = SkillSelfHealer(
        screenObserver, actionExecutor, planner, settingsProvider, skillStore, fastPathExecutor, visionCapturer, visionFallbackPolicy,
    )

    suspend fun replay(
        skillId: Long,
        parameters: Map<String, String> = emptyMap(),
        onUiStateUpdate: ((AgentRunUiState) -> AgentRunUiState) -> Unit = {},
        awaitIfPaused: suspend () -> Unit = {},
        awaitUserConfirmation: suspend (
            action: AgentAction,
            reason: String,
            matchedKeyword: String?,
            targetLabel: String?,
        ) -> Boolean = { _, _, _, _ -> false },
        onTelemetryEvent: (MissionControlEvent) -> Unit = {},
    ): SkillReplayResult {
        settingsProvider.ensureInitialized()
        val initialSettings = settingsProvider.getSettings()
        val skillWithSteps = skillStore.getSkillWithSteps(skillId)
            ?: return preStepHelper.failMissingSkill(skillId, "Skill #$skillId tidak ditemukan di database.", onUiStateUpdate)

        val skill = skillWithSteps.skill
        val orderedSteps = skillWithSteps.orderedSteps
        val totalSteps = orderedSteps.size
        val startedAt = clock()
        if (orderedSteps.isEmpty()) {
            return preStepHelper.failMissingSkill(
                skill.id, "Skill '${skill.name}' belum memiliki langkah yang dapat dijalankan.", onUiStateUpdate, skill.name,
            )
        }

        val paramPreview = parameters.entries.filter { it.value.isNotBlank() }.joinToString(", ") { "${it.key}=${it.value}" }
        val taskGoalLabel = if (paramPreview.isNotEmpty()) "[Skill] ${skill.name} ($paramPreview)" else "[Skill] ${skill.name}"

        var currentTaskRun = TaskRunEntity(
            goal = taskGoalLabel, status = TaskStatus.RUNNING, stepCount = 0,
            maxSteps = totalSteps, modeUsed = initialSettings.llmConfig.mode, startedAt = startedAt,
        )
        val taskRunId = persistence?.insertTaskRun(currentTaskRun) ?: 0L
        currentTaskRun = currentTaskRun.copy(id = taskRunId)

        onUiStateUpdate {
            AgentRunUiState(
                taskRunId = taskRunId.takeIf { it > 0L }, goal = taskGoalLabel, status = AgentState.RUNNING,
                phase = AgentPhase.FAST_LOCAL, currentStep = 0, maxSteps = totalSteps, activeSkillName = skill.name,
                lastThought = "Menjalankan Skill '${skill.name}' (Fast-Replay 0-Token)...",
                lastActionSummary = "Skill • ${skill.name}", remainingDailyQuota = initialSettings.remainingDailyQuota,
            )
        }

        var zeroTokenSteps = 0
        var healedByAiSteps = 0
        var visionFallbackSteps = 0
        var consecutiveTextSelfHealFailures = 0
        var completedSteps = 0
        val healedStepIds = mutableListOf<Long>()
        val history = mutableListOf<StepHistoryItem>()
        val dismissedPopupKeys = mutableSetOf<String>()
        var cachedNextScreen: CompressedScreen? = null
        var recordedLogStepNumber = 0
        var startNormalized = false

        suspend fun logStep(
            screen: CompressedScreen,
            action: AgentAction,
            targetLabel: String?,
            safetyStatus: String,
            succeeded: Boolean,
            errorMessage: String?,
            stepStartMs: Long,
        ) {
            recordedLogStepNumber++
            val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
            if (persistence != null && taskRunId > 0L) {
                persistence.insertActionStep(
                    ActionStepEntity(
                        taskRunId = taskRunId, stepNumber = recordedLogStepNumber, packageName = screen.packageName,
                        screenHash = screen.screenHash, thought = action.thought, actionType = action.action,
                        targetNodeId = action.targetNodeId, targetLabel = targetLabel, inputText = action.text,
                        requiresConfirmation = action.requiresConfirmation || safetyStatus.startsWith("CONFIRMED"),
                        safetyStatus = safetyStatus, succeeded = succeeded, errorMessage = errorMessage,
                        durationMs = durationMs, createdAt = clock(),
                    ),
                )
                currentTaskRun = currentTaskRun.copy(stepCount = recordedLogStepNumber)
                persistence.updateTaskRun(currentTaskRun)
            }
            history += StepHistoryItem(
                recordedLogStepNumber, screen.screenHash, screen.packageName, action.thought,
                action.action, action.targetNodeId, action.text, succeeded, errorMessage,
            )
            onTelemetryEvent(
                preStepHelper.buildStepEvent(
                    taskRunId, taskGoalLabel, recordedLogStepNumber, completedSteps, totalSteps,
                    zeroTokenSteps, healedByAiSteps, visionFallbackSteps, action, targetLabel, safetyStatus, succeeded, durationMs,
                ),
            )
        }

        suspend fun abortWithFailure(
            reason: String,
            finalStatus: AgentState = AgentState.FAILED,
            taskStatus: TaskStatus = TaskStatus.FAILED,
            phase: AgentPhase = if (finalStatus == AgentState.BLOCKED_BY_SAFETY) AgentPhase.SAFETY_PAUSE else AgentPhase.FAILED,
        ): SkillReplayResult {
            val durationMs = (clock() - startedAt).coerceAtLeast(0L)
            skillStore.recordSkillRunMetrics(skill.id, false, zeroTokenSteps, healedByAiSteps)
            if (persistence != null && taskRunId > 0L) {
                persistence.updateTaskRun(currentTaskRun.copy(status = taskStatus, errorMessage = reason, stepCount = recordedLogStepNumber, finishedAt = clock()))
            }
            onUiStateUpdate {
                it.copy(
                    status = finalStatus, phase = phase, currentStep = completedSteps, zeroTokenSteps = zeroTokenSteps,
                    healedSteps = healedByAiSteps, visionSteps = visionFallbackSteps, errorMessage = reason, pendingConfirmation = null,
                )
            }
            return SkillReplayResult(
                skill.id, skill.name, false, totalSteps, completedSteps, zeroTokenSteps,
                healedByAiSteps, visionFallbackSteps, healedStepIds.toList(), durationMs, errorMessage = reason,
            )
        }

        try {
            for ((index, step) in orderedSteps.withIndex()) {
                awaitIfPaused()
                val stepPosition = index + 1
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()
                onUiStateUpdate { it.copy(phase = AgentPhase.OBSERVING, currentStep = stepPosition, maxSteps = totalSteps) }

                var screen = cachedNextScreen?.also { cachedNextScreen = null }
                    ?: observeScreenWithRetry()
                    ?: return abortWithFailure("Tidak dapat membaca layar aktif pada langkah $stepPosition/$totalSteps.")

                onTelemetryEvent(
                    MissionControlEvent(
                        type = MissionControlEventType.UI_TREE_SNAPSHOT, timestamp = clock(),
                        taskRunId = taskRunId.takeIf { it > 0L }, goal = taskGoalLabel, stepNumber = stepPosition, uiTreeSnapshot = screen,
                    ),
                )

                val screenVerdict = safetyEvaluator.evaluateScreen(screen, liveSettings.blockedPackages, 1, totalSteps + 10, emptyList())
                if (screenVerdict is SafetyVerdict.Block) {
                    val isBlocklist = screenVerdict.blockedPackage != null
                    return abortWithFailure(
                        screenVerdict.reason,
                        if (isBlocklist) AgentState.BLOCKED_BY_SAFETY else AgentState.FAILED,
                        if (isBlocklist) TaskStatus.BLOCKED_BY_SAFETY else TaskStatus.FAILED,
                    )
                }

                if (!startNormalized) {
                    startNormalized = true
                    val startOutcome = preStepHelper.tryNormalizeStart(
                        step.actionType, skill.targetPackage, screen, liveSettings.blockedPackages,
                        liveSettings.stepDelayMs, onUiStateUpdate,
                    ) { s, a, lbl, safety, ok, err -> logStep(s, a, lbl, safety, ok, err, stepStartMs) }
                    if (startOutcome.blockedReason != null) {
                        return abortWithFailure(startOutcome.blockedReason, AgentState.BLOCKED_BY_SAFETY, TaskStatus.BLOCKED_BY_SAFETY)
                    }
                    screen = startOutcome.screen
                }

                val popupOutcome = preStepHelper.handleLocalPopups(
                    screen, dismissedPopupKeys, liveSettings.stepDelayMs, onUiStateUpdate, awaitUserConfirmation,
                ) { s, a, lbl, safety, ok, err -> logStep(s, a, lbl, safety, ok, err, stepStartMs) }
                if (popupOutcome.cancelled) {
                    return abortWithFailure("Eksekusi Skill dibatalkan oleh pengguna pada dialog sensitif.", AgentState.CANCELLED, TaskStatus.CANCELLED, AgentPhase.IDLE)
                }
                screen = popupOutcome.screen

                awaitIfPaused()
                val resolvedText = fastPathExecutor.resolveStepInputText(step, parameters)
                val selector = SkillJsonCodec.decodeSelector(step.semanticSelectorJson)

                when (val fastOutcome = fastPathExecutor.attemptFastDeterministicStep(
                    step, stepPosition, totalSteps, selector, resolvedText, skill.targetPackage,
                    screen, liveSettings.blockedPackages, liveSettings.stepDelayMs, dismissedPopupKeys,
                    onUiStateUpdate, awaitUserConfirmation,
                ) { s, a, lbl, safety, ok, err -> logStep(s, a, lbl, safety, ok, err, stepStartMs) }) {
                    is FastStepOutcome.Succeeded -> {
                        zeroTokenSteps++
                        completedSteps++
                        cachedNextScreen = fastOutcome.nextScreen
                        onUiStateUpdate { it.copy(zeroTokenSteps = zeroTokenSteps, healedSteps = healedByAiSteps) }
                    }
                    is FastStepOutcome.Blocked -> return abortWithFailure(fastOutcome.reason, AgentState.BLOCKED_BY_SAFETY, TaskStatus.BLOCKED_BY_SAFETY)
                    is FastStepOutcome.Cancelled -> return abortWithFailure(fastOutcome.reason, AgentState.CANCELLED, TaskStatus.CANCELLED, AgentPhase.IDLE)
                    is FastStepOutcome.NeedsSelfHealing -> {
                        when (val healOutcome = selfHealer.healStep(
                            skill.name, step, stepPosition, totalSteps, selector, resolvedText,
                            fastOutcome.latestScreen, fastOutcome.reason, liveSettings, history,
                            consecutiveTextSelfHealFailures, { consecutiveTextSelfHealFailures = it },
                            onUiStateUpdate, awaitUserConfirmation,
                            { s, a, lbl, safety, ok, err -> logStep(s, a, lbl, safety, ok, err, stepStartMs) },
                        )) {
                            is SelfHealOutcome.Aborted -> return abortWithFailure(
                                healOutcome.reason, healOutcome.finalStatus, healOutcome.taskStatus, healOutcome.phase,
                            )
                            is SelfHealOutcome.Healed -> {
                                healOutcome.healedStepId?.let { healedStepIds += it }
                                if (healOutcome.usedVision) visionFallbackSteps++
                                healedByAiSteps++
                                completedSteps++
                                cachedNextScreen = healOutcome.nextScreen
                                onUiStateUpdate {
                                    it.copy(zeroTokenSteps = zeroTokenSteps, healedSteps = healedByAiSteps, visionSteps = visionFallbackSteps)
                                }
                            }
                        }
                    }
                }
            }

            val durationMs = (clock() - startedAt).coerceAtLeast(0L)
            skillStore.recordSkillRunMetrics(skill.id, true, zeroTokenSteps, healedByAiSteps)
            val summary = buildString {
                append("Skill '${skill.name}' selesai ($completedSteps/$totalSteps langkah): $zeroTokenSteps langkah 0-Token")
                if (healedByAiSteps > 0) append(", $healedByAiSteps langkah Self-Healed AI")
                if (visionFallbackSteps > 0) append(", $visionFallbackSteps Vision SoM")
                append(" dalam ${durationMs}ms.")
            }
            if (persistence != null && taskRunId > 0L) {
                persistence.updateTaskRun(currentTaskRun.copy(status = TaskStatus.DONE, summary = summary, stepCount = recordedLogStepNumber, finishedAt = clock()))
            }
            onUiStateUpdate {
                it.copy(
                    status = AgentState.COMPLETED, phase = AgentPhase.COMPLETED, currentStep = completedSteps,
                    zeroTokenSteps = zeroTokenSteps, healedSteps = healedByAiSteps, visionSteps = visionFallbackSteps,
                    finalSummary = summary, pendingConfirmation = null,
                )
            }
            return SkillReplayResult(
                skill.id, skill.name, true, totalSteps, completedSteps, zeroTokenSteps,
                healedByAiSteps, visionFallbackSteps, healedStepIds.toList(), durationMs, summary = summary,
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                skillStore.recordSkillRunMetrics(skill.id, false, zeroTokenSteps, healedByAiSteps)
                if (persistence != null && taskRunId > 0L) {
                    persistence.updateTaskRun(
                        currentTaskRun.copy(status = TaskStatus.CANCELLED, errorMessage = "Skill replay dihentikan oleh pengguna.", stepCount = recordedLogStepNumber, finishedAt = clock()),
                    )
                }
                onUiStateUpdate {
                    it.copy(status = AgentState.CANCELLED, phase = AgentPhase.IDLE, errorMessage = "Skill replay dihentikan oleh pengguna.", pendingConfirmation = null)
                }
            }
            throw cancelled
        } catch (unexpected: Throwable) {
            return abortWithFailure(unexpected.message ?: unexpected.javaClass.simpleName)
        }
    }

    private suspend fun observeScreenWithRetry(): CompressedScreen? {
        repeat(MAX_OBSERVE_ATTEMPTS) { attempt ->
            screenObserver.captureScreen()?.let { return it }
            if (attempt < MAX_OBSERVE_ATTEMPTS - 1 && observeRetryDelayMs > 0L) delay(observeRetryDelayMs)
        }
        return null
    }

    companion object {
        const val DEFAULT_OBSERVE_RETRY_DELAY_MS = 400L
        private const val MAX_OBSERVE_ATTEMPTS = 3
    }
}
