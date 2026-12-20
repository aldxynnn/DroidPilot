package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.RecoveryPlan
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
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
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Abstraksi persistensi real-time untuk [TaskRunEntity] dan [ActionStepEntity].
 */
interface AgentPersistence {
    suspend fun insertTaskRun(taskRun: TaskRunEntity): Long
    suspend fun updateTaskRun(taskRun: TaskRunEntity)
    suspend fun insertActionStep(step: ActionStepEntity): Long
}

class RoomAgentPersistence(
    private val taskRunDao: TaskRunDao,
    private val actionStepDao: ActionStepDao,
) : AgentPersistence {
    override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long =
        taskRunDao.insertTaskRun(taskRun)

    override suspend fun updateTaskRun(taskRun: TaskRunEntity) {
        taskRunDao.updateTaskRun(taskRun)
    }

    override suspend fun insertActionStep(step: ActionStepEntity): Long =
        actionStepDao.insertStep(step)
}

/**
 * Abstraksi pembacaan konfigurasi dan pembaruan sisa kuota harian untuk [AgentOrchestrator].
 */
interface AgentSettingsProvider {
    suspend fun ensureInitialized()
    suspend fun getSettings(): AppSettings
    suspend fun updateRemainingDailyQuota(remaining: Int?)
}

class RepositoryAgentSettingsProvider(
    private val settingsRepository: SettingsRepository,
) : AgentSettingsProvider {
    override suspend fun ensureInitialized() {
        settingsRepository.ensureInitialized()
    }

    override suspend fun getSettings(): AppSettings = settingsRepository.getSettings()

    override suspend fun updateRemainingDailyQuota(remaining: Int?) {
        settingsRepository.updateRemainingDailyQuota(remaining)
    }
}

/**
 * Orkestrator loop Observe -> Normalize -> SafetyGuard -> Plan -> Act -> Verify:
 * - Mengamati layar melalui [ScreenObserver] (`UiTreeCompressor` <= 60 node).
 * - Menormalisasi start-state dan menutup pop-up jinak secara lokal sebelum memanggil LLM.
 * - Menegakkan 3-lapis [SafetyEvaluator] (App Blocklist, Keyword Gate, Step Budget & Stuck Detector).
 * - Mendukung fallback multimodal Set-of-Mark (API 30+) untuk layar opaque atau gagal berulang.
 * - Mendukung replay Skill deterministik dengan AI self-healing melalui [SkillReplayEngine].
 */
class AgentOrchestrator(
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val planner: AgentPlanner,
    private val safetyEvaluator: SafetyEvaluator,
    private val settingsProvider: AgentSettingsProvider,
    private val persistence: AgentPersistence,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val observeRetryDelayMs: Long = DEFAULT_OBSERVE_RETRY_DELAY_MS,
    private val startStateNormalizer: StartStateNormalizer = StartStateNormalizer(),
    private val popupInterceptor: LocalPopupInterceptor = LocalPopupInterceptor(),
    private val actionVerificationEngine: ActionVerificationEngine = ActionVerificationEngine(popupInterceptor),
    private val loadingToleranceDelayMs: Long = if (observeRetryDelayMs == 0L) 0L else ActionVerificationEngine.DEFAULT_LOADING_TOLERANCE_MS,
    private val skillReplayEngine: SkillReplayEngine? = null,
    private val visionCapturer: VisionScreenCapturer? = null,
    private val visionFallbackPolicy: VisionFallbackPolicy = VisionFallbackPolicy(),
) {
    constructor(
        screenObserver: ScreenObserver,
        actionExecutor: UiActionExecutor,
        planner: AgentPlanner,
        safetyGuard: SafetyGuard,
        settingsRepository: SettingsRepository,
        taskRunDao: TaskRunDao,
        actionStepDao: ActionStepDao,
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        skillReplayEngine: SkillReplayEngine? = null,
        visionCapturer: VisionScreenCapturer? = null,
    ) : this(
        screenObserver = screenObserver,
        actionExecutor = actionExecutor,
        planner = planner,
        safetyEvaluator = safetyGuard,
        settingsProvider = RepositoryAgentSettingsProvider(settingsRepository),
        persistence = RoomAgentPersistence(taskRunDao, actionStepDao),
        scope = scope,
        dispatcher = dispatcher,
        skillReplayEngine = skillReplayEngine,
        visionCapturer = visionCapturer,
    )

    private val _uiState = MutableStateFlow(AgentRunUiState())
    val uiState: StateFlow<AgentRunUiState> = _uiState.asStateFlow()

    private val _telemetryEvents = MutableSharedFlow<MissionControlEvent>(extraBufferCapacity = 64)
    val telemetryEvents: SharedFlow<MissionControlEvent> = _telemetryEvents.asSharedFlow()

    private val runStartMutex = Mutex()
    private val isPaused = MutableStateFlow(false)

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var pendingConfirmationDeferred: CompletableDeferred<Boolean>? = null

    fun startTask(goal: String): Job {
        val trimmedGoal = goal.trim()
        require(trimmedGoal.isNotEmpty()) { "Tujuan tugas tidak boleh kosong." }

        val previousJob = activeJob
        previousJob?.cancel()
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        isPaused.value = false

        val job = scope.launch(dispatcher) {
            runStartMutex.withLock {
                previousJob?.join()
                executeTaskLoop(trimmedGoal)
            }
        }
        activeJob = job
        return job
    }

    fun startSkillReplay(
        skillId: Long,
        parameters: Map<String, String> = emptyMap(),
    ): Job {
        val previousJob = activeJob
        previousJob?.cancel()
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        isPaused.value = false

        val job = scope.launch(dispatcher) {
            runStartMutex.withLock {
                previousJob?.join()
                val engine = skillReplayEngine
                if (engine == null) {
                    _uiState.update {
                        it.copy(
                            status = AgentState.FAILED,
                            phase = AgentPhase.FAILED,
                            errorMessage = "SkillReplayEngine belum dikonfigurasi pada AgentOrchestrator.",
                        )
                    }
                } else {
                    engine.replay(
                        skillId = skillId,
                        parameters = parameters,
                        onUiStateUpdate = { updater -> _uiState.update(updater) },
                        awaitIfPaused = { awaitIfPaused() },
                        awaitUserConfirmation = { action, reason, matchedKeyword, targetLabel ->
                            awaitUserConfirmation(action, reason, matchedKeyword, targetLabel)
                        },
                        onTelemetryEvent = { event ->
                            _telemetryEvents.tryEmit(event)
                        },
                    )
                }
            }
        }
        activeJob = job
        return job
    }

    fun pause() {
        if (activeJob?.isActive != true) return
        isPaused.value = true
        _uiState.update { state ->
            if (state.status == AgentState.RUNNING) {
                state.copy(status = AgentState.PAUSED, phase = AgentPhase.PAUSED)
            } else {
                state
            }
        }
    }

    fun resume() {
        if (activeJob?.isActive != true) return
        isPaused.value = false
        _uiState.update { state ->
            if (state.status == AgentState.PAUSED) {
                state.copy(status = AgentState.RUNNING, phase = AgentPhase.OBSERVING)
            } else {
                state
            }
        }
    }

    fun confirmPendingAction() {
        pendingConfirmationDeferred?.complete(true)
    }

    fun denyPendingAction() {
        pendingConfirmationDeferred?.complete(false)
    }

    fun cancelTask() {
        isPaused.value = false
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        activeJob?.cancel()
    }

    fun resetToIdle() {
        if (activeJob?.isActive == true) return
        _uiState.value = AgentRunUiState(
            remainingDailyQuota = _uiState.value.remainingDailyQuota,
        )
    }

    private suspend fun executeTaskLoop(goal: String) {
        settingsProvider.ensureInitialized()
        val initialSettings = settingsProvider.getSettings()
        val maxSteps = initialSettings.maxSteps
        val startedAt = clock()

        var currentTaskRun = TaskRunEntity(
            goal = goal,
            status = TaskStatus.RUNNING,
            stepCount = 0,
            maxSteps = maxSteps,
            modeUsed = initialSettings.llmConfig.mode,
            startedAt = startedAt,
        )
        val taskRunId = persistence.insertTaskRun(currentTaskRun)
        currentTaskRun = currentTaskRun.copy(id = taskRunId)

        _uiState.value = AgentRunUiState(
            taskRunId = taskRunId,
            goal = goal,
            status = AgentState.RUNNING,
            phase = AgentPhase.OBSERVING,
            currentStep = 0,
            maxSteps = maxSteps,
            remainingDailyQuota = initialSettings.remainingDailyQuota,
        )

        val history = mutableListOf<StepHistoryItem>()
        val recentScreenHashes = mutableListOf<String>()
        val dismissedPopupKeys = mutableSetOf<String>()
        val scrollRecoveredHashes = mutableSetOf<String>()
        var currentStep = 0
        var zeroTokenSteps = 0
        var visionSteps = 0
        var consecutiveTextFailures = 0
        var startNormalized = false
        var cachedNextScreen: CompressedScreen? = null
        var pendingFailureContext: String? = null

        try {
            while (true) {
                awaitIfPaused()
                currentStep += 1
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                // 1. OBSERVE
                updatePhase(AgentPhase.OBSERVING)
                val screen = cachedNextScreen?.also { cachedNextScreen = null }
                    ?: observeScreenWithRetry()
                if (screen == null) {
                    val errorMsg = "Tidak dapat membaca layar aktif. Pastikan AccessibilityService DroidPilot aktif."
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep - 1,
                        errorMessage = errorMsg,
                    )
                    return
                }
                emitUiTreeSnapshot(
                    taskRunId = taskRunId,
                    goal = goal,
                    stepNumber = currentStep,
                    screen = screen,
                )

                // 2. SAFETY CHECK (App Blocklist, Step Budget, Stuck Detector)
                val screenVerdict = safetyEvaluator.evaluateScreen(
                    screen = screen,
                    blockedPackages = liveSettings.blockedPackages,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    recentScreenHashes = recentScreenHashes,
                )

                if (screenVerdict is SafetyVerdict.Block) {
                    handleScreenSafetyBlock(
                        screen = screen,
                        screenVerdict = screenVerdict,
                        currentTaskRun = currentTaskRun,
                        taskRunId = taskRunId,
                        currentStep = currentStep,
                        maxSteps = maxSteps,
                        stepStartMs = stepStartMs,
                    )
                    return
                }

                _uiState.update {
                    it.copy(
                        currentStep = currentStep,
                        maxSteps = maxSteps,
                    )
                }

                // 2A. LOCAL START-STATE NORMALIZER (hanya sebelum langkah LLM pertama)
                if (!startNormalized) {
                    startNormalized = true
                    val normalization = startStateNormalizer.evaluate(
                        goal = goal,
                        currentScreen = screen,
                        blockedPackages = liveSettings.blockedPackages,
                    )
                    val localStartAction = when (normalization) {
                        is StartNormalizationDecision.LaunchTargetApp -> normalization.action
                        is StartNormalizationDecision.ReturnHome -> normalization.action
                        StartNormalizationDecision.AlreadyNormalized -> null
                    }
                    if (localStartAction != null) {
                        val summary = formatActionSummary(localStartAction, null)
                        zeroTokenSteps++
                        _uiState.update {
                            it.copy(
                                phase = AgentPhase.FAST_LOCAL,
                                zeroTokenSteps = zeroTokenSteps,
                                lastThought = localStartAction.thought,
                                lastActionSummary = "Fast Local • $summary",
                            )
                        }
                        val execResult = actionExecutor.execute(localStartAction)
                        val blockedStart = execResult.exceptionOrNull() as? BlockedPackageLaunchException
                        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
                        persistence.insertActionStep(
                            ActionStepEntity(
                                taskRunId = taskRunId,
                                stepNumber = currentStep,
                                packageName = screen.packageName,
                                screenHash = screen.screenHash,
                                thought = localStartAction.thought,
                                actionType = localStartAction.action,
                                inputText = localStartAction.text,
                                safetyStatus = if (blockedStart != null) "BLOCKED_BY_SAFETY" else "FAST_LOCAL_NORMALIZER",
                                succeeded = execResult.isSuccess,
                                errorMessage = execResult.exceptionOrNull()?.message,
                                durationMs = durationMs,
                                createdAt = clock(),
                            ),
                        )
                        if (blockedStart != null) {
                            handleBlockedLaunch(
                                currentTaskRun = currentTaskRun,
                                currentStep = currentStep,
                                message = blockedStart.message,
                            )
                            return
                        }
                        currentTaskRun = currentTaskRun.copy(stepCount = currentStep)
                        persistence.updateTaskRun(currentTaskRun)
                        emitStepTelemetry(
                            taskRunId = taskRunId,
                            goal = goal,
                            stepNumber = currentStep,
                            maxSteps = maxSteps,
                            activeNode = BrainGraphNode.START_NORMALIZER,
                            source = StepTelemetrySource.ZERO_TOKEN,
                            action = localStartAction,
                            targetLabel = localStartAction.text,
                            succeeded = execResult.isSuccess,
                            durationMs = durationMs,
                            zeroTokenSteps = zeroTokenSteps,
                            healedSteps = 0,
                            visionSteps = visionSteps,
                        )
                        history += StepHistoryItem(
                            stepNumber = currentStep,
                            screenHash = screen.screenHash,
                            packageName = screen.packageName,
                            thought = localStartAction.thought,
                            action = localStartAction.action,
                            text = localStartAction.text,
                            succeeded = execResult.isSuccess,
                            errorMessage = execResult.exceptionOrNull()?.message,
                        )
                        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                        continue
                    }
                }

                // 2B. LOCAL POP-UP & DIALOG INTERCEPTOR
                when (val popupResult = popupInterceptor.inspect(screen, dismissedPopupKeys)) {
                    is PopupInterceptResult.DismissLocally -> {
                        val popupAction = popupResult.action
                        zeroTokenSteps++
                        dismissedPopupKeys += "${screen.screenHash}:${popupResult.targetNodeId}"
                        _uiState.update {
                            it.copy(
                                phase = AgentPhase.FAST_LOCAL,
                                zeroTokenSteps = zeroTokenSteps,
                                lastThought = popupAction.thought,
                                lastActionSummary = "Fast Local • Tutup '${popupResult.matchedLabel}'",
                            )
                        }
                        val execResult = actionExecutor.execute(popupAction)
                        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
                        persistence.insertActionStep(
                            ActionStepEntity(
                                taskRunId = taskRunId,
                                stepNumber = currentStep,
                                packageName = screen.packageName,
                                screenHash = screen.screenHash,
                                thought = popupAction.thought,
                                actionType = popupAction.action,
                                targetNodeId = popupResult.targetNodeId,
                                targetLabel = popupResult.matchedLabel,
                                safetyStatus = "FAST_LOCAL_POPUP",
                                succeeded = execResult.isSuccess,
                                errorMessage = execResult.exceptionOrNull()?.message,
                                durationMs = durationMs,
                                createdAt = clock(),
                            ),
                        )
                        currentTaskRun = currentTaskRun.copy(stepCount = currentStep)
                        persistence.updateTaskRun(currentTaskRun)
                        emitStepTelemetry(
                            taskRunId = taskRunId,
                            goal = goal,
                            stepNumber = currentStep,
                            maxSteps = maxSteps,
                            activeNode = BrainGraphNode.POPUP_GUARD,
                            source = StepTelemetrySource.ZERO_TOKEN,
                            action = popupAction,
                            targetLabel = popupResult.matchedLabel,
                            succeeded = execResult.isSuccess,
                            durationMs = durationMs,
                            zeroTokenSteps = zeroTokenSteps,
                            healedSteps = 0,
                            visionSteps = visionSteps,
                        )
                        history += StepHistoryItem(
                            stepNumber = currentStep,
                            screenHash = screen.screenHash,
                            packageName = screen.packageName,
                            thought = popupAction.thought,
                            action = popupAction.action,
                            targetNodeId = popupResult.targetNodeId,
                            succeeded = execResult.isSuccess,
                            errorMessage = execResult.exceptionOrNull()?.message,
                        )
                        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                        continue
                    }

                    is PopupInterceptResult.RequireSafetyPause -> {
                        val approved = awaitUserConfirmation(
                            action = popupResult.action,
                            reason = popupResult.reason,
                            matchedKeyword = popupResult.matchedKeyword,
                            targetLabel = popupResult.targetLabel,
                        )
                        if (!approved) {
                            handleConfirmationDenied(
                                action = popupResult.action,
                                screen = screen,
                                targetLabel = popupResult.targetLabel,
                                currentTaskRun = currentTaskRun,
                                taskRunId = taskRunId,
                                currentStep = currentStep,
                                stepStartMs = stepStartMs,
                            )
                            return
                        }
                        screen.nodes.forEach { dismissedPopupKeys += "${screen.screenHash}:${it.id}" }
                    }

                    PopupInterceptResult.None -> Unit
                }

                awaitIfPaused()

                // 3. AI PLANNING atau VISION SET-OF-MARK FALLBACK
                val failureContextForStep = pendingFailureContext?.takeIf { it.isNotBlank() }
                pendingFailureContext = null

                val visionDecision = visionFallbackPolicy.evaluate(
                    screen = screen,
                    consecutiveTextFailures = consecutiveTextFailures,
                )
                var usedVisionFallback = false
                val visionPayload = if (visionDecision.shouldTrigger && visionCapturer != null) {
                    _uiState.update {
                        it.copy(
                            phase = AgentPhase.VISION_FALLBACK,
                            lastThought = visionDecision.reason,
                            lastActionSummary = "Vision • Set-of-Mark analisis layar",
                        )
                    }
                    visionCapturer.captureAnnotatedScreen(screen, visionDecision.reason)
                } else {
                    null
                }

                if (visionPayload == null) {
                    updatePhase(AgentPhase.AI_PLANNING)
                } else {
                    usedVisionFallback = true
                }

                val planResponse = try {
                    if (visionPayload != null) {
                        planner.planNextActionWithVision(
                            config = liveSettings.llmConfig,
                            goal = goal,
                            screen = screen,
                            visionPayload = visionPayload,
                            history = history,
                            currentStep = currentStep,
                            maxSteps = maxSteps,
                            failureContext = failureContextForStep,
                        )
                    } else {
                        planner.planNextActionWithContext(
                            config = liveSettings.llmConfig,
                            goal = goal,
                            screen = screen,
                            history = history,
                            currentStep = currentStep,
                            maxSteps = maxSteps,
                            failureContext = failureContextForStep,
                        )
                    }
                } catch (quotaError: LlmClientException.QuotaExceededException) {
                    settingsProvider.updateRemainingDailyQuota(0)
                    _uiState.update { it.copy(remainingDailyQuota = 0) }
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep - 1,
                        errorMessage = quotaError.message,
                    )
                    return
                } catch (llmError: LlmClientException) {
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep - 1,
                        errorMessage = llmError.message,
                    )
                    return
                }

                if (planResponse.remainingDailyQuota != null) {
                    settingsProvider.updateRemainingDailyQuota(planResponse.remainingDailyQuota)
                }

                val action = if (visionPayload != null) {
                    visionSteps++
                    visionFallbackPolicy.resolveActionFromMarks(
                        action = planResponse.action,
                        screen = screen,
                        visionPayload = visionPayload,
                    )
                } else {
                    planResponse.action
                }
                val targetLabel = when {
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

                val actionSummary = formatActionSummary(action, targetLabel)
                _uiState.update {
                    it.copy(
                        visionSteps = visionSteps,
                        lastThought = action.thought,
                        lastActionSummary = if (usedVisionFallback) "Vision SoM • $actionSummary" else actionSummary,
                        remainingDailyQuota = planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                    )
                }

                // Terminal actions dari LLM: DONE / FAIL
                if (action.action == AgentActionType.DONE) {
                    val summary = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
                    val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
                    persistence.insertActionStep(
                        ActionStepEntity(
                            taskRunId = taskRunId,
                            stepNumber = currentStep,
                            packageName = screen.packageName,
                            screenHash = screen.screenHash,
                            thought = action.thought,
                            actionType = AgentActionType.DONE,
                            targetNodeId = action.targetNodeId,
                            targetLabel = targetLabel,
                            inputText = summary,
                            safetyStatus = "ALLOWED",
                            succeeded = true,
                            durationMs = durationMs,
                            createdAt = clock(),
                        ),
                    )
                    persistence.updateTaskRun(
                        currentTaskRun.copy(
                            status = TaskStatus.DONE,
                            summary = summary,
                            stepCount = currentStep,
                            finishedAt = clock(),
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            status = AgentState.COMPLETED,
                            phase = AgentPhase.COMPLETED,
                            currentStep = currentStep,
                            finalSummary = summary,
                            pendingConfirmation = null,
                        )
                    }
                    return
                }

                if (action.action == AgentActionType.FAIL) {
                    val reason = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
                    val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
                    persistence.insertActionStep(
                        ActionStepEntity(
                            taskRunId = taskRunId,
                            stepNumber = currentStep,
                            packageName = screen.packageName,
                            screenHash = screen.screenHash,
                            thought = action.thought,
                            actionType = AgentActionType.FAIL,
                            targetNodeId = action.targetNodeId,
                            targetLabel = targetLabel,
                            inputText = reason,
                            safetyStatus = "ALLOWED",
                            succeeded = false,
                            errorMessage = reason,
                            durationMs = durationMs,
                            createdAt = clock(),
                        ),
                    )
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep,
                        errorMessage = reason,
                    )
                    return
                }

                // 4. ACTION SAFETY GATE
                val actionVerdict = if (safetyEvaluator is SafetyGuard) {
                    safetyEvaluator.evaluateAction(
                        action = action,
                        screen = screen,
                        blockedPackages = liveSettings.blockedPackages,
                        visionMarks = visionPayload?.marks.orEmpty(),
                    )
                } else {
                    safetyEvaluator.evaluateAction(action = action, screen = screen)
                }

                var safetyStatus = if (usedVisionFallback) "VISION_FALLBACK" else "ALLOWED"
                when (actionVerdict) {
                    is SafetyVerdict.Block -> {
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
                                requiresConfirmation = action.requiresConfirmation,
                                safetyStatus = "BLOCKED_BY_SAFETY",
                                succeeded = false,
                                errorMessage = actionVerdict.reason,
                                durationMs = durationMs,
                                createdAt = clock(),
                            ),
                        )
                        handleBlockedLaunch(
                            currentTaskRun = currentTaskRun,
                            currentStep = currentStep,
                            message = actionVerdict.reason,
                        )
                        return
                    }

                    is SafetyVerdict.RequireConfirmation -> {
                        val approved = awaitUserConfirmation(
                            action = action,
                            reason = actionVerdict.reason,
                            matchedKeyword = actionVerdict.matchedKeyword,
                            targetLabel = targetLabel,
                        )
                        if (!approved) {
                            handleConfirmationDenied(
                                action = action,
                                screen = screen,
                                targetLabel = targetLabel,
                                currentTaskRun = currentTaskRun,
                                taskRunId = taskRunId,
                                currentStep = currentStep,
                                stepStartMs = stepStartMs,
                            )
                            return
                        }
                        safetyStatus = if (actionVerdict.matchedKeyword != null) {
                            "CONFIRMED_KEYWORD_GATE"
                        } else {
                            "CONFIRMED_BY_USER"
                        }
                    }

                    SafetyVerdict.Allow -> Unit
                }

                awaitIfPaused()

                // 5. ACT
                val executionResult = if (action.action == AgentActionType.ASK_CONFIRMATION) {
                    Result.success(Unit)
                } else {
                    actionExecutor.execute(action)
                }

                // 6. VERIFY & SELECTIVE FAILURE RECOVERY + PERSIST REAL-TIME
                val blockedLaunch = executionResult.exceptionOrNull() as? BlockedPackageLaunchException
                val succeeded = executionResult.isSuccess
                val errorMessage = executionResult.exceptionOrNull()?.message
                val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)

                if (blockedLaunch != null) {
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
                            requiresConfirmation = action.requiresConfirmation,
                            safetyStatus = "BLOCKED_BY_SAFETY",
                            succeeded = false,
                            errorMessage = blockedLaunch.message,
                            durationMs = durationMs,
                            createdAt = clock(),
                        ),
                    )
                    handleBlockedLaunch(
                        currentTaskRun = currentTaskRun,
                        currentStep = currentStep,
                        message = blockedLaunch.message,
                    )
                    return
                }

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
                        requiresConfirmation = action.requiresConfirmation || safetyStatus != "ALLOWED",
                        safetyStatus = safetyStatus,
                        succeeded = succeeded,
                        errorMessage = errorMessage,
                        durationMs = durationMs,
                        createdAt = clock(),
                    ),
                )
                currentTaskRun = currentTaskRun.copy(stepCount = currentStep)
                persistence.updateTaskRun(currentTaskRun)

                emitStepTelemetry(
                    taskRunId = taskRunId,
                    goal = goal,
                    stepNumber = currentStep,
                    maxSteps = maxSteps,
                    activeNode = if (usedVisionFallback) BrainGraphNode.VISION_FALLBACK else BrainGraphNode.AI_PLAN,
                    source = when {
                        usedVisionFallback -> StepTelemetrySource.VISION_SOM
                        safetyStatus.startsWith("CONFIRMED") -> StepTelemetrySource.SAFETY
                        else -> StepTelemetrySource.AI_PLAN
                    },
                    action = action,
                    targetLabel = targetLabel,
                    succeeded = succeeded,
                    durationMs = durationMs,
                    zeroTokenSteps = zeroTokenSteps,
                    healedSteps = 0,
                    visionSteps = visionSteps,
                )

                recentScreenHashes += screen.screenHash
                history += StepHistoryItem(
                    stepNumber = currentStep,
                    screenHash = screen.screenHash,
                    packageName = screen.packageName,
                    thought = action.thought,
                    action = action.action,
                    targetNodeId = action.targetNodeId,
                    text = action.text,
                    succeeded = succeeded,
                    errorMessage = errorMessage,
                )

                if (action.action != AgentActionType.WAIT && action.action != AgentActionType.ASK_CONFIRMATION) {
                    if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)

                    if (succeeded && actionVerificationEngine.requiresScreenMutation(action.action)) {
                        var postScreen = screenObserver.captureScreen()
                        if (postScreen != null) {
                            var diff = actionVerificationEngine.diff(screen, postScreen)
                            if (!diff.changed && loadingToleranceDelayMs > 0L) {
                                updatePhase(AgentPhase.RECOVERING)
                                delay(loadingToleranceDelayMs)
                                postScreen = screenObserver.captureScreen() ?: postScreen
                                diff = actionVerificationEngine.diff(screen, postScreen)
                            }

                            if (diff.changed) {
                                consecutiveTextFailures = 0
                                cachedNextScreen = postScreen
                            } else {
                                updatePhase(AgentPhase.RECOVERING)
                                val recoveryPlan = actionVerificationEngine.evaluatePostAction(
                                    action = action,
                                    beforeScreen = screen,
                                    afterScreen = postScreen,
                                    dismissedPopupKeys = dismissedPopupKeys,
                                    scrollRecoveredHashes = scrollRecoveredHashes,
                                )
                                when (recoveryPlan) {
                                    is RecoveryPlan.VerifiedChanged -> {
                                        consecutiveTextFailures = 0
                                        cachedNextScreen = postScreen
                                    }
                                    is RecoveryPlan.DismissBlockingPopup -> {
                                        dismissedPopupKeys += "${postScreen.screenHash}:${recoveryPlan.targetNodeId}"
                                        _uiState.update {
                                            it.copy(
                                                phase = AgentPhase.RECOVERING,
                                                lastThought = recoveryPlan.action.thought,
                                                lastActionSummary = "Recovering • Tutup '${recoveryPlan.matchedLabel}'",
                                            )
                                        }
                                        actionExecutor.execute(recoveryPlan.action)
                                        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                                        cachedNextScreen = screenObserver.captureScreen()
                                    }
                                    is RecoveryPlan.PauseForSensitivePopup -> {
                                        val approved = awaitUserConfirmation(
                                            action = recoveryPlan.pause.action,
                                            reason = recoveryPlan.pause.reason,
                                            matchedKeyword = recoveryPlan.pause.matchedKeyword,
                                            targetLabel = recoveryPlan.pause.targetLabel,
                                        )
                                        if (!approved) {
                                            handleConfirmationDenied(
                                                action = recoveryPlan.pause.action,
                                                screen = postScreen,
                                                targetLabel = recoveryPlan.pause.targetLabel,
                                                currentTaskRun = currentTaskRun,
                                                taskRunId = taskRunId,
                                                currentStep = currentStep,
                                                stepStartMs = stepStartMs,
                                            )
                                            return
                                        }
                                        postScreen.nodes.forEach { dismissedPopupKeys += "${postScreen.screenHash}:${it.id}" }
                                        cachedNextScreen = postScreen
                                    }
                                    is RecoveryPlan.TrySelectiveScroll -> {
                                        scrollRecoveredHashes += postScreen.screenHash
                                        _uiState.update {
                                            it.copy(
                                                phase = AgentPhase.RECOVERING,
                                                lastThought = recoveryPlan.action.thought,
                                                lastActionSummary = "Recovering • Scroll selektif",
                                            )
                                        }
                                        actionExecutor.execute(recoveryPlan.action)
                                        if (liveSettings.stepDelayMs > 0L) delay(liveSettings.stepDelayMs)
                                        cachedNextScreen = screenObserver.captureScreen()
                                    }
                                    is RecoveryPlan.ReplanWithFailureContext -> {
                                        consecutiveTextFailures++
                                        pendingFailureContext = recoveryPlan.failureContext
                                        _uiState.update {
                                            it.copy(
                                                phase = AgentPhase.RECOVERING,
                                                lastActionSummary = "Recovering • Re-plan AI",
                                            )
                                        }
                                        cachedNextScreen = postScreen
                                    }
                                }
                            }
                        }
                    } else if (!succeeded) {
                        consecutiveTextFailures++
                        pendingFailureContext = "PREVIOUS ACTION EXECUTION FAILED: ${action.action.name} failed with error '${errorMessage ?: "unknown"}'. Choose a different approach."
                    } else {
                        consecutiveTextFailures = 0
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            handleCancellation(currentTaskRun)
            throw cancelled
        } catch (unexpected: Throwable) {
            finishTaskWithFailure(
                taskRun = currentTaskRun,
                stepCount = currentTaskRun.stepCount,
                errorMessage = unexpected.message ?: unexpected.javaClass.simpleName,
            )
        }
    }

    private suspend fun handleBlockedLaunch(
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
        _uiState.update {
            it.copy(
                status = AgentState.BLOCKED_BY_SAFETY,
                phase = AgentPhase.SAFETY_PAUSE,
                currentStep = currentStep,
                errorMessage = message,
                pendingConfirmation = null,
            )
        }
    }

    private suspend fun handleScreenSafetyBlock(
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
        _uiState.update {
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

    private suspend fun handleConfirmationDenied(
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
        _uiState.update {
            it.copy(
                status = AgentState.CANCELLED,
                phase = AgentPhase.IDLE,
                currentStep = currentStep,
                errorMessage = cancelReason,
                pendingConfirmation = null,
            )
        }
    }

    private suspend fun handleCancellation(currentTaskRun: TaskRunEntity) {
        withContext(NonCancellable) {
            pendingConfirmationDeferred?.cancel()
            pendingConfirmationDeferred = null
            isPaused.value = false

            val cancelMsg = "Tugas dihentikan oleh pengguna."
            persistence.updateTaskRun(
                currentTaskRun.copy(
                    status = TaskStatus.CANCELLED,
                    errorMessage = cancelMsg,
                    stepCount = currentTaskRun.stepCount,
                    finishedAt = clock(),
                ),
            )
            _uiState.update {
                it.copy(
                    status = AgentState.CANCELLED,
                    phase = AgentPhase.IDLE,
                    pendingConfirmation = null,
                    errorMessage = cancelMsg,
                )
            }
        }
    }

    private fun updatePhase(phase: AgentPhase) {
        _uiState.update { state ->
            if (state.status == AgentState.RUNNING) {
                state.copy(phase = phase)
            } else {
                state
            }
        }
    }

    private suspend fun awaitIfPaused() {
        if (!isPaused.value) return
        isPaused.first { !it }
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

    private suspend fun awaitUserConfirmation(
        action: AgentAction,
        reason: String,
        matchedKeyword: String?,
        targetLabel: String?,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingConfirmationDeferred = deferred
        _uiState.update {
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
            _uiState.update {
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

    private suspend fun finishTaskWithFailure(
        taskRun: TaskRunEntity,
        stepCount: Int,
        errorMessage: String,
    ) {
        persistence.updateTaskRun(
            taskRun.copy(
                status = TaskStatus.FAILED,
                errorMessage = errorMessage,
                stepCount = stepCount,
                finishedAt = clock(),
            ),
        )
        _uiState.update {
            it.copy(
                status = AgentState.FAILED,
                phase = AgentPhase.FAILED,
                currentStep = stepCount,
                errorMessage = errorMessage,
                pendingConfirmation = null,
            )
        }
    }

    private fun emitUiTreeSnapshot(
        taskRunId: Long,
        goal: String,
        stepNumber: Int,
        screen: CompressedScreen,
    ) {
        _telemetryEvents.tryEmit(
            MissionControlEvent(
                type = MissionControlEventType.UI_TREE_SNAPSHOT,
                timestamp = clock(),
                taskRunId = taskRunId,
                goal = goal,
                stepNumber = stepNumber,
                uiTreeSnapshot = screen,
            ),
        )
    }

    private fun emitStepTelemetry(
        taskRunId: Long,
        goal: String,
        stepNumber: Int,
        maxSteps: Int,
        activeNode: BrainGraphNode,
        source: StepTelemetrySource,
        action: AgentAction,
        targetLabel: String?,
        succeeded: Boolean,
        durationMs: Long,
        zeroTokenSteps: Int,
        healedSteps: Int,
        visionSteps: Int,
    ) {
        _telemetryEvents.tryEmit(
            MissionControlEvent(
                type = MissionControlEventType.STEP_LOG,
                timestamp = clock(),
                taskRunId = taskRunId,
                goal = goal,
                activeNode = activeNode,
                targetLabel = targetLabel,
                thought = action.thought,
                actionType = action.action,
                stepSource = source,
                stepNumber = stepNumber,
                durationMs = durationMs,
                succeeded = succeeded,
                metrics = MissionControlMetrics(
                    currentStep = stepNumber,
                    maxSteps = maxSteps,
                    zeroTokenSteps = zeroTokenSteps,
                    healedSteps = healedSteps,
                    visionSteps = visionSteps,
                ),
            ),
        )
    }

    private fun resolveTargetLabel(screen: CompressedScreen, targetNodeId: Int?): String? {
        if (targetNodeId == null) return null
        val node = screen.nodes.firstOrNull { it.id == targetNodeId } ?: return null
        return node.text?.takeIf { it.isNotBlank() }
            ?: node.desc?.takeIf { it.isNotBlank() }
            ?: node.role
    }

    private fun formatActionSummary(action: AgentAction, targetLabel: String?): String {
        val fallbackTarget = targetLabel
            ?: action.targetMarkId?.let { "Marker [$it]" }
            ?: action.targetNodeId?.let { "#$it" }
            ?: if (action.tapX != null && action.tapY != null) "(${action.tapX},${action.tapY})" else "target"
        return when (action.action) {
            AgentActionType.OPEN_APP -> "OPEN_APP ${action.text.orEmpty()}".trim()
            AgentActionType.CLICK -> "CLICK $fallbackTarget"
            AgentActionType.TYPE -> "TYPE '${action.text.orEmpty()}' ke $fallbackTarget"
            AgentActionType.SCROLL_DOWN -> "SCROLL_DOWN"
            AgentActionType.SCROLL_UP -> "SCROLL_UP"
            AgentActionType.BACK -> "BACK"
            AgentActionType.HOME -> "HOME"
            AgentActionType.WAIT -> "WAIT"
            AgentActionType.ASK_CONFIRMATION -> "ASK_CONFIRMATION"
            AgentActionType.DONE -> "DONE"
            AgentActionType.FAIL -> "FAIL"
        }
    }

    companion object {
        const val DEFAULT_OBSERVE_RETRY_DELAY_MS = 400L
        private const val MAX_OBSERVE_ATTEMPTS = 3
    }
}
