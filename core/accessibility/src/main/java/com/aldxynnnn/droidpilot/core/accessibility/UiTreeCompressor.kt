package com.aldxynnnn.droidpilot.core.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.UiNode
import java.security.MessageDigest
import kotlin.math.hypot
import kotlin.math.max

/**
 * Representasi node mentah bebas-dependensi Android untuk traversal aman dan unit testing JVM.
 */
data class RawUiNode(
    val className: String? = null,
    val viewIdResourceName: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val isVisibleToUser: Boolean = true,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isScrollable: Boolean = false,
    val isCheckable: Boolean = false,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val childPath: List<Int> = emptyList(),
    val children: List<RawUiNode> = emptyList(),
)

/**
 * Referensi target node untuk eksekusi aksi pada layar aktif.
 */
data class NodeTarget(
    val id: Int,
    val role: String,
    val text: String? = null,
    val desc: String? = null,
    val viewIdResourceName: String? = null,
    val bounds: List<Int>,
    val childPath: List<Int>,
) {
    val centerX: Int
        get() = if (bounds.size == 4) (bounds[0] + bounds[2]) / 2 else 0

    val centerY: Int
        get() = if (bounds.size == 4) (bounds[1] + bounds[3]) / 2 else 0
}

/**
 * Hasil kompresi UI tree beserta peta target ID -> [NodeTarget].
 */
data class CompressionResult(
    val screen: CompressedScreen,
    val targets: Map<Int, NodeTarget>,
)

/**
 * Mengompresi pohon [AccessibilityNodeInfo] menjadi [CompressedScreen] ringkas (maks 60 node)
 * tanpa menyisakan referensi node hidup yang berpotensi membocorkan memori.
 */
object UiTreeCompressor {
    const val MAX_NODES = 60
    const val MAX_DEPTH = 40
    const val MAX_RAW_NODES = 1500
    const val MAX_TEXT_LENGTH = 200
    const val HASH_HEX_LENGTH = 16

    fun compress(
        root: AccessibilityNodeInfo,
        packageName: String,
        screenWidth: Int,
        screenHeight: Int,
        timestamp: Long = System.currentTimeMillis(),
        maxNodes: Int = MAX_NODES,
    ): CompressionResult {
        val counter = intArrayOf(0)
        val rawRoot = snapshotNode(
            node = root,
            depth = 0,
            childPath = emptyList(),
            counter = counter,
        )
        return compressRaw(
            root = rawRoot,
            packageName = packageName,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            timestamp = timestamp,
            maxNodes = maxNodes,
        )
    }

    fun compressRaw(
        root: RawUiNode,
        packageName: String,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        timestamp: Long = System.currentTimeMillis(),
        maxNodes: Int = MAX_NODES,
    ): CompressionResult {
        val limit = maxNodes.coerceIn(1, MAX_NODES)
        val candidates = mutableListOf<CandidateNode>()
        collectCandidates(
            node = root,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            out = candidates,
        )

        val selected = if (candidates.size <= limit) {
            candidates
        } else {
            candidates
                .sortedWith(
                    compareByDescending<CandidateNode> { it.priorityScore }
                        .thenBy { it.traversalOrder },
                )
                .take(limit)
                .sortedWith(
                    compareBy<CandidateNode> { it.top }
                        .thenBy { it.left }
                        .thenBy { it.traversalOrder },
                )
        }

        val uiNodes = ArrayList<UiNode>(selected.size)
        val targets = LinkedHashMap<Int, NodeTarget>(selected.size)

        selected.forEachIndexed { index, candidate ->
            val id = index + 1
            val bounds = listOf(candidate.left, candidate.top, candidate.right, candidate.bottom)
            uiNodes += UiNode(
                id = id,
                role = candidate.role,
                text = candidate.text,
                desc = candidate.desc,
                resourceId = candidate.viewIdResourceName,
                clickable = candidate.clickable,
                editable = candidate.editable,
                scrollable = candidate.scrollable,
                checkable = candidate.checkable,
                bounds = bounds,
            )
            targets[id] = NodeTarget(
                id = id,
                role = candidate.role,
                text = candidate.text,
                desc = candidate.desc,
                viewIdResourceName = candidate.viewIdResourceName,
                bounds = bounds,
                childPath = candidate.childPath,
            )
        }

        val effectivePackage = packageName.trim().ifBlank { "unknown" }
        val screenHash = computeScreenHash(effectivePackage, uiNodes)
        val screen = CompressedScreen(
            packageName = effectivePackage,
            timestamp = timestamp,
            screenHash = screenHash,
            nodes = uiNodes,
        )
        return CompressionResult(screen = screen, targets = targets)
    }

    /**
     * Menghitung SHA-256 ringkas (16 karakter hex huruf kecil) dari packageName dan struktur node.
     * Sengaja mengecualikan timestamp agar layar identik menghasilkan hash yang deterministik.
     */
    fun computeScreenHash(
        packageName: String,
        nodes: List<UiNode>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(packageName.toByteArray(Charsets.UTF_8))
        digest.update('\n'.code.toByte())

        for (node in nodes) {
            val line = buildString {
                append(node.role).append('|')
                append(node.text.orEmpty()).append('|')
                append(node.desc.orEmpty()).append('|')
                append(if (node.clickable) '1' else '0')
                append(if (node.editable) '1' else '0')
                append(if (node.scrollable) '1' else '0')
                append(if (node.checkable) '1' else '0')
                append('|')
                append(node.bounds.joinToString(","))
                append('\n')
            }
            digest.update(line.toByteArray(Charsets.UTF_8))
        }

        val hashBytes = digest.digest()
        val hexChars = CharArray(HASH_HEX_LENGTH)
        val digits = "0123456789abcdef"
        val byteCount = HASH_HEX_LENGTH / 2
        for (i in 0 until byteCount) {
            val v = hashBytes[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }

    private fun snapshotNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        childPath: List<Int>,
        counter: IntArray,
    ): RawUiNode {
        counter[0]++
        val rect = Rect()
        node.getBoundsInScreen(rect)

        val children = if (depth < MAX_DEPTH && counter[0] < MAX_RAW_NODES) {
            val childCount = node.childCount
            val list = ArrayList<RawUiNode>(childCount)
            for (i in 0 until childCount) {
                if (counter[0] >= MAX_RAW_NODES) break
                val child = node.getChild(i) ?: continue
                try {
                    list += snapshotNode(
                        node = child,
                        depth = depth + 1,
                        childPath = childPath + i,
                        counter = counter,
                    )
                } finally {
                    recycleSafely(child)
                }
            }
            list
        } else {
            emptyList()
        }

        return RawUiNode(
            className = node.className?.toString(),
            viewIdResourceName = node.viewIdResourceName,
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            isVisibleToUser = node.isVisibleToUser,
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            isScrollable = node.isScrollable,
            isCheckable = node.isCheckable,
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            childPath = childPath,
            children = children,
        )
    }

    private fun collectCandidates(
        node: RawUiNode,
        screenWidth: Int,
        screenHeight: Int,
        out: MutableList<CandidateNode>,
    ) {
        val hasValidBounds = node.right > node.left && node.bottom > node.top
        val intersectsScreen = if (screenWidth > 0 && screenHeight > 0) {
            node.right > 0 && node.bottom > 0 && node.left < screenWidth && node.top < screenHeight
        } else {
            true
        }

        val normalizedText = normalizeText(node.text)
        val normalizedDesc = normalizeText(node.contentDescription)
        val isInteractive = node.isClickable || node.isEditable || node.isScrollable || node.isCheckable

        if (node.isVisibleToUser &&
            hasValidBounds &&
            intersectsScreen &&
            (normalizedText != null || normalizedDesc != null || isInteractive)
        ) {
            val priorityScore = computePriorityScore(
                node = node,
                hasTextOrDesc = normalizedText != null || normalizedDesc != null,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
            )
            out += CandidateNode(
                traversalOrder = out.size,
                role = normalizeRole(node.className),
                text = normalizedText,
                desc = normalizedDesc,
                viewIdResourceName = node.viewIdResourceName,
                clickable = node.isClickable,
                editable = node.isEditable,
                scrollable = node.isScrollable,
                checkable = node.isCheckable,
                left = node.left,
                top = node.top,
                right = node.right,
                bottom = node.bottom,
                childPath = node.childPath,
                priorityScore = priorityScore,
            )
        }

        for (child in node.children) {
            collectCandidates(
                node = child,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                out = out,
            )
        }
    }

    private fun computePriorityScore(
        node: RawUiNode,
        hasTextOrDesc: Boolean,
        screenWidth: Int,
        screenHeight: Int,
    ): Double {
        var score = 0.0
        if (node.isEditable) score += 40.0
        if (node.isClickable) score += 30.0
        if (node.isCheckable) score += 20.0
        if (node.isScrollable) score += 15.0
        if (hasTextOrDesc) score += 10.0

        if (screenWidth > 0 && screenHeight > 0) {
            val centerX = (node.left + node.right) / 2.0
            val centerY = (node.top + node.bottom) / 2.0
            val screenCenterX = screenWidth / 2.0
            val screenCenterY = screenHeight / 2.0
            val maxDist = max(1.0, hypot(screenCenterX, screenCenterY))
            val dist = hypot(centerX - screenCenterX, centerY - screenCenterY)
            val centrality = (1.0 - (dist / maxDist).coerceIn(0.0, 1.0))
            score += centrality * 20.0
        }
        return score
    }

    private fun normalizeRole(className: String?): String {
        val raw = className?.trim().orEmpty()
        if (raw.isEmpty()) return "View"
        return raw.substringAfterLast('.').ifBlank { "View" }
    }

    private fun normalizeText(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return if (trimmed.length <= MAX_TEXT_LENGTH) {
            trimmed
        } else {
            trimmed.take(MAX_TEXT_LENGTH - 1) + "…"
        }
    }

    @Suppress("DEPRECATION")
    internal fun recycleSafely(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    private data class CandidateNode(
        val traversalOrder: Int,
        val role: String,
        val text: String?,
        val desc: String?,
        val viewIdResourceName: String?,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val checkable: Boolean,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val childPath: List<Int>,
        val priorityScore: Double,
    )
}
