package com.aldxynnnn.droidpilot.core.accessibility.observer

import com.aldxynnnn.droidpilot.core.accessibility.AccessibilityBridge
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

/**
 * Fasad modul `observer`: membungkus ekstraksi UI tree Accessibility + serializer JSON ringkas.
 */
class UiTreeObserver(
    private val delegate: ScreenObserver = AccessibilityBridge,
) : ScreenObserver {

    override fun captureScreen(): CompressedScreen? = delegate.captureScreen()

    override fun captureScreenReadOnly(): CompressedScreen? = delegate.captureScreenReadOnly()

    fun captureCompactJson(): Pair<CompressedScreen, String>? {
        val screen = captureScreen() ?: return null
        return screen to CompactScreenSerializer.toCompactJson(screen)
    }

    fun capturePrettySnapshotJson(): Pair<CompressedScreen, String>? {
        val screen = captureScreenReadOnly() ?: return null
        return screen to CompactScreenSerializer.toPrettySnapshotJson(screen)
    }

    fun currentActivePackageName(): String? {
        return AgentAccessibilityService.getInstance()?.captureScreenReadOnly()?.packageName
            ?: AgentAccessibilityService.latestPackageName.value
    }
}
