package com.aldxynnnn.droidpilot.core.agent.voice

import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * Port abstrak input suara untuk [LiveVoiceSessionController] agar mudah dihubungkan ke
 * Android `VoiceInputController` di modul `:app` sekaligus 100% dapat diuji dengan JUnit murni.
 */
interface LiveVoiceInputPort {
    fun isAvailable(): Boolean

    fun startListening(
        languageTag: String,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    )

    fun stopListening()

    fun cancelListening()
}

/**
 * Port abstrak umpan balik suara singkat (*Spoken Acknowledgment*) via Android `TextToSpeech`.
 */
interface VoiceAcknowledgmentPort {
    fun speakAcknowledgment(text: String)
    fun stopSpeaking()
}

/**
 * Port abstrak ke `AgentOrchestrator` untuk menahan langkah antre dan menyuntikkan koreksi mid-flight.
 */
interface InterruptibleAgentPort {
    fun isAgentActive(): Boolean
    fun beginVoiceBargeInListen()
    fun cancelVoiceBargeInListen()
    fun interruptMidFlight(correctionText: String): LiveCorrectionContext?
}

/**
 * State reaktif sesi Live Voice Co-Pilot ("True Jarvis" Barge-In).
 */
data class LiveVoiceSessionState(
    val isLiveModeEnabled: Boolean = true,
    val isListeningForCorrection: Boolean = false,
    val partialTranscript: String = "",
    val lastCorrection: LiveCorrectionContext? = null,
    val lastSpokenAcknowledgment: String? = null,
    val lastError: String? = null,
    val interruptCount: Int = 0,
    val languageTag: String = DEFAULT_LANGUAGE_TAG,
) {
    companion object {
        const val DEFAULT_LANGUAGE_TAG = "id-ID"
    }
}

/**
 * Pengontrol sesi **Interruptible Live Voice Co-Pilot** (DroidPilot v3.0):
 * - Menghentikan TTS yang sedang berbicara agar barge-in terasa instan.
 * - Menahan aksi antre secara atomik di `AgentOrchestrator` begitu pengguna menekan **Potong & Koreksi**.
 * - Mengirim transkrip koreksi suara ke [InterruptibleAgentPort.interruptMidFlight] untuk re-plan
 *   langsung di layar saat ini tanpa mengulang misi dari nol.
 * - Mengucapkan konfirmasi suara singkat via [VoiceAcknowledgmentPort.speakAcknowledgment].
 */
class LiveVoiceSessionController(
    private val voiceInput: LiveVoiceInputPort,
    private val voiceSpeaker: VoiceAcknowledgmentPort,
    private val agentPort: InterruptibleAgentPort,
) {
    private val _state = MutableStateFlow(LiveVoiceSessionState())
    val state: StateFlow<LiveVoiceSessionState> = _state.asStateFlow()

    private val listenSessionCounter = AtomicLong(0L)

    fun setLiveModeEnabled(enabled: Boolean) {
        _state.update {
            it.copy(
                isLiveModeEnabled = enabled,
                lastError = if (enabled) it.lastError else null,
            )
        }
        if (!enabled && _state.value.isListeningForCorrection) {
            cancelBargeInCapture()
        }
    }

    fun setLanguageTag(languageTag: String) {
        val clean = languageTag.trim().ifEmpty { LiveVoiceSessionState.DEFAULT_LANGUAGE_TAG }
        _state.update { it.copy(languageTag = clean) }
    }

    /**
     * Memulai penangkapan suara mid-flight dari Dynamic Pill HUD atau mode Live Voice.
     * Mengembalikan `true` jika mikrofon aktif menangkap koreksi.
     */
    fun beginBargeInCapture(languageTag: String = _state.value.languageTag): Boolean {
        if (!_state.value.isLiveModeEnabled) {
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    partialTranscript = "",
                    lastError = "Live Voice Barge-In dinonaktifkan di Settings.",
                )
            }
            return false
        }

        if (!agentPort.isAgentActive()) {
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    lastError = "Tidak ada misi aktif untuk dipotong.",
                )
            }
            return false
        }

        voiceSpeaker.stopSpeaking()
        agentPort.beginVoiceBargeInListen()

        if (!voiceInput.isAvailable()) {
            agentPort.cancelVoiceBargeInListen()
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    lastError = "Layanan pengenalan suara tidak tersedia di perangkat ini.",
                )
            }
            return false
        }

        val sessionId = listenSessionCounter.incrementAndGet()
        val activeLang = languageTag.trim().ifEmpty { LiveVoiceSessionState.DEFAULT_LANGUAGE_TAG }
        _state.update {
            it.copy(
                isListeningForCorrection = true,
                partialTranscript = "",
                lastError = null,
                languageTag = activeLang,
            )
        }

        voiceInput.startListening(
            languageTag = activeLang,
            onPartial = { partial ->
                if (listenSessionCounter.get() != sessionId) return@startListening
                _state.update { current ->
                    if (current.isListeningForCorrection) {
                        current.copy(partialTranscript = partial)
                    } else {
                        current
                    }
                }
            },
            onFinal = { finalTranscript ->
                if (listenSessionCounter.get() != sessionId) return@startListening
                listenSessionCounter.incrementAndGet()
                submitSpokenCorrection(finalTranscript)
            },
            onError = { errorMsg ->
                if (listenSessionCounter.get() != sessionId) return@startListening
                listenSessionCounter.incrementAndGet()
                agentPort.cancelVoiceBargeInListen()
                _state.update {
                    it.copy(
                        isListeningForCorrection = false,
                        partialTranscript = "",
                        lastError = errorMsg,
                    )
                }
            },
        )
        return true
    }

    /**
     * Menyelesaikan sesi tangkap suara saat pengguna menekan tombol **Kirim** di Dynamic Pill HUD:
     * - Jika transkrip parsial sudah tersedia, langsung hentikan mikrofon dan kirim koreksi secara instan.
     * - Jika transkrip parsial belum masuk, panggil [LiveVoiceInputPort.stopListening] agar recognizer
     *   segera memfinalisasi audio menjadi `onFinal` (atau `onError` bila hening).
     */
    fun finishBargeInCapture(speakConfirmation: Boolean = true): Boolean {
        val current = _state.value
        if (!current.isListeningForCorrection) return false

        val partial = current.partialTranscript.trim()
        if (partial.isNotEmpty()) {
            listenSessionCounter.incrementAndGet()
            voiceInput.cancelListening()
            return submitSpokenCorrection(partial, speakConfirmation = speakConfirmation) != null
        }

        voiceInput.stopListening()
        return true
    }

    /**
     * Menyuntikkan instruksi koreksi suara langsung ke agen yang sedang berjalan
     * dan membacakan konfirmasi singkat via TTS.
     */
    fun submitSpokenCorrection(
        rawTranscript: String,
        speakConfirmation: Boolean = true,
    ): LiveCorrectionContext? {
        if (!_state.value.isLiveModeEnabled) {
            agentPort.cancelVoiceBargeInListen()
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    partialTranscript = "",
                    lastError = "Live Voice Barge-In dinonaktifkan di Settings.",
                )
            }
            return null
        }

        val clean = rawTranscript.trim()
        if (clean.isEmpty()) {
            agentPort.cancelVoiceBargeInListen()
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    partialTranscript = "",
                    lastError = "Koreksi suara kosong.",
                )
            }
            return null
        }

        voiceSpeaker.stopSpeaking()
        val correction = agentPort.interruptMidFlight(clean)
        if (correction == null) {
            agentPort.cancelVoiceBargeInListen()
            _state.update {
                it.copy(
                    isListeningForCorrection = false,
                    partialTranscript = "",
                    lastError = "Agen tidak dalam status aktif untuk dikoreksi.",
                )
            }
            return null
        }

        _state.update { current ->
            current.copy(
                isListeningForCorrection = false,
                partialTranscript = "",
                lastCorrection = correction,
                lastSpokenAcknowledgment = correction.spokenAcknowledgment,
                lastError = null,
                interruptCount = current.interruptCount + 1,
            )
        }

        if (speakConfirmation) {
            voiceSpeaker.speakAcknowledgment(correction.spokenAcknowledgment)
        }
        return correction
    }

    fun cancelBargeInCapture() {
        listenSessionCounter.incrementAndGet()
        voiceInput.cancelListening()
        agentPort.cancelVoiceBargeInListen()
        _state.update {
            it.copy(
                isListeningForCorrection = false,
                partialTranscript = "",
            )
        }
    }

    fun reportError(message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        _state.update {
            it.copy(
                isListeningForCorrection = false,
                partialTranscript = "",
                lastError = clean,
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }
}
