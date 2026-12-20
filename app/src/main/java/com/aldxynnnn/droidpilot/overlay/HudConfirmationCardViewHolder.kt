package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage

/**
 * Safety Gate confirmation card sliding smoothly beneath the Floating HUD pill,
 * fully synchronized with Dual-Mode theme and Indonesian/English language.
 */
internal class HudConfirmationCardViewHolder(
    private val context: Context,
    initialTokens: HudThemeTokens,
    initialLanguage: AppLanguage,
    private val callbacksProvider: () -> AgentHudCallbacks,
) {
    val root: LinearLayout
    private val badgeText: TextView
    private val titleText: TextView
    private val messageText: TextView
    private val targetText: TextView
    private val denyButton: Button
    private val approveButton: Button

    private var language: AppLanguage = initialLanguage

    val isVisible: Boolean
        get() = root.visibility == View.VISIBLE

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
            elevation = context.dp(14).toFloat()
        }

        badgeText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.04f
        }

        titleText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(0, context.dp(6), 0, 0)
        }

        messageText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(context.dp(2).toFloat(), 1f)
            setPadding(0, context.dp(5), 0, context.dp(8))
        }

        targetText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, context.dp(12), 0, 0)
        }

        denyButton = context.createPillButton(
            label = if (language == AppLanguage.INDONESIAN) "Tolak" else "Deny",
            bgColor = initialTokens.surfaceElevated,
            strokeColor = initialTokens.borderSpecular,
            textColor = initialTokens.textPrimary,
            hapticKind = HudHapticKind.TAP,
            onClick = { callbacksProvider().onDeny() },
        )

        approveButton = context.createPillButton(
            label = if (language == AppLanguage.INDONESIAN) "Izinkan" else "Approve",
            bgColor = initialTokens.confirmBtn,
            strokeColor = initialTokens.confirmBtnBorder,
            textColor = initialTokens.textOnSolid,
            hapticKind = HudHapticKind.CONFIRM,
            onClick = { callbacksProvider().onConfirm() },
        )

        buttonRow.addView(
            denyButton,
            LinearLayout.LayoutParams(0, context.dp(40), 1f).apply { marginEnd = context.dp(8) },
        )
        buttonRow.addView(
            approveButton,
            LinearLayout.LayoutParams(0, context.dp(40), 1f),
        )

        root.addView(
            badgeText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(titleText)
        root.addView(messageText)
        root.addView(
            targetText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(buttonRow)

        applyTheme(initialTokens)
    }

    fun setLanguage(newLanguage: AppLanguage) {
        language = newLanguage
        val isIndo = language == AppLanguage.INDONESIAN
        denyButton.text = if (isIndo) "Tolak" else "Deny"
        approveButton.text = if (isIndo) "Izinkan" else "Approve"
    }

    fun applyTheme(tokens: HudThemeTokens) {
        root.background = roundedRect(
            fillColor = tokens.cardBg,
            strokeColor = tokens.warnBorder,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(20).toFloat(),
        )
        badgeText.setTextColor(tokens.warnText)
        titleText.setTextColor(tokens.textPrimary)
        messageText.setTextColor(tokens.textSecondary)
        targetText.setTextColor(tokens.accentText)
        targetText.background = roundedRect(
            fillColor = tokens.deepSurface,
            strokeColor = tokens.borderSpecular,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(12).toFloat(),
        )
        denyButton.setTextColor(tokens.textPrimary)
        denyButton.background = roundedRect(
            fillColor = tokens.surfaceElevated,
            strokeColor = tokens.borderSpecular,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
        approveButton.setTextColor(tokens.textOnSolid)
        approveButton.background = roundedRect(
            fillColor = tokens.confirmBtn,
            strokeColor = tokens.confirmBtnBorder,
            strokeWidthPx = context.dp(1),
            radiusPx = context.dp(999).toFloat(),
        )
    }

    fun bind(state: AgentRunUiState): Boolean {
        val pending: PendingConfirmation? = state.pendingConfirmation
        val wasVisible = root.visibility == View.VISIBLE
        if (state.status != AgentState.WAITING_CONFIRMATION || pending == null) {
            root.visibility = View.GONE
            return wasVisible
        }

        val isIndo = language == AppLanguage.INDONESIAN
        root.visibility = View.VISIBLE
        if (!wasVisible) {
            root.alpha = 0f
            root.scaleX = 0.95f
            root.scaleY = 0.95f
            root.translationY = -context.dp(10).toFloat()
            root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(OvershootInterpolator(0.8f))
                .start()
        }

        badgeText.text = if (pending.isFromSafetyGate) {
            val kw = pending.matchedKeyword?.uppercase()?.let { " · $it" }.orEmpty()
            if (isIndo) "PENGAMAN$kw" else "SAFETY PAUSE$kw"
        } else {
            if (isIndo) "PERLU PERSETUJUAN" else "APPROVAL REQUIRED"
        }
        titleText.text = if (pending.isFromSafetyGate) {
            if (isIndo) "Aksi sensitif terdeteksi" else "Sensitive action detected"
        } else {
            if (isIndo) "Izinkan langkah berikutnya?" else "Approve next action?"
        }
        messageText.text = pending.reason
        denyButton.text = if (isIndo) "Tolak" else "Deny"
        approveButton.text = if (isIndo) "Izinkan" else "Approve"

        val target = pending.targetLabel?.takeIf { it.isNotBlank() }
        if (target != null) {
            targetText.visibility = View.VISIBLE
            targetText.text = "Target: $target"
        } else {
            targetText.visibility = View.GONE
        }
        return !wasVisible
    }

    fun hide(): Boolean {
        val wasVisible = root.visibility == View.VISIBLE
        root.visibility = View.GONE
        return wasVisible
    }

    fun cancelAnimations() {
        root.animate().cancel()
    }
}
