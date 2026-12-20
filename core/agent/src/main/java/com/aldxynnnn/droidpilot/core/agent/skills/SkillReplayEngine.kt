package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.skills.SemanticMatcher
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmClientException
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.RecoveryPlan
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillDao
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.SkillParameterUtils
import com.aldxynnnn.droidpilot.core.model.SkillReplayResult
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Abstraksi penyimpanan Skill untuk [SkillReplayEngine] (memudahkan pengujian unit JVM & integrasi Room).
 */
interface SkillStore {
    suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps?
    suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String)
    suspend fun recordSkillRunMetrics(
        skillId: Long,
        succeeded: Boolean,
        zeroTokenSteps: Int,
        healedSteps: Int,
    )
}

class RoomSkillStore(
    private val skillDao: SkillDao,
) : SkillStore {
    override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps? =
        skillDao.getSkillWithSteps(skillId)

    override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) {
        skillDao.updateStepSelector(stepId, semanticSelectorJson)
    }

    override suspend fun recordSkillRunMetrics(
        skillId: Long,
        succeeded: Boolean,
        zeroTokenSteps: Int,
        healedSteps: Int,
    ) {
        skillDao.recordSkillRunMetrics(
            skillId = skillId,
            successDelta = if (succeeded) 1 else 0,
            zeroTokenSteps = zeroTokenSteps,
            healedSteps = healedSteps,
        )
    }
}

/**
 * Mesin **Hybrid Deterministic Fast-Replay + Persistent AI Self-Healing**.
 *
 * Terintegrasi penuh dengan loop reliabilitas DroidPilot:
 * - [StartStateNormalizer] (meluncurkan paket target secara lokal jika perlu)
 * - [LocalPopupInterceptor] (menutup pop-up pengganggu tanpa LLM)
 * - [SemanticMatcher] (pencarian elemen deterministik 0-token yang tahan pergeseran posisi)
 * - [ActionVerificationEngine] (verifikasi diff UI tree sebelum/sesudah aksi + loading tolerance)
 * - [SafetyGuard] (App Blocklist & Sensitive Keyword Gate tetap wajib dipatuhi)
 * - [AgentPlanner] (`RoutingAgentPlanner`) untuk **Persistent Self-Healing**:
 *   saat elemen gagal ditemukan atau UI berubah, AI mencari elemen pengganti, mengeksekusinya,
 *   lalu **memperbarui `semanticSelectorJson` langkah tersebut di Room DB secara otomatis**
 *   agar pemutaran ulang berikutnya kembali 0 token AI.
 */
class SkillReplayEngine(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val planner: AgentPlanner,
    private val safetyEvaluator: SafetyEvaluator,
    private val settingsProvider: AgentSettingsProvider,
    private val skillStore: SkillStore,
    private val persistence: AgentPersistence? = null,
    private val semanticMatcher: SemanticMatcher = SemanticMatcher(),
    private val startStateNormalizer: StartStateNormalizer = StartStateNormalizer(),
    private val popupInterceptor: LocalPopupInterceptor = LocalPopupInterceptor(),
    private val actionVerificationEngine: ActionVerificationEngine = ActionVerificationEngine(popupInterceptor),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val observeRetryDelayMs: Long = DEFAULT_OBSERVE_RETRY_DELAY_MS,
    private val loadingToleranceDelayMs: Long = if (observeRetryDelayMs == 0L) 0L else ActionVerificationEngine.DEFAULT_LOADING_TOLERANCE_MS,
    private val visionCapturer: VisionScreenCapturer? = null,
    private val visionFallbackPolicy: VisionFallbackPolicy = VisionFallbackPolicy(),
) {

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
            ?: return SkillReplayResult(
                skillId = skillId,
                skillName = "Skill #$skillId",
                succeeded = false,
                totalSteps = 0,
                completedSteps = 0,
                zeroTokenSteps = 0,
                healedByAiSteps = 0,
                durationMs = 0L,
                errorMessage = "Skill #$skillId tidak ditemukan di database.",
            ).also { res ->
                onUiStateUpdate {
                    it.copy(
                        status = AgentState.FAILED,
                        phase = AgentPhase.FAILED,
                        errorMessage = res.errorMessage,
                    )
                }
            }

        val skill = skillWithSteps.skill
        val orderedSteps = skillWithSteps.orderedSteps
        val totalSteps = orderedSteps.size
        val startedAt = clock()

        if (orderedSteps.isEmpty()) {
            val msg = "Skill '${skill.name}' belum memiliki langkah yang dapat dijalankan."
            onUiStateUpdate {
                it.copy(
                    status = AgentState.FAILED,
                    phase = AgentPhase.FAILED,
                    errorMessage = msg,
                )
            }
            return SkillReplayResult(
                skillId = skill.id,
                skillName = skill.name,
                succeeded = false,
                totalSteps = 0,
                completedSteps = 0,
                zeroTokenSteps = 0,
                healedByAiSteps = 0,
                durationMs = 0L,
                errorMessage = msg,
            )
        }

        val paramPreview = parameters.entries
            .filter { it.value.isNotBlank() }
            .joinToString(", ") { "${it.key}=${it.value}" }
        val taskGoalLabel = if (paramPreview.isNotEmpty()) {
            "[Skill] ${skill.name} ($paramPreview)"
        } else {
            "[Skill] ${skill.name}"
        }

        var currentTaskRun = TaskRunEntity(
            goal = taskGoalLabel,
            status = TaskStatus.RUNNING,
            stepCount = 0,
            maxSteps = totalSteps,
            modeUsed = initialSettings.llmConfig.mode,
            startedAt = startedAt,
        )
        val taskRunId = persistence?.insertTaskRun(currentTaskRun) ?: 0L
        currentTaskRun = currentTaskRun.copy(id = taskRunId)

        onUiStateUpdate {
            AgentRunUiState(
                taskRunId = taskRunId.takeIf { it > 0L },
                goal = taskGoalLabel,
                status = AgentState.RUNNING,
                phase = AgentPhase.FAST_LOCAL,
                currentStep = 0,
                maxSteps = totalSteps,
                activeSkillName = skill.name,
                zeroTokenSteps = 0,
                healedSteps = 0,
                lastThought = "Menjalankan Skill '${skill.name}' (Fast-Replay 0-Token)...",
                lastActionSummary = "Skill • ${skill.name}",
                remainingDailyQuota = initialSettings.remainingDailyQuota,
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
                        taskRunId = taskRunId,
                        stepNumber = recordedLogStepNumber,
                        packageName = screen.packageName,
                        screenHash = screen.screenHash,
                        thought = action.thought,
                        actionType = action.action,
                        targetNodeId = action.targetNodeId,
                        targetLabel = targetLabel,
                        inputText = action.text,
                        requiresConfirmation = action.requiresConfirmation || safetyStatus.startsWith("CONFIRMED"),
                        safetyStatus = safetyStatus,
                        succeeded = succeeded,
                        errorMessage = errorMessage,
                        durationMs = durationMs,
                        createdAt = clock(),
                    ),
                )
                currentTaskRun = currentTaskRun.copy(stepCount = recordedLogStepNumber)
                persistence.updateTaskRun(currentTaskRun)
            }
            history += StepHistoryItem(
                stepNumber = recordedLogStepNumber,
                screenHash = screen.screenHash,
                packageName = screen.packageName,
                thought = action.thought,
                action = action.action,
                targetNodeId = action.targetNodeId,
                text = action.text,
                succeeded = succeeded,
                errorMessage = errorMessage,
            )
            val telemetrySource = when {
                safetyStatus.contains("VISION") -> StepTelemetrySource.VISION_SOM
                safetyStatus.contains("SELF_HEAL") -> StepTelemetrySource.AI_HEALED
                safetyStatus.startsWith("CONFIRMED") -> StepTelemetrySource.SAFETY
                else -> StepTelemetrySource.ZERO_TOKEN
            }
            val graphNode = when {
                safetyStatus.contains("NORMALIZER") -> BrainGraphNode.START_NORMALIZER
                safetyStatus.contains("POPUP") -> BrainGraphNode.POPUP_GUARD
                safetyStatus.contains("VISION") -> BrainGraphNode.VISION_FALLBACK
                safetyStatus.contains("SELF_HEAL") -> BrainGraphNode.AI_PLAN
                else -> BrainGraphNode.FAST_REPLAY
            }
            onTelemetryEvent(
                MissionControlEvent(
                    type = MissionControlEventType.STEP_LOG,
                    timestamp = clock(),
                    taskRunId = taskRunId.takeIf { it > 0L },
                    goal = taskGoalLabel,
                    activeNode = graphNode,
                    targetLabel = targetLabel,
                    thought = action.thought,
                    actionType = action.action,
                    stepSource = telemetrySource,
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
            skillStore.recordSkillRunMetrics(
                skillId = skill.id,
                succeeded = false,
                zeroTokenSteps = zeroTokenSteps,
                healedSteps = healedByAiSteps,
            )
            if (persistence != null && taskRunId > 0L) {
                persistence.updateTaskRun(
                    currentTaskRun.copy(
                        status = taskStatus,
                        errorMessage = reason,
                        stepCount = recordedLogStepNumber,
                        finishedAt = clock(),
                    ),
                )
            }
            onUiStateUpdate {
                it.copy(
                    status = finalStatus,
                    phase = phase,
                    currentStep = completedSteps,
                    zeroTokenSteps = zeroTokenSteps,
                    healedSteps = healedByAiSteps,
                    visionSteps = visionFallbackSteps,
                    errorMessage = reason,
                    pendingConfirmation = null,
                )
            }
            return SkillReplayResult(
                skillId = skill.id,
                skillName = skill.name,
                succeeded = false,
                totalSteps = totalSteps,
                completedSteps = completedSteps,
                zeroTokenSteps = zeroTokenSteps,
                healedByAiSteps = healedByAiSteps,
                visionFallbackSteps = visionFallbackSteps,
                healedStepIds = healedStepIds.toList(),
                durationMs = durationMs,
                errorMessage = reason,
            )
        }

        try {
            for ((index, step) in orderedSteps.withIndex()) {
                awaitIfPaused()
                val stepPosition = index + 1
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                onUiStateUpdate {
                    it.copy(
                        phase = AgentPhase.OBSERVING,
                        currentStep = stepPosition,
                        maxSteps = totalSteps,
                    )
                }

                val initialScreen = cachedNextScreen?.also { cachedNextScreen = null }
                    ?: observeScreenWithRetry()
                    ?: return abortWithFailure(
                        reason = "Tidak dapat membaca layar aktif pada langkah $stepPosition/$totalSteps.",
                    )
                var screen: CompressedScreen = initialScreen
                onTelemetryEvent(
                    MissionControlEvent(
                        type = MissionControlEventType.UI_TREE_SNAPSHOT,
                        timestamp = clock(),
                        taskRunId = taskRunId.takeIf { it > 0L },
                        goal = taskGoalLabel,
                        stepNumber = stepPosition,
                        uiTreeSnapshot = screen,
                    ),
                )

                // 1. SAFETY SCREEN CHECK (App Blocklist)
                val screenVerdict = safetyEvaluator.evaluateScreen(
                    screen = screen,
                    blockedPackages = liveSettings.blockedPackages,
                    currentStep = 1,
                    maxSteps = totalSteps + 10,
                    recentScreenHashes = emptyList(),
                )
                if (screenVerdict is SafetyVerdict.Block) {
                    return abortWithFailure(
                        reason = screenVerdict.reason,
                        finalStatus = if (screenVerdict.blockedPackage != null) AgentState.BLOCKED_BY_SAFETY else AgentState.FAILED,
                        taskStatus = if (screenVerdict.blockedPackage != null) TaskStatus.BLOCKED_BY_SAFETY else TaskStatus.FAILED,
                    )
                }

                // 2. START-STATE NORMALIZER (0-Token) sebelum langkah pertama bila tidak diawali OPEN_APP
                if (!startNormalized) {
                    startNormalized = true
                    if (step.actionType != AgentActionType.OPEN_APP && skill.targetPackage.isNotBlank()) {
                        val decision = startStateNormalizer.evaluate(
                            goal = "buka ${skill.targetPackage}",
                            currentScreen = screen,
                            blockedPackages = liveSettings.blockedPackages,
                        )
                        val startAction = when (decision) {
                            is StartNormalizationDecision.LaunchTargetApp -> decision.action
                            is StartNormalizationDecision.ReturnHome -> decision.action
                            StartNormalizationDecision.AlreadyNormalized -> null
                        }
                        if (startAction != null) {
                            onUiStateUpdate {
                                it.copy(
                                    phase = AgentPhase.FAST_LOCAL,
                                    lastThought = startAction.thought,
                                    lastActionSummary = "0-Token • Buka ${skill.targetPackage}",
                                )
                            }
                            val startExec = actionExecutor.execute(startAction)
                            logStep(
                                screen = screen,
                                action = startAction,
                                targetLabel = skill.targetPackage,
                                safetyStatus = if (startExec.exceptionOrNull() is BlockedPackageLaunchException) {
                                    "BLOCKED_BY_SAFETY"
                                } else {
                                    "FAST_LOCAL_NORMALIZER"
                                },
                                succeeded = startExec.isSuccess,
                                errorMessage = startExec.exceptionOrNull()?.message,
                                stepStartMs = stepStartMs,
                            )
                            val blockedStart = startExec.exceptionOrNull() as? BlockedPackageLaunchException
                            if (blockedStart != null) {
                                return abortWithFailure(
                                    reason = blockedStart.message,
                                    finalStatus = AgentState.BLOCKED_BY_SAFETY,
                                    taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                                )
                            }
                            if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                            screen = observeScreenWithRetry() ?: screen
                        }
                    }
                }

                // 3. ZERO-TOKEN LOCAL POP-UP INTERCEPTOR (maks 2 pop-up berturut-turut per langkah)
                var popupAttempts = 0
                while (popupAttempts < MAX_POPUP_DISMISSALS_PER_STEP) {
                    when (val popupResult = popupInterceptor.inspect(screen, dismissedPopupKeys)) {
                        is PopupInterceptResult.DismissLocally -> {
                            popupAttempts++
                            dismissedPopupKeys += "${screen.screenHash}:${popupResult.targetNodeId}"
                            onUiStateUpdate {
                                it.copy(
                                    phase = AgentPhase.FAST_LOCAL,
                                    lastThought = popupResult.action.thought,
                                    lastActionSummary = "0-Token • Tutup '${popupResult.matchedLabel}'",
                                )
                            }
                            val dismissExec = actionExecutor.execute(popupResult.action)
                            logStep(
                                screen = screen,
                                action = popupResult.action,
                                targetLabel = popupResult.matchedLabel,
                                safetyStatus = "FAST_LOCAL_POPUP",
                                succeeded = dismissExec.isSuccess,
                                errorMessage = dismissExec.exceptionOrNull()?.message,
                                stepStartMs = stepStartMs,
                            )
                            if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                            screen = observeScreenWithRetry() ?: break
                        }

                        is PopupInterceptResult.RequireSafetyPause -> {
                            val approved = awaitUserConfirmation(
                                popupResult.action,
                                popupResult.reason,
                                popupResult.matchedKeyword,
                                popupResult.targetLabel,
                            )
                            if (!approved) {
                                return abortWithFailure(
                                    reason = "Eksekusi Skill dibatalkan oleh pengguna pada dialog sensitif.",
                                    finalStatus = AgentState.CANCELLED,
                                    taskStatus = TaskStatus.CANCELLED,
                                    phase = AgentPhase.IDLE,
                                )
                            }
                            screen.nodes.forEach { dismissedPopupKeys += "${screen.screenHash}:${it.id}" }
                            break
                        }

                        PopupInterceptResult.None -> break
                    }
                }

                awaitIfPaused()

                // 4. SUBSTITUSI VARIABEL {{var}}
                val resolvedText = resolveStepInputText(step, parameters)
                val selector = SkillJsonCodec.decodeSelector(step.semanticSelectorJson)

                // 5. FAST PATH DETERMINISTIK (0 TOKEN AI)
                val fastPathOutcome = attemptFastDeterministicStep(
                    step = step,
                    stepPosition = stepPosition,
                    totalSteps = totalSteps,
                    selector = selector,
                    resolvedText = resolvedText,
                    skillTargetPackage = skill.targetPackage,
                    screen = screen,
                    blockedPackages = liveSettings.blockedPackages,
                    stepDelayMs = liveSettings.stepDelayMs,
                    dismissedPopupKeys = dismissedPopupKeys,
                    onUiStateUpdate = onUiStateUpdate,
                    awaitUserConfirmation = awaitUserConfirmation,
                    logStep = { s, a, lbl, safety, ok, err ->
                        logStep(s, a, lbl, safety, ok, err, stepStartMs)
                    },
                )

                when (fastPathOutcome) {
                    is FastStepOutcome.Succeeded -> {
                        zeroTokenSteps++
                        completedSteps++
                        cachedNextScreen = fastPathOutcome.nextScreen
                        onUiStateUpdate {
                            it.copy(
                                zeroTokenSteps = zeroTokenSteps,
                                healedSteps = healedByAiSteps,
                            )
                        }
                        continue
                    }

                    is FastStepOutcome.Blocked -> {
                        return abortWithFailure(
                            reason = fastPathOutcome.reason,
                            finalStatus = AgentState.BLOCKED_BY_SAFETY,
                            taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                        )
                    }

                    is FastStepOutcome.Cancelled -> {
                        return abortWithFailure(
                            reason = fastPathOutcome.reason,
                            finalStatus = AgentState.CANCELLED,
                            taskStatus = TaskStatus.CANCELLED,
                            phase = AgentPhase.IDLE,
                        )
                    }

                    is FastStepOutcome.NeedsSelfHealing -> {
                        // 6. PERSISTENT AI SELF-HEALING + VISION SET-OF-MARK FALLBACK
                        val healScreen = fastPathOutcome.latestScreen
                        val healReason = fastPathOutcome.reason

                        val healingContext = buildSelfHealingContext(
                            skillName = skill.name,
                            stepPosition = stepPosition,
                            totalSteps = totalSteps,
                            step = step,
                            selector = selector,
                            resolvedText = resolvedText,
                            reason = healReason,
                        )
                        val healingGoal = buildSelfHealingGoal(
                            skillName = skill.name,
                            step = step,
                            selector = selector,
                            resolvedText = resolvedText,
                        )

                        var stepHealed = false
                        var usedVisionForStep = false
                        var lastHealFailureReason = healReason
                        val maxAttemptsForStep = if (visionCapturer != null) 3 else 1

                        var attempt = 0
                        while (attempt < maxAttemptsForStep && !stepHealed) {
                            attempt++
                            val visionDecision = visionFallbackPolicy.evaluate(
                                screen = healScreen,
                                consecutiveTextFailures = consecutiveTextSelfHealFailures,
                            )
                            val shouldUseVision = visionDecision.shouldTrigger && visionCapturer != null
                            var attemptVisionMarks: List<SetOfMarkItem> = emptyList()

                            val (planResponse, resolvedHealedAction, isVisionAttempt) = if (shouldUseVision) {
                                onUiStateUpdate {
                                    it.copy(
                                        phase = AgentPhase.VISION_FALLBACK,
                                        lastThought = "Vision SoM: ${visionDecision.reason}",
                                        lastActionSummary = "Vision • Set-of-Mark '${selector.humanLabel()}'",
                                    )
                                }
                                val visionPayload = visionCapturer?.captureAnnotatedScreen(
                                    screen = healScreen,
                                    reason = visionDecision.reason,
                                )
                                if (visionPayload != null) {
                                    attemptVisionMarks = visionPayload.marks
                                    val resp = try {
                                        planner.planNextActionWithVision(
                                            config = liveSettings.llmConfig,
                                            goal = healingGoal,
                                            screen = healScreen,
                                            visionPayload = visionPayload,
                                            history = history,
                                            currentStep = stepPosition,
                                            maxSteps = totalSteps,
                                            failureContext = healingContext,
                                        )
                                    } catch (quotaError: LlmClientException.QuotaExceededException) {
                                        settingsProvider.updateRemainingDailyQuota(0)
                                        onUiStateUpdate { it.copy(remainingDailyQuota = 0) }
                                        return abortWithFailure(reason = quotaError.message)
                                    } catch (llmError: LlmClientException) {
                                        return abortWithFailure(reason = "Vision Self-Healing gagal: ${llmError.message}")
                                    }
                                    val resolved = visionFallbackPolicy.resolveActionFromMarks(
                                        action = resp.action,
                                        screen = healScreen,
                                        visionPayload = visionPayload,
                                    )
                                    Triple(resp, resolved, true)
                                } else {
                                    onUiStateUpdate {
                                        it.copy(
                                            phase = AgentPhase.RECOVERING,
                                            lastThought = "Self-Healing AI: $healReason",
                                            lastActionSummary = "Recovering • AI mencari '${selector.humanLabel()}'",
                                        )
                                    }
                                    val resp = try {
                                        planner.planNextActionWithContext(
                                            config = liveSettings.llmConfig,
                                            goal = healingGoal,
                                            screen = healScreen,
                                            history = history,
                                            currentStep = stepPosition,
                                            maxSteps = totalSteps,
                                            failureContext = healingContext,
                                        )
                                    } catch (quotaError: LlmClientException.QuotaExceededException) {
                                        settingsProvider.updateRemainingDailyQuota(0)
                                        onUiStateUpdate { it.copy(remainingDailyQuota = 0) }
                                        return abortWithFailure(reason = quotaError.message)
                                    } catch (llmError: LlmClientException) {
                                        return abortWithFailure(reason = "Self-Healing gagal: ${llmError.message}")
                                    }
                                    Triple(resp, resp.action, false)
                                }
                            } else {
                                onUiStateUpdate {
                                    it.copy(
                                        phase = AgentPhase.RECOVERING,
                                        lastThought = "Self-Healing AI: $healReason",
                                        lastActionSummary = "Recovering • AI mencari '${selector.humanLabel()}'",
                                    )
                                }
                                val resp = try {
                                    planner.planNextActionWithContext(
                                        config = liveSettings.llmConfig,
                                        goal = healingGoal,
                                        screen = healScreen,
                                        history = history,
                                        currentStep = stepPosition,
                                        maxSteps = totalSteps,
                                        failureContext = if (attempt > 1) {
                                            "$healingContext (Retry #$attempt after text self-heal failure: $lastHealFailureReason)"
                                        } else {
                                            healingContext
                                        },
                                    )
                                } catch (quotaError: LlmClientException.QuotaExceededException) {
                                    settingsProvider.updateRemainingDailyQuota(0)
                                    onUiStateUpdate { it.copy(remainingDailyQuota = 0) }
                                    return abortWithFailure(reason = quotaError.message)
                                } catch (llmError: LlmClientException) {
                                    return abortWithFailure(reason = "Self-Healing gagal: ${llmError.message}")
                                }
                                Triple(resp, resp.action, false)
                            }

                            if (planResponse.remainingDailyQuota != null) {
                                settingsProvider.updateRemainingDailyQuota(planResponse.remainingDailyQuota)
                            }

                            val healedAction = if (
                                step.actionType == AgentActionType.TYPE &&
                                resolvedHealedAction.action == AgentActionType.TYPE &&
                                !resolvedText.isNullOrBlank()
                            ) {
                                resolvedHealedAction.copy(
                                    text = resolvedText,
                                    requiresConfirmation = resolvedHealedAction.requiresConfirmation || step.isSensitive,
                                )
                            } else {
                                resolvedHealedAction.copy(
                                    requiresConfirmation = resolvedHealedAction.requiresConfirmation || step.isSensitive,
                                )
                            }

                            if (healedAction.action == AgentActionType.FAIL) {
                                val failReason = healedAction.text?.takeIf { it.isNotBlank() } ?: healedAction.thought
                                lastHealFailureReason = failReason
                                if (!isVisionAttempt) {
                                    consecutiveTextSelfHealFailures++
                                    if (attempt < maxAttemptsForStep) {
                                        continue
                                    }
                                }
                                return abortWithFailure(reason = "Self-Healing AI tidak menemukan pengganti: $failReason")
                            }

                            if (healedAction.action == AgentActionType.DONE) {
                                consecutiveTextSelfHealFailures = 0
                                if (isVisionAttempt) {
                                    visionFallbackSteps++
                                    usedVisionForStep = true
                                }
                                healedByAiSteps++
                                completedSteps++
                                logStep(
                                    screen = healScreen,
                                    action = healedAction,
                                    targetLabel = null,
                                    safetyStatus = if (isVisionAttempt) "SKILL_VISION_FALLBACK" else "SKILL_SELF_HEALED",
                                    succeeded = true,
                                    errorMessage = null,
                                    stepStartMs = stepStartMs,
                                )
                                onUiStateUpdate {
                                    it.copy(
                                        zeroTokenSteps = zeroTokenSteps,
                                        healedSteps = healedByAiSteps,
                                        visionSteps = visionFallbackSteps,
                                        remainingDailyQuota = planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                                    )
                                }
                                stepHealed = true
                                break
                            }

                            // Validasi aksi Self-Healing / Vision melalui SafetyGuard (tidak boleh di-bypass)
                            val safetyCheck = evaluateActionWithSafetyGate(
                                action = healedAction,
                                screen = healScreen,
                                blockedPackages = liveSettings.blockedPackages,
                                awaitUserConfirmation = awaitUserConfirmation,
                                visionMarks = attemptVisionMarks,
                            )
                            when (safetyCheck) {
                                is ActionSafetyOutcome.Blocked -> {
                                    return abortWithFailure(
                                        reason = safetyCheck.reason,
                                        finalStatus = AgentState.BLOCKED_BY_SAFETY,
                                        taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                                    )
                                }
                                is ActionSafetyOutcome.Denied -> {
                                    return abortWithFailure(
                                        reason = safetyCheck.reason,
                                        finalStatus = AgentState.CANCELLED,
                                        taskStatus = TaskStatus.CANCELLED,
                                        phase = AgentPhase.IDLE,
                                    )
                                }
                                is ActionSafetyOutcome.Approved -> Unit
                            }

                            val healedTargetLabel = when {
                                healedAction.isSyntheticMark -> {
                                    val markId = healedAction.targetMarkId
                                    val markLabel = healedAction.targetMarkLabel?.takeIf { it.isNotBlank() } ?: "Visual Target"
                                    if (markId != null) "[$markId] $markLabel" else markLabel
                                }
                                else -> resolveTargetLabel(healScreen, healedAction.targetNodeId)
                                    ?: healedAction.targetMarkId?.let { markId ->
                                        val markLabel = healedAction.targetMarkLabel?.takeIf { it.isNotBlank() } ?: "Visual Target"
                                        "[$markId] $markLabel"
                                    }
                                    ?: healedAction.targetNodeId?.let { "Marker [$it]" }
                            }
                            onUiStateUpdate {
                                it.copy(
                                    phase = if (isVisionAttempt) AgentPhase.VISION_FALLBACK else AgentPhase.RECOVERING,
                                    lastThought = healedAction.thought,
                                    lastActionSummary = if (isVisionAttempt) {
                                        "Vision SoM • ${healedAction.action.name} ${healedTargetLabel ?: ""}".trim()
                                    } else {
                                        "Self-Healed • ${healedAction.action.name} ${healedTargetLabel ?: ""}".trim()
                                    },
                                    remainingDailyQuota = planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                                )
                            }

                            val healExecResult = actionExecutor.execute(healedAction)
                            val blockedHeal = healExecResult.exceptionOrNull() as? BlockedPackageLaunchException
                            logStep(
                                screen = healScreen,
                                action = healedAction,
                                targetLabel = healedTargetLabel,
                                safetyStatus = when {
                                    blockedHeal != null -> "BLOCKED_BY_SAFETY"
                                    isVisionAttempt -> "SKILL_VISION_FALLBACK"
                                    else -> "SKILL_SELF_HEALED"
                                },
                                succeeded = healExecResult.isSuccess,
                                errorMessage = healExecResult.exceptionOrNull()?.message,
                                stepStartMs = stepStartMs,
                            )

                            if (blockedHeal != null) {
                                return abortWithFailure(
                                    reason = blockedHeal.message,
                                    finalStatus = AgentState.BLOCKED_BY_SAFETY,
                                    taskStatus = TaskStatus.BLOCKED_BY_SAFETY,
                                )
                            }

                            if (healExecResult.isFailure) {
                                val err = healExecResult.exceptionOrNull()?.message ?: "eksekusi self-healing gagal"
                                lastHealFailureReason = err
                                if (!isVisionAttempt) {
                                    consecutiveTextSelfHealFailures++
                                    if (attempt < maxAttemptsForStep) {
                                        continue
                                    }
                                }
                                return abortWithFailure(reason = "Langkah $stepPosition gagal dieksekusi setelah Self-Healing: $err")
                            }

                            // PERBARUI SELECTOR DI ROOM DB SECARA OTOMATIS AGAR RUN BERIKUTNYA KEMBALI 0 TOKEN
                            val healedNode = if (healedAction.isSyntheticMark) {
                                null
                            } else {
                                healedAction.targetNodeId?.let { id ->
                                    healScreen.nodes.firstOrNull { it.id == id }
                                }
                            }
                            if (healedNode != null) {
                                val updatedSelector = SemanticMatcher.buildSelector(
                                    node = healedNode,
                                    packageName = healScreen.packageName,
                                )
                                val updatedJson = SkillJsonCodec.encodeSelector(updatedSelector)
                                skillStore.updateStepSelector(step.id, updatedJson)
                                healedStepIds += step.id
                            }

                            consecutiveTextSelfHealFailures = 0
                            if (isVisionAttempt) {
                                visionFallbackSteps++
                                usedVisionForStep = true
                            }
                            healedByAiSteps++
                            completedSteps++
                            stepHealed = true
                            if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                            cachedNextScreen = screenObserver.captureScreen()

                            onUiStateUpdate {
                                it.copy(
                                    zeroTokenSteps = zeroTokenSteps,
                                    healedSteps = healedByAiSteps,
                                    visionSteps = visionFallbackSteps,
                                )
                            }
                        }
                        if (!stepHealed && !usedVisionForStep) {
                            return abortWithFailure(reason = "Self-Healing gagal pada langkah $stepPosition: $lastHealFailureReason")
                        }
                    }
                }
            }

            // SEMUA LANGKAH SELESAI!
            val durationMs = (clock() - startedAt).coerceAtLeast(0L)
            skillStore.recordSkillRunMetrics(
                skillId = skill.id,
                succeeded = true,
                zeroTokenSteps = zeroTokenSteps,
                healedSteps = healedByAiSteps,
            )

            val summary = buildString {
                append("Skill '${skill.name}' selesai (${completedSteps}/${totalSteps} langkah): ")
                append("$zeroTokenSteps langkah 0-Token")
                if (healedByAiSteps > 0) {
                    append(", $healedByAiSteps langkah Self-Healed AI")
                }
                if (visionFallbackSteps > 0) {
                    append(", $visionFallbackSteps Vision SoM")
                }
                append(" dalam ${durationMs}ms.")
            }

            if (persistence != null && taskRunId > 0L) {
                persistence.updateTaskRun(
                    currentTaskRun.copy(
                        status = TaskStatus.DONE,
                        summary = summary,
                        stepCount = recordedLogStepNumber,
                        finishedAt = clock(),
                    ),
                )
            }

            onUiStateUpdate {
                it.copy(
                    status = AgentState.COMPLETED,
                    phase = AgentPhase.COMPLETED,
                    currentStep = completedSteps,
                    zeroTokenSteps = zeroTokenSteps,
                    healedSteps = healedByAiSteps,
                    visionSteps = visionFallbackSteps,
                    finalSummary = summary,
                    pendingConfirmation = null,
                )
            }

            return SkillReplayResult(
                skillId = skill.id,
                skillName = skill.name,
                succeeded = true,
                totalSteps = totalSteps,
                completedSteps = completedSteps,
                zeroTokenSteps = zeroTokenSteps,
                healedByAiSteps = healedByAiSteps,
                visionFallbackSteps = visionFallbackSteps,
                healedStepIds = healedStepIds.toList(),
                durationMs = durationMs,
                summary = summary,
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                skillStore.recordSkillRunMetrics(
                    skillId = skill.id,
                    succeeded = false,
                    zeroTokenSteps = zeroTokenSteps,
                    healedSteps = healedByAiSteps,
                )
                if (persistence != null && taskRunId > 0L) {
                    persistence.updateTaskRun(
                        currentTaskRun.copy(
                            status = TaskStatus.CANCELLED,
                            errorMessage = "Skill replay dihentikan oleh pengguna.",
                            stepCount = recordedLogStepNumber,
                            finishedAt = clock(),
                        ),
                    )
                }
                onUiStateUpdate {
                    it.copy(
                        status = AgentState.CANCELLED,
                        phase = AgentPhase.IDLE,
                        errorMessage = "Skill replay dihentikan oleh pengguna.",
                        pendingConfirmation = null,
                    )
                }
            }
            throw cancelled
        } catch (unexpected: Throwable) {
            return abortWithFailure(
                reason = unexpected.message ?: unexpected.javaClass.simpleName,
            )
        }
    }

    private sealed interface FastStepOutcome {
        data class Succeeded(val nextScreen: CompressedScreen?) : FastStepOutcome
        data class NeedsSelfHealing(val latestScreen: CompressedScreen, val reason: String) : FastStepOutcome
        data class Blocked(val reason: String) : FastStepOutcome
        data class Cancelled(val reason: String) : FastStepOutcome
    }

    private sealed interface ActionSafetyOutcome {
        data class Approved(val safetyStatus: String) : ActionSafetyOutcome
        data class Blocked(val reason: String) : ActionSafetyOutcome
        data class Denied(val reason: String) : ActionSafetyOutcome
    }

    private suspend fun attemptFastDeterministicStep(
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

        // Langkah non-elemen (OPEN_APP, BACK, HOME, WAIT, atau SCROLL global)
        if (!requiresElement) {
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
            when (val safety = evaluateActionWithSafetyGate(directAction, screen, blockedPackages, awaitUserConfirmation)) {
                is ActionSafetyOutcome.Blocked -> return FastStepOutcome.Blocked(safety.reason)
                is ActionSafetyOutcome.Denied -> return FastStepOutcome.Cancelled(safety.reason)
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
                    if (blockedDirect != null) {
                        return FastStepOutcome.Blocked(blockedDirect.message)
                    }
                    if (exec.isFailure) {
                        return FastStepOutcome.NeedsSelfHealing(
                            latestScreen = screen,
                            reason = "Aksi ${step.actionType.name} gagal: ${exec.exceptionOrNull()?.message ?: "error"}",
                        )
                    }
                    if (stepDelayMs > 0L) delay(stepDelayMs)
                    val nextScreen = screenObserver.captureScreen()
                    return FastStepOutcome.Succeeded(nextScreen)
                }
            }
        }

        // Langkah berbasis elemen: cari menggunakan SemanticMatcher (0-Token AI)
        val match = semanticMatcher.findBestMatch(
            selector = selector,
            screen = screen,
            expectedAction = step.actionType,
        ) ?: return FastStepOutcome.NeedsSelfHealing(
            latestScreen = screen,
            reason = "Elemen '${selector.humanLabel()}' tidak ditemukan oleh SemanticMatcher di ${screen.packageName}.",
        )

        val matchedLabel = resolveTargetLabel(screen, match.node.id) ?: selector.humanLabel()
        val fastAction = AgentAction(
            thought = "Fast Replay (0-Token, skor=${match.score.toInt()}): ${step.actionType.name} pada '$matchedLabel'.",
            action = step.actionType,
            targetNodeId = match.node.id,
            text = if (step.actionType == AgentActionType.TYPE) resolvedText.orEmpty() else null,
            requiresConfirmation = step.isSensitive,
        )

        when (val safety = evaluateActionWithSafetyGate(fastAction, screen, blockedPackages, awaitUserConfirmation)) {
            is ActionSafetyOutcome.Blocked -> return FastStepOutcome.Blocked(safety.reason)
            is ActionSafetyOutcome.Denied -> return FastStepOutcome.Cancelled(safety.reason)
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

                // Verifikasi perubahan UI melalui ActionVerificationEngine
                if (!actionVerificationEngine.requiresScreenMutation(fastAction.action)) {
                    return FastStepOutcome.Succeeded(screenObserver.captureScreen())
                }

                var postScreen = screenObserver.captureScreen()
                    ?: return FastStepOutcome.Succeeded(null)
                var diff = actionVerificationEngine.diff(screen, postScreen)
                if (!diff.changed && loadingToleranceDelayMs > 0L) {
                    delay(loadingToleranceDelayMs)
                    postScreen = screenObserver.captureScreen() ?: postScreen
                    diff = actionVerificationEngine.diff(screen, postScreen)
                }

                if (diff.changed) {
                    return FastStepOutcome.Succeeded(postScreen)
                }

                // Layar tidak berubah setelah aksi deterministik — cek apakah terhalang pop-up baru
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
                            FastStepOutcome.Succeeded(postScreen)
                        }
                    }
                    is RecoveryPlan.TrySelectiveScroll,
                    is RecoveryPlan.ReplanWithFailureContext,
                    -> {
                        FastStepOutcome.NeedsSelfHealing(
                            latestScreen = postScreen,
                            reason = "ActionVerificationEngine mendeteksi layar tidak berubah setelah ${fastAction.action.name} pada '$matchedLabel'.",
                        )
                    }
                }
            }
        }
    }

    private suspend fun evaluateActionWithSafetyGate(
        action: AgentAction,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        awaitUserConfirmation: suspend (AgentAction, String, String?, String?) -> Boolean,
        visionMarks: List<SetOfMarkItem> = emptyList(),
    ): ActionSafetyOutcome {
        val verdict = if (safetyEvaluator is SafetyGuard) {
            safetyEvaluator.evaluateAction(
                action = action,
                screen = screen,
                blockedPackages = blockedPackages,
                visionMarks = visionMarks,
            )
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
                    resolveTargetLabel(screen, action.targetNodeId)
                        ?: action.targetMarkLabel?.takeIf { it.isNotBlank() }
                }
                val approved = awaitUserConfirmation(
                    action,
                    verdict.reason,
                    verdict.matchedKeyword,
                    targetLabel,
                )
                if (approved) {
                    val tag = if (verdict.matchedKeyword != null) "CONFIRMED_KEYWORD_GATE" else "CONFIRMED_BY_USER"
                    ActionSafetyOutcome.Approved(tag)
                } else {
                    ActionSafetyOutcome.Denied("Aksi sensitif dibatalkan oleh pengguna di Safety Gate.")
                }
            }
        }
    }

    private fun resolveStepInputText(
        step: SkillStepEntity,
        parameters: Map<String, String>,
    ): String? {
        val paramKey = step.parameterKey?.trim()?.takeIf { it.isNotEmpty() }
        val rawInput = step.inputText
        if (rawInput != null) {
            val substituted = SkillParameterUtils.substitute(rawInput, parameters)
            if (substituted != rawInput) {
                return substituted
            }
        }
        if (paramKey != null) {
            val directMatch = parameters.entries.firstOrNull { it.key.equals(paramKey, ignoreCase = true) }?.value
            if (!directMatch.isNullOrEmpty()) {
                return directMatch
            }
        }
        return rawInput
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

    private suspend fun observeScreenWithRetry(): CompressedScreen? {
        repeat(MAX_OBSERVE_ATTEMPTS) { attempt ->
            val snapshot = screenObserver.captureScreen()
            if (snapshot != null) return snapshot
            if (attempt < MAX_OBSERVE_ATTEMPTS - 1 && observeRetryDelayMs > 0L) {
                delay(observeRetryDelayMs)
            }
        }
        return null
    }

    private fun resolveTargetLabel(screen: CompressedScreen, targetNodeId: Int?): String? {
        if (targetNodeId == null) return null
        val node = screen.nodes.firstOrNull { it.id == targetNodeId } ?: return null
        return node.text?.takeIf { it.isNotBlank() }
            ?: node.desc?.takeIf { it.isNotBlank() }
            ?: node.role
    }

    companion object {
        const val DEFAULT_OBSERVE_RETRY_DELAY_MS = 400L
        private const val MAX_OBSERVE_ATTEMPTS = 3
        private const val MAX_POPUP_DISMISSALS_PER_STEP = 2
    }
}
