package com.aldxynnnn.droidpilot.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentState
import kotlin.math.roundToInt

/**
 * User control callbacks emitted by [FloatingHudManager].
 */
data class AgentHudCallbacks(
    val onPauseResume: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onDeny: () -> Unit = {},
    val onFinishRecording: () -> Unit = {},
    val onCancelRecording: () -> Unit = onStop,
)

/**
 * Manages the `TYPE_APPLICATION_OVERLAY` Floating HUD for active task progress,
 * Safety Gate confirmations, and Teach-by-Showing skill recording.
 *
 * Uses `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL or FLAG_LAYOUT_IN_SCREEN` so touches
 * outside the HUD always pass cleanly to the underlying app, and only calls
 * `WindowManager.updateViewLayout` during drags or confirmation-card visibility toggles.
 */
class FloatingHudManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var agentCallbacks: AgentHudCallbacks = AgentHudCallbacks()

    private var rootContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pillHolder: HudPillViewHolder? = null
    private var confirmationHolder: HudConfirmationCardViewHolder? = null
    private var isAttached = false
    private var isRecordingMode = false

    fun bindAgentCallbacks(callbacks: AgentHudCallbacks) {
        agentCallbacks = callbacks
    }

    fun unbindAgentCallbacks(callbacks: AgentHudCallbacks) {
        if (agentCallbacks === callbacks) {
            agentCallbacks = AgentHudCallbacks()
        }
    }

    fun render(state: AgentRunUiState) {
        runOnMain {
            isRecordingMode = false
            val shouldShow = state.status == AgentState.RUNNING ||
                state.status == AgentState.PAUSED ||
                state.status == AgentState.WAITING_CONFIRMATION

            if (!shouldShow || (!isAttached && !Settings.canDrawOverlays(appContext))) {
                hideInternal()
                return@runOnMain
            }

            ensureAttached()
            if (!isAttached) return@runOnMain

            pillHolder?.bindAgentState(state)
            val confirmVisibilityChanged = confirmationHolder?.bind(state) == true
            if (confirmVisibilityChanged) {
                updateLayoutSafely()
            }
        }
    }

    fun renderRecording(recordingState: SkillRecordingState) {
        runOnMain {
            if (!recordingState.isRecording || (!isAttached && !Settings.canDrawOverlays(appContext))) {
                if (isRecordingMode) {
                    isRecordingMode = false
                    hideInternal()
                }
                return@runOnMain
            }

            isRecordingMode = true
            ensureAttached()
            if (!isAttached) return@runOnMain

            val confirmVisibilityChanged = confirmationHolder?.hide() == true
            pillHolder?.bindRecordingState(recordingState)
            if (confirmVisibilityChanged) {
                updateLayoutSafely()
            }
        }
    }

    fun hide() {
        runOnMain {
            isRecordingMode = false
            hideInternal()
        }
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

        val pill = HudPillViewHolder(
            context = appContext,
            isRecordingModeProvider = { isRecordingMode },
            callbacksProvider = { agentCallbacks },
        )
        val confirmCard = HudConfirmationCardViewHolder(
            context = appContext,
            callbacksProvider = { agentCallbacks },
        )

        attachDragListener(pill.root)

        val screenWidth = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(appContext.dp(280))
        val maxPillWidth = (screenWidth * 0.94f).roundToInt()
        val cardWidth = (screenWidth * 0.92f).roundToInt().coerceAtMost(appContext.dp(356))

        val container = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(appContext.dp(8), appContext.dp(4), appContext.dp(8), appContext.dp(4))
            addView(
                pill.root,
                LinearLayout.LayoutParams(maxPillWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            addView(
                confirmCard.root,
                LinearLayout.LayoutParams(cardWidth, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = appContext.dp(8)
                },
            )
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = appContext.dp(44)
        }

        val added = runCatching { wm.addView(container, params) }.isSuccess
        if (added) {
            rootContainer = container
            layoutParams = params
            pillHolder = pill
            confirmationHolder = confirmCard
            isAttached = true
        }
    }

    private fun updateLayoutSafely() {
        val wm = windowManager ?: return
        val container = rootContainer ?: return
        val params = layoutParams ?: return
        if (!isAttached) return
        runCatching { wm.updateViewLayout(container, params) }
    }

    private fun hideInternal() {
        pillHolder?.stopTimer()
        confirmationHolder?.cancelAnimations()

        val wm = windowManager
        val container = rootContainer
        if (isAttached && wm != null && container != null) {
            runCatching { wm.removeView(container) }
        }
        rootContainer = null
        layoutParams = null
        pillHolder = null
        confirmationHolder = null
        isAttached = false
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
}
