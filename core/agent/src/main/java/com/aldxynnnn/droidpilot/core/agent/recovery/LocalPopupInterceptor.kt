package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.UiNode

/**
 * Hasil pemeriksaan [LocalPopupInterceptor] sebelum LLM dipanggil.
 */
sealed interface PopupInterceptResult {
    /** Tidak ada pop-up / dialog pengganggu yang perlu ditangani secara lokal. */
    data object None : PopupInterceptResult

    /** Pop-up umum/iklan/promosi aman untuk ditutup secara lokal tanpa memanggil LLM. */
    data class DismissLocally(
        val action: AgentAction,
        val matchedLabel: String,
        val targetNodeId: Int,
    ) : PopupInterceptResult

    /**
     * Dialog/pop-up mengandung kata kunci sensitif (Bayar/Transfer/Hapus/OTP/PIN/dll).
     * Wajib pause di Safety Gate agar pengguna mengambil keputusan manual.
     */
    data class RequireSafetyPause(
        val action: AgentAction,
        val reason: String,
        val matchedKeyword: String,
        val targetNodeId: Int?,
        val targetLabel: String?,
    ) : PopupInterceptResult
}

/**
 * Detektor pop-up & dialog lokal ringan (Zero-Token):
 * - Mengenali tombol penutup pop-up umum ("Tutup", "Lewati", "Nanti", "Lain kali", "Skip",
 *   "Close", "Dismiss", "Not now", "Maybe later", "No thanks", dll).
 * - Jika layar/dialog mengandung kata kunci sensitif (Bayar/Transfer/Hapus/OTP/PIN/Checkout),
 *   DILARANG menutup otomatis: wajib pause di Safety Gate.
 */
class LocalPopupInterceptor(
    private val sensitiveKeywords: Set<String> = HIGH_RISK_POPUP_KEYWORDS,
) {

    fun inspect(
        screen: CompressedScreen,
        alreadyDismissedKeys: Set<String> = emptySet(),
    ): PopupInterceptResult {
        if (screen.nodes.isEmpty()) return PopupInterceptResult.None

        val dismissCandidate = findDismissCandidate(screen.nodes) ?: return PopupInterceptResult.None
        val attemptKey = "${screen.screenHash}:${dismissCandidate.node.id}"
        if (attemptKey in alreadyDismissedKeys) {
            return PopupInterceptResult.None
        }

        val inDialogContext = hasDialogContext(screen.nodes)
        // Pastikan tombol dismiss benar-benar berada pada konteks pop-up/dialog/overlay sebelum memeriksa kata kunci sensitif
        // agar layar normal yang padat (mis. Settings/Chrome dengan tombol X) tidak memicu false-positive Safety Pause.
        if (!inDialogContext) {
            if (!dismissCandidate.isStrongDismiss) {
                return PopupInterceptResult.None
            }
            // Abaikan glyph tutup generik ("x", "×") pada layar penuh non-dialog.
            if (normalize(dismissCandidate.matchedLabel) in CLOSE_GLYPHS) {
                return PopupInterceptResult.None
            }
        }

        // Periksa apakah tombol atau konteks dialog pop-up mengandung kata kunci sensitif.
        val sensitiveHit = if (inDialogContext) findSensitiveContext(screen.nodes) else null
        if (sensitiveHit != null) {
            val (matchedKeyword, sensitiveNode) = sensitiveHit
            val targetLabel = sensitiveNode.bestLabel()
            val pauseAction = AgentAction(
                thought = "Safety Gate: Dialog pop-up mengandung kata sensitif '$matchedKeyword' ($targetLabel). Menahan eksekusi untuk konfirmasi pengguna.",
                action = AgentActionType.ASK_CONFIRMATION,
                targetNodeId = sensitiveNode.id,
                text = "Dialog sensitif terdeteksi ('$matchedKeyword' pada '$targetLabel'). Konfirmasi sebelum melanjutkan.",
                requiresConfirmation = true,
            )
            return PopupInterceptResult.RequireSafetyPause(
                action = pauseAction,
                reason = "Dialog mengandung kata kunci sensitif '$matchedKeyword' pada '$targetLabel'. Perlu persetujuan pengguna di Safety Gate.",
                matchedKeyword = matchedKeyword,
                targetNodeId = sensitiveNode.id,
                targetLabel = targetLabel,
            )
        }

        val label = dismissCandidate.matchedLabel
        val clickAction = AgentAction(
            thought = "Fast Local: Menutup pop-up/dialog umum ('$label') secara lokal tanpa memanggil LLM.",
            action = AgentActionType.CLICK,
            targetNodeId = dismissCandidate.node.id,
            requiresConfirmation = false,
        )
        return PopupInterceptResult.DismissLocally(
            action = clickAction,
            matchedLabel = label,
            targetNodeId = dismissCandidate.node.id,
        )
    }

    private fun findDismissCandidate(nodes: List<UiNode>): DismissCandidate? {
        var best: DismissCandidate? = null

        for (node in nodes) {
            if (!isInteractableDismissRole(node)) continue
            val textNorm = normalize(node.text)
            val descNorm = normalize(node.desc)
            val labels = listOfNotNull(textNorm, descNorm)
            if (labels.isEmpty()) continue

            for (label in labels) {
                val scoreAndStrong = scoreDismissLabel(label, node) ?: continue
                val candidate = DismissCandidate(
                    node = node,
                    matchedLabel = node.bestLabel(),
                    score = scoreAndStrong.first,
                    isStrongDismiss = scoreAndStrong.second,
                )
                if (best == null || candidate.score > best.score) {
                    best = candidate
                }
            }
        }
        return best
    }

    private fun scoreDismissLabel(normalizedLabel: String, node: UiNode): Pair<Int, Boolean>? {
        if (normalizedLabel in STRONG_DISMISS_EXACT) {
            return 100 to true
        }
        if (STRONG_DISMISS_PREFIXES.any { prefix -> normalizedLabel.startsWith(prefix) } && normalizedLabel.length <= 24) {
            return 90 to true
        }
        if (normalizedLabel in CLOSE_GLYPHS && (node.clickable || isButtonRole(node.role))) {
            return 85 to true
        }
        if (normalizedLabel in SOFT_DISMISS_EXACT) {
            return 70 to false
        }
        return null
    }

    private fun hasDialogContext(nodes: List<UiNode>): Boolean {
        // Dialog/overlay biasanya memiliki sedikit node atau mengandung kata kunci promo/update/iklan/izin.
        if (nodes.size <= 14) return true
        return nodes.any { node ->
            val combined = listOfNotNull(node.text, node.desc).joinToString(" ").lowercase()
            DIALOG_CONTEXT_HINTS.any { hint -> combined.contains(hint) }
        }
    }

    private fun findSensitiveContext(nodes: List<UiNode>): Pair<String, UiNode>? {
        for (node in nodes) {
            val candidates = listOfNotNull(node.text, node.desc)
                .map { normalize(it).orEmpty() }
                .filter { it.isNotEmpty() }
            if (candidates.isEmpty()) continue

            for (rawKeyword in sensitiveKeywords) {
                val keyword = normalize(rawKeyword).orEmpty()
                if (keyword.isEmpty()) continue
                if (candidates.any { candidate -> matchesSensitiveKeyword(candidate, keyword) }) {
                    return rawKeyword.trim() to node
                }
            }
        }
        return null
    }

    private fun matchesSensitiveKeyword(normalizedCandidate: String, normalizedKeyword: String): Boolean {
        return when (normalizedKeyword) {
            "pin" -> PIN_REGEX.containsMatchIn(normalizedCandidate)
            "otp" -> OTP_REGEX.containsMatchIn(normalizedCandidate)
            "pay" -> PAY_REGEX.containsMatchIn(normalizedCandidate)
            else -> normalizedCandidate.contains(normalizedKeyword, ignoreCase = true)
        }
    }

    private fun isInteractableDismissRole(node: UiNode): Boolean {
        return node.clickable || isButtonRole(node.role)
    }

    private fun isButtonRole(role: String): Boolean {
        val r = role.lowercase()
        return r.contains("button") || r == "imageview" || r == "textview" || r == "view"
    }

    private fun UiNode.bestLabel(): String {
        return text?.takeIf { it.isNotBlank() }
            ?: desc?.takeIf { it.isNotBlank() }
            ?: "node #$id"
    }

    private fun normalize(value: String?): String? {
        val cleaned = value?.trim()?.lowercase()?.replace(WHITESPACE_REGEX, " ").orEmpty()
        return cleaned.ifEmpty { null }
    }

    private data class DismissCandidate(
        val node: UiNode,
        val matchedLabel: String,
        val score: Int,
        val isStrongDismiss: Boolean,
    )

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PIN_REGEX = Regex("\\bpin\\b", RegexOption.IGNORE_CASE)
        private val OTP_REGEX = Regex("\\botp\\b", RegexOption.IGNORE_CASE)
        private val PAY_REGEX = Regex("\\bpay\\b|\\bpayment\\b", RegexOption.IGNORE_CASE)

        val HIGH_RISK_POPUP_KEYWORDS: Set<String> = linkedSetOf(
            "bayar",
            "pay",
            "transfer",
            "checkout",
            "beli sekarang",
            "buat pesanan",
            "place order",
            "hapus",
            "delete",
            "otp",
            "pin",
        ) + DefaultSafetyConfig.DEFAULT_SENSITIVE_KEYWORDS.filterNot {
            // Hindari false positive dari kata "kirim"/"send"/"konfirmasi" di dialog feedback non-finansial
            // kecuali jika sudah terdeteksi oleh SafetyGuard saat CLICK tombol itu.
            it.equals("kirim", ignoreCase = true) ||
                it.equals("send", ignoreCase = true) ||
                it.equals("konfirmasi", ignoreCase = true)
        }

        private val STRONG_DISMISS_EXACT: Set<String> = setOf(
            "tutup",
            "lewati",
            "lewati iklan",
            "tutup iklan",
            "nanti",
            "nanti saja",
            "lain kali",
            "tidak sekarang",
            "tidak, terima kasih",
            "tidak terima kasih",
            "abaikan",
            "skip",
            "skip ad",
            "close",
            "close ad",
            "dismiss",
            "not now",
            "maybe later",
            "no thanks",
            "no, thanks",
            "later",
            "ignore",
            "remind me later",
            "ingatkan nanti",
            "tutup dialog",
            "close dialog",
        )

        private val STRONG_DISMISS_PREFIXES: List<String> = listOf(
            "skip ",
            "close ",
            "dismiss ",
            "tutup ",
            "lewati ",
        )

        private val CLOSE_GLYPHS: Set<String> = setOf(
            "x",
            "×",
            "✕",
            "✖",
            "╳",
        )

        private val SOFT_DISMISS_EXACT: Set<String> = setOf(
            "batal",
            "cancel",
            "mengerti",
            "got it",
            "ok",
            "oke",
        )

        private val DIALOG_CONTEXT_HINTS: List<String> = listOf(
            "iklan",
            "promo",
            "promosi",
            "update",
            "pembaruan",
            "versi baru",
            "rating",
            "beri nilai",
            "notifikasi",
            "notification",
            "cookie",
            "langganan",
            "subscribe",
            "offer",
            "discount",
            "diskon",
            "voucher",
            "permission",
            "izin",
            "sponsored",
            "advertisement",
        )
    }
}
