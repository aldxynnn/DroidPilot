package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartStateNormalizerTest {

    private val normalizer = StartStateNormalizer()

    private fun screen(pkg: String) = CompressedScreen(
        packageName = pkg,
        timestamp = 1_000L,
        screenHash = "hash_$pkg",
        nodes = listOf(UiNode(1, "TextView", "Home")),
    )

    @Test
    fun `launches target app locally when active package differs from goal app`() {
        val decision = normalizer.evaluate(
            goal = "Buka Settings, cek status baterai dan penyimpanan",
            currentScreen = screen("com.google.android.apps.nexuslauncher"),
        )

        assertTrue(decision is StartNormalizationDecision.LaunchTargetApp)
        val launch = decision as StartNormalizationDecision.LaunchTargetApp
        assertEquals("Settings", launch.targetAppQuery)
        assertEquals(AgentActionType.OPEN_APP, launch.action.action)
        assertEquals("Settings", launch.action.text)
    }

    @Test
    fun `launches explicit package name locally when active package is different`() {
        val decision = normalizer.evaluate(
            goal = "Open com.android.chrome and search Kotlin news",
            currentScreen = screen("com.android.settings"),
        )

        assertTrue(decision is StartNormalizationDecision.LaunchTargetApp)
        val launch = decision as StartNormalizationDecision.LaunchTargetApp
        assertEquals("com.android.chrome", launch.targetAppQuery)
        assertEquals(AgentActionType.OPEN_APP, launch.action.action)
    }

    @Test
    fun `returns AlreadyNormalized when active package already matches target app`() {
        val decision = normalizer.evaluate(
            goal = "Buka Pengaturan lalu cek penyimpanan",
            currentScreen = screen("com.android.settings"),
        )

        assertEquals(StartNormalizationDecision.AlreadyNormalized, decision)
    }

    @Test
    fun `returns HOME locally when active package is DroidPilot and no specific app is targeted`() {
        val decision = normalizer.evaluate(
            goal = "Cari info cuaca hari ini",
            currentScreen = screen(StartStateNormalizer.DROIDPILOT_PACKAGE),
        )

        assertTrue(decision is StartNormalizationDecision.ReturnHome)
        val home = decision as StartNormalizationDecision.ReturnHome
        assertEquals(AgentActionType.HOME, home.action.action)
    }

    @Test
    fun `does not launch app or normalize when active package is in safety blocklist`() {
        val decision = normalizer.evaluate(
            goal = "Buka Chrome",
            currentScreen = screen("com.bca"),
            blockedPackages = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES,
        )

        assertEquals(StartNormalizationDecision.AlreadyNormalized, decision)
    }
}
