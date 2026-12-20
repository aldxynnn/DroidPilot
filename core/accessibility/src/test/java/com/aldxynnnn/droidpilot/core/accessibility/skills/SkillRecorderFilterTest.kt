package com.aldxynnnn.droidpilot.core.accessibility.skills

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillRecorderFilterTest {

    @Test
    fun `ignores systemui and common Android launcher packages`() {
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.android.systemui"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.google.android.apps.nexuslauncher"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.android.launcher3"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.sec.android.app.launcher"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.miui.home"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.oppo.launcher"))
        assertTrue(SkillRecorder.isSystemOrLauncherPackage("com.custom.vendor.launcher"))

        assertFalse(SkillRecorder.isSystemOrLauncherPackage("com.android.settings"))
        assertFalse(SkillRecorder.isSystemOrLauncherPackage("com.android.chrome"))
        assertFalse(SkillRecorder.isSystemOrLauncherPackage("com.whatsapp"))
    }
}
