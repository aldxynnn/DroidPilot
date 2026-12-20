package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.accessibility.vision.SetOfMarkAnnotator
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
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
 * Menyusun System Prompt dan User Prompt yang memuat tujuan pengguna,
 * riwayat 3 langkah terakhir, konteks recovery kegagalan spesifik, peringatan loop-recovery,
 * dan CompressedScreen JSON (serta prompt multimodal Set-of-Mark untuk Vision Fallback).
 */
object PromptBuilder {

    const val MAX_HISTORY_STEPS = 3

    const val SYSTEM_PROMPT = """You are DroidPilot, an autonomous Android UI execution agent.
Your job is to complete the user's goal step by step by observing the current Android screen's compressed UI tree and outputting EXACTLY ONE JSON action.

RULES:
1. Output ONLY valid raw JSON matching this schema:
   {"thought": string, "action": "OPEN_APP"|"CLICK"|"TYPE"|"SCROLL_DOWN"|"SCROLL_UP"|"BACK"|"HOME"|"WAIT"|"ASK_CONFIRMATION"|"DONE"|"FAIL", "targetNodeId": int|null, "text": string|null, "requiresConfirmation": boolean}
2. Keep "thought" concise (under 15 words) for low latency. Never wrap JSON in markdown code fences or add extra commentary.
3. Only reference a targetNodeId that exists in the current "nodes" array.
4. SAFETY FIRST: Before clicking any button related to payments, transfers, checkout, placing orders, sending messages/emails, deleting data, or changing security settings, you MUST return action "ASK_CONFIRMATION" (or set "requiresConfirmation": true) and explain clearly in "text" what will happen.
5. NAVIGATION & LOOP RECOVERY: If you are on a sub-page of an app (e.g., has a Back/Navigate up button like Modes, Connected devices, or Do Not Disturb) and the target menu is not visible, return "BACK" immediately — do NOT alternate SCROLL_DOWN and SCROLL_UP on the same sub-page. Repeat BACK until you reach the main menu. If the previous 2 steps did not change the screenHash, do NOT repeat the exact same action.
6. When the goal is achieved, return action "DONE" with a clear, concise summary of the gathered information or completed task in "text" (in the same language as the user's goal)."""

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

        val screenJson = CompactScreenSerializer.toCompactJson(screen)

        return buildString {
            appendLine("USER GOAL: ${goal.trim()}")
            appendLine()
            appendLine("CURRENT PROGRESS: Step $currentStep of $maxSteps")
            appendLine()
            appendLine(historySection + stuckWarning + recoverySection)
            appendLine()
            appendLine("CURRENT SCREEN JSON:")
            appendLine(screenJson)
            appendLine()
            append("Return EXACTLY ONE valid JSON AgentAction object.")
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
