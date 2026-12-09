package com.aldxynnnn.droidpilot.core.agent.voice

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.PromptBuilder
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.recovery.ActionVerificationEngine
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class MidFlightInterruptTest {

    @Test
    fun `coordinator generates natural spoken acknowledgments and atomically invalidates active flight tokens`() {
        val coordinator = MidFlightInterruptCoordinator(clock = { 1_740_000_000_000L })
        val flightToken = coordinator.beginFlightWindow(stepNumber = 2, queuedActionSummary = "CLICK Varian Putih")
        assertTrue(coordinator.isFlightValid(flightToken))

        val ctx = coordinator.triggerBargeIn(
            originalGoal = "Beli TWS ANC",
            history = listOf(
                StepHistoryItem(
                    stepNumber = 1,
                    screenHash = "h1",
                    packageName = "com.tokopedia.tkpd",
                    thought = "Buka pencarian",
                    action = AgentActionType.CLICK,
                    targetNodeId = 1,
                ),
            ),
            correctionText = "Tunggu, jangan yang itu, pilih yang warna hitam",
            currentStep = 2,
        )

        assertNotNull(ctx)
        assertFalse("Queued step token MUST be invalidated atomically", coordinator.isFlightValid(flightToken))
        assertTrue(coordinator.isStepCancelled(flightToken))
        assertEquals("hitam", ctx!!.targetHint)
        assertEquals("Siap, beralih ke opsi hitam.", ctx.spokenAcknowledgment)
        assertEquals("CLICK Varian Putih", ctx.cancelledQueuedAction)
        assertFalse(ctx.isAbortToHome)
        assertEquals(1, ctx.completedSteps.size)

        val abortAck = MidFlightInterruptCoordinator.buildSpokenAcknowledgment("Batal, kembali ke halaman awal")
        assertTrue(MidFlightInterruptCoordinator.detectAbortToHome("Batal, kembali ke halaman awal"))
        assertEquals("Siap, batal dan kembali ke halaman awal.", abortAck)
    }

    @Test
    fun `atomic mid-flight barge-in cancels queued action before execution and replans directly on live screen`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val executedActions = CopyOnWriteArrayList<AgentAction>()
        val plannerEnteredStep1 = CompletableDeferred<Unit>()
        val releaseStep1Planner = CompletableDeferred<Unit>()
        val plannerCallCount = AtomicInteger(0)
        val capturedContexts = CopyOnWriteArrayList<String>()

        val productScreen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_000_000L,
            screenHash = "variant-screen",
            nodes = listOf(
                UiNode(id = 1, role = "Button", text = "Varian Putih", clickable = true),
                UiNode(id = 2, role = "Button", text = "Varian Hitam", clickable = true),
            ),
        )
        val selectedBlackScreen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_001_000L,
            screenHash = "black-selected",
            nodes = listOf(
                UiNode(id = 10, role = "TextView", text = "Varian Hitam Terpilih", clickable = false),
            ),
        )

        var currentScreen = productScreen
        val mockPlanner = MockAiProvider(simulatedLatencyMs = 0L)
        val interceptingPlanner = object : AgentPlanner {
            override suspend fun planNextAction(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
            ): LlmPlanResponse = planNextActionWithContext(config, goal, screen, history, currentStep, maxSteps, null)

            override suspend fun planNextActionWithContext(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse {
                val callNum = plannerCallCount.incrementAndGet()
                if (!failureContext.isNullOrBlank()) {
                    capturedContexts += failureContext
                }
                if (callNum == 1) {
                    plannerEnteredStep1.complete(Unit)
                    releaseStep1Planner.await()
                    // Stale plan: would click node #1 ("Varian Putih") if not atomically cancelled!
                    return LlmPlanResponse(
                        action = AgentAction(
                            thought = "Memilih Varian Putih",
                            action = AgentActionType.CLICK,
                            targetNodeId = 1,
                        ),
                    )
                }
                if (screen.screenHash == "black-selected") {
                    return LlmPlanResponse(
                        action = AgentAction(
                            thought = "Varian Hitam sudah terpilih.",
                            action = AgentActionType.DONE,
                            text = "Berhasil beralih ke Varian Hitam.",
                        ),
                    )
                }
                // Delegate to MockAiProvider to verify built-in DEBUG voice interrupt simulation!
                return mockPlanner.planNextActionWithContext(
                    config = config,
                    goal = goal,
                    screen = screen,
                    history = history,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    failureContext = failureContext,
                )
            }
        }

        val orchestrator = AgentOrchestrator(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = currentScreen
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    executedActions += action
                    if (action.action == AgentActionType.CLICK && action.targetNodeId == 2) {
                        currentScreen = selectedBlackScreen
                    }
                    return Result.success(Unit)
                }
            },
            planner = interceptingPlanner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = fakeSettingsProvider(),
            persistence = fakePersistence(),
            scope = scope,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        try {
            val job = orchestrator.startTask("Pilih varian produk di Tokopedia")
            plannerEnteredStep1.await()

            // User barges in mid-flight BEFORE step 1's stale action returns!
            val correction = orchestrator.interruptMidFlight("Tunggu, jangan yang itu, pilih yang warna hitam")
            assertNotNull(correction)
            assertEquals("Siap, beralih ke opsi hitam.", correction!!.spokenAcknowledgment)
            assertEquals(AgentPhase.INTERRUPTED_REPLAN, orchestrator.uiState.value.phase)

            releaseStep1Planner.complete(Unit)
            job.join()

            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
            assertFalse(
                "Stale CLICK #1 (Varian Putih) MUST be atomically cancelled before execution!",
                executedActions.any { it.action == AgentActionType.CLICK && it.targetNodeId == 1 },
            )
            assertTrue(
                "Re-planned CLICK #2 (Varian Hitam) MUST execute directly from live screen!",
                executedActions.any { it.action == AgentActionType.CLICK && it.targetNodeId == 2 },
            )
            assertFalse(
                "Must NOT restart mission by issuing OPEN_APP again during live re-plan!",
                executedActions.any { it.action == AgentActionType.OPEN_APP },
            )
            assertTrue(
                "LiveCorrectionContext must be injected into planner context",
                capturedContexts.any {
                    it.contains(MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER) &&
                        it.contains("warna hitam")
                },
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `abort-to-home voice barge-in executes HOME cleanly and marks task cancelled`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val executedActions = CopyOnWriteArrayList<AgentAction>()
        val plannerEntered = CompletableDeferred<Unit>()
        val releasePlanner = CompletableDeferred<Unit>()
        val updatedRuns = CopyOnWriteArrayList<TaskRunEntity>()

        val screen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_000_000L,
            screenHash = "checkout-screen",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Lanjut", clickable = true)),
        )

        val orchestrator = AgentOrchestrator(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = screen
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    executedActions += action
                    return Result.success(Unit)
                }
            },
            planner = object : AgentPlanner {
                override suspend fun planNextAction(
                    config: LlmProviderConfig,
                    goal: String,
                    screen: CompressedScreen,
                    history: List<StepHistoryItem>,
                    currentStep: Int,
                    maxSteps: Int,
                ): LlmPlanResponse {
                    plannerEntered.complete(Unit)
                    releasePlanner.await()
                    return LlmPlanResponse(
                        action = AgentAction("Click lanjut", AgentActionType.CLICK, targetNodeId = 1),
                    )
                }
            },
            safetyEvaluator = SafetyGuard(),
            settingsProvider = fakeSettingsProvider(),
            persistence = object : AgentPersistence {
                override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = 9L
                override suspend fun updateTaskRun(taskRun: TaskRunEntity) {
                    updatedRuns += taskRun
                }
                override suspend fun insertActionStep(step: ActionStepEntity): Long = 1L
            },
            scope = scope,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        try {
            val job = orchestrator.startTask("Lanjutkan pesanan di layar ini")
            plannerEntered.await()
            val ctx = orchestrator.interruptMidFlight("Batal, kembali ke halaman awal")
            assertNotNull(ctx)
            assertTrue(ctx!!.isAbortToHome)
            releasePlanner.complete(Unit)
            job.join()

            assertEquals(AgentState.CANCELLED, orchestrator.uiState.value.status)
            assertFalse(executedActions.any { it.action == AgentActionType.CLICK })
            assertTrue(executedActions.any { it.action == AgentActionType.HOME })
            assertEquals(TaskStatus.CANCELLED, updatedRuns.last().status)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `LiveVoiceSessionController speaks short TTS acknowledgment and coordinates hold-listen-submit`() {
        val spokenAcks = mutableListOf<String>()
        var ttsStoppedCount = 0
        var holdCalled = false
        var interruptedText: String? = null
        var capturedFinalCallback: ((String) -> Unit)? = null

        val fakeVoiceInput = object : LiveVoiceInputPort {
            override fun isAvailable(): Boolean = true
            override fun startListening(
                languageTag: String,
                onPartial: (String) -> Unit,
                onFinal: (String) -> Unit,
                onError: (String) -> Unit,
            ) {
                onPartial("Tunggu pilih warna")
                capturedFinalCallback = onFinal
            }
            override fun stopListening() = Unit
            override fun cancelListening() = Unit
        }

        val fakeSpeaker = object : VoiceAcknowledgmentPort {
            override fun speakAcknowledgment(text: String) {
                spokenAcks += text
            }
            override fun stopSpeaking() {
                ttsStoppedCount++
            }
        }

        val coordinator = MidFlightInterruptCoordinator(clock = { 1_740_000_000_000L })
        val fakeAgent = object : InterruptibleAgentPort {
            override fun isAgentActive(): Boolean = true
            override fun beginVoiceBargeInListen() {
                holdCalled = true
                coordinator.holdForSpeech()
            }
            override fun cancelVoiceBargeInListen() {
                coordinator.releaseSpeechHold()
            }
            override fun interruptMidFlight(correctionText: String) =
                coordinator.triggerBargeIn("Beli headphone", emptyList(), correctionText, 2).also {
                    interruptedText = correctionText
                }
        }

        val controller = LiveVoiceSessionController(fakeVoiceInput, fakeSpeaker, fakeAgent)
        assertTrue(controller.beginBargeInCapture())
        assertTrue(holdCalled)
        assertTrue(controller.state.value.isListeningForCorrection)
        assertEquals("Tunggu pilih warna", controller.state.value.partialTranscript)

        capturedFinalCallback!!.invoke("Tunggu, jangan yang itu, pilih yang warna hitam")

        assertFalse(controller.state.value.isListeningForCorrection)
        assertEquals("Tunggu, jangan yang itu, pilih yang warna hitam", interruptedText)
        assertEquals(1, controller.state.value.interruptCount)
        assertEquals("Siap, beralih ke opsi hitam.", controller.state.value.lastSpokenAcknowledgment)
        assertEquals(listOf("Siap, beralih ke opsi hitam."), spokenAcks)
        assertTrue(ttsStoppedCount >= 2)
    }

    @Test
    fun `PromptBuilder injects LiveCorrectionContext without losing original goal or completed history`() {
        val coordinator = MidFlightInterruptCoordinator(clock = { 1_740_000_000_000L })
        val history = listOf(
            StepHistoryItem(
                stepNumber = 1,
                screenHash = "h1",
                packageName = "com.tokopedia.tkpd",
                thought = "Cari TWS",
                action = AgentActionType.TYPE,
                targetNodeId = 2,
                text = "TWS ANC",
            ),
        )
        val ctx = coordinator.triggerBargeIn(
            originalGoal = "Cari TWS ANC terbaik",
            history = history,
            correctionText = "Pilih yang warna hitam",
            currentStep = 2,
        )!!
        val screen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_000_000L,
            screenHash = "h2",
            nodes = listOf(UiNode(id = 4, role = "Button", text = "Hitam", clickable = true)),
        )

        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Cari TWS ANC terbaik",
            screen = screen,
            history = history,
            currentStep = 2,
            maxSteps = 15,
            liveCorrection = ctx,
        )

        assertTrue(prompt.contains(MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER))
        assertTrue(prompt.contains("OriginalGoal='Cari TWS ANC terbaik'"))
        assertTrue(prompt.contains("CorrectionInstruction='Pilih yang warna hitam'"))
        assertTrue(prompt.contains("Step 1 [com.tokopedia.tkpd]: TYPE"))
        assertTrue(prompt.contains("without restarting the mission from scratch"))
    }

    @Test
    fun `finishBargeInCapture sends partial transcript immediately and toggle liveVoiceBargeInEnabled enforces enablement`() {
        var stopCalledCount = 0
        var cancelCalledCount = 0
        var interruptedText: String? = null
        var onPartialRef: ((String) -> Unit)? = null
        var onFinalRef: ((String) -> Unit)? = null

        val fakeVoiceInput = object : LiveVoiceInputPort {
            override fun isAvailable(): Boolean = true
            override fun startListening(
                languageTag: String,
                onPartial: (String) -> Unit,
                onFinal: (String) -> Unit,
                onError: (String) -> Unit,
            ) {
                onPartialRef = onPartial
                onFinalRef = onFinal
            }
            override fun stopListening() {
                stopCalledCount++
                onFinalRef?.invoke("Ganti ke warna biru")
            }
            override fun cancelListening() {
                cancelCalledCount++
            }
        }
        val fakeSpeaker = object : VoiceAcknowledgmentPort {
            override fun speakAcknowledgment(text: String) = Unit
            override fun stopSpeaking() = Unit
        }
        val coordinator = MidFlightInterruptCoordinator(clock = { 1_740_000_000_000L })
        val fakeAgent = object : InterruptibleAgentPort {
            override fun isAgentActive(): Boolean = true
            override fun beginVoiceBargeInListen() {
                coordinator.holdForSpeech()
            }
            override fun cancelVoiceBargeInListen() {
                coordinator.releaseSpeechHold()
            }
            override fun interruptMidFlight(correctionText: String) =
                coordinator.triggerBargeIn("Beli TWS", emptyList(), correctionText, 1).also {
                    interruptedText = correctionText
                }
        }

        val controller = LiveVoiceSessionController(fakeVoiceInput, fakeSpeaker, fakeAgent)

        // 1. User menekan "Kirim" saat partial transcript sudah ada -> harus langsung submit, BUKAN batal!
        assertTrue(controller.beginBargeInCapture())
        onPartialRef!!.invoke("Pilih yang warna hitam")
        assertTrue(controller.finishBargeInCapture())
        assertEquals("Pilih yang warna hitam", interruptedText)
        assertFalse(controller.state.value.isListeningForCorrection)
        assertEquals(1, controller.state.value.interruptCount)

        // 2. User menekan "Kirim" saat partial transcript belum masuk -> memanggil stopListening() agar recognizer finalize!
        assertTrue(controller.beginBargeInCapture())
        assertTrue(controller.finishBargeInCapture())
        assertEquals(1, stopCalledCount)
        assertEquals("Ganti ke warna biru", interruptedText)
        assertEquals(2, controller.state.value.interruptCount)

        // 3. Saat liveVoiceBargeInEnabled = false, beginBargeInCapture dan submitSpokenCorrection harus ditolak
        controller.setLiveModeEnabled(false)
        assertFalse(controller.state.value.isLiveModeEnabled)
        assertFalse(controller.beginBargeInCapture())
        assertEquals(null, controller.submitSpokenCorrection("Ubah ke merah"))
        assertEquals(2, controller.state.value.interruptCount)
        assertTrue(cancelCalledCount >= 1)
    }

    @Test
    fun `voice barge-in during RecoveryPlan PauseForSensitivePopup replans cleanly instead of cancelling mission`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val executedActions = CopyOnWriteArrayList<AgentAction>()
        val plannerCalls = AtomicInteger(0)
        val capturedFailureContexts = CopyOnWriteArrayList<String?>()

        // Layar tetap identik setelah klik #1 sehingga memicu ActionVerificationEngine -> RecoveryPlan.PauseForSensitivePopup
        val fillerNodes = (5..15).map { idx ->
            UiNode(id = idx, role = "TextView", text = "Ringkasan item #$idx", clickable = false)
        }
        val sensitiveCheckoutScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_740_000_000_000L,
            screenHash = "initial-checkout",
            nodes = listOf(
                UiNode(id = 1, role = "Button", text = "Lanjutkan", clickable = true),
                UiNode(id = 2, role = "Button", text = "Batal", clickable = true),
                UiNode(id = 3, role = "TextView", text = "Total Bayar Rp250.000", clickable = false),
                UiNode(id = 4, role = "Button", text = "Pilih Varian Hitam", clickable = true),
            ) + fillerNodes,
        )
        val doneScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_740_000_001_000L,
            screenHash = "variant-hitam-done",
            nodes = listOf(
                UiNode(id = 10, role = "TextView", text = "Varian Hitam dipilih"),
            ),
        )

        var switchedToBlack = false
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen =
                if (switchedToBlack) doneScreen else sensitiveCheckoutScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                if (action.action == AgentActionType.CLICK && action.targetNodeId == 4) {
                    switchedToBlack = true
                }
                return Result.success(Unit)
            }
        }
        val planner = object : AgentPlanner {
            override suspend fun planNextAction(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
            ): LlmPlanResponse = planNextActionWithContext(config, goal, screen, history, currentStep, maxSteps, null)

            override suspend fun planNextActionWithContext(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse {
                capturedFailureContexts += failureContext
                return when (plannerCalls.incrementAndGet()) {
                    1 -> LlmPlanResponse(
                        AgentAction("Klik lanjutkan", AgentActionType.CLICK, targetNodeId = 1),
                    )
                    2 -> LlmPlanResponse(
                        AgentAction("Beralih ke varian hitam sesuai koreksi", AgentActionType.CLICK, targetNodeId = 4),
                    )
                    else -> LlmPlanResponse(
                        AgentAction("Varian hitam dipilih", AgentActionType.DONE, text = "Selesai beralih ke hitam"),
                    )
                }
            }
        }

        val orchestrator = AgentOrchestrator(
            screenObserver = observer,
            actionExecutor = executor,
            planner = planner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = fakeSettingsProvider(),
            persistence = fakePersistence(),
            scope = scope,
            observeRetryDelayMs = 0L,
            popupInterceptor = LocalPopupInterceptor(sensitiveKeywords = emptySet()),
            actionVerificationEngine = ActionVerificationEngine(LocalPopupInterceptor()),
            loadingToleranceDelayMs = 0L,
        )

        try {
            val job = orchestrator.startTask("Cek produk di layar ini")
            withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.WAITING_CONFIRMATION }
            }

            // Pengguna memotong dengan koreksi suara saat sedang di RecoveryPlan.PauseForSensitivePopup!
            val correction = orchestrator.interruptMidFlight("Jangan bayar, pilih yang warna hitam")
            assertNotNull(correction)

            job.join()

            assertEquals(
                "Voice interrupt during PauseForSensitivePopup must replan and complete, NOT kill mission",
                AgentState.COMPLETED,
                orchestrator.uiState.value.status,
            )
            assertTrue(executedActions.any { it.action == AgentActionType.CLICK && it.targetNodeId == 4 })
            assertTrue(
                capturedFailureContexts.any {
                    it?.contains(MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER) == true
                },
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `voice barge-in during RESEARCH_COMPARE Safety Gate replans cleanly instead of killing research mission`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val executedActions = CopyOnWriteArrayList<AgentAction>()
        val researchCalls = AtomicInteger(0)
        val capturedContexts = CopyOnWriteArrayList<String?>()

        val shopScreen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_000_000L,
            screenHash = "research-screen-1",
            nodes = listOf(
                UiNode(id = 1, role = "Button", text = "Bayar Sekarang", clickable = true),
                UiNode(id = 2, role = "Button", text = "Filter Warna Hitam", clickable = true),
            ),
        )
        val filteredScreen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_001_000L,
            screenHash = "research-screen-2",
            nodes = listOf(
                UiNode(id = 10, role = "TextView", text = "TWS Hitam Rp 999.000 ★ 4.9"),
            ),
        )

        var filtered = false
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = if (filtered) filteredScreen else shopScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                if (action.action == AgentActionType.CLICK && action.targetNodeId == 2) {
                    filtered = true
                }
                return Result.success(Unit)
            }
        }
        val planner = object : AgentPlanner {
            override suspend fun planNextAction(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
            ): LlmPlanResponse = error("Expected planResearchNextAction")

            override suspend fun planResearchNextAction(
                config: LlmProviderConfig,
                query: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                workingMemoryContext: String,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse {
                capturedContexts += failureContext
                return when (researchCalls.incrementAndGet()) {
                    1 -> LlmPlanResponse(
                        // Memicu Safety Gate di dalam loop RESEARCH_COMPARE
                        AgentAction("Klik tombol bayar", AgentActionType.CLICK, targetNodeId = 1),
                    )
                    2 -> LlmPlanResponse(
                        AgentAction("Beralih filter warna hitam", AgentActionType.CLICK, targetNodeId = 2),
                    )
                    else -> LlmPlanResponse(
                        AgentAction(
                            thought = "Riset selesai dengan koreksi",
                            action = AgentActionType.DONE,
                            text = "Top pick: TWS Hitam Rp 999.000",
                        ),
                    )
                }
            }
        }

        val orchestrator = AgentOrchestrator(
            screenObserver = observer,
            actionExecutor = executor,
            planner = planner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = fakeSettingsProvider(),
            persistence = fakePersistence(),
            scope = scope,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        try {
            val job = orchestrator.startTask("Bandingkan TWS ANC terbaik", AgentRunMode.RESEARCH_COMPARE)
            withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.WAITING_CONFIRMATION }
            }

            // Pengguna melakukan voice barge-in saat RESEARCH_COMPARE berada di Safety Gate!
            val correction = orchestrator.interruptMidFlight("Tunggu, pilih yang warna hitam saja")
            assertNotNull(correction)

            job.join()

            assertEquals(
                "Voice interrupt during RESEARCH_COMPARE Safety Gate must replan cleanly, NOT kill mission",
                AgentState.COMPLETED,
                orchestrator.uiState.value.status,
            )
            assertFalse("Sensitive CLICK #1 must NOT execute", executedActions.any { it.targetNodeId == 1 })
            assertTrue("Re-planned CLICK #2 must execute", executedActions.any { it.targetNodeId == 2 })
            assertTrue(
                capturedContexts.any {
                    it?.contains(MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER) == true
                },
            )
        } finally {
            scope.cancel()
        }
    }

    private fun fakeSettingsProvider() = object : AgentSettingsProvider {
        override suspend fun ensureInitialized() = Unit
        override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L)
        override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
    }

    private fun fakePersistence() = object : AgentPersistence {
        override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = 1L
        override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
        override suspend fun insertActionStep(step: ActionStepEntity): Long = 1L
    }
}
