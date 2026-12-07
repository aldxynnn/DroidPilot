package com.aldxynnnn.droidpilot.core.agent.guardian

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.GuardianSeverity
import com.aldxynnnn.droidpilot.core.model.GuardianThreatType
import com.aldxynnnn.droidpilot.core.model.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuardianEngineTest {

    @Test
    fun `detects critical APK sideload triggered from WhatsApp into PackageInstaller at zero tokens`() {
        val engine = ScreenGuardianEngine(clock = { 1_740_000_000_000L })
        val installerScreen = CompressedScreen(
            packageName = "com.google.android.packageinstaller",
            timestamp = 1_740_000_000_000L,
            screenHash = "apk-install-wa",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Apakah Anda ingin menginstal aplikasi ini?"),
                UiNode(id = 2, role = "TextView", text = "Undangan_Pernikahan.apk"),
                UiNode(id = 3, role = "Button", text = "Instal", clickable = true),
            ),
        )

        val alert = engine.inspectScreen(
            screen = installerScreen,
            previousPackageName = "com.whatsapp",
        )

        assertNotNull(alert)
        assertEquals(GuardianThreatType.APK_SIDELOAD, alert!!.threatType)
        assertEquals(GuardianSeverity.CRITICAL, alert.severity)
        assertEquals("com.google.android.packageinstaller", alert.packageName)
        assertEquals("com.whatsapp", alert.sourcePackage)
    }

    @Test
    fun `detects coerced OTP PIN CVV phishing and guarantees sensitive codes NEVER leak into alert or telemetry`() {
        val engine = ScreenGuardianEngine(clock = { 1_740_000_000_000L })
        val phishingScreen = CompressedScreen(
            packageName = "com.whatsapp",
            timestamp = 1_740_000_000_000L,
            screenHash = "wa-otp-phish",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "TextView",
                    text = "CS Resmi: Segera kirim kode OTP 482910 dan PIN ATM 654321 serta CVV 987 atau akun diblokir!",
                ),
                UiNode(id = 2, role = "EditText", text = "482910", editable = true),
            ),
        )

        val alert = engine.inspectScreen(phishingScreen)
        assertNotNull(alert)
        assertEquals(GuardianThreatType.OTP_PIN_PHISHING, alert!!.threatType)
        assertEquals(GuardianSeverity.CRITICAL, alert.severity)

        val telemetryPayload = GuardianSanitizer.toSafeTelemetryPayload(alert)
        val combinedSerialized = listOf(
            alert.title,
            alert.description,
            alert.safeActionHint,
            telemetryPayload.title,
            telemetryPayload.reason,
            telemetryPayload.packageName,
        ).joinToString(" ")

        // STRICT PRIVACY INVARIANT: sensitive OTP / PIN / CVV digits must NEVER appear anywhere!
        assertFalse("OTP digits must never leak", combinedSerialized.contains("482910"))
        assertFalse("PIN digits must never leak", combinedSerialized.contains("654321"))
        assertFalse("CVV digits must never leak", combinedSerialized.contains("987"))
    }

    @Test
    fun `detects urgent transfer social engineering scam without leaking account numbers`() {
        val engine = ScreenGuardianEngine(clock = { 1_740_000_000_000L })
        val scamScreen = CompressedScreen(
            packageName = "com.google.android.apps.messaging",
            timestamp = 1_740_000_000_000L,
            screenHash = "sms-urgent-transfer",
            nodes = listOf(
                UiNode(
                    id = 1,
                    role = "TextView",
                    text = "DARURAT! Anak Anda masuk rumah sakit, segera transfer Rp 5000000 ke rekening 1420099887766 sekarang juga dalam 5 menit!",
                ),
            ),
        )

        val alert = engine.inspectScreen(scamScreen)
        assertNotNull(alert)
        assertEquals(GuardianThreatType.URGENT_TRANSFER_SCAM, alert!!.threatType)
        assertEquals(GuardianSeverity.HIGH, alert.severity)
        assertFalse(alert.description.contains("1420099887766"))
        assertFalse(alert.description.contains("5000000"))
    }

    @Test
    fun `dismissOnce suppresses exact screenHash once while staying armed for new screens`() {
        val engine = ScreenGuardianEngine(clock = { 1_740_000_000_000L })
        val apkScreen1 = CompressedScreen(
            packageName = "com.google.android.packageinstaller",
            timestamp = 1_740_000_000_000L,
            screenHash = "hash-1",
            nodes = listOf(UiNode(id = 1, role = "TextView", text = "Install Resi_Paket.apk")),
        )
        val apkScreen2 = apkScreen1.copy(screenHash = "hash-2")

        val firstAlert = engine.inspectScreen(apkScreen1, previousPackageName = "com.android.chrome")
        assertNotNull(firstAlert)

        engine.dismissOnce(firstAlert!!)
        assertNull(
            "Same screenHash + threatType must be suppressed after Abaikan Sekali",
            engine.inspectScreen(apkScreen1, previousPackageName = "com.android.chrome"),
        )

        val secondAlert = engine.inspectScreen(apkScreen2, previousPackageName = "com.android.chrome")
        assertNotNull("New screenHash MUST still trigger Guardian Shield", secondAlert)
        assertEquals(GuardianThreatType.APK_SIDELOAD, secondAlert!!.threatType)
    }

    @Test
    fun `benign screens, Play Store, and host DroidPilot app produce zero false positives`() {
        val engine = ScreenGuardianEngine(hostPackageName = "com.aldxynnnn.droidpilot")

        val benignChat = CompressedScreen(
            packageName = "com.whatsapp",
            timestamp = 1_740_000_000_000L,
            screenHash = "normal-chat",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Halo bro, jadi makan siang jam 12?"),
                UiNode(id = 2, role = "Button", text = "Kirim", clickable = true),
            ),
        )
        val playStore = CompressedScreen(
            packageName = "com.android.vending",
            timestamp = 1_740_000_000_000L,
            screenHash = "play-store",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Install", clickable = true)),
        )
        val droidPilotOwnUi = CompressedScreen(
            packageName = "com.aldxynnnn.droidpilot",
            timestamp = 1_740_000_000_000L,
            screenHash = "self-settings",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Zero-Token Screen Guardian: proteksi OTP PIN CVV dan .apk"),
            ),
        )

        assertNull(engine.inspectScreen(benignChat))
        assertNull(engine.inspectScreen(playStore, previousPackageName = "com.android.chrome"))
        assertNull(engine.inspectScreen(droidPilotOwnUi))
    }

    @Test
    fun `GuardianSanitizer redacts numeric secrets, card numbers, and labeled OTP PIN CVV tokens`() {
        val raw = "Warning OTP: 918273 PIN=445566 CVV 321 card 4111-2222-3333-4444"
        val sanitized = GuardianSanitizer.sanitizeMetadata(raw)

        assertFalse(sanitized.contains("918273"))
        assertFalse(sanitized.contains("445566"))
        assertFalse(sanitized.contains("321"))
        assertFalse(sanitized.contains("4111-2222-3333-4444"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }
}
