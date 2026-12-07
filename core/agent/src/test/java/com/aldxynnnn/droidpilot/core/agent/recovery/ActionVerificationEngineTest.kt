package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionVerificationEngineTest {

    private val engine = ActionVerificationEngine()

    @Test
    fun `diff detects screen change when hash or package changes`() {
        val before = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 100L,
            screenHash = "hash_a",
            nodes = listOf(UiNode(1, "Button", "Storage", clickable = true)),
        )
        val after = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 200L,
            screenHash = "hash_b",
            nodes = listOf(UiNode(1, "TextView", "42 GB free")),
        )

        val diff = engine.diff(before, after)
        assertTrue(diff.changed)
        assertTrue(diff.hashChanged)
        assertFalse(diff.packageChanged)

        val plan = engine.evaluatePostAction(
            action = AgentAction("Click Storage", AgentActionType.CLICK, targetNodeId = 1),
            beforeScreen = before,
            afterScreen = after,
        )
        assertTrue(plan is RecoveryPlan.VerifiedChanged)
    }

    @Test
    fun `selective recovery triggers local scroll when CLICK leaves scrollable screen unchanged`() {
        val screen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 100L,
            screenHash = "same_scroll_hash",
            nodes = listOf(
                UiNode(1, "RecyclerView", scrollable = true),
                UiNode(2, "TextView", "Storage", clickable = false),
            ),
        )

        val plan = engine.evaluatePostAction(
            action = AgentAction("Click Storage", AgentActionType.CLICK, targetNodeId = 2),
            beforeScreen = screen,
            afterScreen = screen,
        )

        assertTrue(plan is RecoveryPlan.TrySelectiveScroll)
        val scrollPlan = plan as RecoveryPlan.TrySelectiveScroll
        assertEquals(AgentActionType.SCROLL_DOWN, scrollPlan.action.action)
        assertEquals(1, scrollPlan.action.targetNodeId)
    }

    @Test
    fun `selective recovery emits specific failureContext for LLM replan when screen unchanged and scroll already tried`() {
        val screen = CompressedScreen(
            packageName = "com.example.app",
            timestamp = 100L,
            screenHash = "stuck_hash_99",
            nodes = listOf(
                UiNode(4, "Button", "Lanjut", clickable = true),
            ),
        )

        val plan = engine.evaluatePostAction(
            action = AgentAction("Click Lanjut", AgentActionType.CLICK, targetNodeId = 4),
            beforeScreen = screen,
            afterScreen = screen,
            scrollRecoveredHashes = setOf("stuck_hash_99"),
        )

        assertTrue(plan is RecoveryPlan.ReplanWithFailureContext)
        val replan = plan as RecoveryPlan.ReplanWithFailureContext
        assertFalse(replan.diff.changed)
        assertTrue(replan.failureContext.contains("PREVIOUS ACTION HAD NO EFFECT"))
        assertTrue(replan.failureContext.contains("node #4"))
        assertTrue(replan.failureContext.contains("stuck_hash_99"))
        assertTrue(replan.failureContext.contains("Do NOT repeat the exact same action"))
    }
}
