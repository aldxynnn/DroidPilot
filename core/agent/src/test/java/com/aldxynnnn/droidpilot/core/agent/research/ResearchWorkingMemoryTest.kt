package com.aldxynnnn.droidpilot.core.agent.research

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchWorkingMemoryTest {

    @Test
    fun `deduplicates cross-app findings and merges richer attributes`() {
        val memory = ResearchWorkingMemory(clock = { 5_000L })

        val addedFirst = memory.recordFinding(
            ResearchFinding(
                title = "Soundcore Liberty 4 NC",
                sourceApp = "Tokopedia",
                primaryMetric = "Rp 1.099.000",
                rating = null,
                highlights = listOf("ANC -50dB"),
            ),
        )
        val addedDuplicate = memory.recordFinding(
            ResearchFinding(
                title = "  soundcore liberty 4 nc ",
                sourceApp = "tokopedia",
                primaryMetric = "Rp 1.099.000",
                rating = "4.9",
                highlights = listOf("Baterai 50 jam"),
                deepLinkOrPackage = "com.tokopedia.tkpd",
            ),
        )
        val addedOtherApp = memory.recordFinding(
            ResearchFinding(
                title = "Soundcore Liberty 4 NC",
                sourceApp = "Shopee",
                primaryMetric = "Rp 1.150.000",
                rating = "4.8",
                highlights = listOf("Gratis ongkir"),
                deepLinkOrPackage = "com.shopee.id",
            ),
        )

        assertTrue(addedFirst)
        assertFalse(addedDuplicate)
        assertTrue(addedOtherApp)
        assertEquals(2, memory.size)

        val tokped = memory.getFindings().first { it.sourceApp == "Tokopedia" }
        assertEquals("4.9", tokped.rating)
        assertEquals(listOf("ANC -50dB", "Baterai 50 jam"), tokped.highlights)
        assertEquals("com.tokopedia.tkpd", tokped.deepLinkOrPackage)
    }

    @Test
    fun `deterministically selects Top Pick based on rating, lower price metric, and highlights`() {
        val memory = ResearchWorkingMemory(clock = { 10_000L })
        memory.recordFindings(
            listOf(
                ResearchFinding(
                    title = "Sony WF-C700N",
                    sourceApp = "Shopee",
                    primaryMetric = "Rp 1.349.000",
                    rating = "4.7",
                    highlights = listOf("Ringan"),
                ),
                ResearchFinding(
                    title = "Soundcore Liberty 4 NC",
                    sourceApp = "Tokopedia",
                    primaryMetric = "Rp 1.099.000",
                    rating = "4.9",
                    highlights = listOf("ANC -50dB", "Baterai 50 jam"),
                    deepLinkOrPackage = "https://example.com/liberty4nc",
                ),
                ResearchFinding(
                    title = "Galaxy Buds FE",
                    sourceApp = "Blibli",
                    primaryMetric = "Rp 1.199.000",
                    rating = "4.8",
                    highlights = listOf("Ekosistem Samsung"),
                ),
            ),
        )

        val report = memory.buildComparisonReport(query = "TWS ANC terbaik")
        assertEquals("Soundcore Liberty 4 NC", report.topPickTitle)
        assertNotNull(report.topPick)
        assertTrue(report.findings.first().isTopPick)
        assertEquals("Soundcore Liberty 4 NC", report.findings.first().title)
        assertEquals(1, report.findings.count { it.isTopPick })

        val promptCtx = memory.toPromptContext()
        assertTrue(promptCtx.contains("Tokopedia"))
        assertTrue(promptCtx.contains("Shopee"))
        assertTrue(promptCtx.contains("Blibli"))
    }

    @Test
    fun `parses structured comparison report from fenced JSON output`() {
        val memory = ResearchWorkingMemory(clock = { 20_000L })
        val fencedOutput = """
            ```json
            {
              "topPickTitle": "Pixel 9",
              "recommendationSummary": "Pixel 9 unggul di kamera dan harga paling kompetitif.",
              "findings": [
                {
                  "title": "Pixel 9",
                  "sourceApp": "Tokopedia",
                  "primaryMetric": "Rp 11.499.000",
                  "rating": "4.9",
                  "highlights": ["Kamera AI", "Update 7 thn"],
                  "deepLinkOrPackage": "https://example.com/pixel9",
                  "isTopPick": true
                },
                {
                  "title": "Galaxy S25",
                  "sourceApp": "Shopee",
                  "primaryMetric": "Rp 13.999.000",
                  "rating": "4.8",
                  "highlights": ["Snapdragon 8 Elite"],
                  "deepLinkOrPackage": "https://example.com/s25",
                  "isTopPick": false
                }
              ]
            }
            ```
        """.trimIndent()

        val report = memory.parseStructuredReportFromText(
            query = "Pixel 9 vs Galaxy S25",
            rawText = fencedOutput,
        )
        assertNotNull(report)
        assertEquals("Pixel 9", report!!.topPickTitle)
        assertEquals(2, report.findings.size)
        assertEquals("Pixel 9 unggul di kamera dan harga paling kompetitif.", report.recommendationSummary)
    }

    @Test
    fun `AgentOrchestrator RESEARCH_COMPARE with MockAiProvider populates 3-item comparison report`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val persistence = object : AgentPersistence {
                private var nextId = 1L
                override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = nextId++
                override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
                override suspend fun insertActionStep(step: ActionStepEntity): Long = nextId++
            }
            val settingsProvider = object : AgentSettingsProvider {
                override suspend fun ensureInitialized() = Unit
                override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L)
                override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
            }

            val screen = CompressedScreen(
                packageName = "com.android.chrome",
                timestamp = 100L,
                screenHash = "chrome-1",
                nodes = listOf(
                    UiNode(id = 1, role = "TextView", text = "Search results", bounds = listOf(0, 0, 1080, 200)),
                ),
            )

            val orchestrator = AgentOrchestrator(
                screenObserver = object : ScreenObserver {
                    override fun captureScreen(): CompressedScreen = screen
                },
                actionExecutor = object : UiActionExecutor {
                    override suspend fun execute(action: com.aldxynnnn.droidpilot.core.model.AgentAction): Result<Unit> =
                        Result.success(Unit)
                },
                planner = MockAiProvider(simulatedLatencyMs = 0L),
                safetyEvaluator = SafetyGuard(),
                settingsProvider = settingsProvider,
                persistence = persistence,
                scope = scope,
                dispatcher = Dispatchers.Unconfined,
                observeRetryDelayMs = 0L,
            )

            val job = orchestrator.startTask(
                goal = "Bandingkan TWS ANC terbaik di bawah 1,5 juta",
                mode = AgentRunMode.RESEARCH_COMPARE,
            )
            job.join()

            val finalState = orchestrator.uiState.value
            assertEquals(AgentState.COMPLETED, finalState.status)
            assertEquals(AgentRunMode.RESEARCH_COMPARE, finalState.runMode)
            assertNotNull(finalState.researchComparison)
            assertEquals(3, finalState.researchComparison!!.findings.size)
            assertNotNull(finalState.researchComparison!!.topPick)
            assertEquals(1, finalState.researchComparison!!.findings.count { it.isTopPick })
        } finally {
            scope.cancel()
        }
    }
}
