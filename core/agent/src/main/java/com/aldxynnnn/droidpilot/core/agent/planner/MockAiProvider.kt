package com.aldxynnnn.droidpilot.core.agent.planner

import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.delay

/**
 * Provider AI tiruan (offline, tanpa kuota API) khusus `BuildConfig.DEBUG` dan unit test untuk menguji:
 * - Floating HUD (Observing / Fast Local / AI Planning / Vision / Recovering / Safety Pause)
 * - Pop-up Interceptor & Action Verification Diff
 * - Skill Self-Healing (menemukan elemen pengganti saat selector lama gagal cocok)
 * - Vision Fallback Set-of-Mark pada layar WebView/Canvas yang opaque.
 */
class MockAiProvider(
    private val simulatedLatencyMs: Long = DEFAULT_SIMULATED_LATENCY_MS,
) : AgentPlanner {

    override suspend fun planNextAction(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse = planNextActionWithContext(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = null,
    )

    override suspend fun planNextActionWithContext(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse {
        if (simulatedLatencyMs > 0L) {
            delay(simulatedLatencyMs)
        }

        if (!failureContext.isNullOrBlank() && failureContext.contains(SKILL_SELF_HEAL_MARKER)) {
            return planMockSkillSelfHeal(
                goal = goal,
                screen = screen,
                failureContext = failureContext,
            )
        }

        val attemptedNodeIdsOnCurrentHash = history
            .filter { it.screenHash == screen.screenHash && it.action == AgentActionType.CLICK }
            .mapNotNull { it.targetNodeId }
            .toSet()

        if (!failureContext.isNullOrBlank()) {
            val altNode = screen.nodes.firstOrNull { node ->
                node.clickable && node.id !in attemptedNodeIdsOnCurrentHash
            }
            val recoveryAction = if (altNode != null) {
                AgentAction(
                    thought = "[MockAI Re-plan] Menghindari node macet, mencoba elemen alternatif '${altNode.displayLabel()}'.",
                    action = AgentActionType.CLICK,
                    targetNodeId = altNode.id,
                )
            } else if (screen.nodes.any { it.scrollable }) {
                AgentAction(
                    thought = "[MockAI Re-plan] Mencoba SCROLL_DOWN setelah aksi sebelumnya tidak mengubah layar.",
                    action = AgentActionType.SCROLL_DOWN,
                )
            } else {
                AgentAction(
                    thought = "[MockAI Re-plan] Menyelesaikan sesi setelah menerima konteks kegagalan.",
                    action = AgentActionType.DONE,
                    text = "MockAI selesai dengan recovery pada ${screen.packageName} (${screen.nodes.size} node terbaca).",
                )
            }
            return LlmPlanResponse(action = recoveryAction, latencyMs = simulatedLatencyMs)
        }

        val bestMatch = findBestMatchingNode(
            query = goal,
            nodes = screen.nodes.filter { it.id !in attemptedNodeIdsOnCurrentHash },
        )

        if (bestMatch != null && currentStep <= 2) {
            return LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI] Menemukan target relevan '${bestMatch.displayLabel()}' pada ${screen.packageName}.",
                    action = AgentActionType.CLICK,
                    targetNodeId = bestMatch.id,
                ),
                latencyMs = simulatedLatencyMs,
            )
        }

        val highlights = screen.nodes
            .mapNotNull { it.text?.takeIf { txt -> txt.isNotBlank() } }
            .distinct()
            .take(4)
            .joinToString(" • ")

        val summary = buildString {
            append("[MockAI] Layar ${screen.packageName} terbaca (${screen.nodes.size} node).")
            if (highlights.isNotBlank()) {
                append(" Cuplikan: $highlights.")
            }
        }
        return LlmPlanResponse(
            action = AgentAction(
                thought = "[MockAI] Tujuan '$goal' selesai disimulasikan pada layar saat ini.",
                action = AgentActionType.DONE,
                text = summary,
            ),
            latencyMs = simulatedLatencyMs,
        )
    }

    override suspend fun planNextActionWithVision(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse {
        if (simulatedLatencyMs > 0L) {
            delay(simulatedLatencyMs)
        }

        val marks = visionPayload.marks
        if (marks.isEmpty()) {
            return LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI Vision SoM] Tidak ada penanda visual tersedia; menyelesaikan simulasi pada ${screen.packageName}.",
                    action = AgentActionType.DONE,
                    text = "[MockAI Vision SoM] Layar ${screen.packageName} selesai dianalisis tanpa penanda aktif.",
                ),
                latencyMs = simulatedLatencyMs,
            )
        }

        val attemptedIds = history
            .filter { it.screenHash == screen.screenHash }
            .mapNotNull { it.targetNodeId }
            .toSet()

        val expectsType = failureContext?.contains("expectedAction=TYPE", ignoreCase = true) == true
        val requiredInput = failureContext?.let { REQUIRED_INPUT_REGEX.find(it)?.groupValues?.getOrNull(1) }

        val keywords = goal.lowercase()
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 3 && it !in QUERY_STOP_WORDS }
            .toSet()

        val labeledMatch = marks
            .filter { it.markId !in attemptedIds && (it.sourceNodeId == null || it.sourceNodeId !in attemptedIds) }
            .firstOrNull { mark ->
                val lbl = mark.label?.lowercase().orEmpty()
                keywords.any { kw -> lbl.contains(kw) }
            }

        val chosenMark = labeledMatch
            ?: marks.firstOrNull { !it.isSyntheticGrid && it.markId !in attemptedIds }
            ?: marks.getOrNull(marks.size / 2)
            ?: marks.first()

        val actionType = if (expectsType && !requiredInput.isNullOrBlank()) {
            AgentActionType.TYPE
        } else {
            AgentActionType.CLICK
        }
        val labelDesc = chosenMark.label?.takeIf { it.isNotBlank() } ?: "Region [${chosenMark.markId}]"

        return LlmPlanResponse(
            action = AgentAction(
                thought = "[MockAI Vision SoM] Memilih penanda [${chosenMark.markId}] ('$labelDesc') di (${chosenMark.centerX},${chosenMark.centerY}) dari ${marks.size} marker.",
                action = actionType,
                targetNodeId = chosenMark.markId,
                text = if (actionType == AgentActionType.TYPE) requiredInput else null,
                tapX = chosenMark.centerX,
                tapY = chosenMark.centerY,
            ),
            latencyMs = simulatedLatencyMs,
        )
    }

    private fun planMockSkillSelfHeal(
        goal: String,
        screen: CompressedScreen,
        failureContext: String,
    ): LlmPlanResponse {
        val expectsType = failureContext.contains("expectedAction=TYPE", ignoreCase = true)
        val requiredInput = REQUIRED_INPUT_REGEX.find(failureContext)?.groupValues?.getOrNull(1)

        if (expectsType) {
            val editableCandidate = findBestMatchingNode(goal, screen.nodes.filter { it.editable })
                ?: screen.nodes.firstOrNull { it.editable }
                ?: screen.nodes.firstOrNull { it.clickable }
            if (editableCandidate != null) {
                return LlmPlanResponse(
                    action = AgentAction(
                        thought = "[MockAI Self-Heal] Menemukan field input pengganti '${editableCandidate.displayLabel()}' dan memperbarui selector.",
                        action = AgentActionType.TYPE,
                        targetNodeId = editableCandidate.id,
                        text = requiredInput.orEmpty(),
                    ),
                    latencyMs = simulatedLatencyMs,
                )
            }
        }

        val clickableCandidate = findBestMatchingNode(goal, screen.nodes)
            ?: screen.nodes.firstOrNull { it.clickable && (!it.text.isNullOrBlank() || !it.desc.isNullOrBlank()) }
            ?: screen.nodes.firstOrNull { it.clickable }
            ?: screen.nodes.firstOrNull()

        return if (clickableCandidate != null) {
            LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI Self-Heal] UI berubah; mengganti target ke '${clickableCandidate.displayLabel()}' agar eksekusi berikutnya tetap lokal.",
                    action = AgentActionType.CLICK,
                    targetNodeId = clickableCandidate.id,
                ),
                latencyMs = simulatedLatencyMs,
            )
        } else {
            LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI Self-Heal] Tidak ada elemen pengganti yang tersedia di layar ${screen.packageName}.",
                    action = AgentActionType.FAIL,
                    text = "Elemen pengganti tidak tersedia pada ${screen.packageName}.",
                ),
                latencyMs = simulatedLatencyMs,
            )
        }
    }

    private fun findBestMatchingNode(query: String, nodes: List<UiNode>): UiNode? {
        val keywords = query.lowercase()
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 3 && it !in QUERY_STOP_WORDS }
            .toSet()

        if (keywords.isEmpty()) return null

        var bestNode: UiNode? = null
        var bestScore = 0

        for (node in nodes) {
            val label = listOfNotNull(node.text, node.desc, node.resourceId).joinToString(" ").lowercase()
            if (label.isBlank()) continue
            var score = 0
            for (kw in keywords) {
                if (label == kw) {
                    score += 40
                } else if (label.contains(kw)) {
                    score += 20
                }
            }
            if (score > 0) {
                if (node.clickable) score += 10
                if (node.editable) score += 5
                if (score > bestScore) {
                    bestScore = score
                    bestNode = node
                }
            }
        }
        return bestNode
    }

    private fun UiNode.displayLabel(): String {
        return text?.takeIf { it.isNotBlank() }
            ?: desc?.takeIf { it.isNotBlank() }
            ?: "$role #$id"
    }

    companion object {
        const val DEFAULT_SIMULATED_LATENCY_MS = 280L
        const val SKILL_SELF_HEAL_MARKER = "[SKILL_SELF_HEAL]"
        private val REQUIRED_INPUT_REGEX = Regex("""Required inputText='([^']*)'""")
        private val TOKEN_SPLIT_REGEX = Regex("[^a-zA-Z0-9]+")
        private val QUERY_STOP_WORDS = setOf(
            "buka", "open", "tolong", "please", "mana", "dimana", "where", "cara", "how",
            "untuk", "yang", "dan", "atau", "lalu", "cek", "lihat", "check", "show", "klik",
            "tap", "ketuk", "tombol", "button", "menu", "layar", "screen", "ini", "itu", "the",
            "self", "heal", "skill", "find", "replacement", "element", "for", "target", "type",
        )
    }
}
