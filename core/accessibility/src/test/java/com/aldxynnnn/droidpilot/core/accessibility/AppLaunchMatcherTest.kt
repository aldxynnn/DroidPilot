package com.aldxynnnn.droidpilot.core.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLaunchMatcherTest {

    private val installedApps = listOf(
        LaunchableApp(
            packageName = "com.android.chrome",
            activityName = "com.google.android.apps.chrome.Main",
            activityLabel = "Chrome",
            appLabel = "Chrome",
        ),
        LaunchableApp(
            packageName = "com.chrome.beta",
            activityName = "com.google.android.apps.chrome.Main",
            activityLabel = "Chrome Beta",
            appLabel = "Chrome Beta",
        ),
        LaunchableApp(
            packageName = "com.android.settings",
            activityName = "com.android.settings.Settings",
            activityLabel = "Settings",
            appLabel = "Settings",
        ),
        LaunchableApp(
            packageName = "com.google.android.calculator",
            activityName = "com.android.calculator2.Calculator",
            activityLabel = "Calculator",
            appLabel = "Calculator",
        ),
        LaunchableApp(
            packageName = "com.android.camera2",
            activityName = "com.android.camera.CameraLauncher",
            activityLabel = "Kamera",
            appLabel = "Kamera",
        ),
    )

    @Test
    fun `matches exact package name and case-insensitive app label`() {
        val byPkg = AppLaunchMatcher.findBestMatch(installedApps, "com.android.chrome")
        assertEquals("com.android.chrome", byPkg?.packageName)

        val byLowerLabel = AppLaunchMatcher.findBestMatch(installedApps, "chrome")
        assertEquals("com.android.chrome", byLowerLabel?.packageName)
    }

    @Test
    fun `matches bilingual Indonesian and English app labels`() {
        val pengaturan = AppLaunchMatcher.findBestMatch(installedApps, "Pengaturan")
        assertEquals("com.android.settings", pengaturan?.packageName)

        val kalkulator = AppLaunchMatcher.findBestMatch(installedApps, "Kalkulator")
        assertEquals("com.google.android.calculator", kalkulator?.packageName)

        val camera = AppLaunchMatcher.findBestMatch(installedApps, "Camera")
        assertEquals("com.android.camera2", camera?.packageName)
    }

    @Test
    fun `matches bidirectional partial names like Google Chrome to Chrome`() {
        val match = AppLaunchMatcher.findBestMatch(installedApps, "Google Chrome")
        assertEquals("com.android.chrome", match?.packageName)
    }

    @Test
    fun `returns null for unknown app or blank query`() {
        assertNull(AppLaunchMatcher.findBestMatch(installedApps, "Aplikasi Fiktif XYZ"))
        assertNull(AppLaunchMatcher.findBestMatch(installedApps, "   "))
    }
}
