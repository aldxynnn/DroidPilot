package com.aldxynnnn.droidpilot.core.safety

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem

/**
 * Firewall deterministik tiga lapis yang mengevaluasi layar dan aksi sebelum eksekusi:
 * 1. App Blocklist check (paket default sensitif + daftar kustom dari SettingsRepository)
 * 2. Sensitive Keyword Gate untuk aksi CLICK (memeriksa text & desc node)
 * 3. Step budget guard & Stuck Detector (screenHash identik berturut-turut)
 */
class SafetyGuard(
    private val defaultBlockedPackages: Set<String> = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES,
    private val sensitiveKeywords: Set<String> = DefaultSafetyConfig.DEFAULT_SENSITIVE_KEYWORDS,
    private val maxIdenticalScreens: Int = DEFAULT_MAX_IDENTICAL_SCREENS,
) : SafetyEvaluator {

    override fun evaluateScreen(
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        currentStep: Int,
        maxSteps: Int,
        recentScreenHashes: List<String>,
    ): SafetyVerdict {
        val effectiveBlocklist = buildEffectiveBlocklist(blockedPackages)
        val normalizedScreenPackage = screen.packageName.trim().lowercase()

        if (normalizedScreenPackage.isNotEmpty() && normalizedScreenPackage in effectiveBlocklist) {
            return SafetyVerdict.Block(
                reason = "Aplikasi '${screen.packageName}' berada di App Blocklist keamanan.",
                blockedPackage = screen.packageName,
            )
        }

        if (maxSteps <= 0 || currentStep > maxSteps) {
            return SafetyVerdict.Block(
                reason = "Batas maksimal langkah ($maxSteps) telah tercapai.",
            )
        }

        val currentHash = screen.screenHash.trim()
        if (
            currentHash.isNotEmpty() &&
            maxIdenticalScreens >= 2 &&
            recentScreenHashes.size >= maxIdenticalScreens - 1 &&
            recentScreenHashes.takeLast(maxIdenticalScreens - 1).all { it.trim() == currentHash }
        ) {
            return SafetyVerdict.Block(
                reason = "Layar tidak berubah selama $maxIdenticalScreens langkah berturut-turut (screenHash: $currentHash).",
            )
        }

        return SafetyVerdict.Allow
    }

    fun isPackageBlocked(
        packageName: String?,
        blockedPackages: Set<String> = emptySet(),
    ): Boolean {
        val normalized = packageName?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return false
        return normalized in buildEffectiveBlocklist(blockedPackages)
    }

    override fun evaluateAction(
        action: AgentAction,
        screen: CompressedScreen,
    ): SafetyVerdict = evaluateAction(
        action = action,
        screen = screen,
        blockedPackages = emptySet(),
    )

    fun evaluateAction(
        action: AgentAction,
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        visionMarks: List<SetOfMarkItem> = emptyList(),
        resolvedPackageName: String? = null,
    ): SafetyVerdict {
        if (action.action == AgentActionType.OPEN_APP) {
            val effectiveBlocklist = buildEffectiveBlocklist(blockedPackages)
            val requestedTarget = action.text?.trim().orEmpty()
            val normalizedRequested = requestedTarget.lowercase()
            if (normalizedRequested.isNotEmpty() && normalizedRequested in effectiveBlocklist) {
                return SafetyVerdict.Block(
                    reason = "Target aplikasi '${action.text}' berada di App Blocklist keamanan.",
                    blockedPackage = requestedTarget,
                )
            }
            val resolvedTarget = resolvedPackageName?.trim().orEmpty()
            val normalizedResolved = resolvedTarget.lowercase()
            if (normalizedResolved.isNotEmpty() && normalizedResolved in effectiveBlocklist) {
                return SafetyVerdict.Block(
                    reason = "Target aplikasi '${action.text ?: resolvedTarget}' ($resolvedTarget) berada di App Blocklist keamanan.",
                    blockedPackage = resolvedTarget,
                )
            }
        }

        if (action.action == AgentActionType.ASK_CONFIRMATION || action.requiresConfirmation) {
            val reason = action.text?.trim()?.takeIf { it.isNotEmpty() }
                ?: action.thought.trim().ifEmpty { "Aksi memerlukan konfirmasi pengguna." }
            return SafetyVerdict.RequireConfirmation(reason = reason)
        }

        if (action.action == AgentActionType.CLICK) {
            val targetNode = if (!action.isSyntheticMark) {
                action.targetNodeId?.let { targetId ->
                    screen.nodes.firstOrNull { it.id == targetId }
                }
            } else {
                null
            }

            if (targetNode != null) {
                val matchedKeyword = findSensitiveKeyword(
                    targetNode.text,
                    targetNode.desc,
                )
                if (matchedKeyword != null) {
                    val label = targetNode.text?.takeIf { it.isNotBlank() }
                        ?: targetNode.desc?.takeIf { it.isNotBlank() }
                        ?: "node #${targetNode.id}"
                    return SafetyVerdict.RequireConfirmation(
                        reason = "Tombol '$label' mengandung kata sensitif '$matchedKeyword'. Konfirmasi pengguna diperlukan sebelum klik.",
                        matchedKeyword = matchedKeyword,
                    )
                }
            }

            val matchedVisionMark = resolveVisionMark(action, visionMarks)
            val visionLabel = action.targetMarkLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: matchedVisionMark?.label?.trim()?.takeIf { it.isNotEmpty() }

            if (visionLabel != null) {
                val matchedKeyword = findSensitiveKeyword(visionLabel)
                if (matchedKeyword != null) {
                    return SafetyVerdict.RequireConfirmation(
                        reason = "Target visual '$visionLabel' mengandung kata sensitif '$matchedKeyword'. Konfirmasi pengguna diperlukan sebelum klik.",
                        matchedKeyword = matchedKeyword,
                    )
                }
            }

            val contextKeyword = findSensitiveKeyword(action.text, action.thought)
            if (contextKeyword != null) {
                val label = visionLabel
                    ?: targetNode?.text?.takeIf { it.isNotBlank() }
                    ?: targetNode?.desc?.takeIf { it.isNotBlank() }
                    ?: action.targetMarkId?.let { "marker [$it]" }
                    ?: action.targetNodeId?.let { "node #$it" }
                    ?: "target visual"
                return SafetyVerdict.RequireConfirmation(
                    reason = "Konteks klik pada '$label' mengandung kata sensitif '$contextKeyword'. Konfirmasi pengguna diperlukan sebelum klik.",
                    matchedKeyword = contextKeyword,
                )
            }
        }

        return SafetyVerdict.Allow
    }

    private fun resolveVisionMark(
        action: AgentAction,
        visionMarks: List<SetOfMarkItem>,
    ): SetOfMarkItem? {
        if (visionMarks.isEmpty()) return null
        action.targetMarkId?.let { markId ->
            visionMarks.firstOrNull { it.markId == markId }?.let { return it }
        }
        action.targetNodeId?.let { nodeId ->
            visionMarks.firstOrNull { it.sourceNodeId == nodeId }?.let { return it }
            if (action.isSyntheticMark) {
                visionMarks.firstOrNull { it.markId == nodeId }?.let { return it }
            }
        }
        val tapX = action.tapX
        val tapY = action.tapY
        if (tapX != null && tapY != null && tapX >= 0 && tapY >= 0) {
            visionMarks.firstOrNull { mark ->
                mark.hasValidBounds &&
                    tapX in mark.bounds[0]..mark.bounds[2] &&
                    tapY in mark.bounds[1]..mark.bounds[3]
            }?.let { return it }
        }
        return null
    }

    private fun buildEffectiveBlocklist(customBlockedPackages: Set<String>): Set<String> {
        return buildSet {
            defaultBlockedPackages.forEach { pkg ->
                val normalized = pkg.trim().lowercase()
                if (normalized.isNotEmpty()) add(normalized)
            }
            customBlockedPackages.forEach { pkg ->
                val normalized = pkg.trim().lowercase()
                if (normalized.isNotEmpty()) add(normalized)
            }
        }
    }

    private fun findSensitiveKeyword(vararg rawValues: String?): String? {
        val candidates = rawValues.asSequence()
            .filterNotNull()
            .map { normalizeWhitespace(it) }
            .filter { it.isNotEmpty() }
            .toList()

        if (candidates.isEmpty()) return null

        for (rawKeyword in sensitiveKeywords) {
            val keyword = normalizeWhitespace(rawKeyword)
            if (keyword.isEmpty()) continue
            if (candidates.any { candidate -> matchesKeyword(candidate, keyword) }) {
                return rawKeyword.trim()
            }
        }
        return null
    }

    private fun matchesKeyword(normalizedCandidate: String, normalizedKeyword: String): Boolean {
        return when (normalizedKeyword) {
            "pin" -> PIN_REGEX.containsMatchIn(normalizedCandidate)
            "otp" -> OTP_REGEX.containsMatchIn(normalizedCandidate)
            "pay" -> PAY_REGEX.containsMatchIn(normalizedCandidate)
            "send" -> SEND_REGEX.containsMatchIn(normalizedCandidate)
            else -> normalizedCandidate.contains(normalizedKeyword, ignoreCase = true)
        }
    }

    private fun normalizeWhitespace(value: String): String {
        return value.trim().lowercase().replace(WHITESPACE_REGEX, " ")
    }

    companion object {
        const val DEFAULT_MAX_IDENTICAL_SCREENS = 3

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PIN_REGEX = Regex("\\bpin\\b", RegexOption.IGNORE_CASE)
        private val OTP_REGEX = Regex("\\botp\\b", RegexOption.IGNORE_CASE)
        private val PAY_REGEX = Regex("\\bpay", RegexOption.IGNORE_CASE)
        private val SEND_REGEX = Regex("\\bsend(?:ing)?\\b", RegexOption.IGNORE_CASE)
    }
}
