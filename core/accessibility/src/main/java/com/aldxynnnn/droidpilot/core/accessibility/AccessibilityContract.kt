package com.aldxynnnn.droidpilot.core.accessibility

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

/**
 * Kontrak konstanta dan antarmuka inti aksesibilitas yang akan diimplementasikan penuh di Tahap 2.
 */
object AccessibilityContract {
    const val SERVICE_CLASS_NAME = "com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService"
}

interface ScreenObserver {
    fun captureScreen(): CompressedScreen?
}

interface UiActionExecutor {
    suspend fun execute(action: AgentAction): Result<Unit>
}
