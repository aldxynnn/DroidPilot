package com.aldxynnnn.droidpilot.core.accessibility.executor

import android.view.accessibility.AccessibilityNodeInfo
import com.aldxynnnn.droidpilot.core.accessibility.NodeTarget
import com.aldxynnnn.droidpilot.core.accessibility.UiTreeCompressor

/**
 * Hasil resolusi strategi Smart Click pada modul `executor`.
 */
sealed interface SmartClickDecision {
    data class ClickAncestor(val ancestorDepth: Int) : SmartClickDecision
    data class TapCenterGesture(val x: Float, val y: Float) : SmartClickDecision
    data class Failed(val reason: String) : SmartClickDecision
}

/**
 * Representasi ringan node + rantai ancestor untuk pengujian JVM unit test Smart Click.
 */
data class ClickableChainNode(
    val isClickable: Boolean,
    val bounds: List<Int> = emptyList(),
    val parent: ClickableChainNode? = null,
)

/**
 * Menentukan strategi klik paling andal untuk sebuah node:
 * 1. Jika node `isClickable == true`, klik langsung.
 * 2. Jika `isClickable == false`, telusuri ancestor terdekat yang `isClickable == true` (maks [MAX_ANCESTOR_WALK]).
 * 3. Jika tidak ada ancestor clickable (atau aksi node gagal), fallback ke `dispatchGesture` pada titik tengah `boundsInScreen`.
 */
object SmartClickResolver {

    const val MAX_ANCESTOR_WALK = 6

    fun resolveStrategy(node: ClickableChainNode): SmartClickDecision {
        var current: ClickableChainNode? = node
        var depth = 0
        while (current != null && depth <= MAX_ANCESTOR_WALK) {
            if (current.isClickable) {
                return SmartClickDecision.ClickAncestor(ancestorDepth = depth)
            }
            current = current.parent
            depth++
        }

        val center = computeCenterPoint(node.bounds)
        if (center != null) {
            return SmartClickDecision.TapCenterGesture(center.first, center.second)
        }
        return SmartClickDecision.Failed("Node tidak clickable dan tidak memiliki boundsInScreen valid.")
    }

    fun computeCenterPoint(bounds: List<Int>): Pair<Float, Float>? {
        if (bounds.size != 4) return null
        val left = bounds[0]
        val top = bounds[1]
        val right = bounds[2]
        val bottom = bounds[3]
        if (right <= left || bottom <= top) return null
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        if (centerX <= 0f || centerY <= 0f) return null
        return centerX to centerY
    }

    /**
     * Eksekusi klik pada live [AccessibilityNodeInfo]:
     * - Hanya memanggil `ACTION_CLICK` pada node / ancestor yang benar-benar `isClickable == true`.
     * - Jika tidak ada ancestor clickable atau `performAction` mengembalikan false, kembalikan `false`
     *   agar caller segera menjalankan fallback `dispatchGesture` di titik tengah `boundsInScreen`.
     */
    fun performClickOnClickableOrAncestor(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var current = node.parent
        var steps = 0
        while (current != null && steps < MAX_ANCESTOR_WALK) {
            val parent = current.parent
            val clicked = current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            UiTreeCompressor.recycleSafely(current)
            if (clicked) {
                UiTreeCompressor.recycleSafely(parent)
                return true
            }
            current = parent
            steps++
        }
        UiTreeCompressor.recycleSafely(current)
        return false
    }

    fun resolveGestureFallbackPoint(target: NodeTarget): Pair<Float, Float>? {
        return computeCenterPoint(target.bounds)
    }
}
