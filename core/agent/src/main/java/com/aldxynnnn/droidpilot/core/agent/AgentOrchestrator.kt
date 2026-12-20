package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.vision.VisionFallbackPolicy
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.safety.SafetyEvaluator
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

/**
 * Orkestrator utama loop Observe -> Normalize -> SafetyGuard -> Plan -> Act -> Verify.
 * Mendelegasikan evaluasi keamanan ke [SafetyGateHandler], eskalasi Vision SoM ke
 * [VisionEscalationHandler], dan eksekusi loop langkah ke [StepExecutionCoordinator].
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

    private val safetyGateHandler = SafetyGateHandler(
        safetyEvaluator = safetyEvaluator,
        persistence = persistence,
        clock = clock,
        updateUiState = { updater -> _uiState.update(updater) },
    )

    private val visionEscalationHandler = VisionEscalationHandler(
        planner = planner,
        settingsProvider = settingsProvider,
        visionCapturer = visionCapturer,
        visionFallbackPolicy = visionFallbackPolicy,
        updatePhase = ::updatePhase,
        updateUiState = { updater -> _uiState.update(updater) },
    )

    private val stepExecutionCoordinator = StepExecutionCoordinator(
        screenObserver = screenObserver,
        actionExecutor = actionExecutor,
        settingsProvider = settingsProvider,
        persistence = persistence,
        startStateNormalizer = startStateNormalizer,
        popupInterceptor = popupInterceptor,
        actionVerificationEngine = actionVerificationEngine,
        safetyGateHandler = safetyGateHandler,
        visionEscalationHandler = visionEscalationHandler,
        clock = clock,
        observeRetryDelayMs = observeRetryDelayMs,
        loadingToleranceDelayMs = loadingToleranceDelayMs,
        awaitIfPaused = ::awaitIfPaused,
        onResetPauseFlag = { isPaused.value = false },
        updatePhase = ::updatePhase,
        updateUiState = { updater -> _uiState.update(updater) },
        emitTelemetry = { event -> _telemetryEvents.tryEmit(event) },
    )

    fun startTask(goal: String): Job {
        val trimmedGoal = goal.trim()
        require(trimmedGoal.isNotEmpty()) { "Task goal cannot be empty." }

        val previousJob = prepareForNewRun()
        val job = scope.launch(dispatcher) {
            runStartMutex.withLock {
                previousJob?.join()
                stepExecutionCoordinator.executeTaskLoop(trimmedGoal)
            }
        }
        activeJob = job
        return job
    }

    fun startSkillReplay(
        skillId: Long,
        parameters: Map<String, String> = emptyMap(),
    ): Job {
        val previousJob = prepareForNewRun()
        val job = scope.launch(dispatcher) {
            runStartMutex.withLock {
                previousJob?.join()
                val engine = skillReplayEngine
                if (engine == null) {
                    _uiState.update {
                        it.copy(
                            status = AgentState.FAILED,
                            phase = AgentPhase.FAILED,
                            errorMessage = "SkillReplayEngine is not configured on AgentOrchestrator.",
                        )
                    }
                } else {
                    engine.replay(
                        skillId = skillId,
                        parameters = parameters,
                        onUiStateUpdate = { updater -> _uiState.update(updater) },
                        awaitIfPaused = ::awaitIfPaused,
                        awaitUserConfirmation = safetyGateHandler::awaitUserConfirmation,
                        onTelemetryEvent = { event -> _telemetryEvents.tryEmit(event) },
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
        safetyGateHandler.confirmPendingAction()
    }

    fun denyPendingAction() {
        safetyGateHandler.denyPendingAction()
    }

    fun cancelTask() {
        isPaused.value = false
        safetyGateHandler.cancelPending()
        activeJob?.cancel()
    }

    fun reportTransientStatus(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        _uiState.update { state ->
            if (state.status == AgentState.RUNNING) {
                state.copy(lastActionSummary = clean)
            } else {
                state
            }
        }
    }

    fun resetToIdle() {
        if (activeJob?.isActive == true) return
        _uiState.value = AgentRunUiState(
            remainingDailyQuota = _uiState.value.remainingDailyQuota,
        )
    }

    private fun prepareForNewRun(): Job? {
        val previousJob = activeJob
        previousJob?.cancel()
        safetyGateHandler.cancelPending()
        isPaused.value = false
        return previousJob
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

    companion object {
        const val DEFAULT_OBSERVE_RETRY_DELAY_MS = 400L
    }
}
