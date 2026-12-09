package com.aldxynnnn.droidpilot.core.accessibility

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

/**
 * Kontrak konstanta dan antarmuka inti aksesibilitas DroidPilot.
 */
object AccessibilityContract {
    const val SERVICE_CLASS_NAME = "com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService"
}

interface ScreenObserver {
    fun captureScreen(): CompressedScreen?

    /**
     * Membaca snapshot layar secara read-only tanpa menimpa snapshot target eksekusi aktif
     * milik [UiActionExecutor]. Digunakan oleh monitor pasif seperti Screen Guardian & Inspector.
     */
    fun captureScreenReadOnly(): CompressedScreen? = captureScreen()
}

interface UiActionExecutor {
    suspend fun execute(action: AgentAction): Result<Unit>
}

/**
 * Jembatan aman ke instance [AgentAccessibilityService] aktif untuk digunakan oleh DI dan modul lain.
 */
object AccessibilityBridge : ScreenObserver, UiActionExecutor {
    override fun captureScreen(): CompressedScreen? {
        return AgentAccessibilityService.getInstance()?.captureScreen()
    }

    override fun captureScreenReadOnly(): CompressedScreen? {
        return AgentAccessibilityService.getInstance()?.captureScreenReadOnly()
    }

    override suspend fun execute(action: AgentAction): Result<Unit> {
        val service = AgentAccessibilityService.getInstance()
            ?: return Result.failure(
                IllegalStateException("AgentAccessibilityService belum aktif. Aktifkan di Android Settings."),
            )
        return service.execute(action)
    }
}
