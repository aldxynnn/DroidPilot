package com.aldxynnnn.droidpilot.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * Layanan aksesibilitas utama DroidPilot yang mengamati struktur UI layar aktif
 * dan mengeksekusi [AgentAction] secara lokal tanpa menyimpan referensi node hidup.
 */
class AgentAccessibilityService : AccessibilityService(), ScreenObserver, UiActionExecutor {

    private val latestSnapshot = AtomicReference<CompressionResult?>(null)
    private val actionExecutor by lazy {
        ActionExecutor(
            service = this,
            targetLookup = { nodeId -> latestSnapshot.get()?.targets?.get(nodeId) },
            isPackageBlocked = { packageName ->
                val customChecker = packageBlockCheckerRef.get()
                ActionExecutor.isDefaultBlockedPackage(packageName) ||
                    (customChecker?.invoke(packageName) == true)
            },
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()?.trim()
        if (!pkg.isNullOrEmpty()) {
            _latestPackageName.value = pkg
        }
        if (event != null) {
            val metrics = resources.displayMetrics
            val recorderListener = eventListenerRef.get()
            if (recorderListener != null) {
                runCatching {
                    recorderListener.onEvent(event, metrics.widthPixels, metrics.heightPixels)
                }
            }
            val guardianListener = guardianEventListenerRef.get()
            if (guardianListener != null) {
                runCatching {
                    guardianListener.onEvent(event, metrics.widthPixels, metrics.heightPixels)
                }
            }
        }
    }

    override fun onInterrupt() {
        // Tidak ada state blocking yang perlu dibersihkan saat interupsi singkat.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearSessionState()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearSessionState()
        super.onDestroy()
    }

    override fun captureScreen(): CompressedScreen? {
        return captureScreenInternal(updateActionSnapshot = true)
    }

    override fun captureScreenReadOnly(): CompressedScreen? {
        return captureScreenInternal(updateActionSnapshot = false)
    }

    private fun captureScreenInternal(updateActionSnapshot: Boolean): CompressedScreen? {
        val root = findActiveRootNode() ?: return null
        return try {
            val metrics = resources.displayMetrics
            val packageName = root.packageName?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: _latestPackageName.value
                ?: "unknown"

            val result = UiTreeCompressor.compress(
                root = root,
                packageName = packageName,
                screenWidth = metrics.widthPixels,
                screenHeight = metrics.heightPixels,
            )
            if (updateActionSnapshot) {
                latestSnapshot.set(result)
            }
            _latestPackageName.value = result.screen.packageName
            result.screen
        } finally {
            UiTreeCompressor.recycleSafely(root)
        }
    }

    override suspend fun execute(action: AgentAction): Result<Unit> {
        return actionExecutor.execute(action)
    }

    private fun findActiveRootNode(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { return it }

        val interactiveWindows = windows ?: return null
        val activeAppWindow = interactiveWindows.firstOrNull { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION && window.isActive
        } ?: interactiveWindows.firstOrNull { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION
        }
        return activeAppWindow?.root
    }

    private fun clearSessionState() {
        latestSnapshot.set(null)
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    fun interface AccessibilityEventListener {
        fun onEvent(event: AccessibilityEvent, screenWidth: Int, screenHeight: Int)
    }

    companion object {
        @Volatile
        private var instance: AgentAccessibilityService? = null

        private val eventListenerRef = AtomicReference<AccessibilityEventListener?>(null)
        private val guardianEventListenerRef = AtomicReference<AccessibilityEventListener?>(null)
        private val packageBlockCheckerRef = AtomicReference<((String) -> Boolean)?>(null)

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _latestPackageName = MutableStateFlow<String?>(null)
        val latestPackageName: StateFlow<String?> = _latestPackageName.asStateFlow()

        fun getInstance(): AgentAccessibilityService? = instance

        fun setEventListener(listener: AccessibilityEventListener?) {
            eventListenerRef.set(listener)
        }

        fun setGuardianEventListener(listener: AccessibilityEventListener?) {
            guardianEventListenerRef.set(listener)
        }

        fun setPackageBlockChecker(checker: ((String) -> Boolean)?) {
            packageBlockCheckerRef.set(checker)
        }
    }
}
