package com.aldxynnnn.droidpilot.core.accessibility

import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        LaunchableApp(
            packageName = "com.bca",
            activityName = "com.bca.MainActivity",
            activityLabel = "BCA mobile",
            appLabel = "BCA mobile",
        ),
        LaunchableApp(
            packageName = "id.dana",
            activityName = "id.dana.HomeActivity",
            activityLabel = "DANA",
            appLabel = "DANA",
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

    @Test
    fun `resolveLaunchTarget blocks OPEN_APP bypass when friendly app label resolves to blocklisted package`() {
        val blocked = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES + setOf("com.android.settings")
        val isBlocked: (String) -> Boolean = { pkg -> pkg.trim().lowercase() in blocked }

        val danaResolution = AppLaunchMatcher.resolveLaunchTarget(
            rawQuery = "DANA",
            directPackageResolver = { null },
            launchableAppsProvider = { installedApps },
            isPackageBlocked = isBlocked,
        )
        assertTrue("Expected DANA label to be blocked after resolving to id.dana", danaResolution is OpenAppResolution.Blocked)
        assertEquals("id.dana", (danaResolution as OpenAppResolution.Blocked).packageName)

        val bcaResolution = AppLaunchMatcher.resolveLaunchTarget(
            rawQuery = "BCA mobile",
            directPackageResolver = { null },
            launchableAppsProvider = { installedApps },
            isPackageBlocked = isBlocked,
        )
        assertTrue("Expected BCA mobile label to be blocked after resolving to com.bca", bcaResolution is OpenAppResolution.Blocked)
        assertEquals("com.bca", (bcaResolution as OpenAppResolution.Blocked).packageName)

        val settingsAliasResolution = AppLaunchMatcher.resolveLaunchTarget(
            rawQuery = "Pengaturan",
            directPackageResolver = { null },
            launchableAppsProvider = { emptyList() },
            isPackageBlocked = isBlocked,
        )
        assertTrue("Expected Settings alias to be blocked when com.android.settings is blocklisted", settingsAliasResolution is OpenAppResolution.Blocked)
        assertEquals("com.android.settings", (settingsAliasResolution as OpenAppResolution.Blocked).packageName)

        val allowedResolution = AppLaunchMatcher.resolveLaunchTarget(
            rawQuery = "Chrome",
            directPackageResolver = { null },
            launchableAppsProvider = { installedApps },
            isPackageBlocked = isBlocked,
        )
        assertTrue(allowedResolution is OpenAppResolution.LaunchPackage)
        assertEquals("com.android.chrome", (allowedResolution as OpenAppResolution.LaunchPackage).packageName)
    }
}
