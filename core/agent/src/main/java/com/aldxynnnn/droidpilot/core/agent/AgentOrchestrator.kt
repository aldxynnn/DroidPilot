package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.mesh.MeshArtifactFactory
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.RecoveryPlan
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.agent.research.ResearchWorkingMemory
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.agent.voice.InterruptibleAgentPort
import com.aldxynnnn.droidpilot.core.agent.voice.MidFlightInterruptCoordinator
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.GuidanceHighlight
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SkillReplayResult
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.core.model.VoiceInterruptPayload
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
import java.util.concurrent.atomic.AtomicReference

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
 * Orkestrator DroidPilot v1.0 (Reliability Engine + Live Screen Co-Pilot):
 *
 * Mode [AgentRunMode.AUTO_ACT]:
 * Observe -> Start-State Normalizer (0-token) -> Safety Check -> Local Pop-up Interceptor (0-token)
 * -> AI Plan -> Action Safety Gate -> Smart Act -> Verification Diff & Selective Recovery.
 *
 * Mode [AgentRunMode.COPILOT_GUIDE]:
 * Observe -> Safety Blocklist Check -> AI Guidance Plan -> Live AR Guidance Overlay (non-touchable)
 * -> Re-scan on demand atau selesai.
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
    val midFlightInterruptCoordinator: MidFlightInterruptCoordinator = MidFlightInterruptCoordinator(clock = clock),
) : InterruptibleAgentPort {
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
        midFlightInterruptCoordinator: MidFlightInterruptCoordinator = MidFlightInterruptCoordinator(),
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
        midFlightInterruptCoordinator = midFlightInterruptCoordinator,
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

    @Volatile
    private var copilotNextSignal: CompletableDeferred<Boolean>? = null

    @Volatile
    private var activeOriginalGoal: String = ""

    @Volatile
    private var activeRunMode: AgentRunMode = AgentRunMode.AUTO_ACT

    @Volatile
    private var activeTaskRunId: Long? = null

    @Volatile
    private var activeStepCount: Int = 0

    @Volatile
    private var pausedByVoiceBargeIn: Boolean = false

    private val activeHistorySnapshot = AtomicReference<List<StepHistoryItem>>(emptyList())

    fun startTask(
        goal: String,
        mode: AgentRunMode = AgentRunMode.AUTO_ACT,
        correlationId: String? = null,
        emitMeshArtifact: Boolean = correlationId != null,
    ): Job {
        val trimmedGoal = goal.trim()
        require(trimmedGoal.isNotEmpty()) { "Tujuan tugas tidak boleh kosong." }
        val normalizedCorrelationId = correlationId?.trim()?.takeIf { it.isNotEmpty() }

        val previousJob = activeJob
        previousJob?.cancel()
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        copilotNextSignal?.cancel()
        copilotNextSignal = null
        isPaused.value = false

        val job = scope.launch(dispatcher) {
            val startedAt = clock()
            var emittedInsideLock = false
            try {
                runStartMutex.withLock {
                    previousJob?.join()
                    activeHistorySnapshot.set(emptyList())
                    var cancelledInRun = false
                    try {
                        when (mode) {
                            AgentRunMode.AUTO_ACT -> executeTaskLoop(trimmedGoal)
                            AgentRunMode.COPILOT_GUIDE -> executeCopilotGuideLoop(trimmedGoal)
                            AgentRunMode.RESEARCH_COMPARE -> executeResearchCompareLoop(trimmedGoal)
                        }
                    } catch (cancelled: CancellationException) {
                        cancelledInRun = true
                        throw cancelled
                    } finally {
                        if (emitMeshArtifact) {
                            emittedInsideLock = true
                            withContext(NonCancellable) {
                                _telemetryEvents.tryEmit(
                                    MeshArtifactFactory.fromMissionOutcome(
                                        correlationId = normalizedCorrelationId,
                                        goal = trimmedGoal,
                                        mode = mode,
                                        startedAtMs = startedAt,
                                        finishedAtMs = clock(),
                                        cancelled = cancelledInRun,
                                        finalState = _uiState.value,
                                        stepHistory = activeHistorySnapshot.get(),
                                    ),
                                )
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                if (emitMeshArtifact && !emittedInsideLock) {
                    withContext(NonCancellable) {
                        _telemetryEvents.tryEmit(
                            MeshArtifactFactory.fromMissionOutcome(
                                correlationId = normalizedCorrelationId,
                                goal = trimmedGoal,
                                mode = mode,
                                startedAtMs = startedAt,
                                finishedAtMs = clock(),
                                cancelled = true,
                                finalState = AgentRunUiState(
                                    goal = trimmedGoal,
                                    runMode = mode,
                                    status = AgentState.CANCELLED,
                                    errorMessage = "Misi dibatalkan sebelum dimulai.",
                                ),
                                stepHistory = emptyList(),
                            ),
                        )
                    }
                }
                throw cancelled
            }
        }
        activeJob = job
        return job
    }

    fun startCopilotGuide(question: String): Job = startTask(question, AgentRunMode.COPILOT_GUIDE)

    fun startResearchCompare(query: String): Job = startTask(query, AgentRunMode.RESEARCH_COMPARE)

    fun startSkillReplay(
        skillId: Long,
        parameters: Map<String, String> = emptyMap(),
        correlationId: String? = null,
        emitMeshArtifact: Boolean = correlationId != null,
    ): Job {
        val normalizedCorrelationId = correlationId?.trim()?.takeIf { it.isNotEmpty() }

        val previousJob = activeJob
        previousJob?.cancel()
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        copilotNextSignal?.cancel()
        copilotNextSignal = null
        isPaused.value = false

        val job = scope.launch(dispatcher) {
            val startedAt = clock()
            var emittedInsideLock = false
            try {
                runStartMutex.withLock {
                    previousJob?.join()
                    val stepSummaries = mutableListOf<String>()
                    var replayResult: SkillReplayResult? = null
                    var cancelledInRun = false
                    try {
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
                            replayResult = engine.replay(
                                skillId = skillId,
                                parameters = parameters,
                                onUiStateUpdate = { updater -> _uiState.update(updater) },
                                awaitIfPaused = { awaitIfPaused() },
                                awaitUserConfirmation = { action, reason, matchedKeyword, targetLabel ->
                                    awaitUserConfirmation(action, reason, matchedKeyword, targetLabel)
                                },
                                onTelemetryEvent = { event ->
                                    if (event.type == MissionControlEventType.STEP_LOG) {
                                        val actionName = event.actionType?.name ?: "STEP"
                                        val label = event.targetLabel?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
                                        val source = event.stepSource?.name ?: StepTelemetrySource.ZERO_TOKEN.name
                                        val stepNum = event.stepNumber ?: (stepSummaries.size + 1)
                                        val failSuffix = if (event.succeeded == false) " [FAILED]" else ""
                                        stepSummaries += "Step $stepNum [$source]: $actionName$label$failSuffix"
                                    }
                                    _telemetryEvents.tryEmit(event)
                                },
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        cancelledInRun = true
                        throw cancelled
                    } finally {
                        if (emitMeshArtifact) {
                            emittedInsideLock = true
                            withContext(NonCancellable) {
                                _telemetryEvents.tryEmit(
                                    MeshArtifactFactory.fromSkillReplayOutcome(
                                        correlationId = normalizedCorrelationId,
                                        skillId = skillId,
                                        startedAtMs = startedAt,
                                        finishedAtMs = clock(),
                                        cancelled = cancelledInRun,
                                        replayResult = replayResult,
                                        finalState = _uiState.value,
                                        stepSummaries = stepSummaries.toList(),
                                    ),
                                )
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                if (emitMeshArtifact && !emittedInsideLock) {
                    withContext(NonCancellable) {
                        _telemetryEvents.tryEmit(
                            MeshArtifactFactory.fromSkillReplayOutcome(
                                correlationId = normalizedCorrelationId,
                                skillId = skillId,
                                startedAtMs = startedAt,
                                finishedAtMs = clock(),
                                cancelled = true,
                                replayResult = null,
                                finalState = AgentRunUiState(
                                    status = AgentState.CANCELLED,
                                    errorMessage = "Skill replay dibatalkan sebelum dimulai.",
                                ),
                                stepSummaries = emptyList(),
                            ),
                        )
                    }
                }
                throw cancelled
            }
        }
        activeJob = job
        return job
    }

    fun dismissResearchComparison() {
        _uiState.update { it.copy(researchComparison = null) }
    }

    fun requestCopilotRescan() {
        copilotNextSignal?.complete(true)
    }

    fun finishCopilotGuide() {
        copilotNextSignal?.complete(false)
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
        pausedByVoiceBargeIn = false
        midFlightInterruptCoordinator.reset()
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        copilotNextSignal?.cancel()
        copilotNextSignal = null
        activeJob?.cancel()
    }

    override fun isAgentActive(): Boolean {
        val status = _uiState.value.status
        return activeJob?.isActive == true && (
            status == AgentState.RUNNING ||
                status == AgentState.PAUSED ||
                status == AgentState.WAITING_CONFIRMATION
            )
    }

    /**
     * Menahan eksekusi langkah yang sedang antre secara atomik begitu pengguna menekan tombol
     * **Potong & Koreksi** di Dynamic Pill HUD atau mengaktifkan barge-in suara.
     */
    override fun beginVoiceBargeInListen() {
        if (!isAgentActive()) return
        midFlightInterruptCoordinator.holdForSpeech()
        if (!isPaused.value) {
            pausedByVoiceBargeIn = true
            isPaused.value = true
        }
        _uiState.update { state ->
            state.copy(
                phase = AgentPhase.INTERRUPTED_REPLAN,
                lastActionSummary = "Mendengarkan koreksi suara...",
            )
        }
    }

    /**
     * Membatalkan mode dengar barge-in tanpa koreksi dan melanjutkan eksekusi normal.
     */
    override fun cancelVoiceBargeInListen() {
        midFlightInterruptCoordinator.releaseSpeechHold()
        if (pausedByVoiceBargeIn) {
            pausedByVoiceBargeIn = false
            isPaused.value = false
            _uiState.update { state ->
                if (state.status == AgentState.RUNNING || state.status == AgentState.PAUSED) {
                    state.copy(
                        status = AgentState.RUNNING,
                        phase = AgentPhase.OBSERVING,
                    )
                } else {
                    state
                }
            }
        }
    }

    /**
     * **True Jarvis Mid-Flight Voice Interrupt:**
     * Membatalkan aksi antre secara atomik, menyuntikkan [LiveCorrectionContext] ke loop aktif,
     * dan melanjutkan langsung dari layar saat ini tanpa mengulang misi dari nol.
     */
    override fun interruptMidFlight(correctionText: String): LiveCorrectionContext? {
        if (!isAgentActive()) return null
        val originalGoal = activeOriginalGoal.ifBlank { _uiState.value.goal }
        val correction = midFlightInterruptCoordinator.triggerBargeIn(
            originalGoal = originalGoal,
            history = activeHistorySnapshot.get(),
            correctionText = correctionText,
            currentStep = activeStepCount,
        ) ?: return null

        pausedByVoiceBargeIn = false
        isPaused.value = false

        // Jika agen sedang tertahan di Safety Gate, lepaskan secara aman agar segera re-plan.
        pendingConfirmationDeferred?.complete(false)

        val snapshotState = _uiState.value
        _uiState.update { state ->
            state.copy(
                status = if (state.status == AgentState.PAUSED || state.status == AgentState.WAITING_CONFIRMATION) {
                    AgentState.RUNNING
                } else {
                    state.status
                },
                phase = AgentPhase.INTERRUPTED_REPLAN,
                voiceInterruptCount = state.voiceInterruptCount + 1,
                activeCorrection = correction,
                lastThought = "Koreksi suara: \"${correction.correctionInstruction}\"",
                lastActionSummary = "Re-Plan • ${correction.spokenAcknowledgment}",
                pendingConfirmation = null,
            )
        }

        _telemetryEvents.tryEmit(
            MissionControlEvent(
                type = MissionControlEventType.VOICE_INTERRUPT,
                timestamp = clock(),
                taskRunId = activeTaskRunId,
                goal = originalGoal,
                runMode = activeRunMode,
                status = AgentState.RUNNING.name,
                phase = AgentPhase.INTERRUPTED_REPLAN.name,
                activeNode = BrainGraphNode.VOICE_INTERRUPT,
                targetLabel = correction.targetHint ?: "Live Voice Re-Plan",
                thought = "Mid-flight voice interrupt: \"${correction.correctionInstruction}\" -> ${correction.spokenAcknowledgment}",
                actionSummary = "Re-Plan • ${correction.spokenAcknowledgment}",
                stepSource = StepTelemetrySource.VOICE_INTERRUPT,
                stepNumber = activeStepCount,
                succeeded = true,
                metrics = MissionControlMetrics(
                    currentStep = snapshotState.currentStep,
                    maxSteps = snapshotState.maxSteps,
                    zeroTokenSteps = snapshotState.zeroTokenSteps,
                    healedSteps = snapshotState.healedSteps,
                    visionSteps = snapshotState.visionSteps,
                ),
                voiceInterrupt = VoiceInterruptPayload(
                    originalGoal = correction.originalGoal,
                    correctionText = correction.correctionInstruction,
                    spokenAcknowledgment = correction.spokenAcknowledgment,
                    interruptedStep = correction.interruptedStepNumber,
                    cancelledQueuedAction = correction.cancelledQueuedAction,
                    isAbortToHome = correction.isAbortToHome,
                ),
            ),
        )
        return correction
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

        midFlightInterruptCoordinator.reset()
        pausedByVoiceBargeIn = false
        activeOriginalGoal = goal
        activeRunMode = AgentRunMode.AUTO_ACT
        activeTaskRunId = taskRunId
        activeStepCount = 0
        activeHistorySnapshot.set(emptyList())

        _uiState.value = AgentRunUiState(
            taskRunId = taskRunId,
            goal = goal,
            runMode = AgentRunMode.AUTO_ACT,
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
        var activeCorrectionContext: LiveCorrectionContext? = null
        var effectiveGoal = goal

        try {
            while (true) {
                awaitIfPaused()

                // Cek koreksi suara mid-flight yang masuk saat jeda atau jeda bicara
                val queuedCorrection = midFlightInterruptCoordinator.consumePendingCorrection()
                if (queuedCorrection != null) {
                    if (queuedCorrection.isAbortToHome) {
                        handleVoiceAbortToHome(
                            correction = queuedCorrection,
                            currentTaskRun = currentTaskRun,
                            taskRunId = taskRunId,
                            currentStep = (currentStep + 1).coerceAtMost(maxSteps),
                            stepStartMs = clock(),
                        )
                        return
                    }
                    activeCorrectionContext = queuedCorrection
                    effectiveGoal = "$goal [Koreksi Suara: ${queuedCorrection.correctionInstruction}]"
                    updatePhase(AgentPhase.INTERRUPTED_REPLAN)
                }

                currentStep += 1
                activeStepCount = currentStep
                val flightToken = midFlightInterruptCoordinator.beginFlightWindow(currentStep)
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                // 1. OBSERVE
                if (activeCorrectionContext == null) {
                    updatePhase(AgentPhase.OBSERVING)
                }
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

                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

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

                // 2A. ZERO-TOKEN START-STATE NORMALIZER (hanya sebelum langkah LLM pertama, tidak pernah diulang setelah barge-in)
                if (!startNormalized && activeCorrectionContext == null) {
                    startNormalized = true
                    val normalization = startStateNormalizer.evaluate(
                        goal = effectiveGoal,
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
                        midFlightInterruptCoordinator.markQueuedAction(summary)
                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                            cachedNextScreen = screen
                            currentStep -= 1
                            activeStepCount = currentStep
                            continue
                        }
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
                            persistence.updateTaskRun(
                                currentTaskRun.copy(
                                    status = TaskStatus.BLOCKED_BY_SAFETY,
                                    errorMessage = blockedStart.message,
                                    stepCount = currentStep,
                                    finishedAt = clock(),
                                ),
                            )
                            _uiState.update {
                                it.copy(
                                    status = AgentState.BLOCKED_BY_SAFETY,
                                    phase = AgentPhase.SAFETY_PAUSE,
                                    currentStep = currentStep,
                                    errorMessage = blockedStart.message,
                                    pendingConfirmation = null,
                                    activeGuidance = null,
                                )
                            }
                            return
                        }
                        currentTaskRun = currentTaskRun.copy(stepCount = currentStep)
                        persistence.updateTaskRun(currentTaskRun)
                        emitStepTelemetry(
                            taskRunId = taskRunId,
                            goal = effectiveGoal,
                            runMode = AgentRunMode.AUTO_ACT,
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
                        activeHistorySnapshot.set(history.toList())
                        midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
                        continue
                    }
                }

                // 2B. ZERO-TOKEN LOCAL POP-UP & DIALOG INTERCEPTOR
                when (val popupResult = popupInterceptor.inspect(screen, dismissedPopupKeys)) {
                    is PopupInterceptResult.DismissLocally -> {
                        val popupAction = popupResult.action
                        midFlightInterruptCoordinator.markQueuedAction("Tutup '${popupResult.matchedLabel}'")
                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                            cachedNextScreen = screen
                            currentStep -= 1
                            activeStepCount = currentStep
                            continue
                        }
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
                            goal = effectiveGoal,
                            runMode = AgentRunMode.AUTO_ACT,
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
                        activeHistorySnapshot.set(history.toList())
                        midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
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
                            if (midFlightInterruptCoordinator.hasPendingInterrupt() ||
                                midFlightInterruptCoordinator.isStepCancelled(flightToken)
                            ) {
                                cachedNextScreen = screen
                                currentStep -= 1
                                activeStepCount = currentStep
                                continue
                            }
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
                        // Pengguna menyetujui untuk melanjutkan setelah dialog sensitif; jangan ulang pause pada hash sama.
                        screen.nodes.forEach { dismissedPopupKeys += "${screen.screenHash}:${it.id}" }
                    }

                    PopupInterceptResult.None -> Unit
                }

                awaitIfPaused()
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

                // 3. AI PLANNING, VOICE INTERRUPT RE-PLAN (v3.0), atau VISION SET-OF-MARK FALLBACK (v2.0)
                val correctionForStep = activeCorrectionContext
                val failureContextForStep = buildList {
                    pendingFailureContext?.takeIf { it.isNotBlank() }?.let { add(it) }
                    correctionForStep?.let { add(PromptBuilder.formatLiveCorrectionContext(it)) }
                }.joinToString("\n\n").takeIf { it.isNotBlank() }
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
                    updatePhase(
                        if (correctionForStep != null) AgentPhase.INTERRUPTED_REPLAN else AgentPhase.AI_PLANNING,
                    )
                } else {
                    usedVisionFallback = true
                }

                val planResponse = try {
                    if (visionPayload != null) {
                        planner.planNextActionWithVision(
                            config = liveSettings.llmConfig,
                            goal = effectiveGoal,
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
                            goal = effectiveGoal,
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

                val queuedSummary = formatActionSummary(action, targetLabel)
                midFlightInterruptCoordinator.markQueuedAction(queuedSummary)

                // ATOMIC MID-FLIGHT CANCEL CHECK #1: Jika pengguna memotong saat AI merencanakan,
                // batalkan aksi antre SEBELUM dieksekusi dan langsung re-plan di layar saat ini!
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

                // Koreksi berhasil dipakai untuk menyusun langkah baru; bersihkan konteks sekali pakai
                // sambil tetap mempertahankan effectiveGoal untuk langkah-langkah lanjutan.
                activeCorrectionContext = null

                _uiState.update {
                    it.copy(
                        visionSteps = visionSteps,
                        lastThought = action.thought,
                        lastActionSummary = when {
                            correctionForStep != null -> "Re-Plan • $queuedSummary"
                            usedVisionFallback -> "Vision SoM • $queuedSummary"
                            else -> queuedSummary
                        },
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
                            activeGuidance = null,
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
                        persistence.updateTaskRun(
                            currentTaskRun.copy(
                                status = TaskStatus.BLOCKED_BY_SAFETY,
                                errorMessage = actionVerdict.reason,
                                stepCount = currentStep,
                                finishedAt = clock(),
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                status = AgentState.BLOCKED_BY_SAFETY,
                                phase = AgentPhase.SAFETY_PAUSE,
                                currentStep = currentStep,
                                errorMessage = actionVerdict.reason,
                                pendingConfirmation = null,
                                activeGuidance = null,
                            )
                        }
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
                            if (midFlightInterruptCoordinator.hasPendingInterrupt() ||
                                midFlightInterruptCoordinator.isStepCancelled(flightToken)
                            ) {
                                cachedNextScreen = screen
                                currentStep -= 1
                                activeStepCount = currentStep
                                continue
                            }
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

                // ATOMIC MID-FLIGHT CANCEL CHECK #2: tepat sebelum actionExecutor.execute(action)
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

                // 5. ACT
                val executionResult = if (action.action == AgentActionType.ASK_CONFIRMATION) {
                    Result.success(Unit)
                } else {
                    actionExecutor.execute(action)
                }
                midFlightInterruptCoordinator.markQueuedAction(null)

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
                    persistence.updateTaskRun(
                        currentTaskRun.copy(
                            status = TaskStatus.BLOCKED_BY_SAFETY,
                            errorMessage = blockedLaunch.message,
                            stepCount = currentStep,
                            finishedAt = clock(),
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            status = AgentState.BLOCKED_BY_SAFETY,
                            phase = AgentPhase.SAFETY_PAUSE,
                            currentStep = currentStep,
                            errorMessage = blockedLaunch.message,
                            pendingConfirmation = null,
                            activeGuidance = null,
                        )
                    }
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
                    goal = effectiveGoal,
                    runMode = AgentRunMode.AUTO_ACT,
                    stepNumber = currentStep,
                    maxSteps = maxSteps,
                    activeNode = when {
                        correctionForStep != null -> BrainGraphNode.VOICE_INTERRUPT
                        usedVisionFallback -> BrainGraphNode.VISION_FALLBACK
                        else -> BrainGraphNode.AI_PLAN
                    },
                    source = when {
                        correctionForStep != null -> StepTelemetrySource.VOICE_INTERRUPT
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
                activeHistorySnapshot.set(history.toList())

                if (action.action != AgentActionType.WAIT && action.action != AgentActionType.ASK_CONFIRMATION) {
                    midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)

                    if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                        continue
                    }

                    if (succeeded && actionVerificationEngine.requiresScreenMutation(action.action)) {
                        var postScreen = screenObserver.captureScreen()
                        if (postScreen != null) {
                            var diff = actionVerificationEngine.diff(screen, postScreen)
                            if (!diff.changed && loadingToleranceDelayMs > 0L) {
                                updatePhase(AgentPhase.RECOVERING)
                                midFlightInterruptCoordinator.awaitInterruptibleDelay(loadingToleranceDelayMs, flightToken)
                                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                                    continue
                                }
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
                                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                                            cachedNextScreen = postScreen
                                            continue
                                        }
                                        dismissedPopupKeys += "${postScreen.screenHash}:${recoveryPlan.targetNodeId}"
                                        _uiState.update {
                                            it.copy(
                                                phase = AgentPhase.RECOVERING,
                                                lastThought = recoveryPlan.action.thought,
                                                lastActionSummary = "Recovering • Tutup '${recoveryPlan.matchedLabel}'",
                                            )
                                        }
                                        actionExecutor.execute(recoveryPlan.action)
                                        midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
                                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                                            continue
                                        }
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
                                            if (midFlightInterruptCoordinator.hasPendingInterrupt() ||
                                                midFlightInterruptCoordinator.isStepCancelled(flightToken)
                                            ) {
                                                cachedNextScreen = postScreen
                                                continue
                                            }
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
                                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                                            cachedNextScreen = postScreen
                                            continue
                                        }
                                        scrollRecoveredHashes += postScreen.screenHash
                                        _uiState.update {
                                            it.copy(
                                                phase = AgentPhase.RECOVERING,
                                                lastThought = recoveryPlan.action.thought,
                                                lastActionSummary = "Recovering • Scroll selektif",
                                            )
                                        }
                                        actionExecutor.execute(recoveryPlan.action)
                                        midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
                                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                                            continue
                                        }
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

    private suspend fun executeCopilotGuideLoop(question: String) {
        settingsProvider.ensureInitialized()
        val initialSettings = settingsProvider.getSettings()
        val maxSteps = initialSettings.maxSteps
        val startedAt = clock()

        var currentTaskRun = TaskRunEntity(
            goal = "[Co-Pilot] $question",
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
            goal = question,
            runMode = AgentRunMode.COPILOT_GUIDE,
            status = AgentState.RUNNING,
            phase = AgentPhase.OBSERVING,
            currentStep = 0,
            maxSteps = maxSteps,
            remainingDailyQuota = initialSettings.remainingDailyQuota,
        )

        var stepNumber = 0
        var lastSummary = ""

        try {
            while (true) {
                stepNumber += 1
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                updatePhase(AgentPhase.OBSERVING)
                val screen = observeScreenWithRetry()
                if (screen == null) {
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = stepNumber - 1,
                        errorMessage = "Tidak dapat membaca layar aktif untuk Co-Pilot Guide.",
                    )
                    return
                }

                // Safety blocklist tetap berlaku untuk mode Co-Pilot Guide.
                val screenVerdict = safetyEvaluator.evaluateScreen(
                    screen = screen,
                    blockedPackages = liveSettings.blockedPackages,
                    currentStep = stepNumber,
                    maxSteps = maxSteps,
                    recentScreenHashes = emptyList(),
                )
                if (screenVerdict is SafetyVerdict.Block) {
                    handleScreenSafetyBlock(
                        screen = screen,
                        screenVerdict = screenVerdict,
                        currentTaskRun = currentTaskRun,
                        taskRunId = taskRunId,
                        currentStep = stepNumber,
                        maxSteps = maxSteps,
                        stepStartMs = stepStartMs,
                    )
                    return
                }

                updatePhase(AgentPhase.AI_PLANNING)
                val planResponse = try {
                    planner.planGuidance(
                        config = liveSettings.llmConfig,
                        question = question,
                        screen = screen,
                    )
                } catch (quotaError: LlmClientException.QuotaExceededException) {
                    settingsProvider.updateRemainingDailyQuota(0)
                    _uiState.update { it.copy(remainingDailyQuota = 0) }
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = stepNumber - 1,
                        errorMessage = quotaError.message,
                    )
                    return
                } catch (llmError: LlmClientException) {
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = stepNumber - 1,
                        errorMessage = llmError.message,
                    )
                    return
                }

                if (planResponse.remainingDailyQuota != null) {
                    settingsProvider.updateRemainingDailyQuota(planResponse.remainingDailyQuota)
                }

                val action = planResponse.action
                val targetNode = action.targetNodeId?.let { id ->
                    screen.nodes.firstOrNull { it.id == id }
                }
                val targetLabel = resolveTargetLabel(screen, targetNode?.id)
                val answerText = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
                val tooltipLabel = action.thought.trim().ifEmpty {
                    targetLabel?.let { "Ketuk $it" } ?: "Panduan Layar"
                }.take(52)

                val guidance = GuidanceHighlight(
                    targetNodeId = targetNode?.id,
                    bounds = targetNode?.bounds.orEmpty(),
                    label = tooltipLabel,
                    answer = answerText,
                    packageName = screen.packageName,
                )
                lastSummary = answerText

                persistence.insertActionStep(
                    ActionStepEntity(
                        taskRunId = taskRunId,
                        stepNumber = stepNumber,
                        packageName = screen.packageName,
                        screenHash = screen.screenHash,
                        thought = tooltipLabel,
                        actionType = action.action,
                        targetNodeId = targetNode?.id,
                        targetLabel = targetLabel,
                        inputText = answerText,
                        safetyStatus = "COPILOT_GUIDE",
                        succeeded = true,
                        durationMs = (clock() - stepStartMs).coerceAtLeast(0L),
                        createdAt = clock(),
                    ),
                )
                currentTaskRun = currentTaskRun.copy(stepCount = stepNumber, summary = answerText)
                persistence.updateTaskRun(currentTaskRun)

                val signal = CompletableDeferred<Boolean>()
                copilotNextSignal = signal
                _uiState.update {
                    it.copy(
                        status = AgentState.GUIDING,
                        phase = AgentPhase.GUIDING,
                        currentStep = stepNumber,
                        lastThought = tooltipLabel,
                        lastActionSummary = answerText,
                        activeGuidance = guidance,
                        remainingDailyQuota = planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                    )
                }

                val shouldRescan = try {
                    signal.await()
                } finally {
                    if (copilotNextSignal === signal) {
                        copilotNextSignal = null
                    }
                }

                if (!shouldRescan) {
                    persistence.updateTaskRun(
                        currentTaskRun.copy(
                            status = TaskStatus.DONE,
                            summary = lastSummary,
                            stepCount = stepNumber,
                            finishedAt = clock(),
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            status = AgentState.COMPLETED,
                            phase = AgentPhase.COMPLETED,
                            finalSummary = lastSummary,
                            activeGuidance = null,
                        )
                    }
                    return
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

    private suspend fun executeResearchCompareLoop(query: String) {
        settingsProvider.ensureInitialized()
        val initialSettings = settingsProvider.getSettings()
        val maxSteps = initialSettings.maxSteps
        val startedAt = clock()
        val workingMemory = ResearchWorkingMemory(clock = clock)

        var currentTaskRun = TaskRunEntity(
            goal = "[Research] $query",
            status = TaskStatus.RUNNING,
            stepCount = 0,
            maxSteps = maxSteps,
            modeUsed = initialSettings.llmConfig.mode,
            startedAt = startedAt,
        )
        val taskRunId = persistence.insertTaskRun(currentTaskRun)
        currentTaskRun = currentTaskRun.copy(id = taskRunId)

        midFlightInterruptCoordinator.reset()
        pausedByVoiceBargeIn = false
        activeOriginalGoal = query
        activeRunMode = AgentRunMode.RESEARCH_COMPARE
        activeTaskRunId = taskRunId
        activeStepCount = 0
        activeHistorySnapshot.set(emptyList())

        _uiState.value = AgentRunUiState(
            taskRunId = taskRunId,
            goal = query,
            runMode = AgentRunMode.RESEARCH_COMPARE,
            status = AgentState.RUNNING,
            phase = AgentPhase.RESEARCHING,
            currentStep = 0,
            maxSteps = maxSteps,
            lastThought = "Memulai riset lintas aplikasi untuk '$query'...",
            lastActionSummary = "Research • Mengamati layar awal",
            remainingDailyQuota = initialSettings.remainingDailyQuota,
        )

        val history = mutableListOf<StepHistoryItem>()
        val recentScreenHashes = mutableListOf<String>()
        val dismissedPopupKeys = mutableSetOf<String>()
        var currentStep = 0
        var cachedNextScreen: CompressedScreen? = null
        var pendingFailureContext: String? = null
        var effectiveQuery = query
        var activeCorrectionContext: LiveCorrectionContext? = null

        try {
            while (true) {
                awaitIfPaused()

                val queuedCorrection = midFlightInterruptCoordinator.consumePendingCorrection()
                if (queuedCorrection != null) {
                    if (queuedCorrection.isAbortToHome) {
                        handleVoiceAbortToHome(
                            correction = queuedCorrection,
                            currentTaskRun = currentTaskRun,
                            taskRunId = taskRunId,
                            currentStep = (currentStep + 1).coerceAtMost(maxSteps),
                            stepStartMs = clock(),
                        )
                        return
                    }
                    activeCorrectionContext = queuedCorrection
                    effectiveQuery = "$query [Koreksi Suara: ${queuedCorrection.correctionInstruction}]"
                    updatePhase(AgentPhase.INTERRUPTED_REPLAN)
                }

                currentStep += 1
                activeStepCount = currentStep
                val flightToken = midFlightInterruptCoordinator.beginFlightWindow(currentStep)
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                if (activeCorrectionContext == null) {
                    updatePhase(AgentPhase.OBSERVING)
                }
                val screen = cachedNextScreen?.also { cachedNextScreen = null }
                    ?: observeScreenWithRetry()
                if (screen == null) {
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep - 1,
                        errorMessage = "Tidak dapat membaca layar aktif untuk riset lintas aplikasi.",
                    )
                    return
                }

                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

                // Safety blocklist & step budget tetap berlaku penuh pada mode Research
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
                        phase = if (activeCorrectionContext != null) AgentPhase.INTERRUPTED_REPLAN else AgentPhase.RESEARCHING,
                    )
                }

                // Kumpulkan bukti heuristik dari layar aktif jika terlihat produk/harga/rating
                workingMemory.extractHeuristicFindingFromScreen(screen)

                // Tutup pop-up umum secara lokal (0-token) bila menghalangi riset
                when (val popupResult = popupInterceptor.inspect(screen, dismissedPopupKeys)) {
                    is PopupInterceptResult.DismissLocally -> {
                        midFlightInterruptCoordinator.markQueuedAction("Tutup '${popupResult.matchedLabel}'")
                        if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                            cachedNextScreen = screen
                            currentStep -= 1
                            activeStepCount = currentStep
                            continue
                        }
                        dismissedPopupKeys += "${screen.screenHash}:${popupResult.targetNodeId}"
                        _uiState.update {
                            it.copy(
                                phase = AgentPhase.FAST_LOCAL,
                                lastThought = popupResult.action.thought,
                                lastActionSummary = "Fast Local • Tutup '${popupResult.matchedLabel}'",
                            )
                        }
                        actionExecutor.execute(popupResult.action)
                        midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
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
                            if (midFlightInterruptCoordinator.hasPendingInterrupt() ||
                                midFlightInterruptCoordinator.isStepCancelled(flightToken)
                            ) {
                                cachedNextScreen = screen
                                currentStep -= 1
                                activeStepCount = currentStep
                                continue
                            }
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
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }

                updatePhase(
                    if (activeCorrectionContext != null) AgentPhase.INTERRUPTED_REPLAN else AgentPhase.RESEARCHING,
                )
                val correctionForResearchStep = activeCorrectionContext
                val failureContextForStep = buildList {
                    pendingFailureContext?.takeIf { it.isNotBlank() }?.let { add(it) }
                    correctionForResearchStep?.let { add(PromptBuilder.formatLiveCorrectionContext(it)) }
                }.joinToString("\n\n").takeIf { it.isNotBlank() }
                pendingFailureContext = null

                val planResponse = try {
                    planner.planResearchNextAction(
                        config = liveSettings.llmConfig,
                        query = effectiveQuery,
                        screen = screen,
                        history = history,
                        workingMemoryContext = workingMemory.toPromptContext(),
                        currentStep = currentStep,
                        maxSteps = maxSteps,
                        failureContext = failureContextForStep,
                    )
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

                val action = planResponse.action
                val targetLabel = resolveTargetLabel(screen, action.targetNodeId)
                midFlightInterruptCoordinator.markQueuedAction(formatActionSummary(action, targetLabel))

                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }
                activeCorrectionContext = null

                _uiState.update {
                    it.copy(
                        lastThought = action.thought,
                        lastActionSummary = "Research • ${formatActionSummary(action, targetLabel)}",
                        remainingDailyQuota = planResponse.remainingDailyQuota ?: it.remainingDailyQuota,
                    )
                }

                if (action.action == AgentActionType.DONE) {
                    val report = workingMemory.parseStructuredReportFromText(query, action.text)
                        ?: workingMemory.buildComparisonReport(
                            query = query,
                            aiSummary = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought,
                        )
                    val summary = report.recommendationSummary
                    val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
                    persistence.insertActionStep(
                        ActionStepEntity(
                            taskRunId = taskRunId,
                            stepNumber = currentStep,
                            packageName = screen.packageName,
                            screenHash = screen.screenHash,
                            thought = action.thought,
                            actionType = AgentActionType.DONE,
                            inputText = summary,
                            safetyStatus = "RESEARCH_COMPARE_DONE",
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
                            researchComparison = report,
                            pendingConfirmation = null,
                            activeGuidance = null,
                        )
                    }
                    _telemetryEvents.tryEmit(
                        MissionControlEvent(
                            type = MissionControlEventType.RESEARCH_RESULT,
                            timestamp = clock(),
                            taskRunId = taskRunId,
                            goal = query,
                            runMode = AgentRunMode.RESEARCH_COMPARE,
                            activeNode = BrainGraphNode.VERIFY,
                            stepSource = StepTelemetrySource.RESEARCH,
                            stepNumber = currentStep,
                            durationMs = durationMs,
                            succeeded = true,
                            researchComparison = report,
                            finalSummary = summary,
                        ),
                    )
                    return
                }

                if (action.action == AgentActionType.FAIL) {
                    val reason = action.text?.trim()?.takeIf { it.isNotEmpty() } ?: action.thought
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep,
                        errorMessage = reason,
                    )
                    return
                }

                // Action Safety Gate tetap berlaku pada setiap klik/ketik selama riset
                val actionVerdict = if (safetyEvaluator is SafetyGuard) {
                    safetyEvaluator.evaluateAction(action, screen, liveSettings.blockedPackages)
                } else {
                    safetyEvaluator.evaluateAction(action, screen)
                }

                when (actionVerdict) {
                    is SafetyVerdict.Block -> {
                        persistence.updateTaskRun(
                            currentTaskRun.copy(
                                status = TaskStatus.BLOCKED_BY_SAFETY,
                                errorMessage = actionVerdict.reason,
                                stepCount = currentStep,
                                finishedAt = clock(),
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                status = AgentState.BLOCKED_BY_SAFETY,
                                phase = AgentPhase.SAFETY_PAUSE,
                                currentStep = currentStep,
                                errorMessage = actionVerdict.reason,
                                pendingConfirmation = null,
                                activeGuidance = null,
                            )
                        }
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
                            if (midFlightInterruptCoordinator.hasPendingInterrupt() ||
                                midFlightInterruptCoordinator.isStepCancelled(flightToken)
                            ) {
                                cachedNextScreen = screen
                                currentStep -= 1
                                activeStepCount = currentStep
                                continue
                            }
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
                    }
                    SafetyVerdict.Allow -> Unit
                }

                awaitIfPaused()
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    cachedNextScreen = screen
                    currentStep -= 1
                    activeStepCount = currentStep
                    continue
                }
                val execResult = if (action.action == AgentActionType.ASK_CONFIRMATION) {
                    Result.success(Unit)
                } else {
                    actionExecutor.execute(action)
                }
                midFlightInterruptCoordinator.markQueuedAction(null)
                val blockedResearchLaunch = execResult.exceptionOrNull() as? BlockedPackageLaunchException
                val succeeded = execResult.isSuccess
                val errorMsg = execResult.exceptionOrNull()?.message

                if (blockedResearchLaunch != null) {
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
                            safetyStatus = "BLOCKED_BY_SAFETY",
                            succeeded = false,
                            errorMessage = blockedResearchLaunch.message,
                            durationMs = (clock() - stepStartMs).coerceAtLeast(0L),
                            createdAt = clock(),
                        ),
                    )
                    persistence.updateTaskRun(
                        currentTaskRun.copy(
                            status = TaskStatus.BLOCKED_BY_SAFETY,
                            errorMessage = blockedResearchLaunch.message,
                            stepCount = currentStep,
                            finishedAt = clock(),
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            status = AgentState.BLOCKED_BY_SAFETY,
                            phase = AgentPhase.SAFETY_PAUSE,
                            currentStep = currentStep,
                            errorMessage = blockedResearchLaunch.message,
                            pendingConfirmation = null,
                            activeGuidance = null,
                        )
                    }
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
                        safetyStatus = "RESEARCH_COMPARE",
                        succeeded = succeeded,
                        errorMessage = errorMsg,
                        durationMs = (clock() - stepStartMs).coerceAtLeast(0L),
                        createdAt = clock(),
                    ),
                )
                currentTaskRun = currentTaskRun.copy(stepCount = currentStep)
                persistence.updateTaskRun(currentTaskRun)

                emitStepTelemetry(
                    taskRunId = taskRunId,
                    goal = query,
                    runMode = AgentRunMode.RESEARCH_COMPARE,
                    stepNumber = currentStep,
                    maxSteps = maxSteps,
                    activeNode = BrainGraphNode.AI_PLAN,
                    source = StepTelemetrySource.RESEARCH,
                    action = action,
                    targetLabel = targetLabel,
                    succeeded = succeeded,
                    durationMs = (clock() - stepStartMs).coerceAtLeast(0L),
                    zeroTokenSteps = 0,
                    healedSteps = 0,
                    visionSteps = 0,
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
                    errorMessage = errorMsg,
                )
                activeHistorySnapshot.set(history.toList())

                midFlightInterruptCoordinator.awaitInterruptibleDelay(liveSettings.stepDelayMs, flightToken)
                if (midFlightInterruptCoordinator.isStepCancelled(flightToken)) {
                    continue
                }

                if (succeeded && actionVerificationEngine.requiresScreenMutation(action.action)) {
                    val postScreen = screenObserver.captureScreen()
                    if (postScreen != null) {
                        val diff = actionVerificationEngine.diff(screen, postScreen)
                        cachedNextScreen = postScreen
                        if (!diff.changed) {
                            pendingFailureContext = "Previous research navigation action had no effect on ${postScreen.packageName}. Try scrolling or switching source app."
                        }
                    }
                } else if (!succeeded) {
                    pendingFailureContext = "Previous research action failed: ${errorMsg ?: "unknown"}."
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

    private suspend fun handleVoiceAbortToHome(
        correction: LiveCorrectionContext,
        currentTaskRun: TaskRunEntity,
        taskRunId: Long,
        currentStep: Int,
        stepStartMs: Long,
    ) {
        updatePhase(AgentPhase.INTERRUPTED_REPLAN)
        val homeAction = AgentAction(
            thought = "Koreksi suara batal: kembali ke halaman awal (${correction.correctionInstruction}).",
            action = AgentActionType.HOME,
        )
        val execResult = actionExecutor.execute(homeAction)
        val durationMs = (clock() - stepStartMs).coerceAtLeast(0L)
        val summary = correction.spokenAcknowledgment.ifBlank {
            "Tugas dibatalkan lewat koreksi suara; kembali ke halaman awal."
        }
        persistence.insertActionStep(
            ActionStepEntity(
                taskRunId = taskRunId,
                stepNumber = currentStep,
                packageName = "system.home",
                screenHash = "voice-abort-home",
                thought = homeAction.thought,
                actionType = AgentActionType.HOME,
                inputText = correction.correctionInstruction,
                safetyStatus = "VOICE_INTERRUPT_HOME",
                succeeded = execResult.isSuccess,
                errorMessage = execResult.exceptionOrNull()?.message,
                durationMs = durationMs,
                createdAt = clock(),
            ),
        )
        persistence.updateTaskRun(
            currentTaskRun.copy(
                status = TaskStatus.CANCELLED,
                summary = summary,
                errorMessage = null,
                stepCount = currentStep,
                finishedAt = clock(),
            ),
        )
        _uiState.update {
            it.copy(
                status = AgentState.CANCELLED,
                phase = AgentPhase.IDLE,
                currentStep = currentStep,
                lastThought = homeAction.thought,
                lastActionSummary = "Re-Plan • Kembali ke halaman awal",
                activeCorrection = correction,
                finalSummary = summary,
                pendingConfirmation = null,
                activeGuidance = null,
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
                activeGuidance = null,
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
                activeGuidance = null,
            )
        }
    }

    private suspend fun handleCancellation(currentTaskRun: TaskRunEntity) {
        withContext(NonCancellable) {
            pendingConfirmationDeferred?.cancel()
            pendingConfirmationDeferred = null
            copilotNextSignal?.cancel()
            copilotNextSignal = null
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
                    activeGuidance = null,
                    errorMessage = cancelMsg,
                )
            }
        }
    }

    private fun updatePhase(phase: AgentPhase) {
        _uiState.update { state ->
            if (state.status == AgentState.RUNNING || state.status == AgentState.GUIDING) {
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
                activeGuidance = null,
            )
        }
    }

    private fun emitStepTelemetry(
        taskRunId: Long,
        goal: String,
        runMode: AgentRunMode,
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
                runMode = runMode,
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
