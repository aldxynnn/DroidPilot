package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage

/**
 * Dynamic Island-inspired Floating HUD pill with:
 * - Live 60fps miniature rotating optical ring ([HudOrbIndicatorView]) — tap to toggle compact mini mode
 * - Smooth animated bottom step progress rail ([HudProgressLineView]) with subtle light shimmer
 * - Micro-animated crossfade/slide action summary updates
 * - Tactile spring-scale Pause/Stop controls with full Indonesian/English localization
 */
internal class HudPillViewHolder(
    private val context: Context,
    initialTokens: HudThemeTokens,
    initialLanguage: AppLanguage,
    private val isRecordingModeProvider: () -> Boolean,
    private val callbacksProvider: () -> AgentHudCallbacks,
    private val onLayoutChanged: () -> Unit = {},
) {
    val root: LinearLayout
    private val contentRow: LinearLayout
    private val orbIndicator: HudOrbIndicatorView
    private val phaseLabelText: TextView
    private val metaLineText: TextView
    private val statusText: TextView
    private val pauseResumeButton: Button
    private val stopButton: Button
    private val progressLine: HudProgressLineView

    private var tokens: HudThemeTokens = initialTokens
    private var language: AppLanguage = initialLanguage
    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerRunning = false
    private var sessionKey: Long? = null
    private var runStartRealtimeMs: Long = 0L
    private var currentStepCount: Int = 0
    private var currentMaxSteps: Int = 15
    private var currentRecordingCount: Int = 0
    private var isCurrentlyRecording: Boolean = false
    private var isPausedOrWaiting: Boolean = false
    private var isCompactMode: Boolean = false
    private var lastAppliedPhase: AgentPhase? = null
    private var lastPrimaryButtonMode: Int = -1
    private var lastDisplayedStatus: String = ""

    private val timerTick = object : Runnable {
        override fun run() {
            if (!timerRunning) return
            renderMetaLine()
            timerHandler.postDelayed(this, TIMER_TICK_MS)
        }
    }

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = context.dp(14).toFloat()
            clipToPadding = false
        }

        contentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(11), context.dp(10), context.dp(11), context.dp(9))
        }

        orbIndicator = HudOrbIndicatorView(context).apply {
            setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                toggleCompactMode()
            }
        }

        phaseLabelText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            isSingleLine = true
        }

        metaLineText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            setPadding(context.dp(6), 0, 0, 0)
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(phaseLabelText)
            addView(metaLineText)
        }

        statusText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, context.dp(2), 0, 0)
        }

        val infoColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(topRow)
            addView(statusText)
        }

        pauseResumeButton = context.createPillButton(
            label = if (language == AppLanguage.INDONESIAN) "Jeda" else "Pause",
            bgColor = tokens.surfaceElevated,
            strokeColor = tokens.borderSpecular,
            textColor = tokens.textPrimary,
            hapticKind = HudHapticKind.TAP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onFinishRecording() else cb.onPauseResume()
            },
        )

        stopButton = context.createPillButton(
            label = if (language == AppLanguage.INDONESIAN) "Berhenti" else "Stop",
            bgColor = tokens.stopBg,
            strokeColor = tokens.stopBorder,
            textColor = tokens.stopText,
            hapticKind = HudHapticKind.STOP,
            onClick = {
                val cb = callbacksProvider()
                if (isRecordingModeProvider()) cb.onCancelRecording() else cb.onStop()
            },
        )

        contentRow.addView(
            orbIndicator,
            LinearLayout.LayoutParams(context.dp(30), context.dp(30)).apply {
                marginEnd = context.dp(10)
            },
        )
        contentRow.addView(
            infoColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(8)
            },
        )
        contentRow.addView(
            pauseResumeButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = context.dp(6) },
        )
        contentRow.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        progressLine = HudProgressLineView(context)

        root.addView(
            contentRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            progressLine,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                context.dp(3),
            ).apply {
                marginStart = context.dp(18)
                marginEnd = context.dp(18)
                bottomMargin = context.dp(4)
            },
        )

        applyTheme(tokens)
    }

    fun setLanguage(newLanguage: AppLanguage) {
        language = newLanguage
        renderMetaLine()
    }

    private fun toggleCompactMode() {
        isCompactMode = !isCompactMode
        statusText.visibility = if (isCompactMode) View.GONE else View.VISIBLE
        if (!isCurrentlyRecording && !isPausedOrWaiting) {
            pauseResumeButton.visibility = if (isCompactMode) View.GONE else View.VISIBLE
        }
        progressLine.visibility = if (isCompactMode) View.GONE else View.VISIBLE
        root.animate()
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(75L)
            .withEndAction {
                root.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
            }
            .start()
        onLayoutChanged()
    }

    fun applyTheme(newTokens: HudThemeTokens) {
        tokens = newTokens
        root.background = roundedRect(
            fillColor = tokens.pillBg,
            strokeColor = tokens.borderSpecular,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(26).toFloat(),
        )
        metaLineText.setTextColor(tokens.textSecondary)
        statusText.setTextColor(tokens.textPrimary)
        stopButton.setTextColor(tokens.stopText)
        stopButton.background = roundedRect(
            fillColor = tokens.stopBg,
            strokeColor = tokens.stopBorder,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
        val phaseToReapply = lastAppliedPhase ?: AgentPhase.OBSERVING
        lastAppliedPhase = null
        applyPhaseStyleIfNeeded(phaseToReapply, animated = !isPausedOrWaiting)

        val btnMode = lastPrimaryButtonMode
        lastPrimaryButtonMode = -1
        applyPrimaryButtonStyleIfNeeded(if (btnMode == MODE_SAVE_RECORDING) MODE_SAVE_RECORDING else MODE_PAUSE_RESUME)
    }

    fun bindAgentState(state: AgentRunUiState) {
        val phase = resolveDisplayPhase(state)
        isCurrentlyRecording = false
        isPausedOrWaiting = state.status == AgentState.PAUSED || state.status == AgentState.WAITING_CONFIRMATION
        currentStepCount = state.currentStep.coerceAtLeast(0)
        currentMaxSteps = state.maxSteps.coerceAtLeast(1)

        val incomingKey = state.taskRunId ?: -1L
        if (sessionKey != incomingKey || runStartRealtimeMs == 0L) {
            sessionKey = incomingKey
            runStartRealtimeMs = SystemClock.elapsedRealtime()
        }

        val isIndo = language == AppLanguage.INDONESIAN
        phaseLabelText.text = localizedPhaseLabel(
            phase = phase,
            isLocalSkill = state.activeSkillName != null,
            language = language,
        )
        applyPhaseStyleIfNeeded(phase, animated = state.status == AgentState.RUNNING)

        val nextStatus = when (state.status) {
            AgentState.PAUSED -> if (isIndo) "Dijeda sementara" else "Paused"
            AgentState.WAITING_CONFIRMATION -> if (isIndo) "Menunggu persetujuan Anda" else "Approval required"
            else -> formatHudActionSummary(
                raw = state.lastActionSummary.ifBlank { state.lastThought },
                language = language,
            )
        }
        updateStatusTextAnimated(nextStatus)

        val style = resolvePhaseVisual(phase, tokens)
        val progress = (currentStepCount.toFloat() / currentMaxSteps.toFloat()).coerceIn(0.08f, 1f)
        progressLine.configure(
            progress = progress,
            primary = style.dotColor,
            secondary = style.secondaryColor,
            track = tokens.trackMuted,
            shimmer = state.status == AgentState.RUNNING,
        )

        renderMetaLine()
        if (state.status == AgentState.RUNNING) {
            startElapsedTimer()
        } else {
            stopElapsedTimer()
        }

        if (state.status == AgentState.WAITING_CONFIRMATION) {
            pauseResumeButton.visibility = View.GONE
        } else {
            pauseResumeButton.visibility = if (isCompactMode) View.GONE else View.VISIBLE
            pauseResumeButton.text = if (state.status == AgentState.PAUSED) {
                if (isIndo) "Lanjut" else "Resume"
            } else {
                if (isIndo) "Jeda" else "Pause"
            }
            applyPrimaryButtonStyleIfNeeded(MODE_PAUSE_RESUME)
        }
        stopButton.text = if (isIndo) "Stop" else "Stop"
    }

    fun bindRecordingState(recordingState: SkillRecordingState) {
        if (!isCurrentlyRecording || runStartRealtimeMs == 0L) {
            sessionKey = null
            runStartRealtimeMs = SystemClock.elapsedRealtime()
        }
        isCurrentlyRecording = true
        isPausedOrWaiting = false
        currentRecordingCount = recordingState.steps.size
        val isIndo = language == AppLanguage.INDONESIAN

        phaseLabelText.text = if (isIndo) "Merekam" else "REC"
        applyPhaseStyleIfNeeded(AgentPhase.RECORDING, animated = true)

        val nextStatus = recordingState.lastEventSummary
            .ifBlank { if (isIndo) "Merekam ketukan & ketikan..." else "Recording interactions..." }
        updateStatusTextAnimated(nextStatus)

        val style = resolvePhaseVisual(AgentPhase.RECORDING, tokens)
        progressLine.configure(
            progress = ((currentRecordingCount.coerceAtLeast(1) % 10) / 10f).coerceIn(0.15f, 1f),
            primary = style.dotColor,
            secondary = style.secondaryColor,
            track = tokens.trackMuted,
            shimmer = true,
        )

        renderMetaLine()
        startElapsedTimer()

        pauseResumeButton.visibility = View.VISIBLE
        pauseResumeButton.text = if (isIndo) "Simpan" else "Save"
        applyPrimaryButtonStyleIfNeeded(MODE_SAVE_RECORDING)
        stopButton.text = if (isIndo) "Batal" else "Cancel"
    }

    fun stopAnimationsAndTimer() {
        stopElapsedTimer()
        orbIndicator.stopAnimation()
        progressLine.stopAnimation()
        statusText.animate().cancel()
        root.animate().cancel()
        sessionKey = null
        runStartRealtimeMs = 0L
        lastDisplayedStatus = ""
    }

    private fun updateStatusTextAnimated(nextText: String) {
        if (nextText == lastDisplayedStatus) return
        val hadPrevious = lastDisplayedStatus.isNotEmpty()
        lastDisplayedStatus = nextText
        if (!hadPrevious) {
            statusText.text = nextText
            return
        }
        statusText.animate().cancel()
        statusText.alpha = 0f
        statusText.translationY = context.dp(5).toFloat()
        statusText.text = nextText
        statusText.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(170L)
            .setInterpolator(DecelerateInterpolator())
            .start()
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
        val isIndo = language == AppLanguage.INDONESIAN
        val secUnit = if (isIndo) "dtk" else "s"
        metaLineText.text = if (isCurrentlyRecording) {
            if (isIndo) {
                "· $currentRecordingCount langkah · ${elapsedSec}$secUnit"
            } else {
                "· $currentRecordingCount ${if (currentRecordingCount == 1) "step" else "steps"} · ${elapsedSec}$secUnit"
            }
        } else {
            "· $currentStepCount/$currentMaxSteps · ${elapsedSec}$secUnit"
        }
    }

    private fun applyPhaseStyleIfNeeded(phase: AgentPhase, animated: Boolean) {
        val style = resolvePhaseVisual(phase, tokens)
        if (lastAppliedPhase != phase) {
            lastAppliedPhase = phase
            phaseLabelText.setTextColor(style.textColor)
        }
        orbIndicator.configure(
            primary = style.dotColor,
            secondary = style.secondaryColor,
            track = tokens.trackMuted,
            recording = phase == AgentPhase.RECORDING,
            animated = animated,
        )
    }

    private fun applyPrimaryButtonStyleIfNeeded(mode: Int) {
        if (lastPrimaryButtonMode == mode) return
        lastPrimaryButtonMode = mode
        if (mode == MODE_SAVE_RECORDING) {
            pauseResumeButton.setTextColor(tokens.textOnAccent)
            pauseResumeButton.background = roundedRect(
                fillColor = tokens.accent,
                strokeColor = tokens.accentBorder,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
        } else {
            pauseResumeButton.setTextColor(tokens.textPrimary)
            pauseResumeButton.background = roundedRect(
                fillColor = tokens.surfaceElevated,
                strokeColor = tokens.borderSpecular,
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
