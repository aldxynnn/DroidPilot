package com.aldxynnnn.droidpilot.core.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreeCompressorTest {

    @Test
    fun `filters invisible and zero-bounds nodes while keeping valid descendants`() {
        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            isVisibleToUser = true,
            left = 0,
            top = 0,
            right = 1080,
            bottom = 2400,
            children = listOf(
                RawUiNode(
                    className = "android.widget.TextView",
                    text = "Tersembunyi",
                    isVisibleToUser = false,
                    left = 20,
                    top = 40,
                    right = 300,
                    bottom = 100,
                    childPath = listOf(0),
                ),
                RawUiNode(
                    className = "android.widget.TextView",
                    text = "Zero Bounds",
                    isVisibleToUser = true,
                    left = 50,
                    top = 50,
                    right = 50,
                    bottom = 120,
                    childPath = listOf(1),
                ),
                RawUiNode(
                    className = "android.widget.LinearLayout",
                    isVisibleToUser = true,
                    left = 0,
                    top = 100,
                    right = 1080,
                    bottom = 500,
                    childPath = listOf(2),
                    children = listOf(
                        RawUiNode(
                            className = "android.widget.Button",
                            text = "Cari",
                            isClickable = true,
                            isVisibleToUser = true,
                            left = 100,
                            top = 150,
                            right = 400,
                            bottom = 250,
                            childPath = listOf(2, 0),
                        ),
                    ),
                ),
            ),
        )

        val result = UiTreeCompressor.compressRaw(
            root = root,
            packageName = "com.example.shop",
            timestamp = 12345L,
        )

        assertEquals(1, result.screen.nodes.size)
        val node = result.screen.nodes.first()
        assertEquals(1, node.id)
        assertEquals("Button", node.role)
        assertEquals("Cari", node.text)
        assertTrue(node.clickable)
        assertEquals(listOf(100, 150, 400, 250), node.bounds)

        val target = result.targets[1]
        assertEquals(listOf(2, 0), target?.childPath)
        assertEquals(250, target?.centerX)
        assertEquals(200, target?.centerY)
    }

    @Test
    fun `keeps nodes with desc or interactive flags and normalizes text`() {
        val longText = "a".repeat(250)
        val root = RawUiNode(
            className = "android.view.ViewGroup",
            left = 0,
            top = 0,
            right = 1080,
            bottom = 2400,
            children = listOf(
                RawUiNode(
                    className = "android.widget.EditText",
                    text = "  $longText  ",
                    isEditable = true,
                    isClickable = true,
                    left = 40,
                    top = 100,
                    right = 900,
                    bottom = 200,
                    childPath = listOf(0),
                ),
                RawUiNode(
                    className = "android.widget.ImageButton",
                    contentDescription = "  Kembali  ",
                    isClickable = true,
                    left = 16,
                    top = 24,
                    right = 120,
                    bottom = 120,
                    childPath = listOf(1),
                ),
                RawUiNode(
                    className = null,
                    text = "   ",
                    isCheckable = true,
                    left = 40,
                    top = 300,
                    right = 120,
                    bottom = 380,
                    childPath = listOf(2),
                ),
            ),
        )

        val result = UiTreeCompressor.compressRaw(root = root, packageName = "com.example.app")
        assertEquals(3, result.screen.nodes.size)

        val first = result.screen.nodes[0]
        assertEquals("EditText", first.role)
        assertEquals(UiTreeCompressor.MAX_TEXT_LENGTH, first.text?.length)
        assertTrue(first.text?.endsWith("…") == true)

        val second = result.screen.nodes[1]
        assertEquals("ImageButton", second.role)
        assertEquals("Kembali", second.desc)
        assertNull(second.text)

        val third = result.screen.nodes[2]
        assertEquals("View", third.role)
        assertNull(third.text)
        assertTrue(third.checkable)
    }

    @Test
    fun `caps output at 100 nodes prioritizing interactive and center nodes in reading order`() {
        val children = mutableListOf<RawUiNode>()

        // 110 non-interactive text labels near the top-left edge
        for (i in 0 until 110) {
            children += RawUiNode(
                className = "android.widget.TextView",
                text = "Label $i",
                isVisibleToUser = true,
                left = 0,
                top = i * 10,
                right = 100,
                bottom = i * 10 + 9,
                childPath = listOf(i),
            )
        }

        // 2 interactive nodes near the center of the screen
        children += RawUiNode(
            className = "android.widget.EditText",
            text = "Input Utama",
            isEditable = true,
            isClickable = true,
            isVisibleToUser = true,
            left = 200,
            top = 1100,
            right = 880,
            bottom = 1220,
            childPath = listOf(110),
        )
        children += RawUiNode(
            className = "android.widget.Button",
            text = "Kirim",
            isClickable = true,
            isVisibleToUser = true,
            left = 300,
            top = 1250,
            right = 780,
            bottom = 1360,
            childPath = listOf(111),
        )

        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            left = 0,
            top = 0,
            right = 1080,
            bottom = 2400,
            children = children,
        )

        val result = UiTreeCompressor.compressRaw(
            root = root,
            packageName = "com.example.many",
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertEquals(100, result.screen.nodes.size)
        assertEquals((1..100).toList(), result.screen.nodes.map { it.id })
        assertTrue(result.screen.nodes.any { it.text == "Input Utama" })
        assertTrue(result.screen.nodes.any { it.text == "Kirim" })

        // Verify sorted in reading order (top ascending)
        val tops = result.screen.nodes.map { it.bounds[1] }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun `screenHash is deterministic across timestamps and sensitive to structure changes`() {
        val baseTree = RawUiNode(
            className = "android.widget.FrameLayout",
            left = 0,
            top = 0,
            right = 1080,
            bottom = 2400,
            children = listOf(
                RawUiNode(
                    className = "android.widget.Button",
                    text = "Lanjutkan",
                    isClickable = true,
                    left = 100,
                    top = 200,
                    right = 500,
                    bottom = 300,
                    childPath = listOf(0),
                ),
            ),
        )

        val screen1 = UiTreeCompressor.compressRaw(
            root = baseTree,
            packageName = "com.example.app",
            timestamp = 1_000L,
        ).screen

        val screen2 = UiTreeCompressor.compressRaw(
            root = baseTree,
            packageName = "com.example.app",
            timestamp = 9_999L,
        ).screen

        assertEquals(16, screen1.screenHash.length)
        assertTrue(screen1.screenHash.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(screen1.screenHash, screen2.screenHash)

        val differentPackage = UiTreeCompressor.compressRaw(
            root = baseTree,
            packageName = "com.example.other",
            timestamp = 1_000L,
        ).screen
        assertNotEquals(screen1.screenHash, differentPackage.screenHash)

        val changedTextTree = baseTree.copy(
            children = listOf(
                baseTree.children.first().copy(text = "Batalkan"),
            ),
        )
        val changedTextScreen = UiTreeCompressor.compressRaw(
            root = changedTextTree,
            packageName = "com.example.app",
            timestamp = 1_000L,
        ).screen
        assertNotEquals(screen1.screenHash, changedTextScreen.screenHash)
    }
}
