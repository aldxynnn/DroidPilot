package com.aldxynnnn.droidpilot.core.agent.planner

import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.UiNode
import kotlinx.coroutines.delay

/**
 * Provider AI tiruan (offline, 0 kuota API) khusus `BuildConfig.DEBUG` untuk menguji:
 * - Floating Dynamic Pill HUD (Observing / Fast Local / AI Planning / Guiding / Recovering / Safety Pause)
 * - AR Guidance Overlay di Android Emulator
 * - Pop-up Interceptor & Action Verification Diff tanpa membakar kuota LLM.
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

        val attemptedNodeIdsOnCurrentHash = history
            .filter { it.screenHash == screen.screenHash && it.action == AgentActionType.CLICK }
            .mapNotNull { it.targetNodeId }
            .toSet()

        // Jika masuk fase recovery dengan failureContext, hindari mengulang aksi identik.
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

    override suspend fun planGuidance(
        config: LlmProviderConfig,
        question: String,
        screen: CompressedScreen,
    ): LlmPlanResponse {
        if (simulatedLatencyMs > 0L) {
            delay(simulatedLatencyMs)
        }

        val validNodes = screen.nodes.filter { node ->
            node.bounds.size == 4 && node.bounds[2] > node.bounds[0] && node.bounds[3] > node.bounds[1]
        }

        val matched = findBestMatchingNode(question, validNodes)
            ?: validNodes.firstOrNull { it.clickable && (!it.text.isNullOrBlank() || !it.desc.isNullOrBlank()) }
            ?: validNodes.firstOrNull { it.clickable }
            ?: validNodes.firstOrNull()

        return if (matched != null) {
            val label = matched.displayLabel()
            val tooltip = "Ketuk $label".take(42)
            val answer = "[Mock Co-Pilot] Pada ${screen.packageName}, sentuh '$label' yang disorot kotak AR untuk menjawab \"$question\"."
            LlmPlanResponse(
                action = AgentAction(
                    thought = tooltip,
                    action = AgentActionType.CLICK,
                    targetNodeId = matched.id,
                    text = answer,
                ),
                latencyMs = simulatedLatencyMs,
            )
        } else {
            LlmPlanResponse(
                action = AgentAction(
                    thought = "Ringkasan layar",
                    action = AgentActionType.DONE,
                    targetNodeId = null,
                    text = "[Mock Co-Pilot] Layar ${screen.packageName} terbaca (${screen.nodes.size} node), namun belum ada elemen interaktif dengan bounds valid untuk disorot.",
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
            val label = listOfNotNull(node.text, node.desc).joinToString(" ").lowercase()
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
        private val TOKEN_SPLIT_REGEX = Regex("[^a-zA-Z0-9]+")
        private val QUERY_STOP_WORDS = setOf(
            "buka", "open", "tolong", "please", "mana", "dimana", "where", "cara", "how",
            "untuk", "yang", "dan", "atau", "lalu", "cek", "lihat", "check", "show", "klik",
            "tap", "ketuk", "tombol", "button", "menu", "layar", "screen", "ini", "itu", "the",
        )
    }
}
