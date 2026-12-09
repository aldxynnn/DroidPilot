package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.BlockedPackageLaunchException
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOrchestratorTest {

    private class FakePersistence : AgentPersistence {
        private var nextRunId = 1L
        private var nextStepId = 1L
        val taskRuns = mutableMapOf<Long, TaskRunEntity>()
        val steps = mutableListOf<ActionStepEntity>()

        override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long {
            val id = nextRunId++
            taskRuns[id] = taskRun.copy(id = id)
            return id
        }

        override suspend fun updateTaskRun(taskRun: TaskRunEntity) {
            taskRuns[taskRun.id] = taskRun
        }

        override suspend fun insertActionStep(step: ActionStepEntity): Long {
            val id = nextStepId++
            steps += step.copy(id = id)
            return id
        }
    }

    private class FakeSettingsProvider(
        initialSettings: AppSettings = AppSettings(
            llmConfig = LlmProviderConfig(mode = LlmMode.MANAGED_PROXY, proxyUrl = "https://droidpilot.workers.dev", deviceId = "d1"),
            maxSteps = 15,
            stepDelayMs = 0L,
        ),
    ) : AgentSettingsProvider {
        var settings: AppSettings = initialSettings
        val quotaUpdates = mutableListOf<Int?>()

        override suspend fun ensureInitialized() = Unit

        override suspend fun getSettings(): AppSettings = settings

        override suspend fun updateRemainingDailyQuota(remaining: Int?) {
            quotaUpdates += remaining
            settings = settings.copy(remainingDailyQuota = remaining)
        }
    }

    private class FakeScreenObserver(
        private val provider: (Int) -> CompressedScreen?,
    ) : ScreenObserver {
        var calls = 0
        override fun captureScreen(): CompressedScreen? = provider(calls++)
    }

    private class FakeActionExecutor(
        private val onExecute: suspend (AgentAction) -> Result<Unit> = { Result.success(Unit) },
    ) : UiActionExecutor {
        val executedActions = mutableListOf<AgentAction>()
        override suspend fun execute(action: AgentAction): Result<Unit> {
            executedActions += action
            return onExecute(action)
        }
    }

    private class ScriptedPlanner(
        private val script: suspend (Int) -> LlmPlanResponse,
    ) : AgentPlanner {
        var calls = 0
        override suspend fun planNextAction(
            config: LlmProviderConfig,
            goal: String,
            screen: CompressedScreen,
            history: List<StepHistoryItem>,
            currentStep: Int,
            maxSteps: Int,
        ): LlmPlanResponse {
            return script(++calls)
        }
    }

    private fun screen(
        pkg: String = "com.android.settings",
        hash: String = "h1",
        nodes: List<UiNode> = listOf(UiNode(1, "Button", "Storage", clickable = true)),
    ) = CompressedScreen(
        packageName = pkg,
        timestamp = 1_000L,
        screenHash = hash,
        nodes = nodes,
    )

    private fun createOrchestrator(
        scope: CoroutineScope,
        observer: ScreenObserver,
        executor: UiActionExecutor,
        planner: AgentPlanner,
        settings: FakeSettingsProvider = FakeSettingsProvider(),
        persistence: FakePersistence = FakePersistence(),
        clock: () -> Long = run {
            var now = 1_000L
            { now += 50L; now }
        },
    ): AgentOrchestrator {
        return AgentOrchestrator(
            screenObserver = observer,
            actionExecutor = executor,
            planner = planner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = settings,
            persistence = persistence,
            scope = scope,
            dispatcher = Dispatchers.Default,
            clock = clock,
            observeRetryDelayMs = 0L,
        )
    }

    @Test
    fun `completes multi-step task and persists TaskRun and ActionSteps with duration and thought in real-time`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val settings = FakeSettingsProvider()
            val observer = FakeScreenObserver { idx ->
                when (idx) {
                    0 -> screen(hash = "home_hash")
                    else -> screen(hash = "storage_hash")
                }
            }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner { step ->
                if (step == 1) {
                    LlmPlanResponse(
                        action = AgentAction(
                            thought = "Klik menu Storage",
                            action = AgentActionType.CLICK,
                            targetNodeId = 1,
                        ),
                        remainingDailyQuota = 19,
                    )
                } else {
                    LlmPlanResponse(
                        action = AgentAction(
                            thought = "Informasi sisa penyimpanan terbaca",
                            action = AgentActionType.DONE,
                            text = "Sisa penyimpanan internal 42 GB",
                        ),
                        remainingDailyQuota = 18,
                    )
                }
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, settings, persistence)
            orchestrator.startTask("Cek sisa penyimpanan").join()

            val uiState = orchestrator.uiState.value
            assertEquals(AgentState.COMPLETED, uiState.status)
            assertEquals(2, uiState.currentStep)
            assertEquals("Sisa penyimpanan internal 42 GB", uiState.finalSummary)
            assertEquals(18, uiState.remainingDailyQuota)
            assertEquals(listOf(19, 18), settings.quotaUpdates)

            val run = persistence.taskRuns.values.single()
            assertEquals(TaskStatus.DONE, run.status)
            assertEquals(2, run.stepCount)
            assertEquals("Sisa penyimpanan internal 42 GB", run.summary)

            assertEquals(2, persistence.steps.size)
            assertEquals("Klik menu Storage", persistence.steps[0].thought)
            assertEquals(AgentActionType.CLICK, persistence.steps[0].actionType)
            assertTrue(persistence.steps[0].durationMs > 0L)
            assertEquals(AgentActionType.DONE, persistence.steps[1].actionType)
            assertEquals(1, executor.executedActions.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `blocks immediately when active screen package is in App Blocklist`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val observer = FakeScreenObserver { screen(pkg = "com.bca", hash = "bca_1") }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner { error("LLM tidak boleh dipanggil untuk paket terblokir") }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, persistence = persistence)
            orchestrator.startTask("Cek saldo BCA").join()

            val uiState = orchestrator.uiState.value
            assertEquals(AgentState.BLOCKED_BY_SAFETY, uiState.status)
            assertTrue(uiState.errorMessage?.contains("com.bca") == true)
            assertEquals(0, planner.calls)
            assertEquals(0, executor.executedActions.size)

            val run = persistence.taskRuns.values.single()
            assertEquals(TaskStatus.BLOCKED_BY_SAFETY, run.status)
            assertEquals("BLOCKED_APP", persistence.steps.single().safetyStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `sensitive keyword gate pauses for confirmation and proceeds when confirmed`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val observer = FakeScreenObserver { idx ->
                screen(
                    hash = "checkout_$idx",
                    nodes = listOf(UiNode(5, "Button", "Bayar Sekarang", clickable = true)),
                )
            }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner { step ->
                if (step == 1) {
                    LlmPlanResponse(
                        action = AgentAction(
                            thought = "Klik tombol pembayaran",
                            action = AgentActionType.CLICK,
                            targetNodeId = 5,
                            requiresConfirmation = false,
                        ),
                    )
                } else {
                    LlmPlanResponse(
                        action = AgentAction(
                            thought = "Pembayaran selesai dikonfirmasi",
                            action = AgentActionType.DONE,
                            text = "Berhasil lanjut",
                        ),
                    )
                }
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, persistence = persistence)
            val job = orchestrator.startTask("Bayar pesanan")

            withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.WAITING_CONFIRMATION }
            }
            val pending = orchestrator.uiState.value.pendingConfirmation
            assertNotNull(pending)
            assertEquals("bayar", pending?.matchedKeyword)
            assertTrue(pending?.isFromSafetyGate == true)

            orchestrator.confirmPendingAction()
            job.join()

            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
            assertNull(orchestrator.uiState.value.pendingConfirmation)
            assertEquals(1, executor.executedActions.size)
            assertEquals("CONFIRMED_KEYWORD_GATE", persistence.steps[0].safetyStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `denying ASK_CONFIRMATION cancels task cleanly without executing action`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val observer = FakeScreenObserver { screen(hash = "msg_1") }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner {
                LlmPlanResponse(
                    action = AgentAction(
                        thought = "Minta konfirmasi kirim pesan",
                        action = AgentActionType.ASK_CONFIRMATION,
                        text = "Kirim pesan ke Budi?",
                    ),
                )
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, persistence = persistence)
            val job = orchestrator.startTask("Kirim pesan ke Budi")

            withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.WAITING_CONFIRMATION }
            }
            orchestrator.denyPendingAction()
            job.join()

            assertEquals(AgentState.CANCELLED, orchestrator.uiState.value.status)
            assertEquals(0, executor.executedActions.size)
            assertEquals(TaskStatus.CANCELLED, persistence.taskRuns.values.single().status)
            assertEquals("DENIED_BY_USER", persistence.steps.single().safetyStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `pause, resume, and instant cancel work via Coroutine Job`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val firstStepExecuted = CompletableDeferred<Unit>()
            val secondStepStarted = CompletableDeferred<Unit>()
            val thirdStepBlocking = CompletableDeferred<Unit>()

            val observer = FakeScreenObserver { idx -> screen(hash = "h_$idx") }
            val executor = FakeActionExecutor { action ->
                when (action.text) {
                    "step1" -> firstStepExecuted.complete(Unit)
                    "step2" -> secondStepStarted.complete(Unit)
                    "step3" -> thirdStepBlocking.await()
                }
                Result.success(Unit)
            }
            val planner = ScriptedPlanner { step ->
                LlmPlanResponse(
                    action = AgentAction(
                        thought = "Langkah $step",
                        action = AgentActionType.OPEN_APP,
                        text = "step$step",
                    ),
                )
            }

            val orchestrator = createOrchestrator(
                scope = scope,
                observer = observer,
                executor = executor,
                planner = planner,
                settings = FakeSettingsProvider(
                    AppSettings(
                        llmConfig = LlmProviderConfig(proxyUrl = "https://droidpilot.workers.dev"),
                        maxSteps = 15,
                        stepDelayMs = 200L,
                    ),
                ),
                persistence = persistence,
            )

            val job = orchestrator.startTask("Tunggu dan lanjutkan")
            withTimeout(5_000L) { firstStepExecuted.await() }

            orchestrator.pause()
            assertEquals(AgentState.PAUSED, orchestrator.uiState.value.status)

            orchestrator.resume()
            assertEquals(AgentState.RUNNING, orchestrator.uiState.value.status)

            withTimeout(5_000L) { secondStepStarted.await() }
            orchestrator.cancelTask()
            job.join()

            assertEquals(AgentState.CANCELLED, orchestrator.uiState.value.status)
            assertEquals(TaskStatus.CANCELLED, persistence.taskRuns.values.single().status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `stuck detector stops task after 3 consecutive identical screen hashes`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val observer = FakeScreenObserver { screen(hash = "unchanged_hash") }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner { step ->
                LlmPlanResponse(
                    action = AgentAction(
                        thought = "Coba klik $step",
                        action = AgentActionType.CLICK,
                        targetNodeId = 1,
                    ),
                )
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, persistence = persistence)
            orchestrator.startTask("Klik tombol macet").join()

            assertEquals(AgentState.FAILED, orchestrator.uiState.value.status)
            assertTrue(orchestrator.uiState.value.errorMessage?.contains("unchanged_hash") == true)
            assertEquals(2, executor.executedActions.size)
            assertEquals(TaskStatus.FAILED, persistence.taskRuns.values.single().status)
            assertEquals("BLOCKED_STUCK", persistence.steps.last().safetyStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `step budget stops execution when maxSteps is exceeded`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val settings = FakeSettingsProvider(
                AppSettings(
                    llmConfig = LlmProviderConfig(proxyUrl = "https://droidpilot.workers.dev"),
                    maxSteps = 2,
                    stepDelayMs = 0L,
                ),
            )
            val observer = FakeScreenObserver { idx -> screen(hash = "unique_$idx") }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner { step ->
                LlmPlanResponse(
                    action = AgentAction(
                        thought = "Langkah $step",
                        action = AgentActionType.SCROLL_DOWN,
                    ),
                )
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, settings, persistence)
            orchestrator.startTask("Scroll terus").join()

            assertEquals(AgentState.FAILED, orchestrator.uiState.value.status)
            assertEquals(2, orchestrator.uiState.value.currentStep)
            assertEquals(2, executor.executedActions.size)
            assertEquals(2, persistence.steps.size)
            assertTrue(orchestrator.uiState.value.errorMessage?.contains("Batas maksimal langkah") == true)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `quota exceeded error marks remaining quota 0 and fails gracefully`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val settings = FakeSettingsProvider()
            val observer = FakeScreenObserver { screen(hash = "h1") }
            val executor = FakeActionExecutor()
            val planner = ScriptedPlanner {
                throw LlmClientException.QuotaExceededException(
                    "Kuota gratis harian habis. Beralih ke BYOK.",
                )
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, settings, persistence)
            orchestrator.startTask("Cari info").join()

            assertEquals(AgentState.FAILED, orchestrator.uiState.value.status)
            assertEquals(0, orchestrator.uiState.value.remainingDailyQuota)
            assertEquals(listOf<Int?>(0), settings.quotaUpdates)
            assertTrue(orchestrator.uiState.value.errorMessage?.contains("BYOK") == true)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `OPEN_APP blocked by ActionExecutor post-resolution guard immediately transitions to BLOCKED_BY_SAFETY`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val persistence = FakePersistence()
            val observer = FakeScreenObserver { screen(pkg = "com.android.launcher3", hash = "launcher") }
            val executor = FakeActionExecutor { action ->
                if (action.action == AgentActionType.OPEN_APP) {
                    Result.failure(
                        BlockedPackageLaunchException(
                            packageName = "id.dana",
                            message = "Aplikasi 'DANA' (id.dana) berada di App Blocklist SafetyGuard dan dilarang diluncurkan.",
                        ),
                    )
                } else {
                    Result.success(Unit)
                }
            }
            val planner = ScriptedPlanner {
                LlmPlanResponse(
                    action = AgentAction(
                        thought = "Buka aplikasi dompet DANA",
                        action = AgentActionType.OPEN_APP,
                        text = "DANA",
                    ),
                )
            }

            val orchestrator = createOrchestrator(scope, observer, executor, planner, persistence = persistence)
            orchestrator.startTask("Cek saldo DANA").join()

            assertEquals(AgentState.BLOCKED_BY_SAFETY, orchestrator.uiState.value.status)
            assertTrue(orchestrator.uiState.value.errorMessage?.contains("id.dana") == true)
            assertEquals(TaskStatus.BLOCKED_BY_SAFETY, persistence.taskRuns.values.single().status)
            assertEquals("BLOCKED_BY_SAFETY", persistence.steps.single().safetyStatus)
            assertEquals(1, planner.calls)
        } finally {
            scope.cancel()
        }
    }
}
