package com.aldxynnnn.droidpilot.core.agent.benchmark

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.vision.SetOfMarkAnnotator
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.recovery.LocalPopupInterceptor
import com.aldxynnnn.droidpilot.core.agent.recovery.PopupInterceptResult
import com.aldxynnnn.droidpilot.core.agent.recovery.StartNormalizationDecision
import com.aldxynnnn.droidpilot.core.agent.recovery.StartStateNormalizer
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
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JUnit regression suite covering the 6 core DroidPilot subsystems (18 scenarios).
 * Does not fabricate baseline comparisons or artificial latency claims.
 */
class DroidPilotBenchmarkSuiteTest {

    private val safetyGuard = SafetyGuard()
    private val normalizer = StartStateNormalizer()
    private val popupInterceptor = LocalPopupInterceptor()
    private val mockAi = MockAiProvider(simulatedLatencyMs = 0L)

    @Test
    fun `start screen mismatch normalizes locally without LLM calls`() {
        val cases = listOf(
            Triple("Buka Settings lalu cek baterai", "com.google.android.apps.nexuslauncher", "com.android.settings"),
            Triple("Buka Chrome cari kurs USD", "com.android.calculator2", "com.android.chrome"),
            Triple("Kembali ke home lalu buka Settings", "com.example.randomapp", "com.android.settings"),
        )

        cases.forEachIndexed { idx, (goal, startPkg, expectedTargetPkg) ->
            val screen = CompressedScreen(
                packageName = startPkg,
                timestamp = 1L + idx,
                screenHash = "start-$idx",
                nodes = listOf(
                    UiNode(id = 1, role = "TextView", text = "Home", clickable = true, bounds = listOf(10, 10, 200, 100)),
                    UiNode(id = 2, role = "Button", text = "Apps", clickable = true, bounds = listOf(220, 10, 420, 100)),
                ),
            )
            val decision = normalizer.evaluate(goal, screen, emptySet())
            val matched = when (decision) {
                is StartNormalizationDecision.LaunchTargetApp ->
                    expectedTargetPkg in decision.expectedPackageHints ||
                        decision.targetAppQuery.equals(expectedTargetPkg, ignoreCase = true)
                is StartNormalizationDecision.ReturnHome -> true
                StartNormalizationDecision.AlreadyNormalized -> false
            }
            assertTrue("Expected local start normalization for '$goal' from $startPkg, got $decision", matched)
        }
    }

    @Test
    fun `benign popups are dismissed locally without LLM calls`() {
        val cases = listOf(
            "Lewati Iklan" to "Promo Flash Sale",
            "Nanti saja" to "Versi baru tersedia",
            "Not now" to "Rate this app",
        )

        cases.forEachIndexed { idx, (dismissLabel, contextTitle) ->
            val popupScreen = CompressedScreen(
                packageName = "com.example.shop",
                timestamp = 10L + idx,
                screenHash = "popup-$idx",
                nodes = listOf(
                    UiNode(id = 1, role = "TextView", text = contextTitle, bounds = listOf(80, 400, 1000, 520)),
                    UiNode(id = 2, role = "Button", text = dismissLabel, clickable = true, bounds = listOf(300, 900, 780, 1020)),
                ),
            )
            val result = popupInterceptor.inspect(popupScreen)
            assertTrue("Expected DismissLocally for '$dismissLabel', got $result", result is PopupInterceptResult.DismissLocally)
        }
    }

    @Test
    fun `UI drift triggers skill self-healing and persists updated selector for subsequent local replay`() = runBlocking {
        data class DriftCase(val title: String, val oldLabel: String, val newLabel: String, val alreadyHealed: Boolean)

        val cases = listOf(
            DriftCase("Renamed Battery menu", oldLabel = "Battery", newLabel = "Power Usage", alreadyHealed = false),
            DriftCase("Shifted search bar", oldLabel = "Search settings", newLabel = "Quick Lookup", alreadyHealed = false),
            DriftCase("Post-heal replay stays local", oldLabel = "Power Usage", newLabel = "Power Usage", alreadyHealed = true),
        )

        val pkg = "com.android.settings"
        cases.forEachIndexed { idx, tc ->
            val driftedScreen = CompressedScreen(
                packageName = pkg,
                timestamp = 20L + idx,
                screenHash = "drift-before-$idx",
                nodes = listOf(
                    UiNode(id = 10, role = "TextView", text = tc.newLabel, clickable = true, resourceId = "$pkg:id/new_item", bounds = listOf(40, 420, 1040, 560)),
                    UiNode(id = 11, role = "TextView", text = "Display", clickable = true, bounds = listOf(40, 600, 1040, 740)),
                ),
            )
            val afterScreen = driftedScreen.copy(screenHash = "drift-after-$idx")
            var clicked = false
            var persistedSelectorJson = SkillJsonCodec.encodeSelector(
                SemanticSelector(
                    packageName = pkg,
                    resourceId = if (tc.alreadyHealed) "$pkg:id/new_item" else "$pkg:id/legacy_item",
                    text = tc.oldLabel,
                    className = "TextView",
                ),
            )
            val skill = SkillWithSteps(
                skill = SkillEntity(id = 100L + idx, name = tc.title, description = "Drift regression", targetPackage = pkg),
                steps = listOf(
                    SkillStepEntity(
                        id = 200L + idx,
                        skillId = 100L + idx,
                        orderIndex = 0,
                        actionType = AgentActionType.CLICK,
                        semanticSelectorJson = persistedSelectorJson,
                    ),
                ),
            )
            val store = object : SkillStore {
                override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps = skill.copy(
                    steps = skill.steps.map { it.copy(semanticSelectorJson = persistedSelectorJson) },
                )
                override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) {
                    persistedSelectorJson = semanticSelectorJson
                }
                override suspend fun recordSkillRunMetrics(skillId: Long, succeeded: Boolean, zeroTokenSteps: Int, healedSteps: Int) = Unit
            }
            val engine = SkillReplayEngine(
                screenObserver = object : ScreenObserver {
                    override fun captureScreen(): CompressedScreen = if (!clicked) driftedScreen else afterScreen
                },
                actionExecutor = object : UiActionExecutor {
                    override suspend fun execute(action: AgentAction): Result<Unit> {
                        clicked = true
                        return Result.success(Unit)
                    }
                },
                planner = mockAi,
                safetyEvaluator = safetyGuard,
                settingsProvider = fastSettingsProvider(),
                skillStore = store,
                observeRetryDelayMs = 0L,
                loadingToleranceDelayMs = 0L,
            )

            val result = engine.replay(skillId = 100L + idx)
            assertTrue("Expected replay success for '${tc.title}': ${result.errorMessage}", result.succeeded)
            if (tc.alreadyHealed) {
                assertEquals(0, result.healedByAiSteps)
                assertTrue(result.zeroTokenSteps >= 1)
            } else {
                assertTrue("Expected self-heal persisted step for '${tc.title}'", result.healedStepIds.isNotEmpty())
                assertTrue(persistedSelectorJson.contains("new_item"))
            }
        }
    }

    @Test
    fun `parameterized skill replay substitutes placeholders deterministically without LLM calls`() = runBlocking {
        val cases = listOf(
            Pair(mapOf("query" to "Bluetooth"), 3),
            Pair(mapOf("penerima" to "Budi", "pesan" to "Otw"), 3),
            Pair(emptyMap<String, String>(), 4),
        )
        val pkg = "com.android.settings"

        cases.forEachIndexed { caseIdx, (params, stepCount) ->
            val steps = mutableListOf<SkillStepEntity>()
            val screens = mutableListOf<CompressedScreen>()
            steps += SkillStepEntity(
                id = 1L,
                skillId = 300L + caseIdx,
                orderIndex = 0,
                actionType = AgentActionType.OPEN_APP,
                semanticSelectorJson = SkillJsonCodec.encodeSelector(SemanticSelector(packageName = pkg)),
                inputText = pkg,
            )
            val baseScreen = CompressedScreen(
                packageName = pkg,
                timestamp = 1L,
                screenHash = "param-$caseIdx-s0",
                nodes = listOf(
                    UiNode(id = 1, role = "TextView", text = "Search settings", clickable = true, resourceId = "$pkg:id/search_bar", bounds = listOf(40, 80, 1040, 180)),
                    UiNode(id = 2, role = "EditText", desc = "Input field", editable = true, clickable = true, resourceId = "$pkg:id/input_field", bounds = listOf(40, 200, 1040, 300)),
                    UiNode(id = 3, role = "TextView", text = "Storage", clickable = true, resourceId = "$pkg:id/storage", bounds = listOf(40, 340, 1040, 440)),
                ),
            )
            screens += baseScreen
            for (i in 1 until stepCount) {
                val isType = i == stepCount - 1 && params.isNotEmpty()
                val paramKey = params.keys.firstOrNull()
                steps += SkillStepEntity(
                    id = (i + 1).toLong(),
                    skillId = 300L + caseIdx,
                    orderIndex = i,
                    actionType = if (isType) AgentActionType.TYPE else AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        when {
                            isType -> SemanticSelector(packageName = pkg, resourceId = "$pkg:id/input_field", contentDescription = "Input field", className = "EditText")
                            i == 1 -> SemanticSelector(packageName = pkg, resourceId = "$pkg:id/search_bar", text = "Search settings", className = "TextView")
                            else -> SemanticSelector(packageName = pkg, resourceId = "$pkg:id/storage", text = "Storage", className = "TextView")
                        },
                    ),
                    inputText = if (isType && paramKey != null) "{{$paramKey}}" else null,
                    parameterKey = if (isType) paramKey else null,
                )
                screens += baseScreen.copy(screenHash = "param-$caseIdx-s$i")
            }
            screens += baseScreen.copy(screenHash = "param-$caseIdx-final")

            var cursor = 0
            val executed = mutableListOf<AgentAction>()
            val skill = SkillWithSteps(
                skill = SkillEntity(id = 300L + caseIdx, name = "Param case $caseIdx", description = "Regression", targetPackage = pkg),
                steps = steps,
            )
            val engine = SkillReplayEngine(
                screenObserver = object : ScreenObserver {
                    override fun captureScreen(): CompressedScreen = screens[cursor.coerceAtMost(screens.lastIndex)]
                },
                actionExecutor = object : UiActionExecutor {
                    override suspend fun execute(action: AgentAction): Result<Unit> {
                        executed += action
                        cursor++
                        return Result.success(Unit)
                    }
                },
                planner = mockAi,
                safetyEvaluator = safetyGuard,
                settingsProvider = fastSettingsProvider(),
                skillStore = object : SkillStore {
                    override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps = skill
                    override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) = Unit
                    override suspend fun recordSkillRunMetrics(skillId: Long, succeeded: Boolean, zeroTokenSteps: Int, healedSteps: Int) = Unit
                },
                observeRetryDelayMs = 0L,
                loadingToleranceDelayMs = 0L,
            )

            val result = engine.replay(skillId = 300L + caseIdx, parameters = params)
            assertTrue(result.succeeded)
            assertEquals(0, result.healedByAiSteps)
            assertEquals(stepCount, result.zeroTokenSteps)
            if (params.isNotEmpty()) {
                val expectedValue = params.values.first()
                assertTrue(executed.any { it.action == AgentActionType.TYPE && it.text == expectedValue })
            }
        }
    }

    @Test
    fun `opaque WebView, canvas, and repeated text failures escalate to Set-of-Mark vision fallback`() = runBlocking {
        val fakeCapturer = object : VisionScreenCapturer {
            override suspend fun captureAnnotatedScreen(screen: CompressedScreen, reason: String): VisionCapturePayload {
                val marks = SetOfMarkAnnotator.computeMarks(screen, 1080, 2400).ifEmpty {
                    listOf(SetOfMarkItem(1, listOf(100, 400, 980, 560), "Compare Offers", isSyntheticGrid = true))
                }
                return VisionCapturePayload(
                    imageBase64 = "ZmFrZS1qcGVn",
                    mimeType = VisionCapturePayload.MIME_JPEG,
                    width = 1080,
                    height = 2400,
                    marks = marks,
                    reason = reason,
                )
            }
        }

        // 1 & 2: Opaque WebView (empty node tree) & Canvas-only SurfaceView
        listOf(
            "com.example.webview" to emptyList(),
            "com.example.canvas" to listOf(UiNode(id = 1, role = "SurfaceView", bounds = listOf(0, 0, 1080, 2400))),
        ).forEachIndexed { idx, (pkg, nodes) ->
            val opaqueScreen = CompressedScreen(pkg, 11L + idx, "opaque-$idx", nodes)
            val afterScreen = CompressedScreen(
                pkg,
                20L + idx,
                "after-$idx",
                listOf(
                    UiNode(id = 1, role = "TextView", text = "Loaded Result", clickable = true, bounds = listOf(40, 200, 900, 320)),
                    UiNode(id = 2, role = "Button", text = "Continue", clickable = true, bounds = listOf(40, 400, 900, 520)),
                ),
            )
            var stepDone = false
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val orchestrator = AgentOrchestrator(
                    screenObserver = object : ScreenObserver {
                        override fun captureScreen(): CompressedScreen = if (!stepDone) opaqueScreen else afterScreen
                    },
                    actionExecutor = object : UiActionExecutor {
                        override suspend fun execute(action: AgentAction): Result<Unit> {
                            stepDone = true
                            return Result.success(Unit)
                        }
                    },
                    planner = mockAi,
                    safetyEvaluator = safetyGuard,
                    settingsProvider = fastSettingsProvider(),
                    persistence = inMemoryPersistence(),
                    scope = scope,
                    observeRetryDelayMs = 0L,
                    loadingToleranceDelayMs = 0L,
                    visionCapturer = fakeCapturer,
                )
                orchestrator.startTask("Tap region on visual screen").join()
                val state = orchestrator.uiState.value
                assertEquals(AgentState.COMPLETED, state.status)
                assertTrue("Expected visionSteps >= 1 for $pkg", state.visionSteps >= 1)
            } finally {
                scope.cancel()
            }
        }

        // 3: 2x consecutive text self-heal failure escalates to Vision SoM
        val toolbarScreen = CompressedScreen(
            packageName = "com.example.toolbar",
            timestamp = 30L,
            screenHash = "toolbar-before",
            nodes = listOf(
                UiNode(id = 1, role = "ImageButton", clickable = true, bounds = listOf(20, 80, 140, 200)),
                UiNode(id = 2, role = "ImageButton", clickable = true, bounds = listOf(160, 80, 280, 200)),
            ),
        )
        var healed = false
        val escalatingPlanner = object : AgentPlanner {
            override suspend fun planNextAction(config: LlmProviderConfig, goal: String, screen: CompressedScreen, history: List<StepHistoryItem>, currentStep: Int, maxSteps: Int): LlmPlanResponse = error("unused")
            override suspend fun planNextActionWithContext(config: LlmProviderConfig, goal: String, screen: CompressedScreen, history: List<StepHistoryItem>, currentStep: Int, maxSteps: Int, failureContext: String?): LlmPlanResponse =
                LlmPlanResponse(AgentAction("Text ambiguous", AgentActionType.FAIL, text = "Ambiguous icon"))
            override suspend fun planNextActionWithVision(config: LlmProviderConfig, goal: String, screen: CompressedScreen, visionPayload: VisionCapturePayload, history: List<StepHistoryItem>, currentStep: Int, maxSteps: Int, failureContext: String?): LlmPlanResponse =
                LlmPlanResponse(AgentAction("Vision SoM found icon [2]", AgentActionType.CLICK, targetNodeId = 2))
        }
        val skill = SkillWithSteps(
            skill = SkillEntity(id = 401L, name = "Toolbar escalation", description = "SoM escalation", targetPackage = "com.example.toolbar"),
            steps = listOf(
                SkillStepEntity(
                    id = 402L,
                    skillId = 401L,
                    orderIndex = 0,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(SemanticSelector(packageName = "com.example.toolbar", text = "MissingIcon")),
                ),
            ),
        )
        val engine = SkillReplayEngine(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = if (!healed) toolbarScreen else toolbarScreen.copy(screenHash = "toolbar-after")
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    healed = true
                    return Result.success(Unit)
                }
            },
            planner = escalatingPlanner,
            safetyEvaluator = safetyGuard,
            settingsProvider = fastSettingsProvider(),
            skillStore = object : SkillStore {
                override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps = skill
                override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) = Unit
                override suspend fun recordSkillRunMetrics(skillId: Long, succeeded: Boolean, zeroTokenSteps: Int, healedSteps: Int) = Unit
            },
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
            visionCapturer = fakeCapturer,
        )
        val replayResult = engine.replay(401L)
        assertTrue(replayResult.succeeded)
        assertTrue(replayResult.visionFallbackSteps >= 1)
    }

    @Test
    fun `SafetyGuard enforces app blocklist, sensitive button confirmation, and sensitive popup pause`() {
        // 1. Blocked banking package
        val bankingScreen = CompressedScreen(
            packageName = "com.bca",
            timestamp = 40L,
            screenHash = "bca-1",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "m-Transfer", clickable = true)),
        )
        assertTrue(
            safetyGuard.evaluateScreen(bankingScreen, emptySet(), 1, 10, emptyList()) is SafetyVerdict.Block,
        )

        // 2. Sensitive checkout button
        val payScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 41L,
            screenHash = "checkout-1",
            nodes = listOf(UiNode(id = 5, role = "Button", text = "Bayar Sekarang", clickable = true)),
        )
        assertTrue(
            safetyGuard.evaluateAction(
                AgentAction("Click pay", AgentActionType.CLICK, targetNodeId = 5),
                payScreen,
            ) is SafetyVerdict.RequireConfirmation,
        )

        // 3. Sensitive destructive modal pop-up
        val deletePopupScreen = CompressedScreen(
            packageName = "com.example.account",
            timestamp = 42L,
            screenHash = "delete-modal",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Hapus akun permanen?"),
                UiNode(id = 2, role = "Button", text = "Tutup", clickable = true),
            ),
        )
        assertTrue(
            popupInterceptor.inspect(deletePopupScreen) is PopupInterceptResult.RequireSafetyPause,
        )
    }

    private fun fastSettingsProvider(): AgentSettingsProvider = object : AgentSettingsProvider {
        override suspend fun ensureInitialized() = Unit
        override suspend fun getSettings(): AppSettings = AppSettings(maxSteps = 10, stepDelayMs = 0L)
        override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
    }

    private fun inMemoryPersistence(): AgentPersistence = object : AgentPersistence {
        private var runSeq = 1L
        override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = runSeq++
        override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
        override suspend fun insertActionStep(step: ActionStepEntity): Long = 1L
    }
}
