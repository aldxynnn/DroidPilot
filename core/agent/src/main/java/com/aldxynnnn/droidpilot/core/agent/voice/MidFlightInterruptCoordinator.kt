package com.aldxynnnn.droidpilot.core.agent.voice

import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Koordinator atomik untuk **Mid-Flight Voice Interrupt ("True Jarvis" Barge-In)** pada DroidPilot v3.0.
 *
 * Menjamin dua invarian utama:
 * 1. **Atomic Mid-Flight Cancel:** Setiap panggilan [holdForSpeech] atau [triggerBargeIn] langsung
 *    menaikkan generasi eksekusi sehingga aksi yang sedang antre (atau sedang direncanakan LLM)
 *    dibatalkan secara aman **sebelum** menyentuh `UiActionExecutor`.
 * 2. **Live Re-Plan Without Restart:** Menghasilkan [LiveCorrectionContext] (tujuan awal + ringkasan
 *    langkah yang sudah berjalan + instruksi koreksi terbaru + konfirmasi suara singkat) agar
 *    `AgentOrchestrator` langsung melanjutkan dari layar saat ini tanpa mengulang misi dari nol.
 */
class MidFlightInterruptCoordinator(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val generation = AtomicLong(0L)
    private val holdingForSpeech = AtomicBoolean(false)
    private val pendingCorrection = AtomicReference<LiveCorrectionContext?>(null)
    private val currentQueuedActionSummary = AtomicReference<String?>(null)
    private val currentStepNumber = AtomicInteger(0)
    private val wakeSignal = AtomicReference<CompletableDeferred<Unit>?>(null)

    private val _activeCorrection = MutableStateFlow<LiveCorrectionContext?>(null)
    val activeCorrection: StateFlow<LiveCorrectionContext?> = _activeCorrection.asStateFlow()

    private val _isHoldingForSpeech = MutableStateFlow(false)
    val isHoldingForSpeech: StateFlow<Boolean> = _isHoldingForSpeech.asStateFlow()

    fun reset() {
        generation.incrementAndGet()
        holdingForSpeech.set(false)
        pendingCorrection.set(null)
        currentQueuedActionSummary.set(null)
        currentStepNumber.set(0)
        _activeCorrection.value = null
        _isHoldingForSpeech.value = false
        signalWakeup()
    }

    /**
     * Membuka jendela eksekusi atomik untuk langkah [stepNumber].
     * Mengembalikan token generasi yang wajib diverifikasi melalui [isFlightValid]
     * tepat sebelum `actionExecutor.execute(...)`.
     */
    fun beginFlightWindow(
        stepNumber: Int,
        queuedActionSummary: String? = null,
    ): Long {
        currentStepNumber.set(stepNumber)
        currentQueuedActionSummary.set(queuedActionSummary)
        return generation.get()
    }

    /**
     * Mencatat ringkasan aksi yang sedang mengantre untuk dieksekusi pada langkah aktif.
     */
    fun markQueuedAction(actionSummary: String?) {
        currentQueuedActionSummary.set(actionSummary)
    }

    /**
     * Menahan eksekusi langkah yang sedang antre begitu pengguna mulai berbicara
     * (menekan tombol *Potong & Koreksi* atau memicu mode Live Voice).
     */
    fun holdForSpeech(): Long {
        holdingForSpeech.set(true)
        _isHoldingForSpeech.value = true
        val newGen = generation.incrementAndGet()
        signalWakeup()
        return newGen
    }

    /**
     * Melepas status tahan apabila pengguna membatalkan mikrofon tanpa memberi koreksi.
     */
    fun releaseSpeechHold() {
        holdingForSpeech.set(false)
        _isHoldingForSpeech.value = false
        signalWakeup()
    }

    /**
     * Mengembalikan `true` hanya bila token generasi langkah masih berlaku, tidak sedang ditahan
     * untuk penangkapan suara, dan belum ada koreksi mid-flight yang masuk.
     */
    fun isFlightValid(flightToken: Long): Boolean {
        return !holdingForSpeech.get() &&
            pendingCorrection.get() == null &&
            generation.get() == flightToken
    }

    fun isStepCancelled(flightToken: Long): Boolean = !isFlightValid(flightToken)

    fun hasPendingInterrupt(): Boolean = pendingCorrection.get() != null

    /**
     * Memicu barge-in suara secara atomik: membatalkan aksi yang sedang antre dan menyiapkan
     * [LiveCorrectionContext] lengkap untuk re-plan instan di layar saat ini.
     */
    fun triggerBargeIn(
        originalGoal: String,
        history: List<StepHistoryItem>,
        correctionText: String,
        currentStep: Int = currentStepNumber.get(),
        queuedActionOverride: String? = null,
    ): LiveCorrectionContext? {
        val cleanCorrection = correctionText.trim()
        if (cleanCorrection.isEmpty()) return null

        val cancelledAction = queuedActionOverride ?: currentQueuedActionSummary.getAndSet(null)
        val abortToHome = detectAbortToHome(cleanCorrection)
        val targetHint = extractTargetHint(cleanCorrection)
        val spokenAck = buildSpokenAcknowledgment(
            correctionText = cleanCorrection,
            isAbortToHome = abortToHome,
            targetHint = targetHint,
        )

        val context = LiveCorrectionContext(
            originalGoal = originalGoal.trim(),
            completedSteps = summarizeHistory(history),
            correctionInstruction = cleanCorrection,
            spokenAcknowledgment = spokenAck,
            interruptedStepNumber = currentStep.coerceAtLeast(0),
            interruptedAtEpochMs = clock(),
            cancelledQueuedAction = cancelledAction,
            isAbortToHome = abortToHome,
            targetHint = targetHint,
        )

        holdingForSpeech.set(false)
        _isHoldingForSpeech.value = false
        pendingCorrection.set(context)
        generation.incrementAndGet()
        _activeCorrection.value = context
        signalWakeup()
        return context
    }

    /**
     * Mengambil dan mengonsumsi [LiveCorrectionContext] tertunda secara atomik untuk disuntikkan
     * ke siklus perencanaan berikutnya.
     */
    fun consumePendingCorrection(): LiveCorrectionContext? {
        return pendingCorrection.getAndSet(null)
    }

    /**
     * Jeda antar langkah yang dapat dibangunkan secara instan (<1 ms) saat terjadi barge-in suara.
     */
    suspend fun awaitInterruptibleDelay(delayMs: Long, flightToken: Long) {
        if (delayMs <= 0L || !isFlightValid(flightToken)) return

        val signal = CompletableDeferred<Unit>()
        wakeSignal.getAndSet(signal)?.complete(Unit)

        if (!isFlightValid(flightToken)) {
            wakeSignal.compareAndSet(signal, null)
            return
        }

        try {
            withTimeoutOrNull(delayMs) {
                signal.await()
            }
        } finally {
            wakeSignal.compareAndSet(signal, null)
        }
    }

    private fun signalWakeup() {
        wakeSignal.getAndSet(null)?.complete(Unit)
    }

    companion object {
        const val LIVE_VOICE_CORRECTION_MARKER = "[LIVE_VOICE_CORRECTION]"

        private val ABORT_HOME_PHRASES = listOf(
            "kembali ke halaman awal",
            "balik ke halaman awal",
            "kembali ke beranda",
            "balik ke beranda",
            "kembali ke home",
            "pulang ke home",
            "batal semua",
            "batalkan semua",
            "batal, kembali",
            "batal kembali",
            "cancel and go home",
            "abort and go home",
            "return home",
            "go back home",
        )

        private val OPTION_EXTRACTION_REGEX = Regex(
            pattern = """(?:pilih(?:\s+yang)?|ganti(?:\s+ke)?(?:\s+yang)?|beralih(?:\s+ke)?|pakai(?:\s+yang)?|ambil(?:\s+yang)?|switch\s+to|pick|select|choose)\s+(.+)""",
            option = RegexOption.IGNORE_CASE,
        )

        private val COLOR_PREFIX_REGEX = Regex(
            pattern = """^(?:warna|color|varian|variant|opsi|option|tipe|type)\s+""",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRAILING_PUNCTUATION_REGEX = Regex("""[.!?,;:\s]+$""")
        private val WHITESPACE_REGEX = Regex("""\s+""")

        fun detectAbortToHome(correctionText: String): Boolean {
            val normalized = correctionText.trim().lowercase().replace(WHITESPACE_REGEX, " ")
            if (normalized.isEmpty()) return false
            if (ABORT_HOME_PHRASES.any { normalized.contains(it) }) return true
            val hasCancelWord = normalized.contains("batal") || normalized.contains("cancel") || normalized.contains("abort")
            val hasHomeWord = normalized.contains("halaman awal") || normalized.contains("beranda") || normalized.contains("home")
            return hasCancelWord && hasHomeWord
        }

        fun extractTargetHint(correctionText: String): String? {
            val clean = correctionText.trim().replace(WHITESPACE_REGEX, " ")
            if (clean.isEmpty()) return null
            val match = OPTION_EXTRACTION_REGEX.find(clean) ?: return null
            val rawPhrase = match.groupValues[1]
                .replace(TRAILING_PUNCTUATION_REGEX, "")
                .trim()
            if (rawPhrase.isEmpty()) return null

            val simplified = rawPhrase
                .replace(COLOR_PREFIX_REGEX, "")
                .trim()
                .take(48)
            return simplified.ifEmpty { rawPhrase.take(48) }
        }

        fun buildSpokenAcknowledgment(
            correctionText: String,
            isAbortToHome: Boolean = detectAbortToHome(correctionText),
            targetHint: String? = extractTargetHint(correctionText),
        ): String {
            if (isAbortToHome) {
                return "Siap, batal dan kembali ke halaman awal."
            }
            if (!targetHint.isNullOrBlank()) {
                return "Siap, beralih ke opsi $targetHint."
            }
            val concise = correctionText.trim()
                .replace(WHITESPACE_REGEX, " ")
                .replace(TRAILING_PUNCTUATION_REGEX, "")
                .take(54)
            return if (concise.isNotEmpty()) {
                "Siap, menyesuaikan arah ke $concise."
            } else {
                "Siap, menyesuaikan rencana langkah berikutnya."
            }
        }

        fun summarizeHistory(
            history: List<StepHistoryItem>,
            maxItems: Int = 5,
        ): List<String> {
            return history.takeLast(maxItems).map { item ->
                val detail = item.text?.takeIf { it.isNotBlank() }?.let { " '$it'" }.orEmpty()
                val nodePart = item.targetNodeId?.let { " #$it" }.orEmpty()
                val statusPart = if (item.succeeded) "OK" else "FAILED"
                "Step ${item.stepNumber} [${item.packageName}]: ${item.action.name}$nodePart$detail ($statusPart)"
            }
        }
    }
}
