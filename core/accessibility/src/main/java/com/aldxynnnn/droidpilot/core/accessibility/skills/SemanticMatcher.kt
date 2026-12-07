package com.aldxynnnn.droidpilot.core.accessibility.skills

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.UiNode
import kotlin.math.hypot
import kotlin.math.max

/**
 * Hasil pencocokan deterministik [SemanticMatcher] terhadap satu [UiNode].
 */
data class SemanticMatchResult(
    val node: UiNode,
    val score: Double,
    val matchedSignals: List<String>,
)

/**
 * Mesin pencocokan elemen UI berbasis scoring deterministik (0-token AI).
 *
 * Tetap akurat meskipun posisi tombol bergeser atau resolusi layar berubah, karena menggabungkan:
 * - `resourceId` (exact & entry-name suffix)
 * - `text` & `contentDescription` (exact, contains, cross-field, & token Jaccard)
 * - `className` / `role` compatibility
 * - `boundsRatio` (jarak pusat relatif untuk disambiguasi elemen duplikat)
 * - `packageName` & actionability affinity (`CLICK` / `TYPE` / `SCROLL`)
 */
class SemanticMatcher(
    private val minMatchScore: Double = DEFAULT_MIN_MATCH_SCORE,
) {

    fun findBestMatch(
        selector: SemanticSelector,
        screen: CompressedScreen,
        expectedAction: AgentActionType? = null,
        screenWidth: Int = 0,
        screenHeight: Int = 0,
    ): SemanticMatchResult? {
        if (selector.isEmpty || screen.nodes.isEmpty()) return null

        val (resolvedWidth, resolvedHeight) = resolveScreenDimensions(
            nodes = screen.nodes,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
        )

        var bestResult: SemanticMatchResult? = null
        for (node in screen.nodes) {
            val candidate = scoreNode(
                selector = selector,
                node = node,
                screenPackageName = screen.packageName,
                expectedAction = expectedAction,
                screenWidth = resolvedWidth,
                screenHeight = resolvedHeight,
            )
            if (candidate.score >= minMatchScore &&
                (bestResult == null || candidate.score > bestResult.score)
            ) {
                bestResult = candidate
            }
        }
        return bestResult
    }

    fun scoreNode(
        selector: SemanticSelector,
        node: UiNode,
        screenPackageName: String = "",
        expectedAction: AgentActionType? = null,
        screenWidth: Int = DEFAULT_SCREEN_WIDTH,
        screenHeight: Int = DEFAULT_SCREEN_HEIGHT,
    ): SemanticMatchResult {
        var score = 0.0
        val signals = mutableListOf<String>()
        var hasSemanticIdentityMatch = false

        // 1. Package compatibility
        val selectorPkg = normalize(selector.packageName)
        val screenPkg = normalize(screenPackageName)
        if (selectorPkg != null && screenPkg != null) {
            if (selectorPkg == screenPkg) {
                score += WEIGHT_PACKAGE_MATCH
                signals += "package"
            } else {
                score -= PENALTY_PACKAGE_MISMATCH
            }
        }

        // 2. Resource ID matching (highest precision signal)
        val selectorRes = normalize(selector.resourceId)
        val nodeRes = normalize(node.resourceId)
        if (selectorRes != null && nodeRes != null) {
            if (selectorRes == nodeRes) {
                score += WEIGHT_RESOURCE_ID_EXACT
                signals += "resourceId:exact"
                hasSemanticIdentityMatch = true
            } else {
                val selectorEntry = selectorRes.substringAfterLast('/')
                val nodeEntry = nodeRes.substringAfterLast('/')
                if (selectorEntry.isNotEmpty() && selectorEntry == nodeEntry) {
                    score += WEIGHT_RESOURCE_ID_ENTRY
                    signals += "resourceId:entry"
                    hasSemanticIdentityMatch = true
                }
            }
        }

        // 3. Text & ContentDescription matching (direct + cross-field fallback)
        val selectorText = normalize(selector.text)
        val selectorDesc = normalize(selector.contentDescription)
        val nodeText = normalize(node.text)
        val nodeDesc = normalize(node.desc)

        if (selectorText != null) {
            val directTextScore = scoreStringSimilarity(selectorText, nodeText, WEIGHT_TEXT_EXACT)
            val crossDescScore = scoreStringSimilarity(selectorText, nodeDesc, WEIGHT_CROSS_LABEL_EXACT)
            val bestTextScore = max(directTextScore, crossDescScore)
            if (bestTextScore > 0.0) {
                score += bestTextScore
                signals += if (directTextScore >= crossDescScore) "text" else "text->desc"
                if (bestTextScore >= MIN_IDENTITY_LABEL_SCORE) {
                    hasSemanticIdentityMatch = true
                }
            }
        }

        if (selectorDesc != null) {
            val directDescScore = scoreStringSimilarity(selectorDesc, nodeDesc, WEIGHT_DESC_EXACT)
            val crossTextScore = scoreStringSimilarity(selectorDesc, nodeText, WEIGHT_CROSS_LABEL_EXACT)
            val bestDescScore = max(directDescScore, crossTextScore)
            if (bestDescScore > 0.0) {
                // Hindari penghitungan ganda penuh jika selector.text == selector.contentDescription
                val factor = if (selectorText != null && selectorText == selectorDesc) 0.35 else 1.0
                score += bestDescScore * factor
                signals += if (directDescScore >= crossTextScore) "desc" else "desc->text"
                if (bestDescScore >= MIN_IDENTITY_LABEL_SCORE) {
                    hasSemanticIdentityMatch = true
                }
            }
        }

        // 4. ClassName / Role compatibility
        val selectorRole = normalizeRole(selector.className)
        val nodeRole = normalizeRole(node.role)
        if (selectorRole != null && nodeRole != null) {
            if (selectorRole == nodeRole) {
                score += WEIGHT_CLASS_EXACT
                signals += "class:exact"
            } else if (areCompatibleRoles(selectorRole, nodeRole)) {
                score += WEIGHT_CLASS_COMPATIBLE
                signals += "class:family"
            }
        }

        // 5. Normalized spatial proximity (boundsRatio) — membantu disambiguasi & toleran terhadap pergeseran
        if (selector.hasValidBoundsRatio && hasValidBounds(node.bounds) && screenWidth > 0 && screenHeight > 0) {
            val nodeRatio = computeBoundsRatio(node.bounds, screenWidth, screenHeight)
            val selCx = (selector.boundsRatio[0] + selector.boundsRatio[2]) / 2.0
            val selCy = (selector.boundsRatio[1] + selector.boundsRatio[3]) / 2.0
            val nodeCx = (nodeRatio[0] + nodeRatio[2]) / 2.0
            val nodeCy = (nodeRatio[1] + nodeRatio[3]) / 2.0
            val dist = hypot(selCx - nodeCx, selCy - nodeCy)
            val proximity = (1.0 - (dist / MAX_SPATIAL_TOLERANCE_DIST).coerceIn(0.0, 1.0))
            if (proximity > 0.0) {
                score += proximity * WEIGHT_BOUNDS_PROXIMITY
                if (proximity >= 0.45) {
                    signals += "bounds"
                }
            }
        }

        // 6. Actionability affinity
        when (expectedAction) {
            AgentActionType.TYPE -> {
                if (node.editable) {
                    score += WEIGHT_ACTION_AFFINITY
                    signals += "editable"
                } else {
                    score -= PENALTY_NON_EDITABLE_FOR_TYPE
                }
            }
            AgentActionType.CLICK -> {
                if (node.clickable) {
                    score += WEIGHT_CLICKABLE_BONUS
                    signals += "clickable"
                }
            }
            AgentActionType.SCROLL_DOWN,
            AgentActionType.SCROLL_UP,
            -> {
                if (node.scrollable) {
                    score += WEIGHT_ACTION_AFFINITY
                    signals += "scrollable"
                }
            }
            else -> Unit
        }

        // Jika selector punya identitas teks/desc/resourceId tetapi kandidat sama sekali tidak cocok
        // identitasnya, batasi skor agar elemen acak di posisi dekat tidak salah cocok.
        val selectorHasIdentity = selectorRes != null || selectorText != null || selectorDesc != null
        if (selectorHasIdentity && !hasSemanticIdentityMatch) {
            score = score.coerceAtMost(minMatchScore - 5.0)
        }

        return SemanticMatchResult(
            node = node,
            score = score,
            matchedSignals = signals,
        )
    }

    private fun scoreStringSimilarity(
        expected: String,
        actual: String?,
        exactWeight: Double,
    ): Double {
        if (actual == null) return 0.0
        if (expected == actual) return exactWeight
        if (actual.contains(expected) || expected.contains(actual)) {
            val minLen = minOf(expected.length, actual.length).toDouble()
            val maxLen = maxOf(expected.length, actual.length).coerceAtLeast(1).toDouble()
            val ratio = (minLen / maxLen).coerceIn(0.45, 0.95)
            return exactWeight * (0.58 + 0.32 * ratio)
        }

        val expectedTokens = tokenize(expected)
        val actualTokens = tokenize(actual)
        if (expectedTokens.isEmpty() || actualTokens.isEmpty()) return 0.0
        val intersection = expectedTokens.intersect(actualTokens).size
        if (intersection == 0) return 0.0
        val union = expectedTokens.union(actualTokens).size
        val jaccard = intersection.toDouble() / union.toDouble()
        return if (jaccard >= 0.34) exactWeight * (0.45 + 0.45 * jaccard) else 0.0
    }

    private fun tokenize(text: String): Set<String> {
        return text.split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun areCompatibleRoles(roleA: String, roleB: String): Boolean {
        val groupA = ROLE_FAMILIES.firstOrNull { roleA in it }
        val groupB = ROLE_FAMILIES.firstOrNull { roleB in it }
        return groupA != null && groupA === groupB
    }

    private fun resolveScreenDimensions(
        nodes: List<UiNode>,
        screenWidth: Int,
        screenHeight: Int,
    ): Pair<Int, Int> {
        if (screenWidth > 0 && screenHeight > 0) return screenWidth to screenHeight
        val maxRight = nodes.maxOfOrNull { if (it.bounds.size == 4) it.bounds[2] else 0 } ?: 0
        val maxBottom = nodes.maxOfOrNull { if (it.bounds.size == 4) it.bounds[3] else 0 } ?: 0
        val width = max(DEFAULT_SCREEN_WIDTH, maxRight)
        val height = max(DEFAULT_SCREEN_HEIGHT, maxBottom)
        return width to height
    }

    private fun normalize(value: String?): String? {
        val cleaned = value?.trim()?.lowercase()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        return cleaned.ifEmpty { null }
    }

    private fun normalizeRole(classNameOrRole: String?): String? {
        val cleaned = classNameOrRole?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        return cleaned.substringAfterLast('.').lowercase().ifBlank { null }
    }

    private fun hasValidBounds(bounds: List<Int>): Boolean {
        return bounds.size == 4 && bounds[2] > bounds[0] && bounds[3] > bounds[1]
    }

    companion object {
        const val DEFAULT_MIN_MATCH_SCORE = 35.0
        const val DEFAULT_SCREEN_WIDTH = 1080
        const val DEFAULT_SCREEN_HEIGHT = 2400

        private const val WEIGHT_PACKAGE_MATCH = 10.0
        private const val PENALTY_PACKAGE_MISMATCH = 30.0
        private const val WEIGHT_RESOURCE_ID_EXACT = 45.0
        private const val WEIGHT_RESOURCE_ID_ENTRY = 32.0
        private const val WEIGHT_TEXT_EXACT = 38.0
        private const val WEIGHT_DESC_EXACT = 34.0
        private const val WEIGHT_CROSS_LABEL_EXACT = 26.0
        private const val WEIGHT_CLASS_EXACT = 12.0
        private const val WEIGHT_CLASS_COMPATIBLE = 6.0
        private const val WEIGHT_BOUNDS_PROXIMITY = 16.0
        private const val WEIGHT_ACTION_AFFINITY = 10.0
        private const val WEIGHT_CLICKABLE_BONUS = 6.0
        private const val PENALTY_NON_EDITABLE_FOR_TYPE = 12.0
        private const val MIN_IDENTITY_LABEL_SCORE = 16.0
        private const val MAX_SPATIAL_TOLERANCE_DIST = 0.75

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val TOKEN_SPLIT_REGEX = Regex("[^a-z0-9]+")

        private val ROLE_FAMILIES = listOf(
            setOf("edittext", "autocompletetextview", "searchautocompletetextview", "appcompatedittext", "textinputedittext"),
            setOf("button", "imagebutton", "materialbutton", "appcompatbutton", "floatingactionbutton", "textview", "imageview"),
            setOf("recyclerview", "listview", "scrollview", "nestedscrollview", "horizontalscrollview", "gridview"),
            setOf("checkbox", "switch", "switchcompat", "radiobutton", "togglebutton", "checkedtextview"),
        )

        /**
         * Membangun [SemanticSelector] dari sebuah [UiNode] (dipakai saat recording & AI Self-Healing).
         */
        fun buildSelector(
            node: UiNode,
            packageName: String,
            screenWidth: Int = DEFAULT_SCREEN_WIDTH,
            screenHeight: Int = DEFAULT_SCREEN_HEIGHT,
        ): SemanticSelector {
            val safeWidth = screenWidth.coerceAtLeast(1)
            val safeHeight = screenHeight.coerceAtLeast(1)
            val ratio = if (node.bounds.size == 4 && node.bounds[2] > node.bounds[0] && node.bounds[3] > node.bounds[1]) {
                computeBoundsRatio(node.bounds, safeWidth, safeHeight)
            } else {
                emptyList()
            }
            return SemanticSelector(
                packageName = packageName.trim(),
                resourceId = node.resourceId?.trim()?.takeIf { it.isNotEmpty() },
                text = node.text?.trim()?.takeIf { it.isNotEmpty() },
                contentDescription = node.desc?.trim()?.takeIf { it.isNotEmpty() },
                className = node.role.trim().takeIf { it.isNotEmpty() },
                boundsRatio = ratio,
            )
        }

        fun computeBoundsRatio(
            bounds: List<Int>,
            screenWidth: Int,
            screenHeight: Int,
        ): List<Float> {
            val w = screenWidth.coerceAtLeast(1).toFloat()
            val h = screenHeight.coerceAtLeast(1).toFloat()
            return listOf(
                (bounds[0] / w).coerceIn(0f, 1f),
                (bounds[1] / h).coerceIn(0f, 1f),
                (bounds[2] / w).coerceIn(0f, 1f),
                (bounds[3] / h).coerceIn(0f, 1f),
            )
        }
    }
}
