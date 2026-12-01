package com.aldxynnnn.droidpilot.core.safety

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.SafetyVerdict

/**
 * Kontrak evaluasi keamanan deterministik sebelum aksi dijalankan (diimplementasikan penuh di Tahap 3).
 */
interface SafetyEvaluator {
    fun evaluateScreen(
        screen: CompressedScreen,
        blockedPackages: Set<String>,
        currentStep: Int,
        maxSteps: Int,
        recentScreenHashes: List<String>,
    ): SafetyVerdict

    fun evaluateAction(
        action: AgentAction,
        screen: CompressedScreen,
    ): SafetyVerdict
}
