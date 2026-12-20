package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Color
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
 * Palet warna dan helper drawable bersama untuk Floating HUD.
 * Selaras dengan token di `DESIGN.md` dan `ui/theme/Color.kt`.
 */
internal object HudPalette {
    val PILL_BG = Color.parseColor("#F2111318")
    val CARD_BG = Color.parseColor("#F7151820")
    val SURFACE_ELEVATED = Color.parseColor("#1D222D")
    val DEEP_SURFACE = Color.parseColor("#0D1016")
    val BORDER_SUBTLE = Color.parseColor("#2B3240")

    val TEXT_PRIMARY = Color.parseColor("#F8FAFC")
    val TEXT_SECONDARY = Color.parseColor("#94A3B8")

    val ACCENT = Color.parseColor("#38BDF8")
    val ACCENT_TEXT = Color.parseColor("#7DD3FC")
    val ACCENT_BG = Color.parseColor("#14283A")
    val ACCENT_BORDER = Color.parseColor("#6638BDF8")
    val ACCENT_SOLID_BTN = Color.parseColor("#0284C7")

    val RECORDING_DOT = Color.parseColor("#EF4444")
    val RECORDING_TEXT = Color.parseColor("#FCA5A5")
    val RECORDING_BG = Color.parseColor("#351015")
    val RECORDING_BORDER = Color.parseColor("#66EF4444")

    val SEMANTIC_FAST = Color.parseColor("#10B981")
    val SEMANTIC_FAST_TEXT = Color.parseColor("#6EE7B7")
    val SEMANTIC_FAST_BG = Color.parseColor("#0D261F")
    val SEMANTIC_FAST_BORDER = Color.parseColor("#4010B981")

    val SEMANTIC_WARN = Color.parseColor("#F59E0B")
    val SEMANTIC_WARN_TEXT = Color.parseColor("#FCD34D")
    val SEMANTIC_WARN_BG = Color.parseColor("#2A1D0A")
    val SEMANTIC_WARN_BORDER = Color.parseColor("#66F59E0B")

    val DANGER_BTN = Color.parseColor("#DC2626")
    val DANGER_BTN_BORDER = Color.parseColor("#F87171")
    val CONFIRM_BTN = Color.parseColor("#059669")
    val CONFIRM_BTN_BORDER = Color.parseColor("#34D399")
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
        dotColor = HudPalette.SEMANTIC_FAST,
        textColor = HudPalette.SEMANTIC_FAST_TEXT,
        chipBgColor = HudPalette.SEMANTIC_FAST_BG,
        chipBorderColor = HudPalette.SEMANTIC_FAST_BORDER,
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
    hapticKind: HudHapticKind = HudHapticKind.TAP,
    onClick: () -> Unit,
): Button = Button(this).apply {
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
