package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.Button
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import kotlin.math.roundToInt

/**
 * Shared Warm Charcoal + Signal Terracotta palette and drawable helpers for the Floating HUD.
 * Mirrors DESIGN.md ("Calm Precision Instrument") and ui/theme/Color.kt.
 */
internal object HudPalette {
    val PILL_BG = 0xF516181C.toInt()
    val CARD_BG = 0xFA16181C.toInt()
    val SURFACE_ELEVATED = 0xFF1F2228.toInt()
    val DEEP_SURFACE = 0xFF0E0F11.toInt()
    val BORDER_SUBTLE = 0xFF2A2E36.toInt()

    val TEXT_PRIMARY = 0xFFF5F4F0.toInt()
    val TEXT_SECONDARY = 0xFF9CA0AA.toInt()
    val TEXT_ON_ACCENT = 0xFF1A0B05.toInt()
    val TEXT_ON_SOLID = 0xFFFFFFFF.toInt()

    val ACCENT = 0xFFF07346.toInt()
    val ACCENT_TEXT = 0xFFF59A78.toInt()
    val ACCENT_BG = 0xFF2C1913.toInt()
    val ACCENT_BORDER = 0x66F07346.toInt()

    val RECORDING_DOT = 0xFFF87171.toInt()
    val RECORDING_TEXT = 0xFFFCA5A5.toInt()
    val RECORDING_BG = 0xFF2D1517.toInt()
    val RECORDING_BORDER = 0x66F87171.toInt()

    val SEMANTIC_READY = 0xFF34D399.toInt()
    val SEMANTIC_READY_TEXT = 0xFF6EE7B7.toInt()
    val SEMANTIC_READY_BG = 0xFF11261E.toInt()
    val SEMANTIC_READY_BORDER = 0x4D34D399.toInt()

    val SEMANTIC_WARN = 0xFFF59E0B.toInt()
    val SEMANTIC_WARN_TEXT = 0xFFFCD34D.toInt()
    val SEMANTIC_WARN_BG = 0xFF2B200E.toInt()
    val SEMANTIC_WARN_BORDER = 0x66F59E0B.toInt()

    val DANGER_BTN = 0xFFDC2626.toInt()
    val DANGER_BTN_BORDER = 0xFFEF4444.toInt()
    val CONFIRM_BTN = 0xFF16A34A.toInt()
    val CONFIRM_BTN_BORDER = 0xFF34D399.toInt()
}

internal data class HudPhaseVisual(
    val dotColor: Int,
    val textColor: Int,
    val chipBgColor: Int,
    val chipBorderColor: Int,
)

internal enum class HudHapticKind {
    TAP,
    CONFIRM,
    STOP,
}

internal fun resolveDisplayPhase(state: AgentRunUiState): AgentPhase = when (state.status) {
    AgentState.WAITING_CONFIRMATION -> AgentPhase.SAFETY_PAUSE
    AgentState.PAUSED -> AgentPhase.PAUSED
    else -> if (state.phase == AgentPhase.IDLE) AgentPhase.OBSERVING else state.phase
}

internal fun resolvePhaseVisual(phase: AgentPhase): HudPhaseVisual = when (phase) {
    AgentPhase.OBSERVING -> HudPhaseVisual(
        dotColor = HudPalette.TEXT_SECONDARY,
        textColor = HudPalette.TEXT_PRIMARY,
        chipBgColor = HudPalette.SURFACE_ELEVATED,
        chipBorderColor = HudPalette.BORDER_SUBTLE,
    )
    AgentPhase.FAST_LOCAL -> HudPhaseVisual(
        dotColor = HudPalette.SEMANTIC_READY,
        textColor = HudPalette.SEMANTIC_READY_TEXT,
        chipBgColor = HudPalette.SEMANTIC_READY_BG,
        chipBorderColor = HudPalette.SEMANTIC_READY_BORDER,
    )
    AgentPhase.AI_PLANNING,
    AgentPhase.VISION_FALLBACK,
    -> HudPhaseVisual(
        dotColor = HudPalette.ACCENT,
        textColor = HudPalette.ACCENT_TEXT,
        chipBgColor = HudPalette.ACCENT_BG,
        chipBorderColor = HudPalette.ACCENT_BORDER,
    )
    AgentPhase.RECORDING -> HudPhaseVisual(
        dotColor = HudPalette.RECORDING_DOT,
        textColor = HudPalette.RECORDING_TEXT,
        chipBgColor = HudPalette.RECORDING_BG,
        chipBorderColor = HudPalette.RECORDING_BORDER,
    )
    AgentPhase.RECOVERING,
    AgentPhase.SAFETY_PAUSE,
    AgentPhase.PAUSED,
    -> HudPhaseVisual(
        dotColor = HudPalette.SEMANTIC_WARN,
        textColor = HudPalette.SEMANTIC_WARN_TEXT,
        chipBgColor = HudPalette.SEMANTIC_WARN_BG,
        chipBorderColor = HudPalette.SEMANTIC_WARN_BORDER,
    )
    else -> HudPhaseVisual(
        dotColor = HudPalette.ACCENT,
        textColor = HudPalette.TEXT_PRIMARY,
        chipBgColor = HudPalette.SURFACE_ELEVATED,
        chipBorderColor = HudPalette.BORDER_SUBTLE,
    )
}

internal fun Context.dp(value: Int): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP,
    value.toFloat(),
    resources.displayMetrics,
).roundToInt()

internal fun roundedRect(
    fillColor: Int,
    strokeColor: Int? = null,
    strokeWidthPx: Int = 0,
    radiusPx: Float,
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = radiusPx
    setColor(fillColor)
    if (strokeColor != null && strokeWidthPx > 0) {
        setStroke(strokeWidthPx, strokeColor)
    }
}

internal fun circleDrawable(fillColor: Int): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fillColor)
}

internal fun Context.createPillButton(
    label: String,
    bgColor: Int,
    strokeColor: Int? = null,
    textColor: Int = HudPalette.TEXT_ON_SOLID,
    hapticKind: HudHapticKind = HudHapticKind.TAP,
    onClick: () -> Unit,
): Button = Button(this).apply {
    text = label
    isAllCaps = false
    isSingleLine = true
    maxLines = 1
    gravity = Gravity.CENTER
    includeFontPadding = false
    setTextColor(textColor)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    typeface = Typeface.DEFAULT_BOLD
    minWidth = 0
    minimumWidth = 0
    minHeight = 0
    minimumHeight = 0
    setPadding(dp(11), dp(6), dp(11), dp(6))
    background = roundedRect(
        fillColor = bgColor,
        strokeColor = strokeColor,
        strokeWidthPx = if (strokeColor != null) dp(1) else 0,
        radiusPx = dp(999).toFloat(),
    )
    setOnClickListener { view ->
        val hapticFlag = when (hapticKind) {
            HudHapticKind.STOP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
            HudHapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            HudHapticKind.TAP -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(hapticFlag)
        onClick()
    }
}
