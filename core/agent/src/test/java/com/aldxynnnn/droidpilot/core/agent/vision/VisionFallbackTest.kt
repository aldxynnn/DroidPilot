package com.aldxynnnn.droidpilot.core.agent.vision

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmClient
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.skills.SkillStore
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionFallbackTest {

    private val policy = VisionFallbackPolicy()

    private val opaqueWebViewScreen = CompressedScreen(
        packageName = "com.example.webview",
        timestamp = 1_733_000_000_000L,
        screenHash = "opaque-webview-1",
        nodes = listOf(
            UiNode(id = 1, role = "WebView", clickable = false, bounds = listOf(0, 0, 1080, 2400)),
        ),
    )

    private val richNativeScreen = CompressedScreen(
        packageName = "com.example.shop",
        timestamp = 1_733_000_001_000L,
        screenHash = "rich-native-1",
        nodes = listOf(
            UiNode(id = 1, role = "Button", text = "Explore", clickable = true, bounds = listOf(40, 200, 500, 320)),
            UiNode(id = 2, role = "Button", text = "Deals", clickable = true, bounds = listOf(540, 200, 1020, 320)),
            UiNode(id = 3, role = "TextView", text = "Cart", clickable = true, bounds = listOf(40, 400, 500, 520)),
        ),
    )

    private val sampleVisionPayload = VisionCapturePayload(
        imageBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a6vAAAAAASUVORK5CYII=",
        mimeType = VisionCapturePayload.MIME_JPEG,
        width = 1080,
        height = 2400,
        marks = listOf(
            SetOfMarkItem(markId = 1, bounds = listOf(60, 300, 460, 440), label = "Promo Banner", isSyntheticGrid = true),
            SetOfMarkItem(markId = 2, bounds = listOf(520, 300, 1020, 440), label = "Compare Deals", isSyntheticGrid = true),
        ),
        reason = "Sparse WebView tree",
    )

    @Test
    fun `VisionFallbackPolicy triggers on opaque WebView or 2 consecutive text failures and resolves mark coordinates`() {
        val sparseDecision = policy.evaluate(opaqueWebViewScreen, consecutiveTextFailures = 0)
        assertTrue(sparseDecision.shouldTrigger)

        val richHealthyDecision = policy.evaluate(richNativeScreen, consecutiveTextFailures = 1)
        assertFalse(richHealthyDecision.shouldTrigger)

        val richRepeatedFailDecision = policy.evaluate(richNativeScreen, consecutiveTextFailures = 2)
        assertTrue(richRepeatedFailDecision.shouldTrigger)

        val resolved = policy.resolveActionFromMarks(
            action = AgentAction(thought = "Tap [2]", action = AgentActionType.CLICK, targetNodeId = 2),
            screen = opaqueWebViewScreen,
            visionPayload = sampleVisionPayload,
        )
        assertEquals(770, resolved.tapX)
        assertEquals(370, resolved.tapY)
    }

    @Test
    fun `LlmClient sends multimodal inline_data for Gemini and image_url array for OpenAI without breaking text calls`() = runBlocking {
        val capturedBodies = mutableListOf<String>()

        val okHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val buf = Buffer()
                    req.body?.writeTo(buf)
                    capturedBodies += buf.readUtf8()

                    val bodyStr = if (req.url.host.contains("googleapis.com")) {
                        """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  {"text": "{\"thought\":\"Tap marker 2\",\"action\":\"CLICK\",\"targetNodeId\":2,\"text\":null,\"requiresConfirmation\":false}"}
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    } else {
                        """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "{\"thought\":\"Tap marker 2\",\"action\":\"CLICK\",\"targetNodeId\":2,\"text\":null,\"requiresConfirmation\":false}"
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(bodyStr.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                },
            )
            .build()

        val client = LlmClient(okHttp)

        // 1. Gemini multimodal vision call
        val geminiRes = client.planNextActionWithVision(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_GEMINI,
                apiKey = "test-gemini-key",
                modelName = "gemini-2.5-flash",
            ),
            goal = "Klik Compare Deals",
            screen = opaqueWebViewScreen,
            visionPayload = sampleVisionPayload,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 10,
        )
        assertEquals(AgentActionType.CLICK, geminiRes.action.action)
        assertEquals(2, geminiRes.action.targetNodeId)
        assertTrue(capturedBodies[0].contains("\"inline_data\""))
        assertTrue(capturedBodies[0].contains("\"mime_type\":\"image/jpeg\""))
        assertTrue(capturedBodies[0].contains(sampleVisionPayload.imageBase64))

        // 2. OpenAI-compatible multimodal vision call
        val openAiRes = client.planNextActionWithVision(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "test-openai-key",
                baseUrl = "https://api.openai.com/v1",
                modelName = "gpt-4o-mini",
            ),
            goal = "Klik Compare Deals",
            screen = opaqueWebViewScreen,
            visionPayload = sampleVisionPayload,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 10,
        )
        assertEquals(AgentActionType.CLICK, openAiRes.action.action)
        assertTrue(capturedBodies[1].contains("\"type\":\"image_url\""))
        assertTrue(capturedBodies[1].contains("data:image/jpeg;base64,${sampleVisionPayload.imageBase64}"))

        // 3. Regular text call remains pure text (no image_url / inline_data)
        client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "test-openai-key",
                baseUrl = "https://api.openai.com/v1",
                modelName = "gpt-4o-mini",
            ),
            goal = "Klik Explore",
            screen = richNativeScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 10,
        )
        assertFalse(capturedBodies[2].contains("image_url"))
    }

    @Test
    fun `AgentOrchestrator enters VISION_FALLBACK on opaque WebView using MockAiProvider and taps marker coordinates`() = runBlocking {
        val executedActions = mutableListOf<AgentAction>()
        val resultLoadedScreen = CompressedScreen(
            packageName = "com.example.webview",
            timestamp = 1_733_000_002_000L,
            screenHash = "after-vision-tap",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Top Offer: Rp 845.000", bounds = listOf(40, 200, 980, 320)),
                UiNode(id = 2, role = "Button", text = "Back", clickable = true, bounds = listOf(40, 400, 320, 500)),
                UiNode(id = 3, role = "Button", text = "Share", clickable = true, bounds = listOf(360, 400, 640, 500)),
            ),
        )
        val screens = ArrayDeque(
            listOf(
                opaqueWebViewScreen,
                resultLoadedScreen,
            ),
        )
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen {
                return if (screens.size > 1) screens.removeFirst() else screens.first()
            }
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                return Result.success(Unit)
            }
        }
        var visionCaptureCalls = 0
        val fakeCapturer = object : VisionScreenCapturer {
            override suspend fun captureAnnotatedScreen(
                screen: CompressedScreen,
                reason: String,
            ): VisionCapturePayload {
                visionCaptureCalls++
                return sampleVisionPayload.copy(reason = reason)
            }
        }
        val persistence = object : AgentPersistence {
            val steps = mutableListOf<ActionStepEntity>()
            override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = 1L
            override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
            override suspend fun insertActionStep(step: ActionStepEntity): Long {
                steps += step
                return steps.size.toLong()
            }
        }
        val settingsProvider = object : AgentSettingsProvider {
            override suspend fun ensureInitialized() = Unit
            override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L, maxSteps = 5)
            override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val orchestrator = AgentOrchestrator(
                screenObserver = observer,
                actionExecutor = executor,
                planner = MockAiProvider(simulatedLatencyMs = 0L),
                safetyEvaluator = SafetyGuard(),
                settingsProvider = settingsProvider,
                persistence = persistence,
                scope = scope,
                observeRetryDelayMs = 0L,
                loadingToleranceDelayMs = 0L,
                visionCapturer = fakeCapturer,
            )

            orchestrator.startTask("Compare Deals on WebView").join()

            assertEquals(1, visionCaptureCalls)
            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
            assertEquals(1, orchestrator.uiState.value.visionSteps)
            assertTrue(executedActions.isNotEmpty())
            val firstTap = executedActions.first()
            assertEquals(AgentActionType.CLICK, firstTap.action)
            assertNotNull(firstTap.tapX)
            assertNotNull(firstTap.tapY)
            assertTrue(persistence.steps.any { it.safetyStatus == "VISION_FALLBACK" })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `SkillReplayEngine escalates to VISION_FALLBACK after 2 consecutive text self-healing failures`() = runBlocking {
        val observedPhases = mutableListOf<AgentPhase>()
        val executedActions = mutableListOf<AgentAction>()
        var textSelfHealAttempts = 0
        var visionHealAttempts = 0

        val driftedScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_733_000_010_000L,
            screenHash = "drifted-1",
            nodes = listOf(
                UiNode(id = 1, role = "Button", text = "Profile", clickable = true, bounds = listOf(40, 120, 300, 220)),
                UiNode(id = 2, role = "Button", text = "Settings", clickable = true, bounds = listOf(340, 120, 620, 220)),
            ),
        )
        val afterHealScreen = driftedScreen.copy(screenHash = "after-vision-heal")

        var captured = false
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = if (!captured) driftedScreen else afterHealScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                captured = true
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
            ): LlmPlanResponse = error("unused")

            override suspend fun planNextActionWithContext(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse {
                textSelfHealAttempts++
                // Fail text self-healing twice consecutively to force VISION_FALLBACK escalation
                return LlmPlanResponse(
                    action = AgentAction(
                        thought = "Text selector unclear (attempt #$textSelfHealAttempts)",
                        action = AgentActionType.FAIL,
                        text = "Unable to match via text alone",
                    ),
                )
            }

            override suspend fun planNextActionWithVision(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                visionPayload: VisionCapturePayload,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse {
                visionHealAttempts++
                return LlmPlanResponse(
                    action = AgentAction(
                        thought = "Vision SoM spotted target at marker [2]",
                        action = AgentActionType.CLICK,
                        targetNodeId = 2,
                    ),
                )
            }
        }

        val fakeCapturer = object : VisionScreenCapturer {
            override suspend fun captureAnnotatedScreen(
                screen: CompressedScreen,
                reason: String,
            ): VisionCapturePayload = sampleVisionPayload.copy(reason = reason)
        }

        val skill = SkillWithSteps(
            skill = SkillEntity(id = 7L, name = "Open Deals", description = "Test vision heal", targetPackage = "com.example.shop"),
            steps = listOf(
                SkillStepEntity(
                    id = 71L,
                    skillId = 7L,
                    orderIndex = 0,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.example.shop", text = "NonExistentButton"),
                    ),
                ),
            ),
        )
        val store = object : SkillStore {
            override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps = skill
            override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) = Unit
            override suspend fun recordSkillRunMetrics(skillId: Long, succeeded: Boolean, zeroTokenSteps: Int, healedSteps: Int) = Unit
        }
        val settingsProvider = object : AgentSettingsProvider {
            override suspend fun ensureInitialized() = Unit
            override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L)
            override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
        }

        val engine = SkillReplayEngine(
            screenObserver = observer,
            actionExecutor = executor,
            planner = planner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = settingsProvider,
            skillStore = store,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
            visionCapturer = fakeCapturer,
        )

        val result = engine.replay(
            skillId = 7L,
            onUiStateUpdate = { updater ->
                val updated = updater(com.aldxynnnn.droidpilot.core.agent.AgentRunUiState())
                observedPhases += updated.phase
            },
        )

        assertTrue(result.succeeded)
        assertEquals(2, textSelfHealAttempts)
        assertEquals(1, visionHealAttempts)
        assertEquals(1, result.visionFallbackSteps)
        assertTrue(observedPhases.contains(AgentPhase.VISION_FALLBACK))
        assertEquals(770, executedActions.first().tapX)
        assertEquals(370, executedActions.first().tapY)
        assertNull("Synthetic Vision mark must clear targetNodeId to prevent Accessibility ID collision", executedActions.first().targetNodeId)
        assertTrue(executedActions.first().isSyntheticMark)
    }

    @Test
    fun `resolveActionFromMarks clears targetNodeId for synthetic grid marks colliding with real Accessibility node ID 1`() {
        val screenWithNode1 = CompressedScreen(
            packageName = "com.example.webview",
            timestamp = 1_733_000_020_000L,
            screenHash = "collide-1",
            nodes = listOf(
                UiNode(id = 1, role = "WebView", text = "Root", clickable = false, bounds = listOf(0, 0, 1080, 2400)),
            ),
        )
        val resolved = policy.resolveActionFromMarks(
            action = AgentAction(thought = "Tap marker [1]", action = AgentActionType.CLICK, targetNodeId = 1),
            screen = screenWithNode1,
            visionPayload = sampleVisionPayload,
        )

        assertNull("Synthetic grid mark must NOT keep targetNodeId=1 which collides with WebView node #1", resolved.targetNodeId)
        assertTrue(resolved.isSyntheticMark)
        assertEquals(1, resolved.targetMarkId)
        assertEquals("Promo Banner", resolved.targetMarkLabel)
        assertEquals(260, resolved.tapX)
        assertEquals(370, resolved.tapY)
    }

    @Test
    fun `AgentOrchestrator enforces SafetyGuard Keyword Gate on synthetic Vision mark with sensitive label`() = runBlocking {
        val executedActions = mutableListOf<AgentAction>()
        val sensitiveVisionPayload = VisionCapturePayload(
            imageBase64 = sampleVisionPayload.imageBase64,
            mimeType = VisionCapturePayload.MIME_JPEG,
            width = 1080,
            height = 2400,
            marks = listOf(
                SetOfMarkItem(
                    markId = 1,
                    bounds = listOf(520, 1800, 1020, 1960),
                    label = "Bayar Sekarang",
                    sourceNodeId = null,
                    isSyntheticGrid = true,
                ),
            ),
            reason = "Sparse WebView checkout",
        )
        val afterPaymentScreen = CompressedScreen(
            packageName = "com.example.webview",
            timestamp = 1_733_000_021_000L,
            screenHash = "after-payment",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Pesanan Diproses", bounds = listOf(40, 200, 900, 320)),
                UiNode(id = 2, role = "Button", text = "Tutup", clickable = true, bounds = listOf(40, 400, 300, 500)),
                UiNode(id = 3, role = "Button", text = "Detail", clickable = true, bounds = listOf(340, 400, 620, 500)),
            ),
        )
        var paid = false
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = if (paid) afterPaymentScreen else opaqueWebViewScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                paid = true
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
            ): LlmPlanResponse = LlmPlanResponse(
                AgentAction("Selesai", AgentActionType.DONE, text = "Checkout selesai"),
            )

            override suspend fun planNextActionWithVision(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                visionPayload: VisionCapturePayload,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
                failureContext: String?,
            ): LlmPlanResponse = LlmPlanResponse(
                AgentAction(
                    thought = "Tap marker [1] on WebView",
                    action = AgentActionType.CLICK,
                    targetNodeId = 1,
                    requiresConfirmation = false,
                ),
            )
        }
        val capturer = object : VisionScreenCapturer {
            override suspend fun captureAnnotatedScreen(
                screen: CompressedScreen,
                reason: String,
            ): VisionCapturePayload = sensitiveVisionPayload
        }
        val persistence = object : AgentPersistence {
            override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = 1L
            override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
            override suspend fun insertActionStep(step: ActionStepEntity): Long = 1L
        }
        val settingsProvider = object : AgentSettingsProvider {
            override suspend fun ensureInitialized() = Unit
            override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L, maxSteps = 5)
            override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val orchestrator = AgentOrchestrator(
                screenObserver = observer,
                actionExecutor = executor,
                planner = planner,
                safetyEvaluator = SafetyGuard(),
                settingsProvider = settingsProvider,
                persistence = persistence,
                scope = scope,
                observeRetryDelayMs = 0L,
                loadingToleranceDelayMs = 0L,
                visionCapturer = capturer,
            )

            val job = orchestrator.startTask("Selesaikan pembayaran WebView")
            val waiting = withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.WAITING_CONFIRMATION }
            }
            assertEquals("bayar", waiting.pendingConfirmation?.matchedKeyword)
            assertTrue(executedActions.isEmpty())

            orchestrator.denyPendingAction()
            job.join()

            assertEquals(AgentState.CANCELLED, orchestrator.uiState.value.status)
            assertTrue("Denied sensitive Vision click must NOT execute", executedActions.isEmpty())
        } finally {
            scope.cancel()
        }
    }
}
