package com.aldxynnnn.droidpilot.core.agent.vision

import com.aldxynnnn.droidpilot.core.accessibility.vision.SetOfMarkAnnotator
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import com.aldxynnnn.droidpilot.core.model.VisionTriggerDecision

/**
 * Kebijakan deterministik kapan agen DroidPilot v2.0 otomatis masuk fase `VISION_FALLBACK`:
 * 1. Pohon Accessibility kosong / terlalu minim elemen interaktif (mis. WebView, Canvas, Flutter, Game).
 * 2. Self-Healing / pemulihan berbasis teks gagal 2x berturut-turut (`consecutiveTextFailures >= 2`).
 */
class VisionFallbackPolicy(
    private val minInteractiveNodes: Int = DEFAULT_MIN_INTERACTIVE_NODES,
    private val textFailuresThreshold: Int = DEFAULT_TEXT_FAILURES_THRESHOLD,
) {

    fun evaluate(
        screen: CompressedScreen,
        consecutiveTextFailures: Int = 0,
    ): VisionTriggerDecision {
        if (consecutiveTextFailures >= textFailuresThreshold) {
            return VisionTriggerDecision(
                shouldTrigger = true,
                reason = "Self-Healing/pemulihan teks gagal ${consecutiveTextFailures}x berturut-turut; beralih ke Vision Set-of-Mark.",
            )
        }

        if (SetOfMarkAnnotator.isOpaqueOrSparseUiTree(screen, minInteractiveNodes)) {
            val interactiveCount = SetOfMarkAnnotator.countInteractiveNodes(screen)
            return VisionTriggerDecision(
                shouldTrigger = true,
                reason = "Hierarki Accessibility minim ($interactiveCount elemen interaktif pada ${screen.packageName}); mengaktifkan Vision Set-of-Mark.",
            )
        }

        return VisionTriggerDecision(shouldTrigger = false)
    }

    /**
     * Memetakan pilihan penanda Set-of-Mark `[markId]` dari respons VLM menjadi [AgentAction]
     * yang siap dieksekusi oleh `ActionExecutor`:
     * - Jika penanda merujuk ke `sourceNodeId` nyata, perbarui `targetNodeId` ke node tersebut dan isi `tapX/tapY` sebagai fallback.
     * - Jika penanda berupa grid sintetis (WebView/Canvas), isi koordinat `tapX`/`tapY` tepat di pusat penanda.
     */
    fun resolveActionFromMarks(
        action: AgentAction,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
    ): AgentAction {
        if (action.action != AgentActionType.CLICK && action.action != AgentActionType.TYPE) {
            return action
        }

        val chosenId = action.targetNodeId
        if (chosenId != null) {
            val markByMarkId = visionPayload.marks.firstOrNull { it.markId == chosenId }
            if (markByMarkId != null && markByMarkId.hasValidBounds) {
                val realNodeId = markByMarkId.sourceNodeId?.takeIf { id ->
                    screen.nodes.any { it.id == id }
                }
                return action.copy(
                    targetNodeId = realNodeId ?: chosenId,
                    tapX = action.tapX ?: markByMarkId.centerX,
                    tapY = action.tapY ?: markByMarkId.centerY,
                )
            }

            // Fallback: model langsung mengembalikan sourceNodeId dari UI tree
            val nodeMatch = screen.nodes.firstOrNull { it.id == chosenId }
            if (nodeMatch != null && nodeMatch.bounds.size == 4) {
                return action.copy(
                    tapX = action.tapX ?: ((nodeMatch.bounds[0] + nodeMatch.bounds[2]) / 2),
                    tapY = action.tapY ?: ((nodeMatch.bounds[1] + nodeMatch.bounds[3]) / 2),
                )
            }
        }

        return action
    }

    companion object {
        const val DEFAULT_MIN_INTERACTIVE_NODES = 2
        const val DEFAULT_TEXT_FAILURES_THRESHOLD = 2
    }
}
