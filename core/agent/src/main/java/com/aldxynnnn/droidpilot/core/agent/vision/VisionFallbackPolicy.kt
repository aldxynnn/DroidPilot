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
     * - Jika penanda berupa grid sintetis (`sourceNodeId == null`), kosongkan `targetNodeId` agar tidak
     *   berbenturan dengan ID node Accessibility yang asli, tandai `isSyntheticMark = true`, dan isi
     *   koordinat `tapX`/`tapY` tepat di pusat penanda beserta metadata `targetMarkId`/`targetMarkLabel`.
     */
    fun resolveActionFromMarks(
        action: AgentAction,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
    ): AgentAction {
        if (action.action != AgentActionType.CLICK && action.action != AgentActionType.TYPE) {
            return action
        }

        val chosenId = action.targetMarkId ?: action.targetNodeId
        if (chosenId != null) {
            val markByMarkId = visionPayload.marks.firstOrNull { it.markId == chosenId }
            if (markByMarkId != null && markByMarkId.hasValidBounds) {
                val realNodeId = if (markByMarkId.isSyntheticGrid) {
                    null
                } else {
                    markByMarkId.sourceNodeId?.takeIf { id ->
                        screen.nodes.any { it.id == id }
                    }
                }
                return if (realNodeId != null) {
                    action.copy(
                        targetNodeId = realNodeId,
                        tapX = action.tapX?.takeIf { it >= 0 } ?: markByMarkId.centerX,
                        tapY = action.tapY?.takeIf { it >= 0 } ?: markByMarkId.centerY,
                        targetMarkId = markByMarkId.markId,
                        targetMarkLabel = markByMarkId.label,
                        isSyntheticMark = false,
                    )
                } else {
                    action.copy(
                        targetNodeId = null,
                        tapX = markByMarkId.centerX,
                        tapY = markByMarkId.centerY,
                        targetMarkId = markByMarkId.markId,
                        targetMarkLabel = markByMarkId.label,
                        isSyntheticMark = true,
                    )
                }
            }

            // Fallback: model langsung mengembalikan sourceNodeId dari UI tree
            val nodeMatch = screen.nodes.firstOrNull { it.id == chosenId }
            if (nodeMatch != null && nodeMatch.bounds.size == 4) {
                val associatedMark = visionPayload.marks.firstOrNull { it.sourceNodeId == chosenId }
                return action.copy(
                    targetNodeId = nodeMatch.id,
                    tapX = action.tapX?.takeIf { it >= 0 } ?: ((nodeMatch.bounds[0] + nodeMatch.bounds[2]) / 2),
                    tapY = action.tapY?.takeIf { it >= 0 } ?: ((nodeMatch.bounds[1] + nodeMatch.bounds[3]) / 2),
                    targetMarkId = associatedMark?.markId,
                    targetMarkLabel = associatedMark?.label,
                    isSyntheticMark = false,
                )
            }
        }

        // Fallback jika VLM hanya mengembalikan koordinat tapX/tapY tanpa targetNodeId
        val tapX = action.tapX
        val tapY = action.tapY
        if (tapX != null && tapY != null && tapX >= 0 && tapY >= 0) {
            val markAtPoint = visionPayload.marks.firstOrNull { mark ->
                mark.hasValidBounds &&
                    tapX in mark.bounds[0]..mark.bounds[2] &&
                    tapY in mark.bounds[1]..mark.bounds[3]
            }
            if (markAtPoint != null) {
                val realNodeId = if (markAtPoint.isSyntheticGrid) {
                    null
                } else {
                    markAtPoint.sourceNodeId?.takeIf { id -> screen.nodes.any { it.id == id } }
                }
                return action.copy(
                    targetNodeId = realNodeId,
                    targetMarkId = markAtPoint.markId,
                    targetMarkLabel = markAtPoint.label,
                    isSyntheticMark = realNodeId == null,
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
