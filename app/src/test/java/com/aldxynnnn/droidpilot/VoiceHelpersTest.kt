package com.aldxynnnn.droidpilot

import android.speech.SpeechRecognizer
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.overlay.HudVoiceButtonPolicy
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import com.aldxynnnn.droidpilot.voice.VoiceSummarySpeaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceHelpersTest {

    @Test
    fun `normalizeRmsToAmplitude clamps negative and high rms values to 0f_1f`() {
        assertEquals(0f, VoiceInputController.normalizeRmsToAmplitude(-5f), 0.001f)
        assertEquals(0f, VoiceInputController.normalizeRmsToAmplitude(-2f), 0.001f)
        assertEquals(0.5f, VoiceInputController.normalizeRmsToAmplitude(4f), 0.001f)
        assertEquals(1f, VoiceInputController.normalizeRmsToAmplitude(10f), 0.001f)
        assertEquals(1f, VoiceInputController.normalizeRmsToAmplitude(25f), 0.001f)
        assertEquals(0f, VoiceInputController.normalizeRmsToAmplitude(Float.NaN), 0.001f)
    }

    @Test
    fun `mapSpeechErrorCode returns user-friendly Indonesian messages`() {
        assertTrue(
            VoiceInputController.mapSpeechErrorCode(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                .contains("RECORD_AUDIO"),
        )
        assertTrue(
            VoiceInputController.mapSpeechErrorCode(SpeechRecognizer.ERROR_NO_MATCH)
                .contains("Suara"),
        )
    }

    @Test
    fun `formatSpokenSummary strips markdown and limits length cleanly`() {
        val raw = "**Ringkasan:**\n- Baterai: `85%`\n- Storage tersisa: *42 GB*"
        val formatted = VoiceSummarySpeaker.formatSpokenSummary(raw, maxChars = 120)
        assertFalse(formatted.contains("*"))
        assertFalse(formatted.contains("`"))
        assertTrue(formatted.contains("85%"))
        assertTrue(formatted.contains("42 GB"))

        val longText = "Ini kalimat pertama yang cukup panjang untuk diuji. " +
            "Kalimat kedua menambahkan detail tambahan yang membuat teks melewati batas karakter yang diizinkan."
        val clipped = VoiceSummarySpeaker.formatSpokenSummary(longText, maxChars = 70)
        assertTrue(clipped.length <= 70)
        assertTrue(clipped.endsWith("."))
    }

    @Test
    fun `HudVoiceButtonPolicy keeps Kirim label while listening and hides button when liveVoiceBargeInEnabled is false`() {
        val listeningRunning = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = true,
            isVoiceBargeInListening = true,
            status = AgentState.RUNNING,
            hasComparisonCard = false,
            isRecordingMode = false,
        )
        assertTrue(listeningRunning.visible)
        assertEquals("Kirim", listeningRunning.label)

        val listeningWaitingConfirm = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = true,
            isVoiceBargeInListening = true,
            status = AgentState.WAITING_CONFIRMATION,
            hasComparisonCard = false,
            isRecordingMode = false,
        )
        assertTrue(listeningWaitingConfirm.visible)
        assertEquals("Kirim", listeningWaitingConfirm.label)

        val idleRunning = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = true,
            isVoiceBargeInListening = false,
            status = AgentState.RUNNING,
            hasComparisonCard = false,
            isRecordingMode = false,
        )
        assertTrue(idleRunning.visible)
        assertEquals("Potong", idleRunning.label)

        val disabledInSettings = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = false,
            isVoiceBargeInListening = false,
            status = AgentState.RUNNING,
            hasComparisonCard = false,
            isRecordingMode = false,
        )
        assertFalse(disabledInSettings.visible)

        val guidingMode = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = true,
            isVoiceBargeInListening = false,
            status = AgentState.GUIDING,
            hasComparisonCard = false,
            isRecordingMode = false,
        )
        assertFalse(guidingMode.visible)
    }
}
