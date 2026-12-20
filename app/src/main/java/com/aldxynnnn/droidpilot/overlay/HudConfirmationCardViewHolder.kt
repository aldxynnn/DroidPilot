package com.aldxynnnn.droidpilot.overlay

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.model.AgentState

/**
 * Safety Gate confirmation card inside the Floating HUD, requiring explicit human
 * approval before executing sensitive actions (`WAITING_CONFIRMATION`).
 */
internal class HudConfirmationCardViewHolder(
    private val context: Context,
    private val callbacksProvider: () -> AgentHudCallbacks,
) {
    val root: LinearLayout
    private val badgeText: TextView
    private val titleText: TextView
    private val messageText: TextView
    private val targetText: TextView

    val isVisible: Boolean
        get() = root.visibility == View.VISIBLE

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = HudPalette.CARD_BG,
                strokeColor = HudPalette.SEMANTIC_WARN_BORDER,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(18).toFloat(),
            )
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
            elevation = context.dp(10).toFloat()
        }

        badgeText = TextView(context).apply {
            setTextColor(HudPalette.SEMANTIC_WARN_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.05f
            background = roundedRect(
                fillColor = HudPalette.SEMANTIC_WARN_BG,
                strokeColor = HudPalette.SEMANTIC_WARN_BORDER,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(999).toFloat(),
            )
            setPadding(context.dp(10), context.dp(3), context.dp(10), context.dp(3))
        }

        titleText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, context.dp(8), 0, 0)
        }

        messageText = TextView(context).apply {
            setTextColor(HudPalette.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(context.dp(2).toFloat(), 1f)
            setPadding(0, context.dp(6), 0, context.dp(8))
        }

        targetText = TextView(context).apply {
            setTextColor(HudPalette.ACCENT_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            background = roundedRect(
                fillColor = HudPalette.DEEP_SURFACE,
                strokeColor = HudPalette.BORDER_SUBTLE,
                strokeWidthPx = context.dp(1),
                radiusPx = context.dp(10).toFloat(),
            )
            setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
        }

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, context.dp(12), 0, 0)
        }

        val denyButton = context.createPillButton(
            label = "Deny",
            bgColor = HudPalette.SURFACE_ELEVATED,
            strokeColor = HudPalette.BORDER_SUBTLE,
            textColor = HudPalette.TEXT_PRIMARY,
            hapticKind = HudHapticKind.TAP,
            onClick = { callbacksProvider().onDeny() },
        )

        val approveButton = context.createPillButton(
            label = "Approve",
            bgColor = HudPalette.CONFIRM_BTN,
            strokeColor = HudPalette.CONFIRM_BTN_BORDER,
            textColor = HudPalette.TEXT_ON_SOLID,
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
    }

    /**
     * Binds confirmation state and returns `true` if card visibility changed.
     */
    fun bind(state: AgentRunUiState): Boolean {
        val pending: PendingConfirmation? = state.pendingConfirmation
        val wasVisible = root.visibility == View.VISIBLE
        if (state.status != AgentState.WAITING_CONFIRMATION || pending == null) {
            root.visibility = View.GONE
            return wasVisible
        }

        root.visibility = View.VISIBLE
        if (!wasVisible) {
            root.alpha = 0f
            root.translationY = -context.dp(6).toFloat()
            root.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(160L)
                .start()
        }

        badgeText.text = if (pending.isFromSafetyGate) {
            val kw = pending.matchedKeyword?.uppercase()?.let { " · $it" }.orEmpty()
            "SAFETY PAUSE$kw"
        } else {
            "SAFETY PAUSE · APPROVAL"
        }
        titleText.text = if (pending.isFromSafetyGate) {
            "Sensitive action detected"
        } else {
            "Approval required"
        }
        messageText.text = pending.reason

        val target = pending.targetLabel?.takeIf { it.isNotBlank() }
        if (target != null) {
            targetText.visibility = View.VISIBLE
            targetText.text = "Target: $target"
        } else {
            targetText.visibility = View.GONE
        }
        return !wasVisible
    }

    /**
     * Hides the card and returns `true` if it was previously visible.
     */
    fun hide(): Boolean {
        val wasVisible = root.visibility == View.VISIBLE
        root.visibility = View.GONE
        return wasVisible
    }

    fun cancelAnimations() {
        root.animate().cancel()
    }
}
