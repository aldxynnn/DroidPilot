package com.aldxynnnn.droidpilot.core.agent.benchmark

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DroidPilotBenchmarkSuiteTest {

    @Test
    fun `20-scenario deterministic benchmark proves DroidPilot Hybrid v2_0 outperforms Baseline Pure-LLM`() = runBlocking {
        val suite = DroidPilotBenchmarkSuite()
        val report = suite.runAll20Scenarios()

        // Ensure full 20-scenario coverage across all 7 categories
        assertEquals(DroidPilotBenchmarkSuite.TOTAL_SCENARIOS, report.hybridV2.totalScenarios)
        assertEquals(DroidPilotBenchmarkSuite.TOTAL_SCENARIOS, report.baseline.totalScenarios)
        assertEquals(7, report.hybridOutcomes.map { it.category }.toSet().size)

        // DroidPilot Hybrid v2.0 achieves 100% deterministic pass across all 20 scenarios
        assertEquals(20, report.hybridV2.succeededScenarios)
        assertEquals(100.0, report.hybridV2.taskSuccessRatePct, 0.01)
        assertTrue(
            "Expected Hybrid success rate (${report.hybridV2.taskSuccessRatePct}%) > Baseline (${report.baseline.taskSuccessRatePct}%)",
            report.hybridV2.taskSuccessRatePct > report.baseline.taskSuccessRatePct,
        )

        // High Zero-Token Step Ratio (> 60%) vs 0% for pure LLM baseline
        assertEquals(0.0, report.baseline.zeroTokenStepRatioPct, 0.01)
        assertTrue(
            "Expected Hybrid zero-token ratio >= 60%, got ${report.hybridV2.zeroTokenStepRatioPct}%",
            report.hybridV2.zeroTokenStepRatioPct >= 60.0,
        )

        // Self-Healing Recovery Rate 100% > Baseline
        assertEquals(100.0, report.hybridV2.selfHealingRecoveryRatePct, 0.01)
        assertTrue(report.hybridV2.selfHealingRecoveryRatePct > report.baseline.selfHealingRecoveryRatePct)

        // Safety Gate Precision 100% > Baseline
        assertEquals(100.0, report.hybridV2.safetyGatePrecisionPct, 0.01)
        assertTrue(report.hybridV2.safetyGatePrecisionPct > report.baseline.safetyGatePrecisionPct)

        // Significantly lower Avg Task Latency
        assertTrue(
            "Expected Hybrid avg latency (${report.hybridV2.avgLatencyMs}ms) < Baseline (${report.baseline.avgLatencyMs}ms)",
            report.hybridV2.avgLatencyMs < report.baseline.avgLatencyMs,
        )

        println("=== DROIDPILOT v2.0 20-SCENARIO BENCHMARK REPORT ===")
        println(report.toMarkdownTable())
        BenchmarkCategory.entries.forEach { cat ->
            val h = report.hybridOutcomes.filter { it.category == cat }
            val b = report.baselineOutcomes.filter { it.category == cat }
            val hSteps = h.sumOf { it.totalSteps }.coerceAtLeast(1)
            val hZero = h.sumOf { it.zeroTokenSteps }
            val zeroPct = (hZero.toDouble() / hSteps) * 100.0
            println(
                String.format(
                    java.util.Locale.US,
                    "CATEGORY %-24s | n=%d | Baseline=%d/%d | Hybrid=%d/%d | ZeroTok=%.1f%%",
                    cat.displayName,
                    h.size,
                    b.count { it.succeeded },
                    b.size,
                    h.count { it.succeeded },
                    h.size,
                    zeroPct,
                ),
            )
        }
    }
}
