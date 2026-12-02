package com.aldxynnnn.droidpilot.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class VoiceInputState(
    val isListening: Boolean = false,
    val amplitude: Float = 0f,
    val partialText: String = "",
    val finalText: String? = null,
    val errorMessage: String? = null,
    val languageTag: String = VoiceInputController.DEFAULT_LANGUAGE_TAG,
)

/**
 * Controller perintah suara berbasis Android native [SpeechRecognizer].
 * Mendukung Bahasa Indonesia (`id-ID`) dan Inggris (`en-US`), partial results,
 * serta level amplitudo real-time dari `onRmsChanged` untuk animasi waveform.
 */
class VoiceInputController(
    context: Context,
    private val onBeforeStartListening: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(VoiceInputState())
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var isManualStopping = false
    private var isDestroyed = false

    fun setLanguage(languageTag: String) {
        val normalized = if (languageTag == ENGLISH_LANGUAGE_TAG) ENGLISH_LANGUAGE_TAG else DEFAULT_LANGUAGE_TAG
        _state.update { it.copy(languageTag = normalized) }
    }

    fun startListening(languageTag: String = _state.value.languageTag) {
        runOnMain {
            if (isDestroyed) return@runOnMain
            onBeforeStartListening()

            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _state.update {
                    it.copy(
                        isListening = false,
                        amplitude = 0f,
                        errorMessage = "Layanan pengenalan suara tidak tersedia di perangkat ini.",
                    )
                }
                return@runOnMain
            }

            isManualStopping = false
            destroyRecognizerInternal()

            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrNull()

            if (recognizer == null) {
                _state.update {
                    it.copy(
                        isListening = false,
                        amplitude = 0f,
                        errorMessage = "Gagal menginisialisasi mikrofon pengenalan suara.",
                    )
                }
                return@runOnMain
            }

            speechRecognizer = recognizer
            recognizer.setRecognitionListener(createListener())

            val activeLang = if (languageTag == ENGLISH_LANGUAGE_TAG) ENGLISH_LANGUAGE_TAG else DEFAULT_LANGUAGE_TAG
            _state.update {
                it.copy(
                    isListening = true,
                    amplitude = 0.08f,
                    partialText = "",
                    finalText = null,
                    errorMessage = null,
                    languageTag = activeLang,
                )
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isListening = false,
                        amplitude = 0f,
                        errorMessage = err.message ?: "Tidak dapat memulai pengenalan suara.",
                    )
                }
            }
        }
    }

    fun stopListening() {
        runOnMain {
            if (!state.value.isListening) return@runOnMain
            isManualStopping = true
            runCatching { speechRecognizer?.stopListening() }
            _state.update { it.copy(isListening = false, amplitude = 0f) }
        }
    }

    fun cancel() {
        runOnMain {
            isManualStopping = true
            runCatching { speechRecognizer?.cancel() }
            _state.update {
                it.copy(
                    isListening = false,
                    amplitude = 0f,
                )
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun consumeFinalText() {
        _state.update { it.copy(finalText = null) }
    }

    fun destroy() {
        runOnMain {
            isDestroyed = true
            isManualStopping = true
            destroyRecognizerInternal()
            _state.update { it.copy(isListening = false, amplitude = 0f) }
        }
    }

    private fun destroyRecognizerInternal() {
        val current = speechRecognizer
        speechRecognizer = null
        if (current != null) {
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
    }

    private fun createListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update { it.copy(isListening = true, errorMessage = null) }
        }

        override fun onBeginningOfSpeech() {
            _state.update { it.copy(isListening = true) }
        }

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = normalizeRmsToAmplitude(rmsdB)
            _state.update { current ->
                if (current.isListening) current.copy(amplitude = normalized) else current
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.update { it.copy(isListening = false, amplitude = 0f) }
        }

        override fun onError(error: Int) {
            val wasManual = isManualStopping
            isManualStopping = false
            if (wasManual && (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_NO_MATCH)) {
                _state.update { it.copy(isListening = false, amplitude = 0f) }
                return
            }

            // Jika partial text sudah ada saat ERROR_NO_MATCH / SPEECH_TIMEOUT, pertahankan sebagai hasil.
            val fallbackPartial = _state.value.partialText.trim()
            if (fallbackPartial.isNotEmpty() &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                _state.update {
                    it.copy(
                        isListening = false,
                        amplitude = 0f,
                        finalText = fallbackPartial,
                        partialText = "",
                        errorMessage = null,
                    )
                }
                return
            }

            _state.update {
                it.copy(
                    isListening = false,
                    amplitude = 0f,
                    errorMessage = mapSpeechErrorCode(error),
                )
            }
        }

        override fun onResults(results: Bundle?) {
            isManualStopping = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val recognized = matches?.firstOrNull()?.trim().orEmpty()
                .ifEmpty { _state.value.partialText.trim() }

            _state.update {
                it.copy(
                    isListening = false,
                    amplitude = 0f,
                    partialText = "",
                    finalText = recognized.ifEmpty { null },
                    errorMessage = if (recognized.isEmpty()) "Tidak ada suara yang terdeteksi." else null,
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val partial = matches?.firstOrNull()?.trim().orEmpty()
            if (partial.isNotEmpty()) {
                _state.update { it.copy(partialText = partial) }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        const val DEFAULT_LANGUAGE_TAG = "id-ID"
        const val ENGLISH_LANGUAGE_TAG = "en-US"

        fun normalizeRmsToAmplitude(rmsDb: Float): Float {
            if (!rmsDb.isFinite()) return 0f
            // Android SpeechRecognizer umumnya mengirim nilai rmsdB antara -2 dB (hening) s/d 10+ dB (lantang).
            return ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
        }

        fun mapSpeechErrorCode(errorCode: Int): String {
            return when (errorCode) {
                SpeechRecognizer.ERROR_AUDIO -> "Gagal merekam audio mikrofon."
                SpeechRecognizer.ERROR_CLIENT -> "Sesi suara dibatalkan."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon (RECORD_AUDIO) diperlukan."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Koneksi internet dibutuhkan untuk pengenalan suara."
                SpeechRecognizer.ERROR_NO_MATCH -> "Suara belum jelas tertangkap. Coba ucapkan lagi."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Layanan suara sedang sibuk. Coba sesaat lagi."
                SpeechRecognizer.ERROR_SERVER -> "Server pengenalan suara mengalami gangguan."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tidak ada suara terdengar."
                else -> "Pengenalan suara gagal (kode $errorCode)."
            }
        }
    }
}
