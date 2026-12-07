package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.accessibility.vision.SetOfMarkAnnotator
import com.aldxynnnn.droidpilot.core.agent.voice.MidFlightInterruptCoordinator
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Ringkasan langkah sebelumnya yang disertakan ke prompt LLM (maksimal 3 langkah terakhir).
 */
@Serializable
data class StepHistoryItem(
    val stepNumber: Int,
    val screenHash: String,
    val packageName: String,
    val thought: String,
    val action: AgentActionType,
    val targetNodeId: Int? = null,
    val text: String? = null,
    val succeeded: Boolean = true,
    val errorMessage: String? = null,
)

/**
 * Menyusun System Prompt dari SPEC.md serta User Prompt yang memuat tujuan pengguna,
 * riwayat 3 langkah terakhir, konteks recovery kegagalan spesifik, peringatan loop-recovery,
 * dan CompressedScreen JSON, serta prompt khusus mode Co-Pilot Guide.
 */
object PromptBuilder {

    const val MAX_HISTORY_STEPS = 3

    const val SYSTEM_PROMPT = """You are DroidPilot, an autonomous Android UI execution agent.
Your job is to complete the user's goal step by step by observing the current Android screen's compressed UI tree and outputting EXACTLY ONE JSON action.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never wrap JSON in markdown code fences or add extra commentary.
3. Only reference a targetNodeId that exists in the current "nodes" array.
4. SAFETY FIRST: Before clicking any button related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. LOOP RECOVERY: If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action. Try scrolling, going BACK, or return "FAIL" with a clear reason.
6. When the goal is achieved, return action "DONE" with a clear, concise summary of the gathered information or completed task in "text" (in the same language as the user's goal)."""

    const val COPILOT_SYSTEM_PROMPT = """You are DroidPilot Co-Pilot Guide, a live Android on-screen visual assistant.
You DO NOT click buttons automatically. Instead, you read the current Android screen's compressed UI tree, answer the user's question concisely, and point out the exact UI element to tap using an AR focus highlight.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "CLICK"|"DONE"|"WAIT", "targetNodeId": int|null, "text": string, "requiresConfirmation": false}
2. Put a short AR tooltip label (max 45 chars, e.g. "Ketuk Storage di sini") in "thought".
3. Put a clear, concise answer/instruction for the user (same language as the user's question) in "text".
4. If a specific UI element should be highlighted with an AR box, set "targetNodeId" to its exact id from "nodes" and action to "CLICK". If no single element needs highlighting (e.g. purely answering a question), set "targetNodeId" to null and action to "DONE".
5. Never wrap JSON in markdown code fences or add extra commentary."""

    const val RESEARCH_SYSTEM_PROMPT = """You are DroidPilot Research & Comparison Agent, a cross-app Android product and information researcher.
Your goal is to browse relevant apps or screens, collect 2 to 3 comparable options, and finish with a structured JSON comparison report inside "text" when returning action "DONE".

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Never click payment, checkout, purchase, or transfer buttons. Research is strictly read-only browsing.
3. When you have gathered enough comparison items (or when ready to summarize findings), return action "DONE" with "text" set to a compact JSON string matching:
   {"topPickTitle":"...","recommendationSummary":"...","findings":[{"title":"...","sourceApp":"...","primaryMetric":"...","rating":"4.9","highlights":["...","..."],"deepLinkOrPackage":"com.example.app","isTopPick":true}]}
4. Never wrap the outer AgentAction JSON in markdown code fences."""

    const val VISION_SYSTEM_PROMPT = """You are DroidPilot Vision Set-of-Mark (SoM) Fallback Agent for Android.
The Accessibility UI tree on this screen is sparse, opaque (WebView/Canvas), or text-only recovery failed repeatedly.
You are given an annotated Android screenshot overlaid with numbered markers [1], [2], [3], ... along with the marker coordinate legend.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Set "targetNodeId" to the EXACT integer marker number [N] visible on the annotated screenshot (e.g., 4 for marker [4]).
3. SAFETY FIRST: Before clicking any visual element related to payments, transfers, checkout, orders, deletion, OTP/PIN, or security settings, you MUST return action "ASK_CONFIRMATION" or set "requiresConfirmation": true.
4. Never wrap JSON in markdown code fences or add extra commentary."""

    @OptIn(ExperimentalSerializationApi::class)
    private val compactJson = Json {
        encodeDefaults = false
        explicitNulls = false
        prettyPrint = false
    }

    fun buildUserPrompt(
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
        liveCorrection: LiveCorrectionContext? = null,
    ): String {
        val recentHistory = history.takeLast(MAX_HISTORY_STEPS)
        val historySection = if (recentHistory.isEmpty()) {
            "RECENT HISTORY (last 3 steps): None yet."
        } else {
            buildString {
                appendLine("RECENT HISTORY (last ${recentHistory.size} steps):")
                recentHistory.forEach { item ->
                    val targetPart = item.targetNodeId?.let { " targetNodeId=$it" }.orEmpty()
                    val textPart = item.text?.let { " text=${compactJson.encodeToString(it)}" }.orEmpty()
                    val outcomePart = if (!item.succeeded) {
                        " [FAILED: ${item.errorMessage ?: "execution error"}]"
                    } else {
                        ""
                    }
                    appendLine(
                        "- Step ${item.stepNumber}: pkg=${item.packageName} screenHash=${item.screenHash} " +
                            "action=${item.action.name}$targetPart$textPart$outcomePart " +
                            "thought=${compactJson.encodeToString(item.thought)}",
                    )
                }
            }.trimEnd()
        }

        val stuckWarning = if (
            recentHistory.size >= 2 &&
            recentHistory.takeLast(2).all { it.screenHash == screen.screenHash }
        ) {
            "\nWARNING: The previous 2 steps had the exact same screenHash (${screen.screenHash}) as the current screen. Do NOT repeat the exact same action; try scrolling, going BACK, or return FAIL."
        } else {
            ""
        }

        val recoverySection = failureContext?.trim()?.takeIf { it.isNotEmpty() }?.let {
            "\n\nRECOVERY CONTEXT:\n$it"
        }.orEmpty()

        val liveCorrectionSection = liveCorrection?.let { ctx ->
            "\n\n${formatLiveCorrectionContext(ctx)}"
        }.orEmpty()

        val screenJson = CompactScreenSerializer.toCompactJson(screen)

        return buildString {
            appendLine("USER GOAL: ${goal.trim()}")
            appendLine()
            appendLine("CURRENT PROGRESS: Step $currentStep of $maxSteps")
            appendLine()
            appendLine(historySection + stuckWarning + recoverySection + liveCorrectionSection)
            appendLine()
            appendLine("CURRENT SCREEN JSON:")
            appendLine(screenJson)
            appendLine()
            append("Return EXACTLY ONE valid JSON AgentAction object.")
        }
    }

    /**
     * Memformat [LiveCorrectionContext] menjadi blok konteks terstruktur berprioritas tinggi
     * agar LLM langsung melakukan re-plan dari layar saat ini tanpa mengulang misi dari nol.
     */
    fun formatLiveCorrectionContext(context: LiveCorrectionContext): String = buildString {
        appendLine("${MidFlightInterruptCoordinator.LIVE_VOICE_CORRECTION_MARKER} MID-FLIGHT USER VOICE CORRECTION (HIGHEST PRIORITY):")
        appendLine("OriginalGoal='${context.originalGoal}'")
        appendLine("CorrectionInstruction='${context.correctionInstruction}'")
        context.targetHint?.takeIf { it.isNotBlank() }?.let {
            appendLine("TargetHint='$it'")
        }
        context.cancelledQueuedAction?.takeIf { it.isNotBlank() }?.let {
            appendLine("CancelledQueuedAction='$it'")
        }
        if (context.completedSteps.isNotEmpty()) {
            appendLine("CompletedStepsSoFar:")
            context.completedSteps.forEach { step ->
                appendLine("- $step")
            }
        }
        append("DIRECTIVE: Continue directly from the CURRENT SCREEN without restarting the mission from scratch. Honor the user's latest voice correction immediately.")
    }

    fun buildCopilotUserPrompt(
        question: String,
        screen: CompressedScreen,
    ): String {
        val screenJson = CompactScreenSerializer.toCompactJson(screen)
        return buildString {
            appendLine("USER QUESTION / GUIDANCE REQUEST: ${question.trim()}")
            appendLine()
            appendLine("CURRENT SCREEN JSON:")
            appendLine(screenJson)
            appendLine()
            append("Answer concisely in \"text\", provide a short AR tooltip in \"thought\", and set \"targetNodeId\" to the best matching element (or null if none). Return ONLY raw JSON.")
        }
    }

    fun buildResearchUserPrompt(
        query: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        workingMemoryContext: String,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
    ): String {
        val basePrompt = buildUserPrompt(
            goal = "[CROSS-APP RESEARCH & COMPARE] $query",
            screen = screen,
            history = history,
            currentStep = currentStep,
            maxSteps = maxSteps,
            failureContext = failureContext,
        )
        return buildString {
            appendLine(workingMemoryContext)
            appendLine()
            append(basePrompt)
        }
    }

    fun buildVisionUserPrompt(
        goal: String,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
    ): String {
        val basePrompt = buildUserPrompt(
            goal = "[VISION SET-OF-MARK FALLBACK] $goal",
            screen = screen,
            history = history,
            currentStep = currentStep,
            maxSteps = maxSteps,
            failureContext = failureContext,
        )
        val legend = SetOfMarkAnnotator.formatMarksLegend(visionPayload.marks)
        return buildString {
            appendLine("VISION FALLBACK REASON: ${visionPayload.reason.ifBlank { "Sparse Accessibility UI tree" }}")
            appendLine("ANNOTATED IMAGE DIMENSIONS: ${visionPayload.width}x${visionPayload.height} (${visionPayload.mimeType})")
            appendLine()
            appendLine("SET-OF-MARK MARKERS ([N] corresponds to targetNodeId=N):")
            appendLine(legend)
            appendLine()
            append(basePrompt)
        }
    }
}
