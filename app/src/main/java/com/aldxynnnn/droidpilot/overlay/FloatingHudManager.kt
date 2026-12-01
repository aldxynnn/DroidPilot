package com.aldxynnnn.droidpilot.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.model.AgentState
import kotlin.math.roundToInt

/**
 * Mengelola overlay Floating Live HUD menggunakan [WindowManager] (`TYPE_APPLICATION_OVERLAY`).
 * Menampilkan pill ringkas selama agen aktif dan kartu konfirmasi saat `WAITING_CONFIRMATION`.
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
    private lateinit var stepBadgeText: TextView
    private lateinit var statusText: TextView
    private lateinit var pauseResumeButton: Button
    private lateinit var stopButton: Button

    private lateinit var confirmationCard: LinearLayout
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
            "Mulai..."
        } else {
            "Step ${state.currentStep}/${state.maxSteps}"
        }

        statusText.text = when (state.status) {
            AgentState.PAUSED -> "Dijeda"
            AgentState.WAITING_CONFIRMATION -> "Menunggu konfirmasi"
            else -> state.lastActionSummary
                .ifBlank { state.lastThought }
                .ifBlank { "Mengamati layar..." }
        }

        if (state.status == AgentState.WAITING_CONFIRMATION) {
            pauseResumeButton.visibility = View.GONE
        } else {
            pauseResumeButton.visibility = View.VISIBLE
            pauseResumeButton.text = if (state.status == AgentState.PAUSED) "Lanjut" else "Jeda"
        }
    }

    private fun bindConfirmation(state: AgentRunUiState) {
        val pending: PendingConfirmation? = state.pendingConfirmation
        val showCard = state.status == AgentState.WAITING_CONFIRMATION && pending != null
        if (!showCard || pending == null) {
            confirmationCard.visibility = View.GONE
            return
        }

        confirmationCard.visibility = View.VISIBLE
        confirmationTitleText.text = if (pending.isFromSafetyGate) {
            val kw = pending.matchedKeyword?.let { " ($it)" }.orEmpty()
            "Peringatan Keamanan$kw"
        } else {
            "Konfirmasi Aksi Agen"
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
                radiusPx = dp(24).toFloat(),
            )
            setPadding(dp(12), dp(8), dp(10), dp(8))
            elevation = dp(8).toFloat()
        }

        stepBadgeText = TextView(appContext).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedRect(
                fillColor = COLOR_STEP_BADGE_BG,
                radiusPx = dp(12).toFloat(),
            )
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        statusText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }

        pauseResumeButton = createPillButton(
            label = "Jeda",
            bgColor = COLOR_NEUTRAL_BTN,
            onClick = onPauseResume,
        )

        stopButton = createPillButton(
            label = "STOP",
            bgColor = COLOR_DANGER_BTN,
            onClick = onStop,
        )

        pillRow.addView(stepBadgeText)
        pillRow.addView(
            statusText,
            LinearLayout.LayoutParams(dp(128), LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        pillRow.addView(
            pauseResumeButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32),
            ).apply { marginEnd = dp(6) },
        )
        pillRow.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32),
            ),
        )

        attachDragListener(pillRow)
        root.addView(pillRow)

        confirmationCard = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundedRect(
                fillColor = COLOR_CARD_BG,
                strokeColor = COLOR_WARNING_BORDER,
                strokeWidthPx = dp(1),
                radiusPx = dp(16).toFloat(),
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(10).toFloat()
        }

        confirmationTitleText = TextView(appContext).apply {
            setTextColor(COLOR_WARNING_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }

        confirmationMessageText = TextView(appContext).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(4))
        }

        confirmationTargetText = TextView(appContext).apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(8))
        }

        val buttonRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(6), 0, 0)
        }

        confirmCancelButton = createPillButton(
            label = "Batalkan",
            bgColor = COLOR_NEUTRAL_BTN,
            onClick = onDeny,
        )

        confirmContinueButton = createPillButton(
            label = "Lanjutkan",
            bgColor = COLOR_CONFIRM_BTN,
            onClick = onConfirm,
        )

        buttonRow.addView(
            confirmCancelButton,
            LinearLayout.LayoutParams(
                0,
                dp(38),
                1f,
            ).apply { marginEnd = dp(8) },
        )
        buttonRow.addView(
            confirmContinueButton,
            LinearLayout.LayoutParams(
                0,
                dp(38),
                1f,
            ),
        )

        confirmationCard.addView(confirmationTitleText)
        confirmationCard.addView(confirmationMessageText)
        confirmationCard.addView(confirmationTargetText)
        confirmationCard.addView(buttonRow)

        root.addView(
            confirmationCard,
            LinearLayout.LayoutParams(
                dp(310),
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )

        return root
    }

    private fun createPillButton(
        label: String,
        bgColor: Int,
        onClick: () -> Unit,
    ): Button {
        return Button(appContext).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = roundedRect(
                fillColor = bgColor,
                radiusPx = dp(16).toFloat(),
            )
            setOnClickListener { onClick() }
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

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            appContext.resources.displayMetrics,
        ).roundToInt()
    }

    companion object {
        private val COLOR_PILL_BG = Color.parseColor("#EB111827")
        private val COLOR_PILL_BORDER = Color.parseColor("#40FFFFFF")
        private val COLOR_STEP_BADGE_BG = Color.parseColor("#1D4ED8")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#E5E7EB")
        private val COLOR_NEUTRAL_BTN = Color.parseColor("#374151")
        private val COLOR_DANGER_BTN = Color.parseColor("#DC2626")
        private val COLOR_CONFIRM_BTN = Color.parseColor("#16A34A")
        private val COLOR_CARD_BG = Color.parseColor("#F5111827")
        private val COLOR_WARNING_BORDER = Color.parseColor("#F59E0B")
        private val COLOR_WARNING_TEXT = Color.parseColor("#FCD34D")
    }
}
