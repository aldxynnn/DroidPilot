package com.aldxynnnn.droidpilot.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.aldxynnnn.droidpilot.core.agent.voice.LiveVoiceInputPort
import com.aldxynnnn.droidpilot.core.agent.voice.VoiceAcknowledgmentPort

/**
 * Adapter Android native [SpeechRecognizer] untuk [LiveVoiceInputPort] yang dipakai oleh
 * `LiveVoiceSessionController` saat barge-in mid-flight dari Dynamic Pill HUD atau Hub.
 */
class AndroidLiveVoiceInputAdapter(
    context: Context,
) : LiveVoiceInputPort {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var lastPartialText: String = ""
    private var activeSessionToken: Long = 0L

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun startListening(
        languageTag: String,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        runOnMain {
            destroyInternal()
            lastPartialText = ""

            val hasAudioPermission = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudioPermission) {
                onError("Izin mikrofon (RECORD_AUDIO) diperlukan.")
                return@runOnMain
            }

            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrNull()

            if (recognizer == null) {
                onError("Gagal menginisialisasi mikrofon untuk koreksi suara.")
                return@runOnMain
            }

            val sessionToken = ++activeSessionToken
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (activeSessionToken != sessionToken) return
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotEmpty()) {
                            lastPartialText = partial
                            onPartial(partial)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (activeSessionToken != sessionToken) return
                        activeSessionToken++
                        val recognized = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { lastPartialText }
                        destroyInternal()
                        if (recognized.isNotEmpty()) {
                            onFinal(recognized)
                        } else {
                            onError("Suara koreksi tidak terdeteksi.")
                        }
                    }

                    override fun onError(error: Int) {
                        if (activeSessionToken != sessionToken) return
                        activeSessionToken++
                        val fallback = lastPartialText.trim()
                        destroyInternal()
                        if (fallback.isNotEmpty() &&
                            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        ) {
                            onFinal(fallback)
                        } else {
                            onError(VoiceInputController.mapSpeechErrorCode(error))
                        }
                    }
                },
            )

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                if (activeSessionToken == sessionToken) {
                    activeSessionToken++
                    destroyInternal()
                    onError(err.message ?: "Tidak dapat memulai mikrofon koreksi suara.")
                }
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            runCatching { speechRecognizer?.stopListening() }
        }
    }

    override fun cancelListening() {
        runOnMain {
            activeSessionToken++
            destroyInternal()
        }
    }

    private fun destroyInternal() {
        val current = speechRecognizer
        speechRecognizer = null
        if (current != null) {
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

/**
 * Adapter Android [TextToSpeech] melalui [VoiceSummarySpeaker] untuk *Spoken Acknowledgment*
 * barge-in mid-flight.
 */
class AndroidVoiceAcknowledgmentAdapter(
    private val speaker: VoiceSummarySpeaker,
) : VoiceAcknowledgmentPort {
    override fun speakAcknowledgment(text: String) {
        speaker.speakAcknowledgment(text)
    }

    override fun stopSpeaking() {
        speaker.stop()
    }
}
