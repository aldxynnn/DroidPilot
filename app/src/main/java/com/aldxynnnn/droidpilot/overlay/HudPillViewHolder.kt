package com.aldxynnnn.droidpilot.overlay

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState

/**
 * Mengelola baris pill utama pada Floating HUD (indikator fase, counter langkah,
 * status singkat, tombol Pause/Resume atau Simpan, dan tombol STOP atau Batal).
 */
internal class HudPillViewHolder(
    private val context: Context,
    private val isRecordingModeProvider: () -> Boolean,
    private val callbacksProvider: () -> AgentHudCallbacks,
) {
    val root: LinearLayout
    private val pulseHaloView: View
    private val pulseDotView: View
    private val phaseBadgeText: TextView
    private val stepBadgeText: TextView
    private val statusText: TextView
    private val pauseResumeButton: Button
    private val stopButton: Button
    private var pulseAnimator: ObjectAnimator? = null

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedRect(
                fillColor = HudPalette.PILL_BG,
                strokeColor = HudPalette.BORDER_SUBTLE,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
            setPadding(context.dp(10), context.dp(7), context.dp(8), context.dp(7))
            elevation = context.dp(12).toFloat()
        }

        val pulseOrbContainer = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        pulseHaloView = View(context).apply {
            background = circleDrawable(HudPalette.ACCENT)
            alpha = 0.5f
        }
        pulseDotView = View(context).apply {
            background = circleDrawable(HudPalette.ACCENT)
        }
        pulseOrbContainer.addView(
            pulseHaloView,
            FrameLayout.LayoutParams(context.dp(8), context.dp(8), Gravity.CENTER),
        )
        pulseOrbContainer.addView(
            pulseDotView,
            FrameLayout.LayoutParams(context.dp(8), context.dp(8), Gravity.CENTER),
        )

        phaseBadgeText = TextView(context).apply {
            setTextColor(HudPalette.ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            background = roundedRect(
                fillColor = HudPalette.ACCENT_BG,
                strokeColor = HudPalette.ACCENT_BORDER,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
            setPadding(context.dp(8), context.dp(3), context.dp(8), context.dp(3))
        }

        stepBadgeText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            setPadding(context.dp(6), 0, context.dp(2), 0)
        }

        statusText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(context.dp(6), 0, context.dp(6), 0)
        }

        pauseResumeButton = context.createPillButton(
            label = "Jeda",
            bgColor = HudPalette.SURFACE_ELEVATED,
            strokeColor = HudPalette.BORDER_SUBTLE,
            hapticKind = HudHapticKind.TAP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onFinishRecording() else cb.onPauseResume()
            },
        )

        stopButton = context.createPillButton(
            label = "STOP",
            bgColor = HudPalette.DANGER_BTN,
            strokeColor = HudPalette.DANGER_BTN_BORDER,
            hapticKind = HudHapticKind.STOP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onCancelRecording() else cb.onStop()
            },
        )

        root.addView(
            pulseOrbContainer,
            LinearLayout.LayoutParams(context.dp(16), context.dp(16)).apply { marginEnd = context.dp(4) },
        )
        root.addView(phaseBadgeText)
        root.addView(stepBadgeText)
        root.addView(
            statusText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        root.addView(
            pauseResumeButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = context.dp(5) },
        )
        root.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    fun bindAgentState(state: AgentRunUiState) {
        val phase = resolveDisplayPhase(state)
        val style = resolvePhaseVisual(phase)

        phaseBadgeText.text = when {
            phase == AgentPhase.VISION_FALLBACK -> "Vision SoM"
            state.activeSkillName != null && phase == AgentPhase.FAST_LOCAL -> "Local"
            else -> phase.hudLabel
        }
        applyPhaseStyle(style)

        stepBadgeText.text = if (state.currentStep <= 0) "0/${state.maxSteps}" else "${state.currentStep}/${state.maxSteps}"
        statusText.text = when (state.status) {
            AgentState.PAUSED -> "Dijeda"
            AgentState.WAITING_CONFIRMATION -> "Menunggu persetujuan"
            else -> state.lastActionSummary
                .ifBlank { state.lastThought }
                .ifBlank { "Membaca UI tree..." }
        }

        if (state.status == AgentState.RUNNING) startPulse() else stopPulse(resetVisual = true)

        pauseResumeButton.background = roundedRect(
            fillColor = HudPalette.SURFACE_ELEVATED,
            strokeColor = HudPalette.BORDER_SUBTLE,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
        if (state.status == AgentState.WAITING_CONFIRMATION) {
            pauseResumeButton.visibility = View.GONE
        } else {
            pauseResumeButton.visibility = View.VISIBLE
            pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Lanjut" else "Jeda"
        }

        stopButton.text = "STOP"
        stopButton.background = roundedRect(
            fillColor = HudPalette.DANGER_BTN,
            strokeColor = HudPalette.DANGER_BTN_BORDER,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
    }

    fun bindRecordingState(recordingState: SkillRecordingState) {
        val style = resolvePhaseVisual(AgentPhase.RECORDING)
        phaseBadgeText.text = "REC"
        applyPhaseStyle(style)

        stepBadgeText.text = "${recordingState.steps.size}x"
        statusText.text = recordingState.lastEventSummary
            .ifBlank { "Rekam interaksi Anda di aplikasi target..." }
        startPulse()

        pauseResumeButton.visibility = View.VISIBLE
        pauseResumeButton.text = "Simpan"
        pauseResumeButton.background = roundedRect(
            fillColor = HudPalette.ACCENT_SOLID_BTN,
            strokeColor = HudPalette.ACCENT_BORDER,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )

        stopButton.text = "Batal"
        stopButton.background = roundedRect(
            fillColor = HudPalette.DANGER_BTN,
            strokeColor = HudPalette.DANGER_BTN_BORDER,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
    }

    fun stopPulse(resetVisual: Boolean = false) {
        pulseAnimator?.cancel()
        pulseAnimator = null
        if (resetVisual) {
            pulseHaloView.scaleX = 1.3f
            pulseHaloView.scaleY = 1.3f
            pulseHaloView.alpha = 0.22f
        }
    }

    private fun applyPhaseStyle(style: HudPhaseVisual) {
        phaseBadgeText.setTextColor(style.textColor)
        phaseBadgeText.background = roundedRect(
            fillColor = style.chipBgColor,
            strokeColor = style.chipBorderColor,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
        pulseDotView.background = circleDrawable(style.dotColor)
        pulseHaloView.background = circleDrawable(style.dotColor)
    }

    private fun startPulse() {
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
}
