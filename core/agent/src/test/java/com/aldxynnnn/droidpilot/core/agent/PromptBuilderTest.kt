package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    @Test
    fun `system prompt matches core rules from SPEC`() {
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("You are DroidPilot, an autonomous Android UI execution agent."))
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("ASK_CONFIRMATION"))
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("LOOP RECOVERY"))
        assertTrue(PromptBuilder.SYSTEM_PROMPT.contains("DONE"))
    }

    @Test
    fun `buildUserPrompt includes goal, only last 3 steps, and compact compressed screen JSON`() {
        val history = (1..7).map { step ->
            StepHistoryItem(
                stepNumber = step,
                screenHash = "hash_$step",
                packageName = "com.example.shop",
                thought = "Langkah $step",
                action = AgentActionType.CLICK,
                targetNodeId = step,
            )
        }

        val screen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 1_733_071_200_000L,
            screenHash = "current_hash",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "Button",
                    text = "Cari",
                    clickable = true,
                    bounds = listOf(10, 20, 100, 80),
                ),
            ),
        )

        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Cari keyboard mechanical",
            screen = screen,
            history = history,
            currentStep = 8,
            maxSteps = 15,
        )

        assertTrue(prompt.contains("USER GOAL: Cari keyboard mechanical"))
        assertTrue(prompt.contains("CURRENT PROGRESS: Step 8 of 15"))
        assertFalse(prompt.contains("- Step 1:"))
        assertFalse(prompt.contains("- Step 2:"))
        assertFalse(prompt.contains("- Step 3:"))
        assertFalse(prompt.contains("- Step 4:"))
        assertTrue(prompt.contains("- Step 5:"))
        assertTrue(prompt.contains("- Step 6:"))
        assertTrue(prompt.contains("- Step 7:"))
        assertTrue(prompt.contains("\"screenHash\":\"current_hash\""))
        assertTrue(prompt.contains("\"text\":\"Cari\""))
        assertTrue(prompt.contains("\"clickable\":true"))
        assertFalse(prompt.contains("\"desc\""))
        assertFalse(prompt.contains("\"editable\":false"))
        assertFalse(prompt.contains("\"scrollable\":false"))
        assertFalse(prompt.contains("\"checkable\":false"))
    }

    @Test
    fun `buildUserPrompt appends loop recovery warning when last 2 steps match current screenHash`() {
        val history = listOf(
            StepHistoryItem(
                stepNumber = 1,
                screenHash = "stuck_hash",
                packageName = "com.example.app",
                thought = "Klik 1",
                action = AgentActionType.CLICK,
                targetNodeId = 1,
            ),
            StepHistoryItem(
                stepNumber = 2,
                screenHash = "stuck_hash",
                packageName = "com.example.app",
                thought = "Klik 2",
                action = AgentActionType.CLICK,
                targetNodeId = 1,
            ),
        )

        val screen = CompressedScreen(
            packageName = "com.example.app",
            timestamp = 1_000L,
            screenHash = "stuck_hash",
            nodes = emptyList(),
        )

        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Buka menu",
            screen = screen,
            history = history,
            currentStep = 3,
            maxSteps = 15,
        )

        assertTrue(prompt.contains("WARNING: The previous 2 steps had the exact same screenHash"))
    }
}
