package com.aldxynnnn.droidpilot.core.agent.skills

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.planner.RoutingAgentPlanner
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillReplayEngineTest {

    private class FakeSettingsProvider(
        private var settings: AppSettings = AppSettings(stepDelayMs = 0L),
    ) : AgentSettingsProvider {
        override suspend fun ensureInitialized() = Unit
        override suspend fun getSettings(): AppSettings = settings
        override suspend fun updateRemainingDailyQuota(remaining: Int?) {
            settings = settings.copy(remainingDailyQuota = remaining)
        }
    }

    private class InMemorySkillStore(
        initialSkills: List<SkillWithSteps>,
    ) : SkillStore {
        private val skills = initialSkills.associate { it.skill.id to it.skill }.toMutableMap()
        private val stepsBySkill = initialSkills.associate { it.skill.id to it.steps.toMutableList() }.toMutableMap()

        override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps? {
            val skill = skills[skillId] ?: return null
            val steps = stepsBySkill[skillId]?.toList().orEmpty()
            return SkillWithSteps(skill = skill, steps = steps)
        }

        override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) {
            stepsBySkill.values.forEach { list ->
                val idx = list.indexOfFirst { it.id == stepId }
                if (idx >= 0) {
                    list[idx] = list[idx].copy(semanticSelectorJson = semanticSelectorJson)
                }
            }
        }

        override suspend fun recordSkillRunMetrics(
            skillId: Long,
            succeeded: Boolean,
            zeroTokenSteps: Int,
            healedSteps: Int,
        ) {
            val current = skills[skillId] ?: return
            skills[skillId] = current.copy(
                runCount = current.runCount + 1,
                successCount = current.successCount + if (succeeded) 1 else 0,
                totalZeroTokenSteps = current.totalZeroTokenSteps + zeroTokenSteps,
                totalHealedSteps = current.totalHealedSteps + healedSteps,
            )
        }

        fun currentSkill(skillId: Long): SkillEntity = skills.getValue(skillId)
        fun currentSteps(skillId: Long): List<SkillStepEntity> = stepsBySkill.getValue(skillId).toList()
    }

    private class CountingPlanner(
        private val delegate: AgentPlanner,
    ) : AgentPlanner {
        var callCount = 0

        override suspend fun planNextAction(
            config: LlmProviderConfig,
            goal: String,
            screen: CompressedScreen,
            history: List<StepHistoryItem>,
            currentStep: Int,
            maxSteps: Int,
        ): LlmPlanResponse {
            callCount++
            return delegate.planNextAction(config, goal, screen, history, currentStep, maxSteps)
        }

        override suspend fun planNextActionWithContext(
            config: LlmProviderConfig,
            goal: String,
            screen: CompressedScreen,
            history: List<StepHistoryItem>,
            currentStep: Int,
            maxSteps: Int,
            failureContext: String?,
        ): LlmPlanResponse {
            callCount++
            return delegate.planNextActionWithContext(
                config, goal, screen, history, currentStep, maxSteps, failureContext,
            )
        }
    }

    @Test
    fun `fast path replays parameterized skill at 0 AI tokens and substitutes variables`() = runBlocking {
        val skillId = 1L
        val store = InMemorySkillStore(
            listOf(
                SkillWithSteps(
                    skill = SkillEntity(
                        id = skillId,
                        name = "Cari di Settings ({{query}})",
                        description = "Test fast replay",
                        targetPackage = "com.android.settings",
                    ),
                    steps = listOf(
                        SkillStepEntity(
                            id = 11L,
                            skillId = skillId,
                            orderIndex = 0,
                            actionType = AgentActionType.OPEN_APP,
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(packageName = "com.android.settings"),
                            ),
                            inputText = "com.android.settings",
                        ),
                        SkillStepEntity(
                            id = 12L,
                            skillId = skillId,
                            orderIndex = 1,
                            actionType = AgentActionType.CLICK,
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(
                                    packageName = "com.android.settings",
                                    resourceId = "com.android.settings:id/search_action_bar",
                                    text = "Search settings",
                                    className = "TextView",
                                ),
                            ),
                        ),
                        SkillStepEntity(
                            id = 13L,
                            skillId = skillId,
                            orderIndex = 2,
                            actionType = AgentActionType.TYPE,
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(
                                    packageName = "com.android.settings",
                                    resourceId = "android:id/search_src_text",
                                    contentDescription = "Search query",
                                    className = "EditText",
                                ),
                            ),
                            inputText = "{{query}}",
                            parameterKey = "query",
                        ),
                    ),
                ),
            ),
        )

        val homeScreen = CompressedScreen(
            packageName = "com.google.android.apps.nexuslauncher",
            timestamp = 1L,
            screenHash = "h0",
            nodes = emptyList(),
        )
        val settingsHome = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 2L,
            screenHash = "h1",
            nodes = listOf(
                UiNode(
                    id = 5,
                    role = "TextView",
                    text = "Search settings",
                    resourceId = "com.android.settings:id/search_action_bar",
                    clickable = true,
                    bounds = listOf(50, 120, 1020, 260),
                ),
            ),
        )
        val searchOpen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 3L,
            screenHash = "h2",
            nodes = listOf(
                UiNode(
                    id = 8,
                    role = "EditText",
                    desc = "Search query",
                    resourceId = "android:id/search_src_text",
                    clickable = true,
                    editable = true,
                    bounds = listOf(100, 120, 960, 260),
                ),
            ),
        )
        val searchTyped = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 4L,
            screenHash = "h3",
            nodes = listOf(
                UiNode(
                    id = 8,
                    role = "EditText",
                    text = "Bluetooth",
                    desc = "Search query",
                    resourceId = "android:id/search_src_text",
                    clickable = true,
                    editable = true,
                    bounds = listOf(100, 120, 960, 260),
                ),
            ),
        )

        var currentScreen = homeScreen
        val executedActions = mutableListOf<AgentAction>()
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = currentScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                currentScreen = when (action.action) {
                    AgentActionType.OPEN_APP -> settingsHome
                    AgentActionType.CLICK -> searchOpen
                    AgentActionType.TYPE -> searchTyped
                    else -> currentScreen
                }
                return Result.success(Unit)
            }
        }

        val planner = CountingPlanner(MockAiProvider(simulatedLatencyMs = 0L))
        val engine = SkillReplayEngine(
            screenObserver = observer,
            actionExecutor = executor,
            planner = planner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = FakeSettingsProvider(),
            skillStore = store,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        val result = engine.replay(skillId = skillId, parameters = mapOf("query" to "Bluetooth"))

        assertTrue(result.succeeded)
        assertEquals(0, planner.callCount)
        assertEquals(3, result.zeroTokenSteps)
        assertEquals(0, result.healedByAiSteps)
        assertEquals(3, executedActions.size)
        assertEquals(AgentActionType.TYPE, executedActions.last().action)
        assertEquals("Bluetooth", executedActions.last().text)

        val updatedSkill = store.currentSkill(skillId)
        assertEquals(1, updatedSkill.runCount)
        assertEquals(1, updatedSkill.successCount)
        assertEquals(3, updatedSkill.totalZeroTokenSteps)
        assertEquals(0, updatedSkill.totalHealedSteps)
    }

    @Test
    fun `persistent self-healing updates selector in Room store so next run returns to 0 tokens`() = runBlocking {
        val skillId = 2L
        val stepId = 21L
        val store = InMemorySkillStore(
            listOf(
                SkillWithSteps(
                    skill = SkillEntity(
                        id = skillId,
                        name = "Buka Menu Daya",
                        description = "Uji self-healing permanen",
                        targetPackage = "com.android.settings",
                    ),
                    steps = listOf(
                        SkillStepEntity(
                            id = stepId,
                            skillId = skillId,
                            orderIndex = 0,
                            actionType = AgentActionType.CLICK,
                            // Selector lama yang sudah berubah di update OS baru
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(
                                    packageName = "com.android.settings",
                                    resourceId = "com.android.settings:id/legacy_battery_row",
                                    text = "Legacy Power",
                                    className = "TextView",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val updatedUiScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 10L,
            screenHash = "ui-v2",
            nodes = listOf(
                UiNode(
                    id = 7,
                    role = "TextView",
                    text = "Daya & Pengisian",
                    resourceId = "com.android.settings:id/power_charging_tile",
                    clickable = true,
                    bounds = listOf(54, 600, 1026, 760),
                ),
            ),
        )
        val afterClickScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 11L,
            screenHash = "ui-v2-detail",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "92% tersisa", bounds = listOf(54, 200, 600, 300)),
            ),
        )

        var currentScreen = updatedUiScreen
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = currentScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                if (action.action == AgentActionType.CLICK && action.targetNodeId == 7) {
                    currentScreen = afterClickScreen
                }
                return Result.success(Unit)
            }
        }

        val countingMock = CountingPlanner(MockAiProvider(simulatedLatencyMs = 0L))
        val routingPlanner = RoutingAgentPlanner(
            realPlanner = countingMock,
            mockPlanner = countingMock,
            isDebugBuild = true,
            isMockEnabled = { true },
        )

        val engine = SkillReplayEngine(
            screenObserver = observer,
            actionExecutor = executor,
            planner = routingPlanner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = FakeSettingsProvider(),
            skillStore = store,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        // RUN 1: Selector lama gagal cocok -> Self-Healing AI menemukan node #7 & memperbarui store
        val run1 = engine.replay(skillId = skillId)
        assertTrue(run1.succeeded)
        assertEquals(1, countingMock.callCount)
        assertEquals(0, run1.zeroTokenSteps)
        assertEquals(1, run1.healedByAiSteps)
        assertEquals(listOf(stepId), run1.healedStepIds)

        val persistedSelector = SkillJsonCodec.decodeSelector(store.currentSteps(skillId).first().semanticSelectorJson)
        assertEquals("com.android.settings:id/power_charging_tile", persistedSelector.resourceId)
        assertEquals("Daya & Pengisian", persistedSelector.text)

        // RUN 2 pada UI baru yang sama: harus 100% 0-token tanpa memanggil AI lagi!
        currentScreen = updatedUiScreen
        val run2 = engine.replay(skillId = skillId)
        assertTrue(run2.succeeded)
        assertEquals(1, countingMock.callCount) // Tidak bertambah sama sekali!
        assertEquals(1, run2.zeroTokenSteps)
        assertEquals(0, run2.healedByAiSteps)

        val stats = store.currentSkill(skillId)
        assertEquals(2, stats.runCount)
        assertEquals(2, stats.successCount)
        assertEquals(1, stats.totalZeroTokenSteps)
        assertEquals(1, stats.totalHealedSteps)
    }

    @Test
    fun `intercepts promotional popup locally and enforces SafetyGuard confirmation gate`() = runBlocking {
        val skillId = 3L
        val store = InMemorySkillStore(
            listOf(
                SkillWithSteps(
                    skill = SkillEntity(
                        id = skillId,
                        name = "Checkout Aman",
                        description = "Menguji popup interceptor + safety gate",
                        targetPackage = "com.example.shop",
                    ),
                    steps = listOf(
                        SkillStepEntity(
                            id = 31L,
                            skillId = skillId,
                            orderIndex = 0,
                            actionType = AgentActionType.CLICK,
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(
                                    packageName = "com.example.shop",
                                    text = "Bayar Sekarang",
                                    className = "Button",
                                ),
                            ),
                            isSensitive = true,
                        ),
                    ),
                ),
            ),
        )

        val popupScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1L,
            screenHash = "popup-1",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Promo Cashback 50%", bounds = listOf(100, 500, 900, 620)),
                UiNode(id = 2, role = "Button", text = "Lewati", clickable = true, bounds = listOf(700, 420, 960, 500)),
            ),
        )
        val checkoutScreen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 2L,
            screenHash = "checkout-1",
            nodes = listOf(
                UiNode(id = 9, role = "Button", text = "Bayar Sekarang", clickable = true, bounds = listOf(100, 1900, 980, 2060)),
            ),
        )

        var currentScreen = popupScreen
        val clickedIds = mutableListOf<Int>()
        var confirmationPrompted = false

        val engine = SkillReplayEngine(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = currentScreen
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> {
                    action.targetNodeId?.let { clickedIds += it }
                    if (action.targetNodeId == 2) {
                        currentScreen = checkoutScreen
                    }
                    return Result.success(Unit)
                }
            },
            planner = CountingPlanner(MockAiProvider(simulatedLatencyMs = 0L)),
            safetyEvaluator = SafetyGuard(),
            settingsProvider = FakeSettingsProvider(),
            skillStore = store,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        // Pengguna menolak konfirmasi di Safety Gate -> klik "Bayar Sekarang" tidak boleh dieksekusi
        val result = engine.replay(
            skillId = skillId,
            awaitUserConfirmation = { _, _, _, _ ->
                confirmationPrompted = true
                false
            },
        )

        assertFalse(result.succeeded)
        assertTrue(confirmationPrompted)
        assertEquals(listOf(2), clickedIds) // Hanya pop-up "Lewati" yang ditutup secara lokal; "Bayar Sekarang" dicegah!
    }

    @Test
    fun `triggers self-healing when ActionVerificationEngine detects unchanged screen after fast-path click`() = runBlocking {
        val skillId = 4L
        val stepId = 41L
        val store = InMemorySkillStore(
            listOf(
                SkillWithSteps(
                    skill = SkillEntity(
                        id = skillId,
                        name = "Buka Penyimpanan",
                        description = "Uji fallback verifikasi ke self-healing",
                        targetPackage = "com.android.settings",
                    ),
                    steps = listOf(
                        SkillStepEntity(
                            id = stepId,
                            skillId = skillId,
                            orderIndex = 0,
                            actionType = AgentActionType.CLICK,
                            semanticSelectorJson = SkillJsonCodec.encodeSelector(
                                SemanticSelector(
                                    packageName = "com.android.settings",
                                    text = "Storage",
                                    className = "TextView",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        // Node #1 punya teks "Storage" (header non-responsif), sedangkan tombol asli ada di node #2 ("Storage & Cache")
        val initialScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 1L,
            screenHash = "stale-storage-screen",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Storage", clickable = false, bounds = listOf(40, 100, 400, 180)),
                UiNode(
                    id = 2,
                    role = "Button",
                    text = "Storage & Cache",
                    resourceId = "com.android.settings:id/storage_action_btn",
                    clickable = true,
                    bounds = listOf(40, 300, 980, 440),
                ),
            ),
        )
        val openedStorageScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 2L,
            screenHash = "opened-storage-detail",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "64 GB free", bounds = listOf(40, 200, 600, 280)),
            ),
        )

        var currentScreen = initialScreen
        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = currentScreen
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                if (action.targetNodeId == 2) {
                    currentScreen = openedStorageScreen
                }
                // Klik node #1 tidak mengubah layar (memicu ActionVerificationEngine)
                return Result.success(Unit)
            }
        }

        val healingPlanner = CountingPlanner(
            object : AgentPlanner {
                override suspend fun planNextAction(
                    config: LlmProviderConfig,
                    goal: String,
                    screen: CompressedScreen,
                    history: List<StepHistoryItem>,
                    currentStep: Int,
                    maxSteps: Int,
                ): LlmPlanResponse = LlmPlanResponse(
                    action = AgentAction(
                        thought = "Self-heal ke tombol clickable #2",
                        action = AgentActionType.CLICK,
                        targetNodeId = 2,
                    ),
                )
            },
        )

        val engine = SkillReplayEngine(
            screenObserver = observer,
            actionExecutor = executor,
            planner = healingPlanner,
            safetyEvaluator = SafetyGuard(),
            settingsProvider = FakeSettingsProvider(),
            skillStore = store,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        val result = engine.replay(skillId = skillId)
        assertTrue(result.succeeded)
        assertEquals(1, healingPlanner.callCount)
        assertEquals(1, result.healedByAiSteps)
        assertEquals(listOf(stepId), result.healedStepIds)

        val updatedSelector = SkillJsonCodec.decodeSelector(store.currentSteps(skillId).first().semanticSelectorJson)
        assertEquals("com.android.settings:id/storage_action_btn", updatedSelector.resourceId)
        assertEquals("Storage & Cache", updatedSelector.text)
    }
}
