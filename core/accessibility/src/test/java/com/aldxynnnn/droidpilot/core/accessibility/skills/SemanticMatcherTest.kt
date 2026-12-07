package com.aldxynnnn.droidpilot.core.accessibility.skills

import android.view.accessibility.AccessibilityEvent
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticMatcherTest {

    private val matcher = SemanticMatcher()

    @Test
    fun `matches element even when button position shifted significantly on screen`() {
        val originalSelector = SemanticSelector(
            packageName = "com.android.settings",
            resourceId = "com.android.settings:id/search_action_bar",
            text = "Search settings",
            contentDescription = "Search settings",
            className = "android.widget.TextView",
            // Posisi awal di bagian atas layar
            boundsRatio = listOf(0.05f, 0.06f, 0.95f, 0.13f),
        )

        val shiftedScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 1_000L,
            screenHash = "hash-shifted",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "TextView",
                    text = "Network & internet",
                    resourceId = "android:id/title",
                    clickable = true,
                    bounds = listOf(54, 150, 1026, 300),
                ),
                UiNode(
                    id = 2,
                    role = "TextView",
                    text = "Search settings",
                    desc = "Search settings",
                    resourceId = "com.android.settings:id/search_action_bar",
                    clickable = true,
                    // Posisi bergeser jauh ke bagian bawah layar
                    bounds = listOf(54, 1800, 1026, 1960),
                ),
            ),
        )

        val match = matcher.findBestMatch(
            selector = originalSelector,
            screen = shiftedScreen,
            expectedAction = AgentActionType.CLICK,
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertNotNull(match)
        assertEquals(2, match!!.node.id)
        assertTrue(match.score >= 80.0)
        assertTrue("resourceId:exact" in match.matchedSignals)
    }

    @Test
    fun `disambiguates duplicate labels using boundsRatio spatial proximity`() {
        val selectorNearBottom = SemanticSelector(
            packageName = "com.example.shop",
            text = "Tambah",
            className = "Button",
            boundsRatio = listOf(0.60f, 0.78f, 0.92f, 0.85f),
        )

        val screen = CompressedScreen(
            packageName = "com.example.shop",
            timestamp = 2_000L,
            screenHash = "hash-dup",
            nodes = listOf(
                UiNode(
                    id = 10,
                    role = "Button",
                    text = "Tambah",
                    clickable = true,
                    bounds = listOf(650, 220, 990, 360),
                ),
                UiNode(
                    id = 20,
                    role = "Button",
                    text = "Tambah",
                    clickable = true,
                    bounds = listOf(650, 1860, 990, 2030),
                ),
            ),
        )

        val match = matcher.findBestMatch(
            selector = selectorNearBottom,
            screen = screen,
            expectedAction = AgentActionType.CLICK,
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertNotNull(match)
        assertEquals(20, match!!.node.id)
    }

    @Test
    fun `prefers editable node for TYPE action and supports cross-field text to desc matching`() {
        val selector = SemanticSelector(
            packageName = "com.android.settings",
            text = "Search query",
            className = "EditText",
        )

        val screen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 3_000L,
            screenHash = "hash-type",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "TextView",
                    desc = "Search query",
                    clickable = true,
                    editable = false,
                    bounds = listOf(40, 100, 900, 200),
                ),
                UiNode(
                    id = 2,
                    role = "EditText",
                    desc = "Search query",
                    clickable = true,
                    editable = true,
                    bounds = listOf(40, 100, 900, 200),
                ),
            ),
        )

        val match = matcher.findBestMatch(
            selector = selector,
            screen = screen,
            expectedAction = AgentActionType.TYPE,
        )

        assertNotNull(match)
        assertEquals(2, match!!.node.id)
    }

    @Test
    fun `returns null when no element matches selector identity`() {
        val selector = SemanticSelector(
            packageName = "com.android.settings",
            resourceId = "com.android.settings:id/battery_menu",
            text = "Battery",
            className = "TextView",
            boundsRatio = listOf(0.05f, 0.30f, 0.95f, 0.38f),
        )

        val completelyDifferentScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 4_000L,
            screenHash = "hash-miss",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "TextView",
                    text = "About emulated device",
                    resourceId = "com.android.settings:id/about_device",
                    clickable = true,
                    bounds = listOf(54, 720, 1026, 912),
                ),
            ),
        )

        val match = matcher.findBestMatch(
            selector = selector,
            screen = completelyDifferentScreen,
            expectedAction = AgentActionType.CLICK,
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertNull(match)
    }

    @Test
    fun `SkillRecorder coalesces text typing, ignores host package, and auto-parameterizes fields`() {
        var nowMs = 10_000L
        val recorder = SkillRecorder(
            hostPackageName = "com.aldxynnnn.droidpilot",
            clock = { nowMs },
            scrollThrottleMs = 900L,
        )
        recorder.startRecording()

        // Event dari DroidPilot HUD harus diabaikan
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_CLICKED,
                packageName = "com.aldxynnnn.droidpilot",
                text = "Simpan",
                timestampMs = nowMs,
            ),
        )
        assertEquals(0, recorder.state.value.steps.size)

        // Klik tombol search di Settings
        nowMs += 200L
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_CLICKED,
                packageName = "com.android.settings",
                resourceId = "com.android.settings:id/search_bar",
                text = "Search settings",
                className = "android.widget.TextView",
                bounds = listOf(54, 144, 1026, 312),
                timestampMs = nowMs,
            ),
        )

        // Pengetikan bertahap pada field yang sama harus digabung menjadi 1 langkah TYPE berparameter {{query}}
        nowMs += 200L
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                packageName = "com.android.settings",
                resourceId = "android:id/search_src_text",
                contentDescription = "Search query",
                className = "android.widget.EditText",
                bounds = listOf(120, 144, 960, 312),
                typedText = "wi",
                timestampMs = nowMs,
            ),
        )
        nowMs += 150L
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                packageName = "com.android.settings",
                resourceId = "android:id/search_src_text",
                contentDescription = "Search query",
                className = "android.widget.EditText",
                bounds = listOf(120, 144, 960, 312),
                typedText = "wifi",
                timestampMs = nowMs,
            ),
        )

        // Scroll burst cepat dalam jendela throttle harus direkam 1 kali saja
        nowMs += 300L
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                packageName = "com.android.settings",
                className = "androidx.recyclerview.widget.RecyclerView",
                scrollDeltaY = 120,
                timestampMs = nowMs,
            ),
        )
        nowMs += 200L
        recorder.onInteractionEvent(
            RecordedInteractionEvent(
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                packageName = "com.android.settings",
                className = "androidx.recyclerview.widget.RecyclerView",
                scrollDeltaY = 140,
                timestampMs = nowMs,
            ),
        )

        val steps = recorder.state.value.steps
        assertEquals(3, steps.size)
        assertEquals(AgentActionType.CLICK, steps[0].actionType)
        assertEquals(AgentActionType.TYPE, steps[1].actionType)
        assertEquals("query", steps[1].parameterKey)
        assertEquals("{{query}}", steps[1].inputText)
        assertEquals("wifi", steps[1].rawInputText)
        assertEquals(AgentActionType.SCROLL_DOWN, steps[2].actionType)

        val draft = recorder.stopRecordingAndPrepareDraft()
        assertNotNull(draft)
        assertEquals("com.android.settings", draft!!.targetPackage)
        // Otomatis menyisipkan OPEN_APP di langkah pertama + 3 langkah rekaman
        assertEquals(4, draft.steps.size)
        assertEquals(AgentActionType.OPEN_APP, draft.steps.first().actionType)
    }
}
