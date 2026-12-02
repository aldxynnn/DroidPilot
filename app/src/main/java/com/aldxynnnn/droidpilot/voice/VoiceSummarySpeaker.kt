package com.aldxynnnn.droidpilot.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Pembaca ringkasan hasil akhir tugas berbasis [TextToSpeech] pada level Application
 * agar tetap menyelesaikan pembacaan dengan mulus setelah [AgentForegroundService] berhenti.
 */
class VoiceSummarySpeaker(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var isInitializing = false
    private var pendingUtterance: String? = null

    fun speakSummary(rawText: String) {
        val spokenText = formatSpokenSummary(rawText)
        if (spokenText.isEmpty()) return

        runOnMain {
            if (isInitialized && tts != null) {
                speakInternal(spokenText)
                return@runOnMain
            }

            pendingUtterance = spokenText
            if (isInitializing) return@runOnMain

            isInitializing = true
            tts = TextToSpeech(appContext) { status ->
                mainHandler.post {
                    isInitializing = false
                    if (status == TextToSpeech.SUCCESS) {
                        configureLanguage(tts)
                        isInitialized = true
                        val queued = pendingUtterance
                        pendingUtterance = null
                        if (!queued.isNullOrBlank()) {
                            speakInternal(queued)
                        }
                    } else {
                        isInitialized = false
                        pendingUtterance = null
                        runCatching { tts?.shutdown() }
                        tts = null
                    }
                }
            }
        }
    }

    fun stop() {
        runOnMain {
            pendingUtterance = null
            runCatching { tts?.stop() }
        }
    }

    fun shutdown() {
        runOnMain {
            pendingUtterance = null
            isInitialized = false
            isInitializing = false
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
    }

    private fun speakInternal(text: String) {
        val engine = tts ?: return
        runCatching {
            engine.setSpeechRate(1.05f)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
        }
    }

    private fun configureLanguage(engine: TextToSpeech?) {
        if (engine == null) return
        val candidates = listOf(
            Locale.forLanguageTag("id-ID"),
            Locale.getDefault(),
            Locale.US,
        )
        for (locale in candidates) {
            val availability = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (availability != TextToSpeech.LANG_MISSING_DATA &&
                availability != TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                return
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val UTTERANCE_ID = "droidpilot_summary_tts"
        private const val DEFAULT_MAX_CHARS = 240

        private val MARKDOWN_TOKENS_REGEX = Regex("[*`#_~>]+")
        private val BULLET_PREFIX_REGEX = Regex("(?m)^\\s*[-•+]\\s+")
        private val NEWLINE_REGEX = Regex("\\s*\\n+\\s*")
        private val WHITESPACE_REGEX = Regex("\\s+")

        fun formatSpokenSummary(raw: String, maxChars: Int = DEFAULT_MAX_CHARS): String {
            val cleaned = raw
                .replace(BULLET_PREFIX_REGEX, "")
                .replace(MARKDOWN_TOKENS_REGEX, " ")
                .replace(NEWLINE_REGEX, ". ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()

            if (cleaned.length <= maxChars) return cleaned

            val slice = cleaned.substring(0, maxChars)
            val sentenceEnd = slice.lastIndexOfAny(charArrayOf('.', '!', '?'))
            if (sentenceEnd >= maxChars / 2) {
                return slice.substring(0, sentenceEnd + 1).trim()
            }
            val wordEnd = slice.lastIndexOf(' ')
            val clipped = if (wordEnd > maxChars / 2) slice.substring(0, wordEnd) else slice
            return clipped.trimEnd('.', ',', ';', ':', ' ') + "."
        }
    }
}
