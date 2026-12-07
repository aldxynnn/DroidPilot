package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.accessibility.observer.CompactScreenSerializer
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

/**
 * Fingerprint ringan dari struktur UI tree untuk memverifikasi apakah aksi mengubah layar.
 */
data class ScreenFingerprint(
    val packageName: String,
    val hash: String,
    val nodeCount: Int,
    val nodeSignatures: Set<String>,
)

/**
 * Hasil perbandingan UI tree sebelum dan sesudah eksekusi aksi.
 */
data class ScreenDiffResult(
    val changed: Boolean,
    val packageChanged: Boolean,
    val hashChanged: Boolean,
    val addedNodesCount: Int,
    val removedNodesCount: Int,
    val beforeHash: String,
    val afterHash: String,
)

/**
 * Rencana Selective Failure Recovery ketika layar tidak berubah setelah aksi.
 */
sealed interface RecoveryPlan {
    /** Aksi berhasil mengubah layar sesuai harapan. */
    data class VerifiedChanged(val diff: ScreenDiffResult) : RecoveryPlan

    /** Ditemukan pop-up baru yang menghalangi; tutup secara lokal tanpa LLM. */
    data class DismissBlockingPopup(
        val action: AgentAction,
        val matchedLabel: String,
        val targetNodeId: Int,
    ) : RecoveryPlan

    /** Pop-up yang menghalangi mengandung kata kunci sensitif; wajib pause di Safety Gate. */
    data class PauseForSensitivePopup(
        val pause: PopupInterceptResult.RequireSafetyPause,
    ) : RecoveryPlan

    /** Layar memiliki container scrollable dan klik belum merespons; coba scroll selektif lokal. */
    data class TrySelectiveScroll(
        val action: AgentAction,
        val reason: String,
    ) : RecoveryPlan

    /**
     * Kirim konteks kegagalan spesifik ke LLM untuk re-plan — hindari crash atau mengulang aksi identik.
     */
    data class ReplanWithFailureContext(
        val failureContext: String,
        val diff: ScreenDiffResult,
    ) : RecoveryPlan
}

/**
 * Mesin verifikasi aksi & Selective Failure Recovery:
 * 1. Menghitung fingerprint/hash ringan UI tree sebelum dan sesudah aksi.
 * 2. Jika layar belum berubah, memberi sinyal menunggu singkat (loading tolerance) lalu re-check.
 * 3. Jika tetap tidak berubah, jalankan pemulihan selektif:
 *    - cek pop-up baru (`LocalPopupInterceptor`),
 *    - atau scroll lokal jika layar scrollable dan belum dicoba,
 *    - atau susun konteks kegagalan spesifik agar LLM melakukan re-plan tanpa mengulang aksi identik.
 */
class ActionVerificationEngine(
    private val popupInterceptor: LocalPopupInterceptor = LocalPopupInterceptor(),
) {

    fun computeFingerprint(screen: CompressedScreen): ScreenFingerprint {
        val hash = CompactScreenSerializer.fingerprint(screen)
        val signatures = screen.nodes.mapTo(LinkedHashSet(screen.nodes.size)) { node ->
            "${node.role}|${node.text.orEmpty()}|${node.desc.orEmpty()}|${node.bounds.joinToString(",")}"
        }
        return ScreenFingerprint(
            packageName = screen.packageName.trim(),
            hash = hash,
            nodeCount = screen.nodes.size,
            nodeSignatures = signatures,
        )
    }

    fun diff(before: CompressedScreen, after: CompressedScreen): ScreenDiffResult {
        val fpBefore = computeFingerprint(before)
        val fpAfter = computeFingerprint(after)
        val packageChanged = !fpBefore.packageName.equals(fpAfter.packageName, ignoreCase = true)
        val hashChanged = fpBefore.hash != fpAfter.hash
        val added = (fpAfter.nodeSignatures - fpBefore.nodeSignatures).size
        val removed = (fpBefore.nodeSignatures - fpAfter.nodeSignatures).size
        val changed = packageChanged || hashChanged || added > 0 || removed > 0
        return ScreenDiffResult(
            changed = changed,
            packageChanged = packageChanged,
            hashChanged = hashChanged,
            addedNodesCount = added,
            removedNodesCount = removed,
            beforeHash = fpBefore.hash,
            afterHash = fpAfter.hash,
        )
    }

    /**
     * Mengevaluasi hasil aksi secara deterministik.
     */
    fun evaluatePostAction(
        action: AgentAction,
        beforeScreen: CompressedScreen,
        afterScreen: CompressedScreen,
        dismissedPopupKeys: Set<String> = emptySet(),
        scrollRecoveredHashes: Set<String> = emptySet(),
        allowLocalScrollRecovery: Boolean = true,
    ): RecoveryPlan {
        // Aksi non-mutatif tidak memerlukan perubahan UI tree.
        if (!requiresScreenMutation(action.action)) {
            return RecoveryPlan.VerifiedChanged(diff(beforeScreen, afterScreen))
        }

        val diffResult = diff(beforeScreen, afterScreen)
        if (diffResult.changed) {
            return RecoveryPlan.VerifiedChanged(diffResult)
        }

        // 1. Cek apakah ada pop-up/dialog yang menghalangi interaksi.
        when (val popupResult = popupInterceptor.inspect(afterScreen, dismissedPopupKeys)) {
            is PopupInterceptResult.DismissLocally -> {
                return RecoveryPlan.DismissBlockingPopup(
                    action = popupResult.action,
                    matchedLabel = popupResult.matchedLabel,
                    targetNodeId = popupResult.targetNodeId,
                )
            }
            is PopupInterceptResult.RequireSafetyPause -> {
                return RecoveryPlan.PauseForSensitivePopup(popupResult)
            }
            PopupInterceptResult.None -> Unit
        }

        // 2. Jika aksi CLICK tidak merespons dan layar memiliki container scrollable yang belum dicoba recovery-nya.
        val currentHash = diffResult.afterHash
        val scrollableNode = afterScreen.nodes.firstOrNull { it.scrollable }
        if (
            allowLocalScrollRecovery &&
            action.action == AgentActionType.CLICK &&
            scrollableNode != null &&
            currentHash !in scrollRecoveredHashes
        ) {
            val scrollAction = AgentAction(
                thought = "Recovering: CLICK #${action.targetNodeId} tidak mengubah layar ($currentHash). Mencoba SCROLL_DOWN selektif untuk mengungkap elemen.",
                action = AgentActionType.SCROLL_DOWN,
                targetNodeId = scrollableNode.id,
            )
            return RecoveryPlan.TrySelectiveScroll(
                action = scrollAction,
                reason = "Layar tetap sama setelah CLICK; mencoba scroll selektif pada container #${scrollableNode.id}.",
            )
        }

        // 3. Fallback cerdas: kirim konteks kegagalan spesifik ke LLM untuk re-plan.
        val targetNode = action.targetNodeId?.let { id -> beforeScreen.nodes.firstOrNull { it.id == id } }
        val targetDesc = targetNode?.let { node ->
            val label = node.text?.takeIf { it.isNotBlank() } ?: node.desc?.takeIf { it.isNotBlank() } ?: node.role
            "node #${node.id} ('$label', clickable=${node.clickable})"
        } ?: action.targetNodeId?.let { "node #$it" } ?: action.text.orEmpty()

        val failureContext = buildString {
            append("PREVIOUS ACTION HAD NO EFFECT: ")
            append(action.action.name)
            if (targetDesc.isNotBlank()) {
                append(" on ").append(targetDesc)
            }
            append(" left the screen unchanged (package=${afterScreen.packageName}, screenHash=$currentHash). ")
            append("Do NOT repeat the exact same action. Choose a different clickable element, try SCROLL_DOWN/SCROLL_UP, navigate BACK, or return FAIL if impossible.")
        }

        return RecoveryPlan.ReplanWithFailureContext(
            failureContext = failureContext,
            diff = diffResult,
        )
    }

    fun requiresScreenMutation(actionType: AgentActionType): Boolean {
        return when (actionType) {
            AgentActionType.OPEN_APP,
            AgentActionType.CLICK,
            AgentActionType.TYPE,
            AgentActionType.SCROLL_DOWN,
            AgentActionType.SCROLL_UP,
            AgentActionType.BACK,
            AgentActionType.HOME,
            -> true

            AgentActionType.WAIT,
            AgentActionType.ASK_CONFIRMATION,
            AgentActionType.DONE,
            AgentActionType.FAIL,
            -> false
        }
    }

    companion object {
        const val DEFAULT_LOADING_TOLERANCE_MS = 650L
    }
}
