package com.aldxynnnn.droidpilot.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.sin

/**
 * Miniature 60fps animated optical ring indicator inside the Floating HUD,
 * echoing the Home screen LivingGlassCore with rotating specular light sweep
 * and hardware-tally pulse during recording.
 */
internal class HudOrbIndicatorView(context: Context) : View(context) {

    private var primaryColor: Int = 0xFF4B83FF.toInt()
    private var secondaryColor: Int = 0xFF38BDF8.toInt()
    private var trackColor: Int = 0x26FFFFFF
    private var isRecording: Boolean = false
    private var isAnimated: Boolean = true

    private var sweepRotation: Float = 0f
    private var pulsePhase: Float = 0f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val arcRect = RectF()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1_900L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            sweepRotation = anim.animatedValue as Float
            pulsePhase = (sweepRotation / 360f) * (2f * Math.PI.toFloat())
            invalidate()
        }
    }

    fun configure(
        primary: Int,
        secondary: Int,
        track: Int,
        recording: Boolean,
        animated: Boolean,
    ) {
        primaryColor = primary
        secondaryColor = secondary
        trackColor = track
        isRecording = recording
        isAnimated = animated
        if (animated && isAttachedToWindow) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
        invalidate()
    }

    fun stopAnimation() {
        animator.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isAnimated && !animator.isStarted) {
            animator.start()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val minDim = width.coerceAtMost(height).toFloat()
        if (minDim <= 0f) return

        val ringRadius = minDim * 0.36f
        val strokeW = (minDim * 0.11f).coerceAtLeast(2.2f)
        val pulse = 0.5f + 0.5f * sin(pulsePhase)

        // Subtle ambient inner glow
        haloPaint.color = withAlpha(primaryColor, if (isRecording) (42 + (pulse * 52).toInt()) else 36)
        canvas.drawCircle(cx, cy, minDim * 0.48f, haloPaint)

        // Frosted base track ring
        trackPaint.color = trackColor
        trackPaint.strokeWidth = strokeW
        canvas.drawCircle(cx, cy, ringRadius, trackPaint)

        // Rotating specular luminous arc (or steady ring when paused)
        arcRect.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
        arcPaint.strokeWidth = strokeW * 1.15f
        if (isRecording) {
            arcPaint.shader = null
            arcPaint.color = withAlpha(primaryColor, 175 + (pulse * 80).toInt())
            canvas.drawCircle(cx, cy, ringRadius, arcPaint)
        } else if (isAnimated) {
            canvas.save()
            canvas.rotate(sweepRotation, cx, cy)
            arcPaint.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    Color.TRANSPARENT,
                    withAlpha(primaryColor, 180),
                    secondaryColor,
                    Color.WHITE,
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.25f, 0.55f, 0.72f, 0.85f),
            )
            canvas.drawArc(arcRect, 0f, 290f, false, arcPaint)
            canvas.restore()
        } else {
            arcPaint.shader = null
            arcPaint.color = withAlpha(primaryColor, 200)
            canvas.drawCircle(cx, cy, ringRadius, arcPaint)
        }

        // Crisp center guidance dot
        dotPaint.color = if (isRecording) {
            withAlpha(primaryColor, 190 + (pulse * 65).toInt())
        } else {
            primaryColor
        }
        val dotR = minDim * (if (isRecording) (0.14f + pulse * 0.04f) else 0.12f)
        canvas.drawCircle(cx, cy, dotR, dotPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        val clamped = alpha.coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (clamped shl 24)
    }
}

/**
 * Razor-thin animated step progress rail along the bottom edge of the Floating HUD pill,
 * with smooth width interpolation and subtle traveling light shimmer while running.
 */
internal class HudProgressLineView(context: Context) : View(context) {

    private var displayProgress: Float = 0.08f
    private var targetProgress: Float = 0.08f
    private var activeColor: Int = 0xFF4B83FF.toInt()
    private var secondaryColor: Int = 0xFF38BDF8.toInt()
    private var trackColor: Int = 0x1FFFFFFF
    private var shimmerOffset: Float = 0f
    private var shimmerEnabled: Boolean = true

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private var progressAnimator: ValueAnimator? = null

    private val shimmerAnimator = ValueAnimator.ofFloat(-0.35f, 1.35f).apply {
        duration = 1_750L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            shimmerOffset = anim.animatedValue as Float
            invalidate()
        }
    }

    fun configure(
        progress: Float,
        primary: Int,
        secondary: Int,
        track: Int,
        shimmer: Boolean,
    ) {
        val clamped = progress.coerceIn(0.05f, 1f)
        activeColor = primary
        secondaryColor = secondary
        trackColor = track
        shimmerEnabled = shimmer

        if (kotlin.math.abs(clamped - targetProgress) > 0.005f) {
            targetProgress = clamped
            progressAnimator?.cancel()
            progressAnimator = ValueAnimator.ofFloat(displayProgress, targetProgress).apply {
                duration = 320L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    displayProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        if (shimmerEnabled && isAttachedToWindow) {
            if (!shimmerAnimator.isStarted) shimmerAnimator.start()
        } else {
            shimmerAnimator.cancel()
        }
        invalidate()
    }

    fun stopAnimation() {
        progressAnimator?.cancel()
        shimmerAnimator.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (shimmerEnabled && !shimmerAnimator.isStarted) {
            shimmerAnimator.start()
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h * 0.5f

        trackPaint.color = trackColor
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        val fillW = (w * displayProgress).coerceAtLeast(h)
        rect.set(0f, 0f, fillW, h)
        if (shimmerEnabled) {
            val sheenX = fillW * shimmerOffset
            val band = (fillW * 0.34f).coerceAtLeast(24f)
            fillPaint.shader = LinearGradient(
                sheenX - band,
                0f,
                sheenX + band,
                0f,
                intArrayOf(activeColor, secondaryColor, Color.WHITE, secondaryColor, activeColor),
                floatArrayOf(0f, 0.30f, 0.50f, 0.70f, 1f),
                Shader.TileMode.CLAMP,
            )
        } else {
            fillPaint.shader = null
            fillPaint.color = activeColor
        }
        canvas.drawRoundRect(rect, r, r, fillPaint)
    }
}
