package com.aldxynnnn.droidpilot.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import com.aldxynnnn.droidpilot.core.model.GuidanceHighlight
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mengelola **AR Guidance Overlay** non-interaktif (`FLAG_NOT_TOUCHABLE`) di atas layar Android.
 * Menyorot koordinat `Rect` (`boundsInScreen`) elemen target dengan kotak fokus halus +
 * tooltip ringkas tanpa memblokir sentuhan pengguna ke aplikasi di bawahnya.
 */
class ArGuidanceOverlayManager(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: ArGuidanceCanvasView? = null
    private var isAttached = false

    fun render(guidance: GuidanceHighlight?) {
        runOnMain {
            if (guidance == null || !guidance.hasValidBounds || !Settings.canDrawOverlays(appContext)) {
                hideInternal()
                return@runOnMain
            }

            ensureAttached()
            overlayView?.updateGuidance(guidance)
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

        val view = ArGuidanceCanvasView(appContext)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }

        val added = runCatching {
            wm.addView(view, params)
        }.isSuccess

        if (added) {
            overlayView = view
            isAttached = true
        }
    }

    private fun hideInternal() {
        val wm = windowManager
        val view = overlayView
        view?.stopAnimation()
        if (isAttached && wm != null && view != null) {
            runCatching { wm.removeView(view) }
        }
        overlayView = null
        isAttached = false
    }

    /**
     * Canvas ringan untuk menggambar kotak fokus AR + corner brackets + tooltip ringkas
     * tepat pada koordinat layar elemen target.
     */
    private class ArGuidanceCanvasView(context: Context) : View(context) {

        private var guidance: GuidanceHighlight? = null
        private var pulseFraction: Float = 0f
        private var pulseAnimator: ValueAnimator? = null
        private val windowOrigin = IntArray(2)

        private val targetRect = RectF()
        private val tooltipRect = RectF()

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(28, 56, 189, 248) // subtle sky-blue tint
        }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(2f)
            color = COLOR_ACCENT
        }

        private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(3f)
            strokeCap = Paint.Cap.ROUND
            color = COLOR_ACCENT_BRIGHT
        }

        private val tooltipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_TOOLTIP_BG
        }

        private val tooltipBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1f)
            color = COLOR_TOOLTIP_BORDER
        }

        private val tooltipDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = COLOR_ACCENT
        }

        private val tooltipTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TOOLTIP_TEXT
            textSize = spF(12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        fun updateGuidance(newGuidance: GuidanceHighlight) {
            guidance = newGuidance
            startAnimationIfNeeded()
            invalidate()
        }

        fun stopAnimation() {
            pulseAnimator?.cancel()
            pulseAnimator = null
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }

        private fun startAnimationIfNeeded() {
            if (pulseAnimator?.isRunning == true) return
            pulseAnimator?.cancel()
            pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1_300L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    pulseFraction = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return
            val current = guidance ?: return
            if (!current.hasValidBounds) return

            getLocationOnScreen(windowOrigin)
            val originX = windowOrigin[0].toFloat()
            val originY = windowOrigin[1].toFloat()

            val pad = dpF(4f)
            val left = (current.bounds[0] - originX - pad).coerceAtLeast(dpF(4f))
            val top = (current.bounds[1] - originY - pad).coerceAtLeast(dpF(4f))
            val right = (current.bounds[2] - originX + pad).coerceAtMost(width - dpF(4f))
            val bottom = (current.bounds[3] - originY + pad).coerceAtMost(height - dpF(4f))
            if (right <= left || bottom <= top) return

            targetRect.set(left, top, right, bottom)
            val cornerRadius = dpF(12f)

            // 1. Kotak fokus halus + border berdenyut tipis
            val fillAlpha = (22 + (pulseFraction * 18f)).roundToInt()
            fillPaint.alpha = fillAlpha
            canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, fillPaint)

            val strokeAlpha = (185 + (pulseFraction * 70f)).roundToInt()
            strokePaint.alpha = strokeAlpha
            canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, strokePaint)

            // 2. Corner brackets presisi
            val bracketLen = min(dpF(16f), min(targetRect.width(), targetRect.height()) * 0.28f)
            drawCornerBrackets(canvas, targetRect, bracketLen)

            // 3. Label / tooltip ringkas di atas atau bawah target
            val labelText = current.label.trim().ifEmpty { "Ketuk di sini" }.take(44)
            drawTooltip(canvas, targetRect, labelText)
        }

        private fun drawCornerBrackets(canvas: Canvas, rect: RectF, len: Float) {
            if (len < dpF(5f)) return
            val inset = dpF(1f)
            val l = rect.left - inset
            val t = rect.top - inset
            val r = rect.right + inset
            val b = rect.bottom + inset

            // Top-left
            canvas.drawLine(l, t + len, l, t, bracketPaint)
            canvas.drawLine(l, t, l + len, t, bracketPaint)
            // Top-right
            canvas.drawLine(r - len, t, r, t, bracketPaint)
            canvas.drawLine(r, t, r, t + len, bracketPaint)
            // Bottom-left
            canvas.drawLine(l, b - len, l, b, bracketPaint)
            canvas.drawLine(l, b, l + len, b, bracketPaint)
            // Bottom-right
            canvas.drawLine(r - len, b, r, b, bracketPaint)
            canvas.drawLine(r, b - len, r, b, bracketPaint)
        }

        private fun drawTooltip(canvas: Canvas, rect: RectF, label: String) {
            val paddingH = dpF(12f)
            val paddingV = dpF(7f)
            val dotRadius = dpF(3.5f)
            val dotGap = dpF(7f)

            val maxTooltipW = (width - dpF(24f)).coerceAtLeast(dpF(64f))
            val chromeW = paddingH * 2f + dotRadius * 2f + dotGap
            val maxTextW = (maxTooltipW - chromeW).coerceAtLeast(dpF(24f))
            val displayLabel = TextUtils.ellipsize(
                label,
                tooltipTextPaint,
                maxTextW,
                TextUtils.TruncateAt.END,
            ).toString()

            val textWidth = tooltipTextPaint.measureText(displayLabel)
            val fm = tooltipTextPaint.fontMetrics
            val textHeight = fm.descent - fm.ascent

            val tooltipW = (chromeW + textWidth).coerceAtMost(maxTooltipW)
            val tooltipH = paddingV * 2f + textHeight

            val margin = dpF(12f)
            val gap = dpF(10f)
            val idealLeft = rect.centerX() - tooltipW / 2f
            val clampedLeft = idealLeft.coerceIn(margin, (width - margin - tooltipW).coerceAtLeast(margin))

            val topClearance = dpF(96f) // hindari bertabrakan dengan Dynamic Pill HUD di bagian atas
            val placeAbove = rect.top - gap - tooltipH >= topClearance
            val maxTooltipTop = (height - margin - tooltipH).coerceAtLeast(margin)
            val tooltipTop = if (placeAbove) {
                (rect.top - gap - tooltipH).coerceIn(margin, maxTooltipTop)
            } else {
                (rect.bottom + gap).coerceIn(margin, maxTooltipTop)
            }

            tooltipRect.set(clampedLeft, tooltipTop, clampedLeft + tooltipW, tooltipTop + tooltipH)
            val pillRadius = dpF(12f)

            canvas.drawRoundRect(tooltipRect, pillRadius, pillRadius, tooltipBgPaint)
            canvas.drawRoundRect(tooltipRect, pillRadius, pillRadius, tooltipBorderPaint)

            val dotCx = tooltipRect.left + paddingH + dotRadius
            val dotCy = tooltipRect.centerY()
            canvas.drawCircle(dotCx, dotCy, dotRadius, tooltipDotPaint)

            val textX = dotCx + dotRadius + dotGap
            val textBaseline = tooltipRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(displayLabel, textX, textBaseline, tooltipTextPaint)
        }

        private fun dpF(value: Float): Float = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics,
        )

        private fun spF(value: Float): Float = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            value,
            resources.displayMetrics,
        )
    }

    companion object {
        private val COLOR_ACCENT = Color.parseColor("#38BDF8")
        private val COLOR_ACCENT_BRIGHT = Color.parseColor("#BAE6FD")
        private val COLOR_TOOLTIP_BG = Color.parseColor("#F2111318")
        private val COLOR_TOOLTIP_BORDER = Color.parseColor("#6638BDF8")
        private val COLOR_TOOLTIP_TEXT = Color.parseColor("#F8FAFC")
    }
}
