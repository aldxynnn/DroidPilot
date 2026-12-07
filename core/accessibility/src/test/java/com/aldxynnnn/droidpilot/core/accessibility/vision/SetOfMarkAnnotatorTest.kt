package com.aldxynnnn.droidpilot.core.accessibility.vision

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.UiNode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetOfMarkAnnotatorTest {

    @Test
    fun `computeMarks assigns sequential 1-based marks for interactive native UI nodes`() {
        val screen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 1_733_000_000_000L,
            screenHash = "settings-rich",
            nodes = listOf(
                // Full-screen root container non-clickable should be filtered out
                UiNode(id = 0, role = "FrameLayout", bounds = listOf(0, 0, 1080, 2400)),
                UiNode(id = 1, role = "TextView", text = "Network & internet", clickable = true, bounds = listOf(40, 240, 1040, 380)),
                UiNode(id = 2, role = "TextView", text = "Battery", clickable = true, bounds = listOf(40, 400, 1040, 540)),
                UiNode(id = 3, role = "TextView", text = "Storage", clickable = true, bounds = listOf(40, 560, 1040, 700)),
                UiNode(id = 4, role = "EditText", desc = "Search settings", editable = true, clickable = true, bounds = listOf(60, 100, 1020, 200)),
            ),
        )

        val marks = SetOfMarkAnnotator.computeMarks(screen, screenWidth = 1080, screenHeight = 2400)

        assertEquals(4, marks.size)
        assertEquals(listOf(1, 2, 3, 4), marks.map { it.markId })
        assertTrue(marks.none { it.isSyntheticGrid })
        assertTrue(marks.all { it.sourceNodeId != null && it.hasValidBounds })
        assertFalse(SetOfMarkAnnotator.isOpaqueOrSparseUiTree(screen))
    }

    @Test
    fun `computeMarks generates adaptive spatial grid marks when Accessibility UI tree is empty WebView or Canvas`() {
        val emptyWebViewScreen = CompressedScreen(
            packageName = "com.example.canvasgame",
            timestamp = 1_733_000_001_000L,
            screenHash = "webview-empty",
            nodes = listOf(
                UiNode(id = 1, role = "WebView", clickable = false, bounds = listOf(0, 0, 1080, 2400)),
            ),
        )

        assertTrue(SetOfMarkAnnotator.isOpaqueOrSparseUiTree(emptyWebViewScreen))

        val marks = SetOfMarkAnnotator.computeMarks(
            screen = emptyWebViewScreen,
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertEquals(
            SetOfMarkAnnotator.DEFAULT_GRID_COLUMNS * SetOfMarkAnnotator.DEFAULT_GRID_ROWS,
            marks.size,
        )
        assertEquals((1..marks.size).toList(), marks.map { it.markId })
        assertTrue(marks.all { it.isSyntheticGrid && it.sourceNodeId == null })
        assertTrue(marks.all { it.centerX in 50..1030 && it.centerY in 200..2200 })
    }

    @Test
    fun `computeMarks deduplicates nearly overlapping elements and clamps bounds inside screen`() {
        val screen = CompressedScreen(
            packageName = "com.example.app",
            timestamp = 1_733_000_002_000L,
            screenHash = "dedup",
            nodes = listOf(
                UiNode(id = 10, role = "Button", text = "Submit", clickable = true, bounds = listOf(-20, 300, 300, 420)),
                UiNode(id = 11, role = "TextView", text = "Submit", clickable = true, bounds = listOf(0, 305, 295, 415)),
                UiNode(id = 12, role = "Button", text = "Cancel", clickable = true, bounds = listOf(400, 300, 750, 420)),
                UiNode(id = 13, role = "Button", text = "Help", clickable = true, bounds = listOf(780, 300, 1120, 420)),
            ),
        )

        val marks = SetOfMarkAnnotator.computeMarks(screen, screenWidth = 1080, screenHeight = 2400)

        assertEquals(3, marks.size)
        val submitMark = marks.first { it.label == "Submit" }
        assertEquals(0, submitMark.bounds[0])
        val helpMark = marks.first { it.label == "Help" }
        assertEquals(1080, helpMark.bounds[2])
    }

    @Test
    fun `scaleBounds and formatMarksLegend produce accurate scaled coordinates and readable prompt legend`() {
        val scaled = SetOfMarkAnnotator.scaleBounds(
            bounds = listOf(108, 240, 540, 720),
            sourceWidth = 1080,
            sourceHeight = 2400,
            targetWidth = 360,
            targetHeight = 800,
        )
        assertEquals(listOf(36, 80, 180, 240), scaled)

        val marks = SetOfMarkAnnotator.generateAdaptiveGridMarks(
            screenWidth = 1080,
            screenHeight = 1920,
            columns = 2,
            rows = 2,
        )
        val legend = SetOfMarkAnnotator.formatMarksLegend(marks)
        assertTrue(legend.contains("[1]"))
        assertTrue(legend.contains("[4]"))
        assertTrue(legend.contains("grid"))
    }

    @Test
    fun `ScreenVisionCapture falls back cleanly returning null when AccessibilityService is unavailable`() = runBlocking {
        val capturer = ScreenVisionCapture(serviceProvider = { null })
        val screen = CompressedScreen(
            packageName = "com.example.webview",
            timestamp = 1_733_000_003_000L,
            screenHash = "empty",
            nodes = emptyList(),
        )
        val payload = capturer.captureAnnotatedScreen(screen, reason = "empty tree")
        assertNull(payload)
    }
}
