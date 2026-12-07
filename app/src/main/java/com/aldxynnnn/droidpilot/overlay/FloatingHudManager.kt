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
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import kotlin.math.roundToInt

/**
 * Mengelola **Floating Dynamic Pill HUD** menggunakan [WindowManager] (`TYPE_APPLICATION_OVERLAY`).
 *
 * Desain *color-disciplined* (palet netral modern + satu warna aksen tegas `#38BDF8`):
 * - Menampilkan fase real-time: `Observing`, `Fast Local`, `AI Planning`, `Guiding`, `Recovering`, `Safety Pause`
 * - Menampilkan kartu panduan Co-Pilot saat `AgentState.GUIDING` (dengan tombol Pindai Ulang & Selesai)
 * - Menampilkan kartu Safety Gate saat `AgentState.WAITING_CONFIRMATION`.
 */
class FloatingHudManager(
    context: Context,
    private val onPauseResume: () -> Unit,
    private val onStop: () -> Unit,
    private val onConfirm: () -> Unit,
    private val onDeny: () -> Unit,
    private val onCopilotRescan: () -> Unit = {},
    private val onCopilotDone: () -> Unit = onStop,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private lateinit var pillRow: LinearLayout
    private lateinit var pulseOrbContainer: FrameLayout
    private lateinit var pulseHaloView: View
    private lateinit var pulseDotView: View
    private lateinit var phaseBadgeText: TextView
    private lateinit var stepBadgeText: TextView
    private lateinit var statusText: TextView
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

    fun render(state: AgentRunUiState) {
        runOnMain {
            val shouldShow = state.status == AgentState.RUNNING ||
                state.status == AgentState.GUIDING ||
                state.status == AgentState.PAUSED ||
                state.status == AgentState.WAITING_CONFIRMATION

            if (!shouldShow || !Settings.canDrawOverlays(appContext)) {
                hideInternal()
                return@runOnMain
            }

            ensureAttached()
            if (!isAttached) return@runOnMain

            bindPill(state)
            bindGuidanceCard(state)
            bindConfirmation(state)
            updateLayoutSafely()
        }
    }

    fun hide() {
        runOnMain { hideInternal() }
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

        val wm = windowManager
        val container = rootContainer
        if (isAttached && wm != null && container != null) {
            runCatching { wm.removeView(container) }
        }
        rootContainer = null
        layoutParams = null
        isAttached = false
    }

    private fun bindPill(state: AgentRunUiState) {
        val phase = resolveDisplayPhase(state)
        val phaseStyle = resolvePhaseVisual(phase)

        phaseBadgeText.text = phase.hudLabel
        phaseBadgeText.setTextColor(phaseStyle.textColor)
        phaseBadgeText.background = roundedRect(
            fillColor = phaseStyle.chipBgColor,
            strokeColor = phaseStyle.chipBorderColor,
            strokeWidthPx = dp(1),
            radiusPx = dp(999).toFloat(),
        )

        stepBadgeText.text = when {
            state.runMode == AgentRunMode.COPILOT_GUIDE -> "AR"
            state.currentStep <= 0 -> "0/${state.maxSteps}"
            else -> "${state.currentStep}/${state.maxSteps}"
        }

        statusText.text = when (state.status) {
            AgentState.PAUSED -> "Dijeda"
            AgentState.WAITING_CONFIRMATION -> "Menunggu persetujuan"
            AgentState.GUIDING -> state.activeGuidance?.label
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

        when (state.status) {
            AgentState.WAITING_CONFIRMATION -> {
                pauseResumeButton.visibility = View.GONE
                stopButton.text = "STOP"
            }
            AgentState.GUIDING -> {
                pauseResumeButton.visibility = View.GONE
                stopButton.text = "Tutup"
            }
            else -> {
                pauseResumeButton.visibility = View.VISIBLE
                pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Lanjut" else "Jeda"
                stopButton.text = "STOP"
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

    private fun resolveDisplayPhase(state: AgentRunUiState): AgentPhase {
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
        AgentPhase.GUIDING,
        -> PhaseVisual(
            dotColor = COLOR_ACCENT,
            textColor = COLOR_ACCENT_TEXT,
            chipBgColor = COLOR_ACCENT_BG,
            chipBorderColor = COLOR_ACCENT_BORDER,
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

        pauseResumeButton = createPillButton(
            label = "Jeda",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.TAP,
            onClick = onPauseResume,
        )

        stopButton = createPillButton(
            label = "STOP",
            bgColor = COLOR_DANGER_BTN,
            strokeColor = COLOR_DANGER_BTN_BORDER,
            hapticKind = HapticKind.STOP,
            onClick = onStop,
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
        val maxPillWidth = (appContext.resources.displayMetrics.widthPixels * 0.94f).roundToInt()
        root.addView(
            pillRow,
            LinearLayout.LayoutParams(maxPillWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        // Kartu Co-Pilot AR Guidance
        guidanceCard = buildGuidanceCard()
        root.addView(
            guidanceCard,
            LinearLayout.LayoutParams(
                (appContext.resources.displayMetrics.widthPixels * 0.90f).roundToInt().coerceAtMost(dp(340)),
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )

        // Kartu Konfirmasi Safety Gate
        confirmationCard = buildConfirmationCard()
        root.addView(
            confirmationCard,
            LinearLayout.LayoutParams(
                (appContext.resources.displayMetrics.widthPixels * 0.90f).roundToInt().coerceAtMost(dp(340)),
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )

        return root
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
            onClick = onCopilotRescan,
        )

        guidanceDoneButton = createPillButton(
            label = "Selesai",
            bgColor = COLOR_SURFACE_ELEVATED,
            strokeColor = COLOR_BORDER_SUBTLE,
            hapticKind = HapticKind.CONFIRM,
            onClick = onCopilotDone,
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
            onClick = onDeny,
        )

        confirmContinueButton = createPillButton(
            label = "Lanjutkan",
            bgColor = COLOR_CONFIRM_BTN,
            strokeColor = COLOR_CONFIRM_BTN_BORDER,
            hapticKind = HapticKind.CONFIRM,
            onClick = onConfirm,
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
        // Color-disciplined neutral obsidian surface + single bold sky-blue accent (#38BDF8)
        private val COLOR_PILL_BG = Color.parseColor("#F2111318")
        private val COLOR_CARD_BG = Color.parseColor("#F7151820")
        private val COLOR_SURFACE_ELEVATED = Color.parseColor("#1D222D")
        private val COLOR_DEEP_SURFACE = Color.parseColor("#0D1016")
        private val COLOR_BORDER_SUBTLE = Color.parseColor("#2B3240")

        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")

        // Single primary accent (AI Planning / Guiding)
        private val COLOR_ACCENT = Color.parseColor("#38BDF8")
        private val COLOR_ACCENT_TEXT = Color.parseColor("#7DD3FC")
        private val COLOR_ACCENT_BG = Color.parseColor("#14283A")
        private val COLOR_ACCENT_BORDER = Color.parseColor("#4D38BDF8")
        private val COLOR_ACCENT_SOLID_BTN = Color.parseColor("#0284C7")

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
