package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState

/**
 * Compact Floating HUD pill with a static semantic status indicator, live elapsed timer
 * (`Step 2/15 · 4s`), phase label, status summary, and Pause/Resume/Stop controls.
 * Avoids infinite 60fps animations to prevent UI thread and compositor overhead.
 */
internal class HudPillViewHolder(
    private val context: Context,
    private val isRecordingModeProvider: () -> Boolean,
    private val callbacksProvider: () -> AgentHudCallbacks,
) {
    val root: LinearLayout
    private val statusDotView: View
    private val phaseBadgeText: TextView
    private val metaLineText: TextView
    private val statusText: TextView
    private val pauseResumeButton: Button
    private val stopButton: Button

    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerRunning = false
    private var sessionKey: Long? = null
    private var runStartRealtimeMs: Long = 0L
    private var currentStepCount: Int = 0
    private var currentMaxSteps: Int = 15
    private var currentRecordingCount: Int = 0
    private var isCurrentlyRecording: Boolean = false
    private var lastAppliedPhase: AgentPhase? = null
    private var lastPrimaryButtonMode: Int = -1

    private val timerTick = object : Runnable {
        override fun run() {
            if (!timerRunning) return
            renderMetaLine()
            timerHandler.postDelayed(this, TIMER_TICK_MS)
        }
    }

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedRect(
                fillColor = HudPalette.PILL_BG,
                strokeColor = HudPalette.BORDER_SUBTLE,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(24).toFloat(),
            )
            setPadding(context.dp(12), context.dp(8), context.dp(10), context.dp(8))
            elevation = context.dp(8).toFloat()
        }

        statusDotView = View(context).apply {
            background = circleDrawable(HudPalette.ACCENT)
        }

        phaseBadgeText = TextView(context).apply {
            setTextColor(HudPalette.ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            background = roundedRect(
                fillColor = HudPalette.ACCENT_BG,
                strokeColor = HudPalette.ACCENT_BORDER,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
            setPadding(context.dp(8), context.dp(2), context.dp(8), context.dp(2))
        }

        metaLineText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            setPadding(context.dp(6), 0, 0, 0)
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                statusDotView,
                LinearLayout.LayoutParams(context.dp(8), context.dp(8)).apply {
                    marginEnd = context.dp(7)
                },
            )
            addView(phaseBadgeText)
            addView(metaLineText)
        }

        statusText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, context.dp(3), 0, 0)
        }

        val infoColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(topRow)
            addView(statusText)
        }

        pauseResumeButton = context.createPillButton(
            label = "Pause",
            bgColor = HudPalette.SURFACE_ELEVATED,
            strokeColor = HudPalette.BORDER_SUBTLE,
            textColor = HudPalette.TEXT_PRIMARY,
            hapticKind = HudHapticKind.TAP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onFinishRecording() else cb.onPauseResume()
            },
        )

        stopButton = context.createPillButton(
            label = "Stop",
            bgColor = HudPalette.DANGER_BTN,
            strokeColor = HudPalette.DANGER_BTN_BORDER,
            textColor = HudPalette.TEXT_ON_SOLID,
            hapticKind = HudHapticKind.STOP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onCancelRecording() else cb.onStop()
            },
        )

        root.addView(
            infoColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(8)
            },
        )
        root.addView(
            pauseResumeButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = context.dp(6) },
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
        isCurrentlyRecording = false
        currentStepCount = state.currentStep.coerceAtLeast(0)
        currentMaxSteps = state.maxSteps.coerceAtLeast(1)

        val incomingKey = state.taskRunId ?: -1L
        if (sessionKey != incomingKey || runStartRealtimeMs == 0L) {
            sessionKey = incomingKey
            runStartRealtimeMs = SystemClock.elapsedRealtime()
        }

        phaseBadgeText.text = when {
            phase == AgentPhase.VISION_FALLBACK -> "Vision SoM"
            state.activeSkillName != null && phase == AgentPhase.FAST_LOCAL -> "Local"
            else -> phase.hudLabel
        }
        applyPhaseStyleIfNeeded(phase)

        statusText.text = when (state.status) {
            AgentState.PAUSED -> "Paused"
            AgentState.WAITING_CONFIRMATION -> "Approval required"
            else -> state.lastActionSummary
                .ifBlank { state.lastThought }
                .ifBlank { "Reading screen..." }
        }

        renderMetaLine()
        if (state.status == AgentState.RUNNING) {
            startElapsedTimer()
        } else {
            stopElapsedTimer()
        }

        if (state.status == AgentState.WAITING_CONFIRMATION) {
            pauseResumeButton.visibility = View.GONE
        } else {
            pauseResumeButton.visibility = View.VISIBLE
            pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Resume" else "Pause"
            applyPrimaryButtonStyleIfNeeded(MODE_PAUSE_RESUME)
        }
        stopButton.text = "Stop"
    }

    fun bindRecordingState(recordingState: SkillRecordingState) {
        if (!isCurrentlyRecording || runStartRealtimeMs == 0L) {
            sessionKey = null
            runStartRealtimeMs = SystemClock.elapsedRealtime()
        }
        isCurrentlyRecording = true
        currentRecordingCount = recordingState.steps.size

        phaseBadgeText.text = "REC"
        applyPhaseStyleIfNeeded(AgentPhase.RECORDING)

        statusText.text = recordingState.lastEventSummary
            .ifBlank { "Recording interactions in target app..." }

        renderMetaLine()
        startElapsedTimer()

        pauseResumeButton.visibility = View.VISIBLE
        pauseResumeButton.text = "Save"
        applyPrimaryButtonStyleIfNeeded(MODE_SAVE_RECORDING)
        stopButton.text = "Cancel"
    }

    fun stopTimer() {
        stopElapsedTimer()
        sessionKey = null
        runStartRealtimeMs = 0L
    }

    private fun startElapsedTimer() {
        if (timerRunning) return
        timerRunning = true
        timerHandler.removeCallbacks(timerTick)
        timerHandler.postDelayed(timerTick, TIMER_TICK_MS)
    }

    private fun stopElapsedTimer() {
        timerRunning = false
        timerHandler.removeCallbacks(timerTick)
    }

    private fun renderMetaLine() {
        val elapsedSec = if (runStartRealtimeMs > 0L) {
            ((SystemClock.elapsedRealtime() - runStartRealtimeMs) / 1_000L).coerceAtLeast(0L)
        } else {
            0L
        }
        metaLineText.text = if (isCurrentlyRecording) {
            "$currentRecordingCount ${if (currentRecordingCount == 1) "step" else "steps"} · ${elapsedSec}s"
        } else {
            "Step $currentStepCount/$currentMaxSteps · ${elapsedSec}s"
        }
    }

    private fun applyPhaseStyleIfNeeded(phase: AgentPhase) {
        if (lastAppliedPhase == phase) return
        lastAppliedPhase = phase
        val style = resolvePhaseVisual(phase)
        phaseBadgeText.setTextColor(style.textColor)
        phaseBadgeText.background = roundedRect(
            fillColor = style.chipBgColor,
            strokeColor = style.chipBorderColor,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
        statusDotView.background = circleDrawable(style.dotColor)
    }

    private fun applyPrimaryButtonStyleIfNeeded(mode: Int) {
        if (lastPrimaryButtonMode == mode) return
        lastPrimaryButtonMode = mode
        if (mode == MODE_SAVE_RECORDING) {
            pauseResumeButton.setTextColor(HudPalette.TEXT_ON_ACCENT)
            pauseResumeButton.background = roundedRect(
                fillColor = HudPalette.ACCENT,
                strokeColor = HudPalette.ACCENT_BORDER,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
        } else {
            pauseResumeButton.setTextColor(HudPalette.TEXT_PRIMARY)
            pauseResumeButton.background = roundedRect(
                fillColor = HudPalette.SURFACE_ELEVATED,
                strokeColor = HudPalette.BORDER_SUBTLE,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
        }
    }

    private companion object {
        const val TIMER_TICK_MS = 1_000L
        const val MODE_PAUSE_RESUME = 1
        const val MODE_SAVE_RECORDING = 2
    }
}
