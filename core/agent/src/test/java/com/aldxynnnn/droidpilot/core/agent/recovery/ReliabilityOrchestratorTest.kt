package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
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
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pengujian end-to-end Reliability Engine v1.0 di dalam [AgentOrchestrator]:
 * 1. Start-State Normalizer zero-token ketika package aktif berbeda.
 * 2. Local Pop-up Interceptor zero-token & Safety Gate untuk dialog sensitif.
 * 3. Action Verification Diff + Selective Failure Recovery (re-plan dengan failureContext).
 * 4. Co-Pilot Guide Mode dengan AR Guidance Highlight & MockAiProvider.
 */
class ReliabilityOrchestratorTest {

    private class MemoryPersistence : AgentPersistence {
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

    private class MemorySettings(
        private var settings: AppSettings = AppSettings(maxSteps = 10, stepDelayMs = 0L),
    ) : AgentSettingsProvider {
        override suspend fun ensureInitialized() = Unit
        override suspend fun getSettings(): AppSettings = settings
        override suspend fun updateRemainingDailyQuota(remaining: Int?) {
            settings = settings.copy(remainingDailyQuota = remaining)
        }
    }

    @Test
    fun `orchestrator normalizes wrong start package and dismisses ad popup with zero LLM calls before planning`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var observeCount = 0
            val observer = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen {
                    return when (observeCount++) {
                        0 -> CompressedScreen(
                            packageName = "com.android.launcher3",
                            timestamp = 1_000L,
                            screenHash = "launcher_hash",
                            nodes = listOf(UiNode(1, "TextView", "Home")),
                        )
                        1 -> CompressedScreen(
                            packageName = "com.android.settings",
                            timestamp = 2_000L,
                            screenHash = "popup_hash",
                            nodes = listOf(
                                UiNode(1, "TextView", "Tips Pembaruan Sistem"),
                                UiNode(2, "Button", "Nanti", clickable = true),
                            ),
                        )
                        else -> CompressedScreen(
                            packageName = "com.android.settings",
                            timestamp = 3_000L,
                            screenHash = "settings_clean_hash",
                            nodes = listOf(UiNode(1, "TextView", "Battery 88%")),
                        )
                    }
                }
            }

            val executed = mutableListOf<AgentAction>()
            val executor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    executed += action
                    return Result.success(Unit)
                }
            }

            var llmCalls = 0
            val planner = object : AgentPlanner {
                override suspend fun planNextAction(
                    config: LlmProviderConfig,
                    goal: String,
                    screen: CompressedScreen,
                    history: List<StepHistoryItem>,
                    currentStep: Int,
                    maxSteps: Int,
                ): LlmPlanResponse {
                    llmCalls++
                    return LlmPlanResponse(
                        action = AgentAction(
                            thought = "Baterai terbaca",
                            action = AgentActionType.DONE,
                            text = "Baterai 88%",
                        ),
                    )
                }
            }

            val persistence = MemoryPersistence()
            val orchestrator = AgentOrchestrator(
                screenObserver = observer,
                actionExecutor = executor,
                planner = planner,
                safetyEvaluator = SafetyGuard(),
                settingsProvider = MemorySettings(),
                persistence = persistence,
                scope = scope,
                observeRetryDelayMs = 0L,
            )

            orchestrator.startTask("Buka Settings dan cek baterai").join()

            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
            assertEquals("Baterai 88%", orchestrator.uiState.value.finalSummary)
            // Hanya 1 kali panggil LLM! Langkah 1 (OPEN_APP Settings) dan Langkah 2 (Tutup popup 'Nanti') 0-token.
            assertEquals(1, llmCalls)
            assertEquals(2, executed.size)
            assertEquals(AgentActionType.OPEN_APP, executed[0].action)
            assertEquals("Settings", executed[0].text)
            assertEquals(AgentActionType.CLICK, executed[1].action)
            assertEquals(2, executed[1].targetNodeId)
            assertEquals("FAST_LOCAL_NORMALIZER", persistence.steps[0].safetyStatus)
            assertEquals("FAST_LOCAL_POPUP", persistence.steps[1].safetyStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `orchestrator injects specific failureContext into LLM replan when CLICK does not change screen`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val unchangedScreen = CompressedScreen(
                packageName = "com.example.shop",
                timestamp = 1_000L,
                screenHash = "same_hash_1",
                nodes = listOf(
                    UiNode(1, "Button", "Tombol Macet", clickable = true),
                    UiNode(2, "Button", "Alternatif", clickable = true),
                ),
            )
            val changedScreen = CompressedScreen(
                packageName = "com.example.shop",
                timestamp = 2_000L,
                screenHash = "changed_hash_2",
                nodes = listOf(UiNode(1, "TextView", "Berhasil Terbuka")),
            )

            val executed = mutableListOf<AgentAction>()
            var altClicked = false
            val observer = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen =
                    if (altClicked) changedScreen else unchangedScreen
            }
            val executor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    executed += action
                    if (action.targetNodeId == 2) {
                        altClicked = true
                    }
                    return Result.success(Unit)
                }
            }

            val receivedFailureContexts = mutableListOf<String?>()
            val planner = object : AgentPlanner {
                var calls = 0
                override suspend fun planNextAction(
                    config: LlmProviderConfig,
                    goal: String,
                    screen: CompressedScreen,
                    history: List<StepHistoryItem>,
                    currentStep: Int,
                    maxSteps: Int,
                ): LlmPlanResponse = error("Expected planNextActionWithContext")

                override suspend fun planNextActionWithContext(
                    config: LlmProviderConfig,
                    goal: String,
                    screen: CompressedScreen,
                    history: List<StepHistoryItem>,
                    currentStep: Int,
                    maxSteps: Int,
                    failureContext: String?,
                ): LlmPlanResponse {
                    receivedFailureContexts += failureContext
                    return when (++calls) {
                        1 -> LlmPlanResponse(
                            AgentAction("Klik tombol 1", AgentActionType.CLICK, targetNodeId = 1),
                        )
                        2 -> LlmPlanResponse(
                            AgentAction("Re-plan klik alternatif 2", AgentActionType.CLICK, targetNodeId = 2),
                        )
                        else -> LlmPlanResponse(
                            AgentAction("Selesai", AgentActionType.DONE, text = "Berhasil lewat alternatif"),
                        )
                    }
                }
            }

            val orchestrator = AgentOrchestrator(
                screenObserver = observer,
                actionExecutor = executor,
                planner = planner,
                safetyEvaluator = SafetyGuard(),
                settingsProvider = MemorySettings(),
                persistence = MemoryPersistence(),
                scope = scope,
                observeRetryDelayMs = 0L,
            )

            orchestrator.startTask("Buka halaman detail").join()

            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
            assertEquals(3, receivedFailureContexts.size)
            assertEquals(null, receivedFailureContexts[0])
            assertTrue(receivedFailureContexts[1]?.contains("PREVIOUS ACTION HAD NO EFFECT") == true)
            assertTrue(receivedFailureContexts[1]?.contains("node #1") == true)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `copilot guide mode highlights target bounds using MockAiProvider without executing clicks`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val observer = object : ScreenObserver {
                override fun captureScreen() = CompressedScreen(
                    packageName = "com.android.settings",
                    timestamp = 1_000L,
                    screenHash = "settings_home",
                    nodes = listOf(
                        UiNode(
                            id = 7,
                            role = "TextView",
                            text = "Battery",
                            clickable = true,
                            bounds = listOf(40, 500, 1040, 620),
                        ),
                    ),
                )
            }
            val executed = mutableListOf<AgentAction>()
            val executor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    executed += action
                    return Result.success(Unit)
                }
            }

            val orchestrator = AgentOrchestrator(
                screenObserver = observer,
                actionExecutor = executor,
                planner = MockAiProvider(simulatedLatencyMs = 0L),
                safetyEvaluator = SafetyGuard(),
                settingsProvider = MemorySettings(),
                persistence = MemoryPersistence(),
                scope = scope,
                observeRetryDelayMs = 0L,
            )

            val job = orchestrator.startTask("Di mana menu Battery?", AgentRunMode.COPILOT_GUIDE)

            val guidingState = withTimeout(5_000L) {
                orchestrator.uiState.first { it.status == AgentState.GUIDING }
            }
            assertEquals(AgentPhase.GUIDING, guidingState.phase)
            assertNotNull(guidingState.activeGuidance)
            assertEquals(7, guidingState.activeGuidance?.targetNodeId)
            assertEquals(listOf(40, 500, 1040, 620), guidingState.activeGuidance?.bounds)
            assertTrue(guidingState.activeGuidance?.hasValidBounds == true)
            assertEquals(0, executed.size) // Co-Pilot Guide tidak pernah klik otomatis!

            orchestrator.finishCopilotGuide()
            job.join()
            assertEquals(AgentState.COMPLETED, orchestrator.uiState.value.status)
        } finally {
            scope.cancel()
        }
    }
}
