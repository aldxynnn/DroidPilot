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
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecordingState
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.ThemeMode
import kotlin.math.abs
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
 * Manages the `TYPE_APPLICATION_OVERLAY` Dynamic Island Floating HUD for active task
 * progress, Safety Gate confirmations, skill recording, and interactive Settings preview.
 */
class FloatingHudManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var agentCallbacks: AgentHudCallbacks = AgentHudCallbacks()

    @Volatile
    private var activeThemeMode: ThemeMode = ThemeMode.SYSTEM

    @Volatile
    private var activeLanguage: AppLanguage = AppLanguage.INDONESIAN

    private var rootContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pillHolder: HudPillViewHolder? = null
    private var confirmationHolder: HudConfirmationCardViewHolder? = null
    private var isAttached = false
    private var isRecordingMode = false
    private var isPreviewActive = false
    private var previewPaused = false
    private var previewStepIndex = 0
    private var savedCallbacksBeforePreview: AgentHudCallbacks? = null

    private val previewStepsRunnable = object : Runnable {
        override fun run() {
            if (!isPreviewActive) return
            if (previewPaused) {
                mainHandler.postDelayed(this, 600L)
                return
            }
            val isIndo = activeLanguage == AppLanguage.INDONESIAN
            val samples = listOf(
                Triple(AgentPhase.OBSERVING, 1, if (isIndo) "Membaca layar aktif..." else "Reading active screen..."),
                Triple(AgentPhase.FAST_LOCAL, 2, "OPEN_APP com.android.settings"),
                Triple(AgentPhase.AI_PLANNING, 3, if (isIndo) "CLICK Baterai" else "CLICK Battery"),
                Triple(AgentPhase.AI_PLANNING, 4, if (isIndo) "Merangkum penggunaan baterai..." else "Summarizing battery usage..."),
            )
            if (previewStepIndex >= samples.size) {
                stopPreview()
                return
            }
            val (phase, step, summary) = samples[previewStepIndex]
            previewStepIndex++
            render(
                AgentRunUiState(
                    taskRunId = -999L,
                    status = AgentState.RUNNING,
                    phase = phase,
                    currentStep = step,
                    maxSteps = samples.size,
                    lastActionSummary = summary,
                ),
            )
            mainHandler.postDelayed(this, 2_200L)
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        activeThemeMode = themeMode
        runOnMain {
            if (!isAttached) return@runOnMain
            val tokens = HudPalette.resolve(appContext, activeThemeMode)
            pillHolder?.applyTheme(tokens)
            confirmationHolder?.applyTheme(tokens)
        }
    }

    fun setLanguage(language: AppLanguage) {
        activeLanguage = language
        runOnMain {
            if (!isAttached) return@runOnMain
            pillHolder?.setLanguage(language)
            confirmationHolder?.setLanguage(language)
        }
    }

    fun bindAgentCallbacks(callbacks: AgentHudCallbacks) {
        if (isPreviewActive) {
            savedCallbacksBeforePreview = callbacks
        } else {
            agentCallbacks = callbacks
        }
    }

    fun unbindAgentCallbacks(callbacks: AgentHudCallbacks) {
        if (agentCallbacks === callbacks) {
            agentCallbacks = AgentHudCallbacks()
        }
        if (savedCallbacksBeforePreview === callbacks) {
            savedCallbacksBeforePreview = null
        }
    }

    /**
     * Shows an interactive live preview of the animated Floating HUD (e.g., from Settings)
     * when overlay permission is granted. Returns true if preview started, false if permission missing.
     */
    fun showInteractivePreview(): Boolean {
        if (!Settings.canDrawOverlays(appContext)) return false
        runOnMain {
            if (isPreviewActive) {
                stopPreview()
            }
            isPreviewActive = true
            previewPaused = false
            previewStepIndex = 0
            savedCallbacksBeforePreview = agentCallbacks
            agentCallbacks = AgentHudCallbacks(
                onPauseResume = {
                    previewPaused = !previewPaused
                    val isIndo = activeLanguage == AppLanguage.INDONESIAN
                    render(
                        AgentRunUiState(
                            taskRunId = -999L,
                            status = if (previewPaused) AgentState.PAUSED else AgentState.RUNNING,
                            phase = if (previewPaused) AgentPhase.PAUSED else AgentPhase.AI_PLANNING,
                            currentStep = previewStepIndex.coerceAtLeast(1),
                            maxSteps = 4,
                            lastActionSummary = if (isIndo) "Pratinjau HUD mengambang" else "Floating HUD preview",
                        ),
                    )
                },
                onStop = { stopPreview() },
                onConfirm = { stopPreview() },
                onDeny = { stopPreview() },
            )
            mainHandler.removeCallbacks(previewStepsRunnable)
            previewStepsRunnable.run()
        }
        return true
    }

    private fun stopPreview() {
        mainHandler.removeCallbacks(previewStepsRunnable)
        isPreviewActive = false
        previewPaused = false
        savedCallbacksBeforePreview?.let { agentCallbacks = it }
        savedCallbacksBeforePreview = null
        hideInternal()
    }

    fun render(state: AgentRunUiState) {
        runOnMain {
            if (state.taskRunId != -999L && isPreviewActive) {
                mainHandler.removeCallbacks(previewStepsRunnable)
                isPreviewActive = false
                previewPaused = false
                savedCallbacksBeforePreview?.let { agentCallbacks = it }
                savedCallbacksBeforePreview = null
            }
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

            val tokens = HudPalette.resolve(appContext, activeThemeMode)
            pillHolder?.setLanguage(activeLanguage)
            confirmationHolder?.setLanguage(activeLanguage)
            pillHolder?.applyTheme(tokens)
            confirmationHolder?.applyTheme(tokens)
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

            val tokens = HudPalette.resolve(appContext, activeThemeMode)
            pillHolder?.setLanguage(activeLanguage)
            pillHolder?.applyTheme(tokens)
            val confirmVisibilityChanged = confirmationHolder?.hide() == true
            pillHolder?.bindRecordingState(recordingState)
            if (confirmVisibilityChanged) {
                updateLayoutSafely()
            }
        }
    }

    fun hide() {
        runOnMain {
            mainHandler.removeCallbacks(previewStepsRunnable)
            if (isPreviewActive) {
                isPreviewActive = false
                previewPaused = false
                savedCallbacksBeforePreview?.let { agentCallbacks = it }
                savedCallbacksBeforePreview = null
            }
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
        val tokens = HudPalette.resolve(appContext, activeThemeMode)

        val pill = HudPillViewHolder(
            context = appContext,
            initialTokens = tokens,
            initialLanguage = activeLanguage,
            isRecordingModeProvider = { isRecordingMode },
            callbacksProvider = { agentCallbacks },
            onLayoutChanged = { updateLayoutSafely() },
        )
        val confirmCard = HudConfirmationCardViewHolder(
            context = appContext,
            initialTokens = tokens,
            initialLanguage = activeLanguage,
            callbacksProvider = { agentCallbacks },
        )

        attachDragListener(pill.root)

        val screenWidth = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(appContext.dp(280))
        val maxPillWidth = (screenWidth * 0.90f).roundToInt().coerceAtMost(appContext.dp(376))
        val cardWidth = (screenWidth * 0.90f).roundToInt().coerceAtMost(appContext.dp(360))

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
            y = appContext.dp(48)
        }

        val added = runCatching { wm.addView(container, params) }.isSuccess
        if (added) {
            rootContainer = container
            layoutParams = params
            pillHolder = pill
            confirmationHolder = confirmCard
            isAttached = true

            // Spring Dynamic Island entrance
            pill.root.alpha = 0f
            pill.root.scaleX = 0.88f
            pill.root.scaleY = 0.88f
            pill.root.translationY = -appContext.dp(18).toFloat()
            pill.root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(280L)
                .setInterpolator(OvershootInterpolator(0.85f))
                .start()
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
        pillHolder?.stopAnimationsAndTimer()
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
        var isDragging = false
        val touchSlop = appContext.dp(6).toFloat()

        targetView.setOnTouchListener { _, event ->
            val params = layoutParams ?: return@setOnTouchListener false
            val metrics = appContext.resources.displayMetrics
            val maxXOffset = (metrics.widthPixels * 0.25f).roundToInt()
            val minY = appContext.dp(24)
            val maxY = (metrics.heightPixels - appContext.dp(120)).coerceAtLeast(minY)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        params.x = (initialX + dx.roundToInt()).coerceIn(-maxXOffset, maxXOffset)
                        params.y = (initialY + dy.roundToInt()).coerceIn(minY, maxY)
                        updateLayoutSafely()
                        true
                    } else {
                        false
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = isDragging
                    isDragging = false
                    wasDragging
                }

                else -> false
            }
        }
    }
}
