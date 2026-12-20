package com.aldxynnnn.droidpilot.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.Button
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.ThemeMode
import kotlin.math.roundToInt

/**
 * Dual-Mode Pilot Cobalt Spatial Glass palette tokens for the Floating HUD Dynamic Island.
 */
internal data class HudThemeTokens(
    val isDark: Boolean,
    val pillBg: Int,
    val cardBg: Int,
    val surfaceElevated: Int,
    val deepSurface: Int,
    val borderSpecular: Int,
    val trackMuted: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textOnAccent: Int,
    val textOnSolid: Int,
    val accent: Int,
    val opticalIce: Int,
    val accentText: Int,
    val accentBg: Int,
    val accentBorder: Int,
    val recordingDot: Int,
    val recordingText: Int,
    val recordingBg: Int,
    val recordingBorder: Int,
    val readyDot: Int,
    val readyText: Int,
    val readyBg: Int,
    val readyBorder: Int,
    val warnDot: Int,
    val warnText: Int,
    val warnBg: Int,
    val warnBorder: Int,
    val stopBg: Int,
    val stopBorder: Int,
    val stopText: Int,
    val confirmBtn: Int,
    val confirmBtnBorder: Int,
)

internal object HudPalette {
    val DARK = HudThemeTokens(
        isDark = true,
        pillBg = 0xFA0B101A.toInt(),
        cardBg = 0xFC101724.toInt(),
        surfaceElevated = 0x22FFFFFF,
        deepSurface = 0x99070A10.toInt(),
        borderSpecular = 0x2EFFFFFF,
        trackMuted = 0x22FFFFFF,
        textPrimary = 0xFFF3F6FA.toInt(),
        textSecondary = 0xFF9AA6B8.toInt(),
        textOnAccent = 0xFFFFFFFF.toInt(),
        textOnSolid = 0xFFFFFFFF.toInt(),
        accent = 0xFF4B83FF.toInt(),
        opticalIce = 0xFF38BDF8.toInt(),
        accentText = 0xFF93C5FD.toInt(),
        accentBg = 0x264B83FF,
        accentBorder = 0x554B83FF,
        recordingDot = 0xFFF87171.toInt(),
        recordingText = 0xFFFCA5A5.toInt(),
        recordingBg = 0x2AEF4444,
        recordingBorder = 0x66EF4444,
        readyDot = 0xFF34D399.toInt(),
        readyText = 0xFF6EE7B7.toInt(),
        readyBg = 0x2234D399,
        readyBorder = 0x4D34D399,
        warnDot = 0xFFFBBF24.toInt(),
        warnText = 0xFFFDE68A.toInt(),
        warnBg = 0x24FBBF24,
        warnBorder = 0x55FBBF24,
        stopBg = 0x33EF4444,
        stopBorder = 0x7AEF4444,
        stopText = 0xFFFCA5A5.toInt(),
        confirmBtn = 0xFF2563EB.toInt(),
        confirmBtnBorder = 0xFF4B83FF.toInt(),
    )

    val LIGHT = HudThemeTokens(
        isDark = false,
        pillBg = 0xFFFFFFFF.toInt(),
        cardBg = 0xFFFFFFFF.toInt(),
        surfaceElevated = 0xFFEDF2FA.toInt(),
        deepSurface = 0xFFE7EDF6.toInt(),
        borderSpecular = 0x240F172A,
        trackMuted = 0x1A0F172A,
        textPrimary = 0xFF0F172A.toInt(),
        textSecondary = 0xFF526074.toInt(),
        textOnAccent = 0xFFFFFFFF.toInt(),
        textOnSolid = 0xFFFFFFFF.toInt(),
        accent = 0xFF1D5BF5.toInt(),
        opticalIce = 0xFF0EA5E9.toInt(),
        accentText = 0xFF1D5BF5.toInt(),
        accentBg = 0x181D5BF5,
        accentBorder = 0x441D5BF5,
        recordingDot = 0xFFDC2626.toInt(),
        recordingText = 0xFFB91C1C.toInt(),
        recordingBg = 0x1ADC2626,
        recordingBorder = 0x4DDC2626,
        readyDot = 0xFF15803D.toInt(),
        readyText = 0xFF15803D.toInt(),
        readyBg = 0x1615803D,
        readyBorder = 0x4015803D,
        warnDot = 0xFFB45309.toInt(),
        warnText = 0xFFB45309.toInt(),
        warnBg = 0x1AD97706,
        warnBorder = 0x4DD97706,
        stopBg = 0x18DC2626,
        stopBorder = 0x55DC2626,
        stopText = 0xFFDC2626.toInt(),
        confirmBtn = 0xFF1D5BF5.toInt(),
        confirmBtnBorder = 0xFF1D5BF5.toInt(),
    )

    fun resolve(context: Context, mode: ThemeMode): HudThemeTokens {
        val isDark = when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> {
                val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightFlags == Configuration.UI_MODE_NIGHT_YES
            }
        }
        return if (isDark) DARK else LIGHT
    }
}

internal data class HudPhaseVisual(
    val dotColor: Int,
    val secondaryColor: Int,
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

internal fun resolvePhaseVisual(phase: AgentPhase, tokens: HudThemeTokens): HudPhaseVisual = when (phase) {
    AgentPhase.OBSERVING -> HudPhaseVisual(
        dotColor = tokens.accent,
        secondaryColor = tokens.opticalIce,
        textColor = tokens.textPrimary,
        chipBgColor = tokens.surfaceElevated,
        chipBorderColor = tokens.borderSpecular,
    )
    AgentPhase.FAST_LOCAL -> HudPhaseVisual(
        dotColor = tokens.readyDot,
        secondaryColor = tokens.opticalIce,
        textColor = tokens.readyText,
        chipBgColor = tokens.readyBg,
        chipBorderColor = tokens.readyBorder,
    )
    AgentPhase.AI_PLANNING,
    AgentPhase.VISION_FALLBACK,
    -> HudPhaseVisual(
        dotColor = tokens.accent,
        secondaryColor = tokens.opticalIce,
        textColor = tokens.accentText,
        chipBgColor = tokens.accentBg,
        chipBorderColor = tokens.accentBorder,
    )
    AgentPhase.RECORDING -> HudPhaseVisual(
        dotColor = tokens.recordingDot,
        secondaryColor = tokens.recordingText,
        textColor = tokens.recordingText,
        chipBgColor = tokens.recordingBg,
        chipBorderColor = tokens.recordingBorder,
    )
    AgentPhase.RECOVERING,
    AgentPhase.SAFETY_PAUSE,
    AgentPhase.PAUSED,
    -> HudPhaseVisual(
        dotColor = tokens.warnDot,
        secondaryColor = tokens.warnText,
        textColor = tokens.warnText,
        chipBgColor = tokens.warnBg,
        chipBorderColor = tokens.warnBorder,
    )
    else -> HudPhaseVisual(
        dotColor = tokens.accent,
        secondaryColor = tokens.opticalIce,
        textColor = tokens.textPrimary,
        chipBgColor = tokens.surfaceElevated,
        chipBorderColor = tokens.borderSpecular,
    )
}

internal fun localizedPhaseLabel(phase: AgentPhase, isLocalSkill: Boolean, language: AppLanguage): String {
    return if (language == AppLanguage.INDONESIAN) {
        when {
            phase == AgentPhase.VISION_FALLBACK -> "Visi AI"
            isLocalSkill && phase == AgentPhase.FAST_LOCAL -> "Lokal"
            phase == AgentPhase.FAST_LOCAL -> "Cepat"
            phase == AgentPhase.AI_PLANNING -> "Berpikir"
            phase == AgentPhase.OBSERVING -> "Membaca"
            phase == AgentPhase.RECOVERING -> "Memulihkan"
            phase == AgentPhase.SAFETY_PAUSE -> "Butuh izin"
            phase == AgentPhase.PAUSED -> "Dijeda"
            phase == AgentPhase.RECORDING -> "Merekam"
            else -> "Aktif"
        }
    } else {
        when {
            phase == AgentPhase.VISION_FALLBACK -> "Vision"
            isLocalSkill && phase == AgentPhase.FAST_LOCAL -> "Local"
            phase == AgentPhase.FAST_LOCAL -> "Fast"
            phase == AgentPhase.AI_PLANNING -> "Thinking"
            phase == AgentPhase.OBSERVING -> "Reading"
            phase == AgentPhase.RECOVERING -> "Recovering"
            phase == AgentPhase.SAFETY_PAUSE -> "Approval"
            phase == AgentPhase.PAUSED -> "Paused"
            phase == AgentPhase.RECORDING -> "REC"
            else -> "Active"
        }
    }
}

/**
 * Formats internal engine action summaries into clean human-readable localized HUD text.
 */
internal fun formatHudActionSummary(
    raw: String,
    language: AppLanguage = AppLanguage.INDONESIAN,
): String {
    val isIndo = language == AppLanguage.INDONESIAN
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return if (isIndo) "Membaca layar..." else "Reading screen..."

    val cleanedPrefix = trimmed
        .replace(Regex("""^0-Token\s*[·•-]\s*""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""^\[MockAI\]\s*""", RegexOption.IGNORE_CASE), "")
        .trim()

    val openAppMatch = Regex("""^OPEN_APP\s+([A-Za-z0-9_.]+)$""").matchEntire(cleanedPrefix)
    if (openAppMatch != null) {
        val pkg = openAppMatch.groupValues[1]
        val appName = pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        return if (isIndo) "Membuka $appName" else "Opening $appName"
    }

    val clickMatch = Regex("""^CLICK\s+(.+)$""").matchEntire(cleanedPrefix)
    if (clickMatch != null) {
        val target = clickMatch.groupValues[1].trim()
        return if (isIndo) "Mengetuk $target" else "Tap $target"
    }

    val typeMatch = Regex("""^TYPE\s+(.+)$""").matchEntire(cleanedPrefix)
    if (typeMatch != null) {
        val text = typeMatch.groupValues[1].trim()
        return if (isIndo) "Mengetik $text" else "Typing $text"
    }

    val scrollMatch = Regex("""^SCROLL(?:_DOWN|_UP)?\b(.*)$""").matchEntire(cleanedPrefix)
    if (scrollMatch != null) return if (isIndo) "Menggulir layar" else "Scrolling screen"

    return cleanedPrefix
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

@SuppressLint("ClickableViewAccessibility")
internal fun Context.createPillButton(
    label: String,
    bgColor: Int,
    strokeColor: Int? = null,
    textColor: Int,
    hapticKind: HudHapticKind = HudHapticKind.TAP,
    onClick: () -> Unit,
): Button = Button(this).apply {
    text = label
    isAllCaps = false
    isSingleLine = true
    maxLines = 1
    gravity = Gravity.CENTER
    includeFontPadding = false
    stateListAnimator = null
    setTextColor(textColor)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    minWidth = 0
    minimumWidth = 0
    minHeight = dp(34)
    minimumHeight = dp(34)
    setPadding(dp(12), dp(6), dp(12), dp(6))
    background = roundedRect(
        fillColor = bgColor,
        strokeColor = strokeColor,
        strokeWidthPx = if (strokeColor != null) dp(1) else 0,
        radiusPx = dp(999).toFloat(),
    )
    setOnTouchListener { v, event ->
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90L).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
            }
        }
        false
    }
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
