package com.aldxynnnn.droidpilot

import android.speech.SpeechRecognizer
import com.aldxynnnn.droidpilot.voice.VoiceInputController
import org.junit.Assert.assertEquals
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
    fun `mapSpeechErrorCode returns clear English error messages`() {
        assertTrue(
            VoiceInputController.mapSpeechErrorCode(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                .contains("RECORD_AUDIO"),
        )
        assertTrue(
            VoiceInputController.mapSpeechErrorCode(SpeechRecognizer.ERROR_NO_MATCH)
                .contains("speech", ignoreCase = true),
        )
    }
}
