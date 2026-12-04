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
import com.aldxynnnn.droidpilot.core.model.AgentState
import kotlin.math.roundToInt

/**
 * Mengelola overlay Floating Live HUD bergaya Dynamic Island menggunakan [WindowManager] (`TYPE_APPLICATION_OVERLAY`).
 * Menampilkan dark glass capsule pill selama agen aktif dan kartu konfirmasi saat `WAITING_CONFIRMATION`.
 */
class FloatingHudManager(
    context: Context,
    private val onPauseResume: () -> Unit,
    private val onStop: () -> Unit,
    private val onConfirm: () -> Unit,
    private val onDeny: () -> Unit,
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
    private lateinit var stepBadgeText: TextView
    private lateinit var statusText: TextView
    private lateinit var pauseResumeButton: Button
    private lateinit var stopButton: Button
    private var pulseAnimator: ObjectAnimator? = null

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
                state.status == AgentState.PAUSED ||
                state.status == AgentState.WAITING_CONFIRMATION

            if (!shouldShow || !Settings.canDrawOverlays(appContext)) {
                hideInternal()
                return@runOnMain
            }

            ensureAttached()
            if (!isAttached) return@runOnMain

            bindPill(state)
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
            y = dp(36)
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
        stepBadgeText.text = if (state.currentStep <= 0) {
            "INIT"
        } else {
            "${state.currentStep}/${state.maxSteps}"
        }

        statusText.text = when (state.status) {
            AgentState.PAUSED -> "Dijeda"
            AgentState.WAITING_CONFIRMATION -> "Butuh Konfirmasi"
            else -> state.lastActionSummary
                .ifBlank { state.lastThought }
                .ifBlank { "Mengamati layar..." }
        }

        val dotColor = when (state.status) {
            AgentState.RUNNING -> COLOR_STATUS_ACTIVE
            else -> COLOR_WARNING_BORDER
        }
        pulseDotView.background = circleDrawable(dotColor)
        pulseHaloView.background = circleDrawable(dotColor)

        if (state.status == AgentState.RUNNING) {
            startPulseAnimation()
        } else {
            stopPulseAnimation()
        }

        if (state.status == AgentState.WAITING_CONFIRMATION) {
            pauseResumeButton.visibility = View.GONE
        } else {
            pauseResumeButton.visibility = View.VISIBLE
            pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Lanjut" else "Jeda"
        }
    }

    private fun startPulseAnimation() {
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator?.cancel()
        pulseHaloView.alpha = 0.6f
        pulseHaloView.scaleX = 1f
        pulseHaloView.scaleY = 1f
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
            pulseHaloView,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.85f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.85f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.6f, 0f),
        ).apply {
            duration = 1_050L
            repeatMode = ValueAnimator.RESTART
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseHaloView.scaleX = 1.35f
        pulseHaloView.scaleY = 1.35f
        pulseHaloView.alpha = 0.25f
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
            "SAFETY GATE$kw"
        } else {
            "KONFIRMASI AGEN"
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
                strokeColor = COLOR_PILL_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(12), dp(8), dp(10), dp(8))
            elevation = dp(12).toFloat()
        }

        pulseOrbContainer = FrameLayout(appContext).apply {
            clipChildren = false
            clipToPadding = false
        }
        pulseHaloView = View(appContext).apply {
            background = circleDrawable(COLOR_STATUS_ACTIVE)
            alpha = 0.55f
        }
        pulseDotView = View(appContext).apply {
            background = circleDrawable(COLOR_STATUS_ACTIVE)
        }
        pulseOrbContainer.addView(
            pulseHaloView,
            FrameLayout.LayoutParams(dp(9), dp(9), Gravity.CENTER),
        )
        pulseOrbContainer.addView(
            pulseDotView,
            FrameLayout.LayoutParams(dp(9), dp(9), Gravity.CENTER),
        )

        stepBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_CYAN_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedRect(
                fillColor = COLOR_STEP_BADGE_BG,
                strokeColor = COLOR_STEP_BADGE_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(999).toFloat(),
            )
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }

        statusText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }

        pauseResumeButton = createPillButton(
            label = "Jeda",
            bgColor = COLOR_NEUTRAL_BTN,
            strokeColor = COLOR_NEUTRAL_BTN_BORDER,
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
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(4) },
        )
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
            ).apply { marginEnd = dp(6) },
        )
        pillRow.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        attachDragListener(pillRow)
        val maxPillWidth = (appContext.resources.displayMetrics.widthPixels * 0.92f).roundToInt()
        root.addView(
            pillRow,
            LinearLayout.LayoutParams(maxPillWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        confirmationCard = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_CARD_BG,
                strokeColor = COLOR_WARNING_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(20).toFloat(),
            )
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(14).toFloat()
        }

        confirmationBadgeText = TextView(appContext).apply {
            setTextColor(COLOR_WARNING_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            background = roundedRect(
                fillColor = COLOR_WARNING_BADGE_BG,
                strokeColor = COLOR_WARNING_BORDER,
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
            setTextColor(COLOR_CYAN_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            background = roundedRect(
                fillColor = COLOR_TARGET_BOX_BG,
                strokeColor = COLOR_PILL_BORDER,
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
            bgColor = COLOR_NEUTRAL_BTN,
            strokeColor = COLOR_NEUTRAL_BTN_BORDER,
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
            LinearLayout.LayoutParams(
                0,
                dp(40),
                1f,
            ).apply { marginEnd = dp(8) },
        )
        buttonRow.addView(
            confirmContinueButton,
            LinearLayout.LayoutParams(
                0,
                dp(40),
                1f,
            ),
        )

        confirmationCard.addView(
            confirmationBadgeText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        confirmationCard.addView(confirmationTitleText)
        confirmationCard.addView(confirmationMessageText)
        confirmationCard.addView(
            confirmationTargetText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        confirmationCard.addView(buttonRow)

        root.addView(
            confirmationCard,
            LinearLayout.LayoutParams(
                dp(320),
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) },
        )

        return root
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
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
        private val COLOR_PILL_BG = Color.parseColor("#EB0B0F19")
        private val COLOR_PILL_BORDER = Color.parseColor("#3338BDF8")
        private val COLOR_STATUS_ACTIVE = Color.parseColor("#10B981")
        private val COLOR_STEP_BADGE_BG = Color.parseColor("#1E293B")
        private val COLOR_STEP_BADGE_BORDER = Color.parseColor("#4D38BDF8")
        private val COLOR_CYAN_TEXT = Color.parseColor("#38BDF8")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F1F5F9")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#CBD5E1")
        private val COLOR_NEUTRAL_BTN = Color.parseColor("#1E293B")
        private val COLOR_NEUTRAL_BTN_BORDER = Color.parseColor("#334155")
        private val COLOR_DANGER_BTN = Color.parseColor("#E11D48")
        private val COLOR_DANGER_BTN_BORDER = Color.parseColor("#FB7185")
        private val COLOR_CONFIRM_BTN = Color.parseColor("#059669")
        private val COLOR_CONFIRM_BTN_BORDER = Color.parseColor("#34D399")
        private val COLOR_CARD_BG = Color.parseColor("#F50F172A")
        private val COLOR_TARGET_BOX_BG = Color.parseColor("#FF070A12")
        private val COLOR_WARNING_BADGE_BG = Color.parseColor("#451A03")
        private val COLOR_WARNING_BORDER = Color.parseColor("#F59E0B")
        private val COLOR_WARNING_TEXT = Color.parseColor("#FBBF24")
    }
}
