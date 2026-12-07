package com.aldxynnnn.droidpilot.core.accessibility.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.Base64
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Format kompresi gambar ringan untuk pengiriman multimodal Vision Fallback.
 */
enum class VisionImageFormat(val mimeType: String) {
    JPEG(VisionCapturePayload.MIME_JPEG),
    WEBP(VisionCapturePayload.MIME_WEBP),
}

/**
 * Anotator **Set-of-Mark (SoM)** deterministik untuk DroidPilot v2.0:
 * - Memetakan elemen UI interaktif menjadi penanda bernomor `[1]`, `[2]`, ...
 * - Ketika Accessibility UI tree kosong atau minim (WebView/Canvas/Flutter/Game),
 *   menghasilkan grid spasial adaptif bernomor `[1]..[N]` agar VLM tetap dapat menunjuk
 *   koordinat target secara presisi.
 * - Menggambar overlay kotak tipis + badge nomor bergaya *Tactile Flagship* (`#111318` + `#38BDF8`)
 *   lalu mengompresi ke JPEG/WebP base64 ringan.
 */
object SetOfMarkAnnotator {

    const val DEFAULT_MAX_MARKS = 24
    const val MIN_INTERACTIVE_NODES_FOR_TREE = 3
    const val DEFAULT_MAX_IMAGE_DIMENSION = 720
    const val DEFAULT_COMPRESSION_QUALITY = 72
    const val DEFAULT_GRID_COLUMNS = 3
    const val DEFAULT_GRID_ROWS = 5

    private const val MIN_NODE_SPAN_PX = 12
    private const val DEDUP_CENTER_DISTANCE_PX = 18

    /**
     * Menghitung daftar [SetOfMarkItem] bernomor 1..N dari [screen].
     * Pure JVM (tanpa dependensi Android framework) agar deterministik dan mudah diuji di JUnit.
     */
    fun computeMarks(
        screen: CompressedScreen,
        screenWidth: Int,
        screenHeight: Int,
        maxMarks: Int = DEFAULT_MAX_MARKS,
    ): List<SetOfMarkItem> {
        val safeW = screenWidth.coerceAtLeast(320)
        val safeH = screenHeight.coerceAtLeast(480)
        val limit = maxMarks.coerceIn(1, 64)

        val candidates = screen.nodes
            .filter { node -> hasUsableBounds(node, safeW, safeH) }
            .sortedWith(
                compareByDescending<UiNode> { scoreNodeForMarking(it) }
                    .thenBy { it.bounds[1] }
                    .thenBy { it.bounds[0] },
            )

        val selected = mutableListOf<SetOfMarkItem>()
        for (node in candidates) {
            if (selected.size >= limit) break
            val clamped = clampBounds(node.bounds, safeW, safeH) ?: continue
            val cx = (clamped[0] + clamped[2]) / 2
            val cy = (clamped[1] + clamped[3]) / 2
            val isDuplicate = selected.any { existing ->
                abs(existing.centerX - cx) < DEDUP_CENTER_DISTANCE_PX &&
                    abs(existing.centerY - cy) < DEDUP_CENTER_DISTANCE_PX
            }
            if (isDuplicate) continue

            val label = node.text?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.desc?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.role.takeIf { it.isNotBlank() }

            selected += SetOfMarkItem(
                markId = selected.size + 1,
                bounds = clamped,
                label = label?.take(48),
                sourceNodeId = node.id,
                isSyntheticGrid = false,
            )
        }

        // Jika hierarki UI kosong/minim (WebView/Canvas/surface opaque), tambahkan grid Set-of-Mark adaptif.
        val interactiveCount = countInteractiveNodes(screen)
        if (selected.size < MIN_INTERACTIVE_NODES_FOR_TREE || interactiveCount < 2) {
            val remainingSlots = (limit - selected.size).coerceAtLeast(0)
            if (remainingSlots > 0) {
                val gridMarks = generateAdaptiveGridMarks(
                    screenWidth = safeW,
                    screenHeight = safeH,
                    startMarkId = selected.size + 1,
                    columns = DEFAULT_GRID_COLUMNS,
                    rows = DEFAULT_GRID_ROWS,
                    maxCount = remainingSlots,
                    existingMarks = selected,
                )
                selected += gridMarks
            }
        }

        return selected
    }

    /**
     * Menghitung jumlah elemen yang benar-benar interaktif atau berlabel di layar.
     */
    fun countInteractiveNodes(screen: CompressedScreen): Int {
        return screen.nodes.count { node ->
            val isInteractive = node.clickable || node.editable || node.checkable
            val hasUsefulIdentity = !node.text.isNullOrBlank() || !node.desc.isNullOrBlank()
            isInteractive && (hasUsefulIdentity || node.bounds.size == 4)
        }
    }

    /**
     * Mendeteksi apakah pohon UI kemungkinan merupakan WebView/Canvas/Surface opaque dengan node minim.
     */
    fun isOpaqueOrSparseUiTree(
        screen: CompressedScreen,
        minInteractiveNodes: Int = 2,
    ): Boolean {
        if (screen.nodes.isEmpty()) return true
        val interactiveCount = countInteractiveNodes(screen)
        if (interactiveCount < minInteractiveNodes) return true

        val onlyOpaqueContainers = screen.nodes.all { node ->
            val roleLower = node.role.lowercase()
            val isOpaqueSurface = roleLower.contains("webview") ||
                roleLower.contains("surfaceview") ||
                roleLower.contains("textureview") ||
                roleLower.contains("glsurfaceview") ||
                roleLower == "view"
            isOpaqueSurface && node.text.isNullOrBlank() && node.desc.isNullOrBlank()
        }
        return onlyOpaqueContainers
    }

    /**
     * Menghasilkan grid penanda bernomor `[startMarkId]..` yang merata di viewport aman
     * (menghindari status bar 8% atas dan navigation bar 8% bawah).
     */
    fun generateAdaptiveGridMarks(
        screenWidth: Int,
        screenHeight: Int,
        startMarkId: Int = 1,
        columns: Int = DEFAULT_GRID_COLUMNS,
        rows: Int = DEFAULT_GRID_ROWS,
        maxCount: Int = columns * rows,
        existingMarks: List<SetOfMarkItem> = emptyList(),
    ): List<SetOfMarkItem> {
        val safeCols = columns.coerceIn(2, 6)
        val safeRows = rows.coerceIn(2, 8)
        val marginX = (screenWidth * 0.05f).roundToInt()
        val topOffset = (screenHeight * 0.09f).roundToInt()
        val bottomLimit = (screenHeight * 0.91f).roundToInt()

        val usableW = (screenWidth - marginX * 2).coerceAtLeast(safeCols * 20)
        val usableH = (bottomLimit - topOffset).coerceAtLeast(safeRows * 20)
        val cellW = usableW / safeCols
        val cellH = usableH / safeRows

        val result = mutableListOf<SetOfMarkItem>()
        var nextId = startMarkId
        for (r in 0 until safeRows) {
            for (c in 0 until safeCols) {
                if (result.size >= maxCount) return result
                val left = marginX + c * cellW
                val top = topOffset + r * cellH
                val right = (left + cellW).coerceAtMost(screenWidth - marginX)
                val bottom = (top + cellH).coerceAtMost(bottomLimit)
                val cx = (left + right) / 2
                val cy = (top + bottom) / 2

                val overlapsExisting = existingMarks.any { existing ->
                    abs(existing.centerX - cx) < cellW / 3 &&
                        abs(existing.centerY - cy) < cellH / 3
                }
                if (overlapsExisting) continue

                result += SetOfMarkItem(
                    markId = nextId++,
                    bounds = listOf(left, top, right, bottom),
                    label = "Region R${r + 1}C${c + 1}",
                    sourceNodeId = null,
                    isSyntheticGrid = true,
                )
            }
        }
        return result
    }

    /**
     * Menskalakan bounding box dari dimensi layar penuh ke dimensi gambar terkompresi.
     */
    fun scaleBounds(
        bounds: List<Int>,
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
    ): List<Int> {
        if (bounds.size != 4 || sourceWidth <= 0 || sourceHeight <= 0) return emptyList()
        val scaleX = targetWidth.toFloat() / sourceWidth.toFloat()
        val scaleY = targetHeight.toFloat() / sourceHeight.toFloat()
        val l = (bounds[0] * scaleX).roundToInt().coerceIn(0, targetWidth)
        val t = (bounds[1] * scaleY).roundToInt().coerceIn(0, targetHeight)
        val r = (bounds[2] * scaleX).roundToInt().coerceIn(l, targetWidth)
        val b = (bounds[3] * scaleY).roundToInt().coerceIn(t, targetHeight)
        return listOf(l, t, r, b)
    }

    /**
     * Menyusun ringkasan legenda penanda `[1]`, `[2]`, ... untuk dimasukkan ke prompt multimodal.
     */
    fun formatMarksLegend(marks: List<SetOfMarkItem>): String {
        if (marks.isEmpty()) return "No Set-of-Mark anchors generated."
        return buildString {
            marks.forEach { mark ->
                val kind = if (mark.isSyntheticGrid) "grid" else "node#${mark.sourceNodeId}"
                val labelPart = mark.label?.takeIf { it.isNotBlank() }?.let { " '$it'" }.orEmpty()
                appendLine("[${mark.markId}] ($kind$labelPart) center=(${mark.centerX},${mark.centerY}) bounds=${mark.bounds}")
            }
        }.trimEnd()
    }

    /**
     * Menggambar kotak batas dan badge nomor `[1]`, `[2]`, ... pada salinan [Bitmap] terkompresi.
     */
    fun annotateBitmap(
        source: Bitmap,
        marks: List<SetOfMarkItem>,
        sourceScreenWidth: Int,
        sourceScreenHeight: Int,
        maxDimension: Int = DEFAULT_MAX_IMAGE_DIMENSION,
    ): Bitmap {
        val scaled = downscaleBitmap(source, maxDimension)
        val mutable = if (scaled.isMutable && scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled !== source) scaled.recycle()
            copy
        }

        val canvas = Canvas(mutable)
        val imgW = mutable.width.coerceAtLeast(1)
        val imgH = mutable.height.coerceAtLeast(1)
        val scaleBase = min(imgW, imgH).toFloat() / 720f

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, 2f * scaleBase)
            color = Color.parseColor("#CC38BDF8")
        }
        val gridBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.25f * scaleBase)
            color = Color.parseColor("#6638BDF8")
        }
        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E8111318")
        }
        val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.5f * scaleBase)
            color = Color.parseColor("#38BDF8")
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F8FAFC")
            textSize = max(12f, 16f * scaleBase)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val rect = RectF()
        val badgeRect = RectF()
        val padH = max(5f, 6f * scaleBase)
        val padV = max(3f, 4f * scaleBase)
        val radius = max(5f, 6f * scaleBase)
        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent

        for (mark in marks) {
            if (!mark.hasValidBounds) continue
            val scaledBounds = scaleBounds(
                bounds = mark.bounds,
                sourceWidth = sourceScreenWidth,
                sourceHeight = sourceScreenHeight,
                targetWidth = imgW,
                targetHeight = imgH,
            )
            if (scaledBounds.size != 4) continue
            rect.set(
                scaledBounds[0].toFloat(),
                scaledBounds[1].toFloat(),
                scaledBounds[2].toFloat(),
                scaledBounds[3].toFloat(),
            )
            if (rect.width() < 4f || rect.height() < 4f) continue

            canvas.drawRoundRect(
                rect,
                radius,
                radius,
                if (mark.isSyntheticGrid) gridBoxPaint else boxPaint,
            )

            val tag = "[${mark.markId}]"
            val tagWidth = textPaint.measureText(tag)
            val badgeW = tagWidth + padH * 2f
            val badgeH = textHeight + padV * 2f

            val rawLeft = if (mark.isSyntheticGrid) rect.centerX() - badgeW / 2f else rect.left + 2f
            val rawTop = if (mark.isSyntheticGrid) rect.centerY() - badgeH / 2f else rect.top + 2f
            val clampedLeft = rawLeft.coerceIn(2f, (imgW - badgeW - 2f).coerceAtLeast(2f))
            val clampedTop = rawTop.coerceIn(2f, (imgH - badgeH - 2f).coerceAtLeast(2f))

            badgeRect.set(clampedLeft, clampedTop, clampedLeft + badgeW, clampedTop + badgeH)
            canvas.drawRoundRect(badgeRect, radius, radius, pillBgPaint)
            canvas.drawRoundRect(badgeRect, radius, radius, pillBorderPaint)

            val baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(tag, badgeRect.left + padH, baseline, textPaint)
        }

        return mutable
    }

    /**
     * Mengecilkan dimensi [Bitmap] secara proporsional agar payload jaringan tetap hemat kuota & cepat.
     */
    fun downscaleBitmap(source: Bitmap, maxDimension: Int = DEFAULT_MAX_IMAGE_DIMENSION): Bitmap {
        val w = source.width
        val h = source.height
        val longest = max(w, h)
        if (longest <= maxDimension || maxDimension <= 0) return source
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val targetW = (w * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    /**
     * Mengompresi [Bitmap] menjadi string Base64 (NO_WRAP) berformat JPEG atau WebP ringan.
     */
    @Suppress("DEPRECATION")
    fun compressToBase64(
        bitmap: Bitmap,
        format: VisionImageFormat = VisionImageFormat.JPEG,
        quality: Int = DEFAULT_COMPRESSION_QUALITY,
    ): Pair<String, String> {
        val clampedQuality = quality.coerceIn(30, 95)
        val out = ByteArrayOutputStream()
        val compressFormat = when (format) {
            VisionImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            VisionImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
        }
        bitmap.compress(compressFormat, clampedQuality, out)
        val base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return base64 to format.mimeType
    }

    private fun hasUsableBounds(node: UiNode, screenWidth: Int, screenHeight: Int): Boolean {
        if (node.bounds.size != 4) return false
        val l = node.bounds[0]
        val t = node.bounds[1]
        val r = node.bounds[2]
        val b = node.bounds[3]
        if (r - l < MIN_NODE_SPAN_PX || b - t < MIN_NODE_SPAN_PX) return false
        if (r <= 0 || b <= 0 || l >= screenWidth || t >= screenHeight) return false
        // Hindari root container yang menutupi hampir seluruh layar tanpa teks/clickable.
        val coversAlmostFullScreen = (r - l) >= screenWidth * 0.94f && (b - t) >= screenHeight * 0.90f
        if (coversAlmostFullScreen && !node.clickable && node.text.isNullOrBlank()) return false
        return true
    }

    private fun clampBounds(bounds: List<Int>, screenWidth: Int, screenHeight: Int): List<Int>? {
        if (bounds.size != 4) return null
        val l = bounds[0].coerceIn(0, screenWidth)
        val t = bounds[1].coerceIn(0, screenHeight)
        val r = bounds[2].coerceIn(0, screenWidth)
        val b = bounds[3].coerceIn(0, screenHeight)
        if (r - l < MIN_NODE_SPAN_PX || b - t < MIN_NODE_SPAN_PX) return null
        return listOf(l, t, r, b)
    }

    private fun scoreNodeForMarking(node: UiNode): Int {
        var score = 0
        if (node.clickable) score += 50
        if (node.editable) score += 45
        if (node.checkable) score += 30
        if (!node.text.isNullOrBlank()) score += 25
        if (!node.desc.isNullOrBlank()) score += 15
        if (!node.resourceId.isNullOrBlank()) score += 10
        return score
    }
}
