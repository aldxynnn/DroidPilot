package com.aldxynnnn.droidpilot.core.accessibility.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartClickResolverTest {

    @Test
    fun `clicks node directly when isClickable is true`() {
        val node = ClickableChainNode(
            isClickable = true,
            bounds = listOf(100, 200, 300, 280),
        )

        val decision = SmartClickResolver.resolveStrategy(node)
        assertEquals(SmartClickDecision.ClickAncestor(ancestorDepth = 0), decision)
    }

    @Test
    fun `walks to nearest clickable ancestor when target node is not clickable`() {
        val clickableContainer = ClickableChainNode(
            isClickable = true,
            bounds = listOf(0, 180, 1080, 320),
        )
        val nonClickableWrapper = ClickableChainNode(
            isClickable = false,
            bounds = listOf(40, 200, 900, 300),
            parent = clickableContainer,
        )
        val leafText = ClickableChainNode(
            isClickable = false,
            bounds = listOf(60, 220, 400, 280),
            parent = nonClickableWrapper,
        )

        val decision = SmartClickResolver.resolveStrategy(leafText)
        assertEquals(SmartClickDecision.ClickAncestor(ancestorDepth = 2), decision)
    }

    @Test
    fun `falls back to center-point gesture tap when neither node nor ancestors are clickable`() {
        val root = ClickableChainNode(isClickable = false, bounds = listOf(0, 0, 1080, 2400))
        val leaf = ClickableChainNode(
            isClickable = false,
            bounds = listOf(100, 400, 300, 500),
            parent = root,
        )

        val decision = SmartClickResolver.resolveStrategy(leaf)
        assertTrue(decision is SmartClickDecision.TapCenterGesture)
        val tap = decision as SmartClickDecision.TapCenterGesture
        assertEquals(200f, tap.x, 0.01f)
        assertEquals(450f, tap.y, 0.01f)
    }
}
