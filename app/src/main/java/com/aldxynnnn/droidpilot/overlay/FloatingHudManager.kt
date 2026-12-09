package com.aldxynnnn.droidpilot.overlay

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.GuardianSeverity
import com.aldxynnnn.droidpilot.core.model.ResearchComparisonReport
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import kotlin.math.roundToInt

/**
 * Callback aksi agen untuk satu instance [FloatingHudManager] terpusat yang digunakan bersama
 * oleh `AgentForegroundService` dan `ScreenGuardianMonitor`.
 */
data class AgentHudCallbacks(
    val onPauseResume: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDeny: () -> Unit = {},
    val onCopilotRescan: () -> Unit = {},
    val onCopilotDone: () -> Unit = onStop,
    val onOpenResearchSource: (ResearchFinding) -> Unit = {},
    val onDismissComparison: () -> Unit = onStop,
    val onFinishRecording: () -> Unit = {},
    val onCancelRecording: () -> Unit = onStop,
    val onVoiceInterrupt: () -> Unit = {},
)

/**
 * Spesifikasi deterministik (pure JVM) untuk visibilitas dan label tombol Voice Barge-In di Dynamic Pill HUD.
 */
data class VoiceInterruptButtonSpec(
    val visible: Boolean,
    val label: String,
)

object HudVoiceButtonPolicy {
    const val LABEL_START = "Potong"
    const val LABEL_SEND = "Kirim"

    fun resolve(
        isVoiceBargeInEnabled: Boolean,
        isVoiceBargeInListening: Boolean,
        status: AgentState,
        hasComparisonCard: Boolean,
        isRecordingMode: Boolean,
    ): VoiceInterruptButtonSpec {
        val allowedInCurrentState = !isRecordingMode &&
            !hasComparisonCard &&
            status != AgentState.GUIDING &&
            (status == AgentState.RUNNING ||
                status == AgentState.PAUSED ||
                status == AgentState.WAITING_CONFIRMATION)
        val visible = isVoiceBargeInEnabled && allowedInCurrentState
        val label = if (isVoiceBargeInListening) LABEL_SEND else LABEL_START
        return VoiceInterruptButtonSpec(visible = visible, label = label)
    }
}

/**
 * Mengelola **Floating Dynamic Pill HUD** tunggal menggunakan [WindowManager] (`TYPE_APPLICATION_OVERLAY`).
 *
 * Desain *Tactile Flagship* (obsidian `#111318` + satu warna aksen tegas `#38BDF8`):
 * - Menampilkan fase real-time: `Observing`, `Fast Local`, `AI Planning`, `Guiding`, `Researching`, `Recording`, `Recovering`, `Safety Pause`
 * - Menampilkan kartu panduan Co-Pilot saat `AgentState.GUIDING`
 * - Menampilkan kartu Safety Gate saat `AgentState.WAITING_CONFIRMATION`
 * - **v1.5 Skill Recording Pill**: merekam interaksi Teach-by-Showing dengan tombol Simpan & Batal
 * - **v1.5 Floating Comparison Card**: menampilkan hasil riset lintas aplikasi dengan label *Top Pick*,
 *   ringkasan perbandingan, serta tombol **Buka Sumber** dan **Tutup**.
 * - **v3.0 Single Overlay Coordination**: berbagi satu jendela overlay antara misi agen aktif
 *   dan kartu peringatan `ScreenGuardianMonitor` agar tidak pernah menumpuk.
 */
class FloatingHudManager(
    context: Context,
    onPauseResume: () -> Unit = {},
    onStop: () -> Unit = {},
    onConfirm: () -> Unit = {},
    onDeny: () -> Unit = {},
    onCopilotRescan: () -> Unit = {},
    onCopilotDone: () -> Unit = onStop,
    onOpenResearchSource: (ResearchFinding) -> Unit = {},
    onDismissComparison: () -> Unit = onStop,
    onFinishRecording: () -> Unit = {},
    onCancelRecording: () -> Unit = onStop,
    onVoiceInterrupt: () -> Unit = {},
    onGuardianSafeReturn: () -> Unit = {},
    onGuardianDismissOnce: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var agentCallbacks: AgentHudCallbacks = AgentHudCallbacks(
        onPauseResume = onPauseResume,
        onStop = onStop,
        onConfirm = onConfirm,
        onDeny = onDeny,
        onCopilotRescan = onCopilotRescan,
        onCopilotDone = onCopilotDone,
        onOpenResearchSource = onOpenResearchSource,
        onDismissComparison = onDismissComparison,
        onFinishRecording = onFinishRecording,
        onCancelRecording = onCancelRecording,
        onVoiceInterrupt = onVoiceInterrupt,
    )

    @Volatile
    private var guardianSafeReturnCallback: () -> Unit = onGuardianSafeReturn

    @Volatile
    private var guardianDismissOnceCallback: () -> Unit = onGuardianDismissOnce

    private var rootContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private var isRecordingMode = false
    private var isAgentHudVisible = false
    private var isVoiceBargeInEnabled = true
    private var isVoiceBargeInListening = false
    private var activeVoicePartialText = ""
    private var activeVoiceErrorText: String? = null
    private var clearVoiceErrorRunnable: Runnable? = null
    private var lastRenderedAgentState: AgentRunUiState? = null
    private var lastRenderedHasComparison = false
    private var activeGuardianAlert: GuardianAlert? = null
    private var activeComparisonReport: ResearchComparisonReport? = null
    private var selectedFindingIndex: Int = 0

    private lateinit var pillRow: LinearLayout
    private lateinit var pulseOrbContainer: FrameLayout
    private lateinit var pulseHaloView: View
    private lateinit var pulseDotView: View
    private lateinit var phaseBadgeText: TextView
    private lateinit var stepBadgeText: TextView
    private lateinit var statusText: TextView
    private lateinit var voiceInterruptButton: Button
    private lateinit var pauseResumeButton: Button
    private lateinit var stopButton: Button
    private var pulseAnimator: ObjectAnimator? = null

    private lateinit var guidanceCard: LinearLayout
    private lateinit var guidanceHeaderText: TextView
    private lateinit var guidanceAnswerText: TextView
    private lateinit var guidanceTargetHintText: TextView
    private lateinit var guidanceRescanButton: Button
    private lateinit var guidanceDoneButton: Button

    private lateinit var confirmationCard: LinearLayout
    private lateinit var confirmationBadgeText: TextView
    private lateinit var confirmationTitleText: TextView
    private lateinit var confirmationMessageText: TextView
    private lateinit var confirmationTargetText: TextView
    private lateinit var confirmContinueButton: Button
    private lateinit var confirmCancelButton: Button

    private lateinit var comparisonCard: LinearLayout
    private lateinit var comparisonHeaderText: TextView
    private lateinit var comparisonQueryText: TextView
    private lateinit var comparisonItemsContainer: LinearLayout
    private lateinit var comparisonSummaryText: TextView
    private lateinit var comparisonCloseButton: Button
    private lateinit var comparisonOpenSourceButton: Button

    private lateinit var guardianAlertCard: LinearLayout
    private lateinit var guardianBadgeText: TextView
    private lateinit var guardianTitleText: TextView
    private lateinit var guardianDescriptionText: TextView
    private lateinit var guardianPackageHintText: TextView
    private lateinit var guardianSafeReturnButton: Button
    private lateinit var guardianDismissOnceButton: Button

    fun bindAgentCallbacks(callbacks: AgentHudCallbacks) {
        agentCallbacks = callbacks
    }

    fun unbindAgentCallbacks(callbacks: AgentHudCallbacks) {
        if (agentCallbacks === callbacks) {
            agentCallbacks = AgentHudCallbacks()
        }
    }

    fun bindGuardianCallbacks(
        onSafeReturn: () -> Unit,
        onDismissOnce: () -> Unit,
    ) {
        guardianSafeReturnCallback = onSafeReturn
        guardianDismissOnceCallback = onDismissOnce
    }

    fun setVoiceBargeInEnabled(enabled: Boolean) {
        runOnMain {
            isVoiceBargeInEnabled = enabled
            if (!enabled) {
                isVoiceBargeInListening = false
                activeVoicePartialText = ""
                clearVoiceErrorInternal()
            }
            if (isAttached && isAgentHudVisible && !isRecordingMode) {
                val state = lastRenderedAgentState
                if (state != null) {
                    bindPill(state, lastRenderedHasComparison)
                } else {
                    voiceInterruptButton.visibility = if (enabled) View.VISIBLE else View.GONE
                }
                updateLayoutSafely()
            }
        }
    }

    fun render(state: AgentRunUiState) {
        runOnMain {
            isRecordingMode = false
            val hasComparisonCard = state.status == AgentState.COMPLETED && state.researchComparison != null
            val shouldShowAgent = state.status == AgentState.RUNNING ||
                state.status == AgentState.GUIDING ||
                state.status == AgentState.PAUSED ||
                state.status == AgentState.WAITING_CONFIRMATION ||
                hasComparisonCard

            isAgentHudVisible = shouldShowAgent
            lastRenderedAgentState = if (shouldShowAgent) state else null
            lastRenderedHasComparison = hasComparisonCard

            val hasGuardian = activeGuardianAlert != null
            if ((!shouldShowAgent && !hasGuardian) || !Settings.canDrawOverlays(appContext)) {
                hideInternal()
                return@runOnMain
            }

            ensureAttached()
            if (!isAttached) return@runOnMain

            pillRow.visibility = if (shouldShowAgent) View.VISIBLE else View.GONE
            if (shouldShowAgent) {
                bindPill(state, hasComparisonCard)
                bindGuidanceCard(state)
                bindConfirmation(state)
                bindComparisonCard(state.researchComparison.takeIf { hasComparisonCard })
            } else {
                guidanceCard.visibility = View.GONE
                confirmationCard.visibility = View.GONE
                comparisonCard.visibility = View.GONE
            }
            bindGuardianAlert(activeGuardianAlert)
            updateLayoutSafely()
        }
    }

    /**
     * Memperbarui status penuh Live Voice Barge-In (toggle aktif, status dengar, transkrip parsial,
     * dan feedback error asinkron SpeechRecognizer/izin mikrofon) pada Dynamic Pill HUD.
     */
    fun renderVoiceBargeInState(
        isEnabled: Boolean,
        isListening: Boolean,
        partialTranscript: String = "",
        errorMessage: String? = null,
    ) {
        runOnMain {
            isVoiceBargeInEnabled = isEnabled
            isVoiceBargeInListening = isEnabled && isListening
            activeVoicePartialText = if (isVoiceBargeInListening) partialTranscript.trim() else ""

            val trimmedError = errorMessage?.trim()?.takeIf { it.isNotEmpty() }
            if (isVoiceBargeInListening) {
                clearVoiceErrorInternal()
            } else if (trimmedError != null) {
                scheduleVoiceErrorFeedback(trimmedError)
            }

            if (!isAttached || !isAgentHudVisible || isRecordingMode) return@runOnMain

            val state = lastRenderedAgentState
            if (state != null) {
                bindPill(state, lastRenderedHasComparison)
            } else {
                applyVoiceBargeInOverlay(
                    status = AgentState.RUNNING,
                    hasComparisonCard = false,
                )
            }
            updateLayoutSafely()
        }
    }

    /**
     * Memperbarui indikator status mikrofon saat pengguna menekan **Potong & Koreksi**
     * (barge-in suara mid-flight).
     */
    fun renderVoiceBargeInListening(isListening: Boolean, partialTranscript: String = "") {
        renderVoiceBargeInState(
            isEnabled = isVoiceBargeInEnabled,
            isListening = isListening,
            partialTranscript = partialTranscript,
            errorMessage = null,
        )
    }

    fun renderVoiceBargeInError(errorMessage: String) {
        renderVoiceBargeInState(
            isEnabled = isVoiceBargeInEnabled,
            isListening = false,
            partialTranscript = "",
            errorMessage = errorMessage,
        )
    }

    /**
     * Menampilkan atau menutup kartu peringatan **Zero-Token Screen Guardian** secara instan
     * di atas layar aplikasi target (dapat tampil mandiri meskipun tidak ada misi aktif).
     */
    fun renderGuardianAlert(alert: GuardianAlert?) {
        runOnMain {
            activeGuardianAlert = alert
            if (alert == null) {
                if (isAttached) {
                    guardianAlertCard.visibility = View.GONE
                    if (!isAgentHudVisible && !isRecordingMode) {
                        hideInternal()
                    } else {
                        updateLayoutSafely()
                    }
                }
                return@runOnMain
            }

            if (!Settings.canDrawOverlays(appContext)) return@runOnMain
            ensureAttached()
            if (!isAttached) return@runOnMain

            if (!isAgentHudVisible && !isRecordingMode) {
                pillRow.visibility = View.GONE
                guidanceCard.visibility = View.GONE
                confirmationCard.visibility = View.GONE
                comparisonCard.visibility = View.GONE
            }
            bindGuardianAlert(alert)
            updateLayoutSafely()
        }
    }

    /**
     * Menampilkan Dynamic Pill HUD dalam mode **Teach-by-Showing Skill Recording**.
     */
    fun renderRecording(recordingState: SkillRecordingState) {
        runOnMain {
            if (!recordingState.isRecording || !Settings.canDrawOverlays(appContext)) {
                if (isRecordingMode) {
                    isRecordingMode = false
                    if (activeGuardianAlert == null) {
                        hideInternal()
                    } else if (isAttached) {
                        pillRow.visibility = View.GONE
                        guidanceCard.visibility = View.GONE
                        confirmationCard.visibility = View.GONE
                        comparisonCard.visibility = View.GONE
                        bindGuardianAlert(activeGuardianAlert)
                        updateLayoutSafely()
                    }
                }
                return@runOnMain
            }

            isRecordingMode = true
            isAgentHudVisible = false
            ensureAttached()
            if (!isAttached) return@runOnMain

            pillRow.visibility = View.VISIBLE
            voiceInterruptButton.visibility = View.GONE
            guidanceCard.visibility = View.GONE
            confirmationCard.visibility = View.GONE
            comparisonCard.visibility = View.GONE

            val style = resolvePhaseVisual(AgentPhase.RECORDING)
            phaseBadgeText.text = "REC"
            phaseBadgeText.setTextColor(style.textColor)
            phaseBadgeText.background = roundedRect(
                fillColor = style.chipBgColor,
                strokeColor = style.chipBorderColor,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )

            stepBadgeText.text = "${recordingState.steps.size}x"
            statusText.text = recordingState.lastEventSummary
                .ifBlank { "Rekam interaksi Anda di aplikasi target..." }

            pulseDotView.background = circleDrawable(style.dotColor)
            pulseHaloView.background = circleDrawable(style.dotColor)
            startPulseAnimation()

            pauseResumeButton.visibility = View.VISIBLE
            pauseResumeButton.text = "Simpan"
            pauseResumeButton.background = roundedRect(
                fillColor = COLOR_ACCENT_SOLID_BTN,
                strokeColor = COLOR_ACCENT_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )

            stopButton.text = "Batal"
            stopButton.background = roundedRect(
                fillColor = COLOR_DANGER_BTN,
                strokeColor = COLOR_DANGER_BTN_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )

            updateLayoutSafely()
        }
    }

    /**
     * Menutup hanya bagian HUD misi/rekaman agen sambil tetap mempertahankan kartu
     * Screen Guardian apabila peringatan keamanan sedang aktif di jendela overlay tunggal.
     */
    fun hideAgentHud() {
        runOnMain {
            isRecordingMode = false
            isAgentHudVisible = false
            isVoiceBargeInListening = false
            activeVoicePartialText = ""
            clearVoiceErrorInternal()
            lastRenderedAgentState = null
            lastRenderedHasComparison = false
            activeComparisonReport = null

            if (activeGuardianAlert == null) {
                hideInternal()
            } else if (isAttached) {
                pillRow.visibility = View.GONE
                guidanceCard.visibility = View.GONE
                confirmationCard.visibility = View.GONE
                comparisonCard.visibility = View.GONE
                bindGuardianAlert(activeGuardianAlert)
                updateLayoutSafely()
            }
        }
    }

    fun hide() {
        runOnMain {
            isRecordingMode = false
            isAgentHudVisible = false
            isVoiceBargeInListening = false
            activeVoicePartialText = ""
            clearVoiceErrorInternal()
            lastRenderedAgentState = null
            lastRenderedHasComparison = false
            activeGuardianAlert = null
            activeComparisonReport = null
            hideInternal()
        }
    }

    private fun scheduleVoiceErrorFeedback(message: String) {
        clearVoiceErrorInternal()
        activeVoiceErrorText = message
        val clearTask = Runnable {
            activeVoiceErrorText = null
            clearVoiceErrorRunnable = null
            if (isAttached && isAgentHudVisible && !isRecordingMode) {
                lastRenderedAgentState?.let { bindPill(it, lastRenderedHasComparison) }
                updateLayoutSafely()
            }
        }
        clearVoiceErrorRunnable = clearTask
        mainHandler.postDelayed(clearTask, VOICE_ERROR_DISPLAY_MS)
    }

    private fun clearVoiceErrorInternal() {
        clearVoiceErrorRunnable?.let { mainHandler.removeCallbacks(it) }
        clearVoiceErrorRunnable = null
        activeVoiceErrorText = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun ensureAttached() {
        if (isAttached) return
        val wm = windowManager ?: return

        val container = buildViews()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(32)
        }

        val added = runCatching {
            wm.addView(container, params)
        }.isSuccess

        if (added) {
            rootContainer = container
            layoutParams = params
            isAttached = true
        }
    }

    private fun updateLayoutSafely() {
        val wm = windowManager ?: return
        val container = rootContainer ?: return
        val params = layoutParams ?: return
        if (!isAttached) return
        runCatching {
            wm.updateViewLayout(container, params)
        }
    }

    private fun hideInternal() {
        pulseAnimator?.cancel()
        pulseAnimator = null

        if (isAttached) {
            runCatching {
                guidanceCard.animate().cancel()
                confirmationCard.animate().cancel()
                comparisonCard.animate().cancel()
                guardianAlertCard.animate().cancel()
            }
        }

        val wm = windowManager
        val container = rootContainer
        if (isAttached && wm != null && container != null) {
            runCatching { wm.removeView(container) }
        }
        rootContainer = null
        layoutParams = null
        isAttached = false
    }

    private fun bindPill(state: AgentRunUiState, hasComparisonCard: Boolean) {
        val phase = resolveDisplayPhase(state, hasComparisonCard)
        val phaseStyle = resolvePhaseVisual(phase)

        phaseBadgeText.text = when {
            hasComparisonCard -> "Top Pick"
            phase == AgentPhase.VISION_FALLBACK -> "Vision SoM"
            state.activeSkillName != null && phase == AgentPhase.FAST_LOCAL -> "0-Token"
            else -> phase.hudLabel
        }
        phaseBadgeText.setTextColor(phaseStyle.textColor)
        phaseBadgeText.background = roundedRect(
            fillColor = phaseStyle.chipBgColor,
            strokeColor = phaseStyle.chipBorderColor,
            strokeWidthPx = dp(1),
            radiusPx = dp(999).toFloat(),
        )

        stepBadgeText.text = when {
            hasComparisonCard -> "${state.researchComparison?.findings?.size ?: 0} opsi"
            state.runMode == AgentRunMode.COPILOT_GUIDE -> "AR"
            state.runMode == AgentRunMode.RESEARCH_COMPARE -> "Riset"
            state.currentStep <= 0 -> "0/${state.maxSteps}"
            else -> "${state.currentStep}/${state.maxSteps}"
        }

        statusText.text = when {
            hasComparisonCard -> state.researchComparison?.topPickTitle
                ?.takeIf { it.isNotBlank() }
                ?.let { "Rekomendasi: $it" }
                ?: "Perbandingan selesai"
            state.status == AgentState.PAUSED -> "Dijeda"
            state.status == AgentState.WAITING_CONFIRMATION -> "Menunggu persetujuan"
            state.status == AgentState.GUIDING -> state.activeGuidance?.label
                ?.takeIf { it.isNotBlank() }
                ?: "Sorotan AR aktif"
            else -> state.lastActionSummary
                .ifBlank { state.lastThought }
                .ifBlank { "Membaca UI tree..." }
        }

        pulseDotView.background = circleDrawable(phaseStyle.dotColor)
        pulseHaloView.background = circleDrawable(phaseStyle.dotColor)

        val shouldPulse = state.status == AgentState.RUNNING || state.status == AgentState.GUIDING
        if (shouldPulse) {
            startPulseAnimation()
        } else {
            stopPulseAnimation()
        }

        pauseResumeButton.background = roundedRect(
            fillColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            strokeWidthPx = dp(1),
            radiusPx = dp(999).toFloat(),
        )

        val buttonSpec = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = isVoiceBargeInEnabled,
            isVoiceBargeInListening = isVoiceBargeInListening,
            status = state.status,
            hasComparisonCard = hasComparisonCard,
            isRecordingMode = isRecordingMode,
        )
        voiceInterruptButton.visibility = if (buttonSpec.visible) View.VISIBLE else View.GONE
        voiceInterruptButton.text = buttonSpec.label
        voiceInterruptButton.background = roundedRect(
            fillColor = if (isVoiceBargeInListening) COLOR_ACCENT_SOLID_BTN else COLOR_ACCENT_BG,
            strokeColor = if (isVoiceBargeInListening) COLOR_ACCENT else COLOR_ACCENT_BORDER,
            strokeWidthPx = dp(1),
            radiusPx = dp(999).toFloat(),
        )

        when {
            hasComparisonCard -> {
                pauseResumeButton.visibility = View.GONE
                stopButton.text = "Tutup"
                stopButton.background = roundedRect(
                    fillColor = COLOR_SURFACE_ELEVATED,
                    strokeColor = COLOR_BORDER_SUBTLE,
                    strokeWidthPx = dp(1),
                    radiusPx = dp(999).toFloat(),
                )
            }
            state.status == AgentState.WAITING_CONFIRMATION -> {
                pauseResumeButton.visibility = View.GONE
                stopButton.text = "STOP"
                stopButton.background = roundedRect(
                    fillColor = COLOR_DANGER_BTN,
                    strokeColor = COLOR_DANGER_BTN_BORDER,
                    strokeWidthPx = dp(1),
                    radiusPx = dp(999).toFloat(),
                )
            }
            state.status == AgentState.GUIDING -> {
                pauseResumeButton.visibility = View.GONE
                stopButton.text = "Tutup"
                stopButton.background = roundedRect(
                    fillColor = COLOR_DANGER_BTN,
                    strokeColor = COLOR_DANGER_BTN_BORDER,
                    strokeWidthPx = dp(1),
                    radiusPx = dp(999).toFloat(),
                )
            }
            else -> {
                pauseResumeButton.visibility = View.VISIBLE
                pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Lanjut" else "Jeda"
                stopButton.text = "STOP"
                stopButton.background = roundedRect(
                    fillColor = COLOR_DANGER_BTN,
                    strokeColor = COLOR_DANGER_BTN_BORDER,
                    strokeWidthPx = dp(1),
                    radiusPx = dp(999).toFloat(),
                )
            }
        }

        applyVoiceBargeInOverlay(
            status = state.status,
            hasComparisonCard = hasComparisonCard,
        )
    }

    private fun applyVoiceBargeInOverlay(
        status: AgentState,
        hasComparisonCard: Boolean,
    ) {
        if (hasComparisonCard || status == AgentState.GUIDING) return

        val buttonSpec = HudVoiceButtonPolicy.resolve(
            isVoiceBargeInEnabled = isVoiceBargeInEnabled,
            isVoiceBargeInListening = isVoiceBargeInListening,
            status = status,
            hasComparisonCard = hasComparisonCard,
            isRecordingMode = isRecordingMode,
        )
        voiceInterruptButton.visibility = if (buttonSpec.visible) View.VISIBLE else View.GONE
        voiceInterruptButton.text = buttonSpec.label
        voiceInterruptButton.background = roundedRect(
            fillColor = if (isVoiceBargeInListening) COLOR_ACCENT_SOLID_BTN else COLOR_ACCENT_BG,
            strokeColor = if (isVoiceBargeInListening) COLOR_ACCENT else COLOR_ACCENT_BORDER,
            strokeWidthPx = dp(1),
            radiusPx = dp(999).toFloat(),
        )

        if (isVoiceBargeInListening && buttonSpec.visible) {
            val style = resolvePhaseVisual(AgentPhase.INTERRUPTED_REPLAN)
            phaseBadgeText.text = "Dengar"
            phaseBadgeText.setTextColor(style.textColor)
            phaseBadgeText.background = roundedRect(
                fillColor = style.chipBgColor,
                strokeColor = style.chipBorderColor,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            statusText.text = activeVoicePartialText.ifBlank { "Ucapkan koreksi Anda..." }
        } else {
            val voiceError = activeVoiceErrorText
            if (!voiceError.isNullOrBlank()) {
                val warnStyle = resolvePhaseVisual(AgentPhase.SAFETY_PAUSE)
                phaseBadgeText.text = "Mic"
                phaseBadgeText.setTextColor(warnStyle.textColor)
                phaseBadgeText.background = roundedRect(
                    fillColor = warnStyle.chipBgColor,
                    strokeColor = warnStyle.chipBorderColor,
                    strokeWidthPx = dp(1),
                    radiusPx = dp(999).toFloat(),
                )
                statusText.text = voiceError
            }
        }
    }

    private fun bindGuidanceCard(state: AgentRunUiState) {
        val guidance = state.activeGuidance
        if (state.status != AgentState.GUIDING || guidance == null) {
            guidanceCard.visibility = View.GONE
            return
        }

        val wasHidden = guidanceCard.visibility != View.VISIBLE
        guidanceCard.visibility = View.VISIBLE
        if (wasHidden) {
            guidanceCard.alpha = 0f
            guidanceCard.translationY = -dp(6).toFloat()
            guidanceCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .start()
        }

        guidanceHeaderText.text = if (guidance.hasValidBounds) {
            "CO-PILOT GUIDE • AR FOCUS AKTIF"
        } else {
            "CO-PILOT GUIDE • RINGKASAN LAYAR"
        }
        guidanceAnswerText.text = guidance.answer

        if (guidance.hasValidBounds) {
            guidanceTargetHintText.visibility = View.VISIBLE
            guidanceTargetHintText.text = "Sorotan AR: ${guidance.label} — sentuh langsung elemen di layar"
        } else {
            guidanceTargetHintText.visibility = View.GONE
        }
    }

    private fun bindComparisonCard(report: ResearchComparisonReport?) {
        if (report == null) {
            activeComparisonReport = null
            comparisonCard.visibility = View.GONE
            return
        }

        val isNewReport = activeComparisonReport?.generatedAt != report.generatedAt ||
            activeComparisonReport?.query != report.query
        activeComparisonReport = report
        if (isNewReport) {
            val topIdx = report.findings.indexOfFirst { it.isTopPick }.coerceAtLeast(0)
            selectedFindingIndex = topIdx
        }

        val wasHidden = comparisonCard.visibility != View.VISIBLE
        comparisonCard.visibility = View.VISIBLE
        if (wasHidden) {
            comparisonCard.alpha = 0f
            comparisonCard.translationY = -dp(8).toFloat()
            comparisonCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200L)
                .start()
        }

        comparisonHeaderText.text = "CROSS-APP RESEARCH • PERBANDINGAN"
        comparisonQueryText.text = report.query.ifBlank { "Hasil Riset & Perbandingan" }
        comparisonSummaryText.text = report.recommendationSummary

        renderComparisonRows(report)
    }

    private fun renderComparisonRows(report: ResearchComparisonReport) {
        comparisonItemsContainer.removeAllViews()
        val findings = report.findings.take(4)

        if (findings.isEmpty()) {
            val emptyView = TextView(appContext).apply {
                text = "Belum ada item perbandingan terstruktur."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }
            comparisonItemsContainer.addView(emptyView)
            comparisonOpenSourceButton.isEnabled = false
            comparisonOpenSourceButton.alpha = 0.5f
            return
        }

        if (selectedFindingIndex !in findings.indices) {
            selectedFindingIndex = 0
        }

        findings.forEachIndexed { index, finding ->
            val isSelected = index == selectedFindingIndex
            val rowCard = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedRect(
                    fillColor = if (isSelected) COLOR_ACCENT_BG else COLOR_DEEP_SURFACE,
                    strokeColor = when {
                        isSelected -> COLOR_ACCENT
                        finding.isTopPick -> COLOR_ACCENT_BORDER
                        else -> COLOR_BORDER_SUBTLE
                    },
                    strokeWidthPx = dp(1),
                    radiusPx = dp(12).toFloat(),
                )
                setPadding(dp(11), dp(9), dp(11), dp(9))
                isClickable = true
                setOnClickListener { view ->
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    selectedFindingIndex = index
                    renderComparisonRows(report)
                }
            }

            // Baris atas: Title + badge Top Pick / Metric
            val topLine = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val titleTv = TextView(appContext).apply {
                text = finding.title
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            topLine.addView(
                titleTv,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )

            if (finding.isTopPick) {
                val topPickBadge = TextView(appContext).apply {
                    text = "★ TOP PICK"
                    setTextColor(COLOR_ACCENT_TEXT)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    background = roundedRect(
                        fillColor = COLOR_ACCENT_BG,
                        strokeColor = COLOR_ACCENT_BORDER,
                        strokeWidthPx = dp(1),
                        radiusPx = dp(999).toFloat(),
                    )
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                }
                topLine.addView(
                    topPickBadge,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = dp(6) },
                )
            }

            // Baris kedua: Source App + Rating + Primary Metric
            val metaLine = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }

            val sourceAndRating = buildString {
                append(finding.sourceApp)
                if (!finding.rating.isNullOrBlank()) {
                    append(" • ★ ").append(finding.rating)
                }
            }
            val metaTv = TextView(appContext).apply {
                text = sourceAndRating
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val metricTv = TextView(appContext).apply {
                text = finding.primaryMetric
                setTextColor(COLOR_ACCENT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
            }

            metaLine.addView(
                metaTv,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            metaLine.addView(
                metricTv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(8) },
            )

            rowCard.addView(topLine)
            rowCard.addView(metaLine)

            if (finding.highlights.isNotEmpty()) {
                val highlightsTv = TextView(appContext).apply {
                    text = finding.highlights.take(2).joinToString(" • ")
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(3), 0, 0)
                }
                rowCard.addView(highlightsTv)
            }

            comparisonItemsContainer.addView(
                rowCard,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index > 0) topMargin = dp(6)
                },
            )
        }

        val activeFinding = findings[selectedFindingIndex]
        val hasTarget = activeFinding.deepLinkOrPackage.isNotBlank()
        comparisonOpenSourceButton.isEnabled = true
        comparisonOpenSourceButton.alpha = 1f
        comparisonOpenSourceButton.text = if (hasTarget) {
            "Buka Sumber"
        } else {
            "Cari Sumber"
        }
    }

    private fun resolveDisplayPhase(state: AgentRunUiState, hasComparisonCard: Boolean): AgentPhase {
        if (hasComparisonCard) return AgentPhase.RESEARCHING
        return when (state.status) {
            AgentState.WAITING_CONFIRMATION -> AgentPhase.SAFETY_PAUSE
            AgentState.PAUSED -> AgentPhase.PAUSED
            AgentState.GUIDING -> AgentPhase.GUIDING
            else -> if (state.phase == AgentPhase.IDLE) AgentPhase.OBSERVING else state.phase
        }
    }

    private data class PhaseVisual(
        val dotColor: Int,
        val textColor: Int,
        val chipBgColor: Int,
        val chipBorderColor: Int,
    )

    private fun resolvePhaseVisual(phase: AgentPhase): PhaseVisual = when (phase) {
        AgentPhase.OBSERVING -> PhaseVisual(
            dotColor = COLOR_TEXT_SECONDARY,
            textColor = COLOR_TEXT_PRIMARY,
            chipBgColor = COLOR_SURFACE_ELEVATED,
            chipBorderColor = COLOR_BORDER_SUBTLE,
        )
        AgentPhase.FAST_LOCAL -> PhaseVisual(
            dotColor = COLOR_SEMANTIC_FAST,
            textColor = COLOR_SEMANTIC_FAST_TEXT,
            chipBgColor = COLOR_SEMANTIC_FAST_BG,
            chipBorderColor = COLOR_SEMANTIC_FAST_BORDER,
        )
        AgentPhase.AI_PLANNING,
        AgentPhase.VISION_FALLBACK,
        AgentPhase.GUIDING,
        AgentPhase.RESEARCHING,
        -> PhaseVisual(
            dotColor = COLOR_ACCENT,
            textColor = COLOR_ACCENT_TEXT,
            chipBgColor = COLOR_ACCENT_BG,
            chipBorderColor = COLOR_ACCENT_BORDER,
        )
        AgentPhase.INTERRUPTED_REPLAN -> PhaseVisual(
            dotColor = COLOR_ACCENT,
            textColor = Color.WHITE,
            chipBgColor = COLOR_ACCENT_SOLID_BTN,
            chipBorderColor = COLOR_ACCENT,
        )
        AgentPhase.RECORDING -> PhaseVisual(
            dotColor = COLOR_RECORDING_DOT,
            textColor = COLOR_RECORDING_TEXT,
            chipBgColor = COLOR_RECORDING_BG,
            chipBorderColor = COLOR_RECORDING_BORDER,
        )
        AgentPhase.RECOVERING -> PhaseVisual(
            dotColor = COLOR_SEMANTIC_WARN,
            textColor = COLOR_SEMANTIC_WARN_TEXT,
            chipBgColor = COLOR_SEMANTIC_WARN_BG,
            chipBorderColor = COLOR_SEMANTIC_WARN_BORDER,
        )
        AgentPhase.SAFETY_PAUSE,
        AgentPhase.PAUSED,
        -> PhaseVisual(
            dotColor = COLOR_SEMANTIC_WARN,
            textColor = COLOR_SEMANTIC_WARN_TEXT,
            chipBgColor = COLOR_SEMANTIC_WARN_BG,
            chipBorderColor = COLOR_SEMANTIC_WARN_BORDER,
        )
        else -> PhaseVisual(
            dotColor = COLOR_ACCENT,
            textColor = COLOR_TEXT_PRIMARY,
            chipBgColor = COLOR_SURFACE_ELEVATED,
            chipBorderColor = COLOR_BORDER_SUBTLE,
        )
    }

    private fun startPulseAnimation() {
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator?.cancel()
        pulseHaloView.alpha = 0.55f
        pulseHaloView.scaleX = 1f
        pulseHaloView.scaleY = 1f
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
            pulseHaloView,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.85f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.85f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 0f),
        ).apply {
            duration = 1_100L
            repeatMode = ValueAnimator.RESTART
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseHaloView.scaleX = 1.3f
        pulseHaloView.scaleY = 1.3f
        pulseHaloView.alpha = 0.22f
    }

    private fun bindConfirmation(state: AgentRunUiState) {
        val pending: PendingConfirmation? = state.pendingConfirmation
        if (state.status != AgentState.WAITING_CONFIRMATION || pending == null) {
            confirmationCard.visibility = View.GONE
            return
        }

        val wasHidden = confirmationCard.visibility != View.VISIBLE
        confirmationCard.visibility = View.VISIBLE
        if (wasHidden) {
            confirmationCard.alpha = 0f
            confirmationCard.translationY = -dp(8).toFloat()
            confirmationCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .start()
        }
        confirmationBadgeText.text = if (pending.isFromSafetyGate) {
            val kw = pending.matchedKeyword?.uppercase()?.let { " • $it" }.orEmpty()
            "SAFETY PAUSE$kw"
        } else {
            "SAFETY PAUSE • KONFIRMASI"
        }
        confirmationTitleText.text = if (pending.isFromSafetyGate) {
            "Aksi Sensitif Terdeteksi"
        } else {
            "Perlu Persetujuan Anda"
        }
        confirmationMessageText.text = pending.reason

        val target = pending.targetLabel?.takeIf { it.isNotBlank() }
        if (target != null) {
            confirmationTargetText.visibility = View.VISIBLE
            confirmationTargetText.text = "Target: $target"
        } else {
            confirmationTargetText.visibility = View.GONE
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildViews(): LinearLayout {
        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        pillRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedRect(
                fillColor = COLOR_PILL_BG,
                strokeColor = COLOR_BORDER_SUBTLE,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(10), dp(7), dp(8), dp(7))
            elevation = dp(12).toFloat()
        }

        pulseOrbContainer = FrameLayout(appContext).apply {
            clipChildren = false
            clipToPadding = false
        }
        pulseHaloView = View(appContext).apply {
            background = circleDrawable(COLOR_ACCENT)
            alpha = 0.5f
        }
        pulseDotView = View(appContext).apply {
            background = circleDrawable(COLOR_ACCENT)
        }
        pulseOrbContainer.addView(
            pulseHaloView,
            FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER),
        )
        pulseOrbContainer.addView(
            pulseDotView,
            FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER),
        )

        phaseBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            background = roundedRect(
                fillColor = COLOR_ACCENT_BG,
                strokeColor = COLOR_ACCENT_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }

        stepBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            setPadding(dp(6), 0, dp(2), 0)
        }

        statusText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), 0)
        }

        voiceInterruptButton = createPillButton(
            label = HudVoiceButtonPolicy.LABEL_START,
            bgColor = COLOR_ACCENT_BG,
            strokeColor = COLOR_ACCENT_BORDER,
            hapticKind = HapticKind.CONFIRM,
            onClick = { agentCallbacks.onVoiceInterrupt() },
        )

        pauseResumeButton = createPillButton(
            label = "Jeda",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.TAP,
            onClick = {
                if (isRecordingMode) {
                    agentCallbacks.onFinishRecording()
                } else {
                    agentCallbacks.onPauseResume()
                }
            },
        )

        stopButton = createPillButton(
            label = "STOP",
            bgColor = COLOR_DANGER_BTN,
            strokeColor = COLOR_DANGER_BTN_BORDER,
            hapticKind = HapticKind.STOP,
            onClick = {
                when {
                    isRecordingMode -> agentCallbacks.onCancelRecording()
                    activeComparisonReport != null -> agentCallbacks.onDismissComparison()
                    else -> agentCallbacks.onStop()
                }
            },
        )

        pillRow.addView(
            pulseOrbContainer,
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(4) },
        )
        pillRow.addView(phaseBadgeText)
        pillRow.addView(stepBadgeText)
        pillRow.addView(
            statusText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        pillRow.addView(
            voiceInterruptButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(5) },
        )
        pillRow.addView(
            pauseResumeButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(5) },
        )
        pillRow.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        attachDragListener(pillRow)
        val screenWidth = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(dp(280))
        val maxPillWidth = (screenWidth * 0.94f).roundToInt()
        val cardWidth = (screenWidth * 0.92f).roundToInt().coerceAtMost(dp(356))

        root.addView(
            pillRow,
            LinearLayout.LayoutParams(maxPillWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        // Kartu Instant Guardian Alert v3.0 (Zero-Token Anti-Scam & Privacy Shield)
        guardianAlertCard = buildGuardianAlertCard()
        root.addView(
            guardianAlertCard,
            LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        // Kartu Co-Pilot AR Guidance
        guidanceCard = buildGuidanceCard()
        root.addView(
            guidanceCard,
            LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        // Kartu Konfirmasi Safety Gate
        confirmationCard = buildConfirmationCard()
        root.addView(
            confirmationCard,
            LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        // Kartu Floating Comparison Card v1.5 (Cross-App Research)
        comparisonCard = buildComparisonCard()
        root.addView(
            comparisonCard,
            LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        return root
    }

    private fun bindGuardianAlert(alert: GuardianAlert?) {
        if (alert == null) {
            guardianAlertCard.visibility = View.GONE
            return
        }

        val wasHidden = guardianAlertCard.visibility != View.VISIBLE
        guardianAlertCard.visibility = View.VISIBLE
        if (wasHidden) {
            guardianAlertCard.alpha = 0f
            guardianAlertCard.translationY = -dp(10).toFloat()
            guardianAlertCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(190L)
                .start()
        }

        val severityTag = if (alert.severity == GuardianSeverity.CRITICAL) "KRITIS" else "PERINGATAN"
        guardianBadgeText.text = "GUARDIAN $severityTag • 0-TOKEN LOKAL"
        guardianTitleText.text = alert.title
        guardianDescriptionText.text = alert.description
        val sourceSuffix = alert.sourcePackage?.takeIf { it.isNotBlank() }?.let { " • asal: $it" }.orEmpty()
        guardianPackageHintText.text = "Paket: ${alert.packageName}$sourceSuffix • Nol data dikirim ke cloud"
    }

    private fun buildGuardianAlertCard(): LinearLayout {
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_OBSIDIAN_CARD,
                strokeColor = COLOR_DANGER_BTN_BORDER,
                strokeWidthPx = dp(2),
                radiusPx = dp(18).toFloat(),
            )
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(18).toFloat()
        }

        guardianBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_RECORDING_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            background = roundedRect(
                fillColor = COLOR_RECORDING_BG,
                strokeColor = COLOR_RECORDING_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }

        guardianTitleText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, 0)
        }

        guardianDescriptionText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(8))
        }

        guardianPackageHintText = TextView(appContext).apply {
            setTextColor(COLOR_ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            background = roundedRect(
                fillColor = COLOR_DEEP_SURFACE,
                strokeColor = COLOR_BORDER_SUBTLE,
                strokeWidthPx = dp(1),
                radiusPx = dp(10).toFloat(),
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val actionRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(12), 0, 0)
        }

        guardianDismissOnceButton = createPillButton(
            label = "Abaikan Sekali",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.TAP,
            onClick = { guardianDismissOnceCallback() },
        )

        guardianSafeReturnButton = createPillButton(
            label = "Kembali Aman",
            bgColor = COLOR_CONFIRM_BTN,
            strokeColor = COLOR_CONFIRM_BTN_BORDER,
            hapticKind = HapticKind.CONFIRM,
            onClick = { guardianSafeReturnCallback() },
        )

        actionRow.addView(
            guardianDismissOnceButton,
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) },
        )
        actionRow.addView(
            guardianSafeReturnButton,
            LinearLayout.LayoutParams(0, dp(40), 1.15f),
        )

        card.addView(
            guardianBadgeText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(guardianTitleText)
        card.addView(guardianDescriptionText)
        card.addView(
            guardianPackageHintText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(actionRow)
        return card
    }

    private fun buildGuidanceCard(): LinearLayout {
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_CARD_BG,
                strokeColor = COLOR_ACCENT_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(18).toFloat(),
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(14).toFloat()
        }

        guidanceHeaderText = TextView(appContext).apply {
            setTextColor(COLOR_ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        }

        guidanceAnswerText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(6))
        }

        guidanceTargetHintText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            background = roundedRect(
                fillColor = COLOR_DEEP_SURFACE,
                strokeColor = COLOR_BORDER_SUBTLE,
                strokeWidthPx = dp(1),
                radiusPx = dp(10).toFloat(),
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val actionRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }

        guidanceRescanButton = createPillButton(
            label = "Pindai Ulang",
            bgColor = COLOR_ACCENT_SOLID_BTN,
            strokeColor = COLOR_ACCENT_BORDER,
            hapticKind = HapticKind.TAP,
            onClick = { agentCallbacks.onCopilotRescan() },
        )

        guidanceDoneButton = createPillButton(
            label = "Selesai",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.CONFIRM,
            onClick = { agentCallbacks.onCopilotDone() },
        )

        actionRow.addView(
            guidanceRescanButton,
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(8) },
        )
        actionRow.addView(
            guidanceDoneButton,
            LinearLayout.LayoutParams(0, dp(36), 1f),
        )

        card.addView(guidanceHeaderText)
        card.addView(guidanceAnswerText)
        card.addView(
            guidanceTargetHintText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(actionRow)
        return card
    }

    private fun buildConfirmationCard(): LinearLayout {
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_CARD_BG,
                strokeColor = COLOR_SEMANTIC_WARN_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(18).toFloat(),
            )
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(14).toFloat()
        }

        confirmationBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_SEMANTIC_WARN_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            background = roundedRect(
                fillColor = COLOR_SEMANTIC_WARN_BG,
                strokeColor = COLOR_SEMANTIC_WARN_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(10), dp(3), dp(10), dp(3))
        }

        confirmationTitleText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, 0)
        }

        confirmationMessageText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(8))
        }

        confirmationTargetText = TextView(appContext).apply {
            setTextColor(COLOR_ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            background = roundedRect(
                fillColor = COLOR_DEEP_SURFACE,
                strokeColor = COLOR_BORDER_SUBTLE,
                strokeWidthPx = dp(1),
                radiusPx = dp(10).toFloat(),
            )
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        val buttonRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(12), 0, 0)
        }

        confirmCancelButton = createPillButton(
            label = "Batalkan",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.TAP,
            onClick = { agentCallbacks.onDeny() },
        )

        confirmContinueButton = createPillButton(
            label = "Lanjutkan",
            bgColor = COLOR_CONFIRM_BTN,
            strokeColor = COLOR_CONFIRM_BTN_BORDER,
            hapticKind = HapticKind.CONFIRM,
            onClick = { agentCallbacks.onConfirm() },
        )

        buttonRow.addView(
            confirmCancelButton,
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) },
        )
        buttonRow.addView(
            confirmContinueButton,
            LinearLayout.LayoutParams(0, dp(40), 1f),
        )

        card.addView(
            confirmationBadgeText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(confirmationTitleText)
        card.addView(confirmationMessageText)
        card.addView(
            confirmationTargetText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(buttonRow)
        return card
    }

    /**
     * Membangun **Floating Comparison Card** bergaya Tactile Flagship (`#111318` + aksen `#38BDF8`)
     * dengan label *Top Pick*, daftar perbandingan ringkas, serta tombol **Buka Sumber** & **Tutup**.
     */
    private fun buildComparisonCard(): LinearLayout {
        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_OBSIDIAN_CARD,
                strokeColor = COLOR_ACCENT_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(18).toFloat(),
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(16).toFloat()
        }

        comparisonHeaderText = TextView(appContext).apply {
            setTextColor(COLOR_ACCENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        }

        comparisonQueryText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(8))
        }

        comparisonItemsContainer = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
        }

        val itemsScrollView = ScrollView(appContext).apply {
            isVerticalScrollBarEnabled = false
            addView(
                comparisonItemsContainer,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        comparisonSummaryText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            background = roundedRect(
                fillColor = COLOR_DEEP_SURFACE,
                strokeColor = COLOR_BORDER_SUBTLE,
                strokeWidthPx = dp(1),
                radiusPx = dp(10).toFloat(),
            )
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }

        val actionRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }

        comparisonCloseButton = createPillButton(
            label = "Tutup",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.TAP,
            onClick = { agentCallbacks.onDismissComparison() },
        )

        comparisonOpenSourceButton = createPillButton(
            label = "Buka Sumber",
            bgColor = COLOR_ACCENT_SOLID_BTN,
            strokeColor = COLOR_ACCENT,
            hapticKind = HapticKind.CONFIRM,
            onClick = {
                val findings = activeComparisonReport?.findings.orEmpty()
                val chosen = findings.getOrNull(selectedFindingIndex) ?: activeComparisonReport?.topPick
                if (chosen != null) {
                    agentCallbacks.onOpenResearchSource(chosen)
                }
            },
        )

        actionRow.addView(
            comparisonCloseButton,
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) },
        )
        actionRow.addView(
            comparisonOpenSourceButton,
            LinearLayout.LayoutParams(0, dp(38), 1.3f),
        )

        card.addView(comparisonHeaderText)
        card.addView(comparisonQueryText)
        card.addView(
            itemsScrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(
            comparisonSummaryText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
        card.addView(actionRow)
        return card
    }

    private enum class HapticKind {
        TAP,
        CONFIRM,
        STOP,
    }

    private fun createPillButton(
        label: String,
        bgColor: Int,
        strokeColor: Int? = null,
        hapticKind: HapticKind = HapticKind.TAP,
        onClick: () -> Unit,
    ): Button {
        return Button(appContext).apply {
            text = label
            isAllCaps = false
            isSingleLine = true
            maxLines = 1
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedRect(
                fillColor = bgColor,
                strokeColor = strokeColor,
                strokeWidthPx = if (strokeColor != null) dp(1) else 0,
                radiusPx = dp(999).toFloat(),
            )
            setOnClickListener { view ->
                val hapticFlag = when (hapticKind) {
                    HapticKind.STOP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.REJECT
                    } else {
                        HapticFeedbackConstants.LONG_PRESS
                    }
                    HapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HapticFeedbackConstants.CONFIRM
                    } else {
                        HapticFeedbackConstants.KEYBOARD_TAP
                    }
                    HapticKind.TAP -> HapticFeedbackConstants.KEYBOARD_TAP
                }
                view.performHapticFeedback(hapticFlag)
                onClick()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(targetView: View) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        targetView.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).roundToInt()
                    params.y = initialY + (event.rawY - initialTouchY).roundToInt()
                    updateLayoutSafely()
                    true
                }

                else -> false
            }
        }
    }

    private fun roundedRect(
        fillColor: Int,
        strokeColor: Int? = null,
        strokeWidthPx: Int = 0,
        radiusPx: Float,
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            if (strokeColor != null && strokeWidthPx > 0) {
                setStroke(strokeWidthPx, strokeColor)
            }
        }
    }

    private fun circleDrawable(fillColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            appContext.resources.displayMetrics,
        ).roundToInt()
    }

    companion object {
        private const val VOICE_ERROR_DISPLAY_MS = 3_500L

        // Tactile Flagship obsidian surface (#111318) + bold sky-blue accent (#38BDF8)
        private val COLOR_PILL_BG = Color.parseColor("#F2111318")
        private val COLOR_OBSIDIAN_CARD = Color.parseColor("#FA111318")
        private val COLOR_CARD_BG = Color.parseColor("#F7151820")
        private val COLOR_SURFACE_ELEVATED = Color.parseColor("#1D222D")
        private val COLOR_DEEP_SURFACE = Color.parseColor("#0D1016")
        private val COLOR_BORDER_SUBTLE = Color.parseColor("#2B3240")

        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")

        // Single primary accent (AI Planning / Guiding / Research / Top Pick)
        private val COLOR_ACCENT = Color.parseColor("#38BDF8")
        private val COLOR_ACCENT_TEXT = Color.parseColor("#7DD3FC")
        private val COLOR_ACCENT_BG = Color.parseColor("#14283A")
        private val COLOR_ACCENT_BORDER = Color.parseColor("#6638BDF8")
        private val COLOR_ACCENT_SOLID_BTN = Color.parseColor("#0284C7")

        // Recording indicator (REC)
        private val COLOR_RECORDING_DOT = Color.parseColor("#EF4444")
        private val COLOR_RECORDING_TEXT = Color.parseColor("#FCA5A5")
        private val COLOR_RECORDING_BG = Color.parseColor("#351015")
        private val COLOR_RECORDING_BORDER = Color.parseColor("#66EF4444")

        // Restrained semantic indicators (Fast Local / Recovering & Safety Pause / Stop)
        private val COLOR_SEMANTIC_FAST = Color.parseColor("#10B981")
        private val COLOR_SEMANTIC_FAST_TEXT = Color.parseColor("#6EE7B7")
        private val COLOR_SEMANTIC_FAST_BG = Color.parseColor("#0D261F")
        private val COLOR_SEMANTIC_FAST_BORDER = Color.parseColor("#4010B981")

        private val COLOR_SEMANTIC_WARN = Color.parseColor("#F59E0B")
        private val COLOR_SEMANTIC_WARN_TEXT = Color.parseColor("#FCD34D")
        private val COLOR_SEMANTIC_WARN_BG = Color.parseColor("#2A1D0A")
        private val COLOR_SEMANTIC_WARN_BORDER = Color.parseColor("#66F59E0B")

        private val COLOR_DANGER_BTN = Color.parseColor("#DC2626")
        private val COLOR_DANGER_BTN_BORDER = Color.parseColor("#F87171")
        private val COLOR_CONFIRM_BTN = Color.parseColor("#059669")
        private val COLOR_CONFIRM_BTN_BORDER = Color.parseColor("#34D399")
    }
}
