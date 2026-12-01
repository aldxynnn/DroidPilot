package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.data.local.dao.ActionStepDao
import com.aldxynnnn.droidpilot.core.data.local.dao.TaskRunDao
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
 * Orkestrator loop otonom DroidPilot:
 * Observe -> Safety Check -> Plan -> Action Safety Gate -> Act -> Verify.
 *
 * Mengekspos [uiState] secara reaktif, mendukung Pause, Resume, Confirm/Deny konfirmasi,
 * Cancel instan via Coroutine [Job], dan mencatat setiap langkah ke Room secara real-time.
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
    ) : this(
        screenObserver = screenObserver,
        actionExecutor = actionExecutor,
        planner = planner,
        safetyEvaluator = safetyGuard,
        settingsProvider = RepositoryAgentSettingsProvider(settingsRepository),
        persistence = RoomAgentPersistence(taskRunDao, actionStepDao),
        scope = scope,
        dispatcher = dispatcher,
    )

    private val _uiState = MutableStateFlow(AgentRunUiState())
    val uiState: StateFlow<AgentRunUiState> = _uiState.asStateFlow()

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

    fun pause() {
        if (activeJob?.isActive != true) return
        isPaused.value = true
        _uiState.update { state ->
            if (state.status == AgentState.RUNNING) {
                state.copy(status = AgentState.PAUSED)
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
                state.copy(status = AgentState.RUNNING)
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
            currentStep = 0,
            maxSteps = maxSteps,
            remainingDailyQuota = initialSettings.remainingDailyQuota,
        )

        val history = mutableListOf<StepHistoryItem>()
        val recentScreenHashes = mutableListOf<String>()
        var currentStep = 0

        try {
            while (true) {
                awaitIfPaused()

                currentStep += 1
                val stepStartMs = clock()
                val liveSettings = settingsProvider.getSettings()

                // 1. OBSERVE
                val screen = observeScreenWithRetry()
                if (screen == null) {
                    val errorMsg = "Tidak dapat membaca layar aktif. Pastikan AccessibilityService DroidPilot aktif."
                    finishTaskWithFailure(
                        taskRun = currentTaskRun,
                        stepCount = currentStep - 1,
                        errorMessage = errorMsg,
                    )
                    return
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
                    val isBlocklistHit = screenVerdict.blockedPackage != null
                    val finalTaskStatus = if (isBlocklistHit) {
                        TaskStatus.BLOCKED_BY_SAFETY
                    } else {
                        TaskStatus.FAILED
                    }
                    val finalAgentState = if (isBlocklistHit) {
                        AgentState.BLOCKED_BY_SAFETY
                    } else {
                        AgentState.FAILED
                    }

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
                            currentStep = recordedStepCount,
                            lastThought = screenVerdict.reason,
                            lastActionSummary = if (isBlocklistHit) "Diblokir SafetyGuard" else "Dihentikan SafetyGuard",
                            errorMessage = screenVerdict.reason,
                            pendingConfirmation = null,
                        )
                    }
                    return
                }

                _uiState.update {
                    it.copy(
                        currentStep = currentStep,
                        maxSteps = maxSteps,
                    )
                }

                awaitIfPaused()

                // 3. PLAN
                val planResponse = try {
                    planner.planNextAction(
                        config = liveSettings.llmConfig,
                        goal = goal,
                        screen = screen,
                        history = history,
                        currentStep = currentStep,
                        maxSteps = maxSteps,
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

                _uiState.update {
                    it.copy(
                        lastThought = action.thought,
                        lastActionSummary = formatActionSummary(action, targetLabel),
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
                    )
                } else {
                    safetyEvaluator.evaluateAction(action = action, screen = screen)
                }

                var safetyStatus = "ALLOWED"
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
                                currentStep = currentStep,
                                errorMessage = actionVerdict.reason,
                                pendingConfirmation = null,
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
                                    currentStep = currentStep,
                                    errorMessage = cancelReason,
                                    pendingConfirmation = null,
                                )
                            }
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

                // 6. VERIFY & PERSIST REAL-TIME
                val succeeded = executionResult.isSuccess
                val errorMessage = executionResult.exceptionOrNull()?.message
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
                    delay(liveSettings.stepDelayMs)
                }
            }
        } catch (cancelled: CancellationException) {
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
                        pendingConfirmation = null,
                        errorMessage = cancelMsg,
                    )
                }
            }
            throw cancelled
        } catch (unexpected: Throwable) {
            finishTaskWithFailure(
                taskRun = currentTaskRun,
                stepCount = currentTaskRun.stepCount,
                errorMessage = unexpected.message ?: unexpected.javaClass.simpleName,
            )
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
                currentStep = stepCount,
                errorMessage = errorMessage,
                pendingConfirmation = null,
            )
        }
    }

    private fun resolveTargetLabel(screen: CompressedScreen, targetNodeId: Int?): String? {
        if (targetNodeId == null) return null
        val node = screen.nodes.firstOrNull { it.id == targetNodeId } ?: return null
        return node.text?.takeIf { it.isNotBlank() }
            ?: node.desc?.takeIf { it.isNotBlank() }
            ?: node.role
    }

    private fun formatActionSummary(action: AgentAction, targetLabel: String?): String {
        return when (action.action) {
            AgentActionType.OPEN_APP -> "OPEN_APP ${action.text.orEmpty()}".trim()
            AgentActionType.CLICK -> "CLICK ${targetLabel ?: "#${action.targetNodeId}"}"
            AgentActionType.TYPE -> "TYPE '${action.text.orEmpty()}' ke ${targetLabel ?: "#${action.targetNodeId}"}"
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
