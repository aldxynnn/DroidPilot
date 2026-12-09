package com.aldxynnnn.droidpilot.core.accessibility

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionExecutorHardeningTest {

    @Test
    fun `runCatchingCancellable rethrows CancellationException and catches normal exceptions`() {
        var rethrown = false
        try {
            ActionExecutor.runCatchingCancellable<Unit> {
                throw CancellationException("Emergency Stop")
            }
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue("CancellationException MUST be rethrown, never swallowed", rethrown)

        val normalFailure = ActionExecutor.runCatchingCancellable<Unit> {
            throw IllegalStateException("Regular execution error")
        }
        assertTrue(normalFailure.isFailure)
        assertEquals("Regular execution error", normalFailure.exceptionOrNull()?.message)
    }

    @Test
    fun `resolveClickDispatchStrategy prioritizes Vision coordinates for synthetic marks even when Accessibility node exists`() {
        val syntheticAction = AgentAction(
            thought = "Tap synthetic Vision mark [1]",
            action = AgentActionType.CLICK,
            targetNodeId = 1,
            tapX = 320,
            tapY = 540,
            targetMarkId = 1,
            targetMarkLabel = "Region R2C1",
            isSyntheticMark = true,
        )
        assertEquals(
            ActionExecutor.ClickDispatchStrategy.VISION_COORDINATES,
            ActionExecutor.resolveClickDispatchStrategy(syntheticAction, hasResolvedNode = true),
        )

        val clearedSyntheticAction = syntheticAction.copy(targetNodeId = null, isSyntheticMark = false)
        assertEquals(
            ActionExecutor.ClickDispatchStrategy.VISION_COORDINATES,
            ActionExecutor.resolveClickDispatchStrategy(clearedSyntheticAction, hasResolvedNode = false),
        )

        val realNodeAction = AgentAction(
            thought = "Tap native node #1",
            action = AgentActionType.CLICK,
            targetNodeId = 1,
            tapX = 120,
            tapY = 200,
            isSyntheticMark = false,
        )
        assertEquals(
            ActionExecutor.ClickDispatchStrategy.ACCESSIBILITY_NODE,
            ActionExecutor.resolveClickDispatchStrategy(realNodeAction, hasResolvedNode = true),
        )
    }

    @Test
    fun `computeSwipeCoordinates uses actual 720p display dimensions without coercing off-screen`() {
        val swipeDown720p = ActionExecutor.computeSwipeCoordinates(
            screenWidth = 720,
            screenHeight = 1280,
            forward = true,
        )
        assertEquals(360f, swipeDown720p.startX, 0.01f)
        assertEquals(360f, swipeDown720p.endX, 0.01f)
        assertEquals(960f, swipeDown720p.startY, 0.01f)
        assertEquals(320f, swipeDown720p.endY, 0.01f)
        assertTrue("startX must stay inside 720px width", swipeDown720p.startX < 720f)
        assertTrue("startY must stay inside 1280px height", swipeDown720p.startY < 1280f)

        val swipeUpLandscape = ActionExecutor.computeSwipeCoordinates(
            screenWidth = 1280,
            screenHeight = 720,
            forward = false,
        )
        assertEquals(640f, swipeUpLandscape.startX, 0.01f)
        assertEquals(180f, swipeUpLandscape.startY, 0.01f)
        assertEquals(540f, swipeUpLandscape.endY, 0.01f)
        assertTrue("endY must stay inside 720px landscape height", swipeUpLandscape.endY < 720f)
    }
}
