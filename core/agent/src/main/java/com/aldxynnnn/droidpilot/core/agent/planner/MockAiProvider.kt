package com.aldxynnnn.droidpilot.core.agent.planner

import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.voice.MidFlightInterruptCoordinator
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.ResearchComparisonReport
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Provider AI tiruan (offline, 0 kuota API) khusus `BuildConfig.DEBUG` untuk menguji:
 * - Floating Dynamic Pill HUD (Observing / Fast Local / AI Planning / Guiding / Researching / Recovering / Safety Pause)
 * - AR Guidance Overlay di Android Emulator
 * - Pop-up Interceptor & Action Verification Diff
 * - **v1.5 Persistent Skill Self-Healing** (menemukan elemen pengganti saat selector lama gagal cocok)
 * - **v1.5 Cross-App Research Comparison** (3 item perbandingan realistis dengan Top Pick)
 * tanpa membakar kuota LLM.
 */
class MockAiProvider(
    private val simulatedLatencyMs: Long = DEFAULT_SIMULATED_LATENCY_MS,
) : AgentPlanner {

    private val json = Json { encodeDefaults = true }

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

        // Jalur simulasi Self-Healing v1.5 dari SkillReplayEngine
        if (!failureContext.isNullOrBlank() && failureContext.contains(SKILL_SELF_HEAL_MARKER)) {
            return planMockSkillSelfHeal(
                goal = goal,
                screen = screen,
                failureContext = failureContext,
            )
        }

        // Jalur simulasi Mid-Flight Voice Interrupt v3.0 ("True Jarvis" Barge-In)
        if (!failureContext.isNullOrBlank() &&
            failureContext.contains(MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER)
        ) {
            return planMockVoiceInterruptReplan(
                screen = screen,
                history = history,
                failureContext = failureContext,
            )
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

    /**
     * Simulasi Cross-App Research Comparison v1.5 tanpa kuota API:
     * Menghasilkan 3 temuan perbandingan realistis lintas aplikasi lengkap dengan Top Pick,
     * metrik utama, rating, highlight, dan deepLink/package untuk tombol **Buka Sumber**.
     */
    override suspend fun planResearchNextAction(
        config: LlmProviderConfig,
        query: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        workingMemoryContext: String,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse {
        if (simulatedLatencyMs > 0L) {
            delay(simulatedLatencyMs)
        }

        val report = buildRealisticMockComparison(query = query, currentPackage = screen.packageName)
        val payloadJson = json.encodeToString(report)
        return LlmPlanResponse(
            action = AgentAction(
                thought = "[MockAI Research] Berhasil membandingkan 3 kandidat lintas aplikasi untuk '$query'. Top Pick: ${report.topPickTitle}.",
                action = AgentActionType.DONE,
                text = payloadJson,
            ),
            latencyMs = simulatedLatencyMs,
        )
    }

    /**
     * Simulasi Vision Fallback Set-of-Mark (v2.0) untuk pengujian offline saat `BuildConfig.DEBUG`:
     * Memilih penanda `[1]..[N]` yang paling relevan pada gambar beranotasi dan mengisi koordinat
     * pusat `(tapX, tapY)` agar eksekusi pada WebView/Canvas dapat diverifikasi tanpa kuota LLM.
     */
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

    private fun planMockVoiceInterruptReplan(
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        failureContext: String,
    ): LlmPlanResponse {
        val correctionInstruction = CORRECTION_INSTRUCTION_REGEX.find(failureContext)?.groupValues?.getOrNull(1)
            ?.trim()
            .orEmpty()
        val targetHint = TARGET_HINT_REGEX.find(failureContext)?.groupValues?.getOrNull(1)
            ?.trim()
            .orEmpty()

        if (MidFlightInterruptCoordinator.detectAbortToHome(correctionInstruction)) {
            return LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI Voice Re-Plan] Menerima instruksi batal; kembali ke halaman awal.",
                    action = AgentActionType.HOME,
                ),
                latencyMs = simulatedLatencyMs,
            )
        }

        val attemptedNodeIds = history
            .filter { it.screenHash == screen.screenHash && it.action == AgentActionType.CLICK }
            .mapNotNull { it.targetNodeId }
            .toSet()

        val searchQuery = targetHint.ifBlank { correctionInstruction }
        val freshNodes = screen.nodes.filter { it.id !in attemptedNodeIds }
        val correctedNode = findBestMatchingNode(searchQuery, freshNodes)
            ?: findBestMatchingNode(searchQuery, screen.nodes)
            ?: freshNodes.firstOrNull { it.clickable }

        if (correctedNode != null) {
            return LlmPlanResponse(
                action = AgentAction(
                    thought = "[MockAI Voice Re-Plan] Koreksi suara diterima ('$correctionInstruction') — langsung beralih ke '${correctedNode.displayLabel()}' tanpa mengulang misi.",
                    action = AgentActionType.CLICK,
                    targetNodeId = correctedNode.id,
                ),
                latencyMs = simulatedLatencyMs,
            )
        }

        return LlmPlanResponse(
            action = AgentAction(
                thought = "[MockAI Voice Re-Plan] Menyesuaikan arah sesuai koreksi '$correctionInstruction' pada ${screen.packageName}.",
                action = AgentActionType.DONE,
                text = "[MockAI Voice Re-Plan] Arah diperbarui sesuai koreksi: '$correctionInstruction'.",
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
                    thought = "[MockAI Self-Heal] UI berubah; mengganti target ke '${clickableCandidate.displayLabel()}' agar run berikutnya kembali 0-token.",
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

    private fun buildRealisticMockComparison(
        query: String,
        currentPackage: String,
    ): ResearchComparisonReport {
        val cleanQuery = query.trim().ifBlank { "Perbandingan Produk" }
        val lower = cleanQuery.lowercase()
        val fallbackPkg = currentPackage.takeIf { it.isNotBlank() && it != "unknown" } ?: "com.android.chrome"

        val findings = when {
            lower.contains("hotel") || lower.contains("penginapan") || lower.contains("resort") -> listOf(
                ResearchFinding(
                    title = "Artotel Suites Bianti",
                    sourceApp = "Traveloka",
                    primaryMetric = "Rp 845.000/mlm",
                    rating = "4.8",
                    highlights = listOf("Sarapan gratis 2 org", "Kolam renang & pusat kota"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Artotel+Suites+Bianti",
                    isTopPick = true,
                ),
                ResearchFinding(
                    title = "Harper Malioboro",
                    sourceApp = "Tiket.com",
                    primaryMetric = "Rp 960.000/mlm",
                    rating = "4.7",
                    highlights = listOf("5 menit ke Tugu", "Refund fleksibel"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Harper+Malioboro",
                ),
                ResearchFinding(
                    title = "Swiss-Belboutique",
                    sourceApp = "Google Maps",
                    primaryMetric = "Rp 910.000/mlm",
                    rating = "4.6",
                    highlights = listOf("Rooftop pool", "Check-in cepat 24 jam"),
                    deepLinkOrPackage = "com.google.android.apps.maps",
                ),
            )

            lower.contains("hp") || lower.contains("phone") || lower.contains("pixel") || lower.contains("samsung") || lower.contains("smartphone") -> listOf(
                ResearchFinding(
                    title = "Google Pixel 9 (128GB)",
                    sourceApp = "Tokopedia",
                    primaryMetric = "Rp 11.499.000",
                    rating = "4.9",
                    highlights = listOf("Kamera flagship AI", "Update OS 7 tahun"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Google+Pixel+9",
                    isTopPick = true,
                ),
                ResearchFinding(
                    title = "Samsung Galaxy S25 (256GB)",
                    sourceApp = "Shopee",
                    primaryMetric = "Rp 13.999.000",
                    rating = "4.8",
                    highlights = listOf("Snapdragon 8 Elite", "Garansi resmi SEIN"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Samsung+Galaxy+S25",
                ),
                ResearchFinding(
                    title = "Xiaomi 15 (256GB)",
                    sourceApp = "Blibli",
                    primaryMetric = "Rp 11.999.000",
                    rating = "4.7",
                    highlights = listOf("Lensa Leica Summilux", "Fast charging 90W"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Xiaomi+15",
                ),
            )

            lower.contains("tws") || lower.contains("earbud") || lower.contains("headphone") || lower.contains("audio") -> listOf(
                ResearchFinding(
                    title = "Soundcore Liberty 4 NC",
                    sourceApp = "Tokopedia",
                    primaryMetric = "Rp 1.099.000",
                    rating = "4.9",
                    highlights = listOf("ANC adaptif -50dB", "Baterai hingga 50 jam"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Soundcore+Liberty+4+NC",
                    isTopPick = true,
                ),
                ResearchFinding(
                    title = "Sony WF-C700N",
                    sourceApp = "Shopee",
                    primaryMetric = "Rp 1.349.000",
                    rating = "4.8",
                    highlights = listOf("Suara vokal natural", "Desain ringan IPX4"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Sony+WF-C700N",
                ),
                ResearchFinding(
                    title = "Galaxy Buds FE",
                    sourceApp = "Blibli",
                    primaryMetric = "Rp 1.199.000",
                    rating = "4.7",
                    highlights = listOf("Wingtip ergonomis", "Integrasi ekosistem Android"),
                    deepLinkOrPackage = "https://www.google.com/search?q=Samsung+Galaxy+Buds+FE",
                ),
            )

            else -> listOf(
                ResearchFinding(
                    title = "$cleanQuery — Best Value",
                    sourceApp = "Tokopedia",
                    primaryMetric = "Rp 649.000",
                    rating = "4.9",
                    highlights = listOf("Harga termurah", "Official Store • Gratis Ongkir"),
                    deepLinkOrPackage = "https://www.google.com/search?q=${cleanQuery.replace(" ", "+")}",
                    isTopPick = true,
                ),
                ResearchFinding(
                    title = "$cleanQuery — Pro Edition",
                    sourceApp = "Shopee",
                    primaryMetric = "Rp 789.000",
                    rating = "4.8",
                    highlights = listOf("Paket aksesoris lengkap", "Voucher cashback 10%"),
                    deepLinkOrPackage = "https://www.google.com/search?q=${cleanQuery.replace(" ", "+")}+Pro",
                ),
                ResearchFinding(
                    title = "$cleanQuery — Retail Resmi",
                    sourceApp = "Chrome / Web",
                    primaryMetric = "Rp 725.000",
                    rating = "4.7",
                    highlights = listOf("Garansi distributor 2 thn", "Stok tersedia hari ini"),
                    deepLinkOrPackage = fallbackPkg,
                ),
            )
        }

        val top = findings.first()
        return ResearchComparisonReport(
            query = cleanQuery,
            topPickTitle = top.title,
            recommendationSummary = "Top Pick: ${top.title} (${top.sourceApp}) dengan ${top.primaryMetric} dan rating ★ ${top.rating}. Unggul dalam nilai harga dibanding 2 opsi lainnya.",
            findings = findings,
        )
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
        private val CORRECTION_INSTRUCTION_REGEX = Regex("""CorrectionInstruction='([^']*)'""")
        private val TARGET_HINT_REGEX = Regex("""TargetHint='([^']*)'""")
        private val TOKEN_SPLIT_REGEX = Regex("[^a-zA-Z0-9]+")
        private val QUERY_STOP_WORDS = setOf(
            "buka", "open", "tolong", "please", "mana", "dimana", "where", "cara", "how",
            "untuk", "yang", "dan", "atau", "lalu", "cek", "lihat", "check", "show", "klik",
            "tap", "ketuk", "tombol", "button", "menu", "layar", "screen", "ini", "itu", "the",
            "self", "heal", "skill", "find", "replacement", "element", "for", "target", "type",
        )
    }
}
