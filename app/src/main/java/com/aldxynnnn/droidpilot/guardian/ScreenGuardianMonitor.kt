package com.aldxynnnn.droidpilot.guardian

import android.content.Context
import android.view.accessibility.AccessibilityEvent
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.guardian.GuardianSanitizer
import com.aldxynnnn.droidpilot.core.agent.guardian.ScreenGuardianEngine
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Status reaktif **Zero-Token Screen Guardian** untuk ditampilkan di CommandHub & Settings.
 */
data class ScreenGuardianStatus(
    val isEnabled: Boolean = false,
    val alertsDetectedCount: Int = 0,
    val safeReturnsCount: Int = 0,
    val activeAlert: GuardianAlert? = null,
)

/**
 * Monitor pasif **Zero-Token Real-Time Screen Guardian** yang terhubung ke [AgentAccessibilityService].
 *
 * - Berjalan **100% lokal (0 token AI, 0 request jaringan)**.
 * - Tidak pernah mencatat OTP, PIN, CVV, atau teks layar mentah ke log maupun WebSocket.
 * - Menampilkan kartu peringatan tegas pada [FloatingHudManager] lengkap dengan tombol
 *   **Kembali Aman** (Home/Back) dan **Abaikan Sekali**.
 */
class ScreenGuardianMonitor(
    context: Context,
    private val screenObserver: ScreenObserver,
    private val actionExecutor: UiActionExecutor,
    private val engine: ScreenGuardianEngine = ScreenGuardianEngine(hostPackageName = context.packageName),
    private val scope: CoroutineScope,
    private val onSpeakSafetyNotice: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val enabledFlag = AtomicBoolean(false)
    private val lastInspectionMs = AtomicLong(0L)
    private val lastObservedPackage = AtomicReference<String?>(null)
    private val previousNonInstallerPackage = AtomicReference<String?>(null)

    private val _status = MutableStateFlow(ScreenGuardianStatus())
    val status: StateFlow<ScreenGuardianStatus> = _status.asStateFlow()

    private val _telemetryEvents = MutableSharedFlow<MissionControlEvent>(extraBufferCapacity = 32)
    val telemetryEvents: SharedFlow<MissionControlEvent> = _telemetryEvents.asSharedFlow()

    private val standaloneHud: FloatingHudManager by lazy {
        FloatingHudManager(
            context = appContext,
            onPauseResume = {},
            onStop = { dismissActiveAlertOnce() },
            onConfirm = {},
            onDeny = {},
            onGuardianSafeReturn = { triggerSafeReturn() },
            onGuardianDismissOnce = { dismissActiveAlertOnce() },
        )
    }

    fun setEnabled(enabled: Boolean) {
        enabledFlag.set(enabled)
        _status.update { it.copy(isEnabled = enabled) }
        if (enabled) {
            AgentAccessibilityService.setGuardianEventListener { event, _, _ ->
                onAccessibilityEvent(event)
            }
        } else {
            AgentAccessibilityService.setGuardianEventListener(null)
            clearActiveAlert()
        }
    }

    /**
     * Memicu simulasi peringatan Guardian secara lokal (khusus `BuildConfig.DEBUG`)
     * agar pengembang dapat menguji kartu HUD Guardian pada Android Emulator.
     */
    fun triggerDebugSampleAlert() {
        val now = System.currentTimeMillis()
        val sampleAlert = GuardianAlert(
            id = "grd-debug-$now",
            threatType = com.aldxynnnn.droidpilot.core.model.GuardianThreatType.APK_SIDELOAD,
            severity = com.aldxynnnn.droidpilot.core.model.GuardianSeverity.CRITICAL,
            packageName = "com.google.android.packageinstaller",
            sourcePackage = "com.whatsapp",
            title = "Peringatan Sideload APK Berisiko",
            description = "Simulasi Guardian (0-Token): Terdeteksi instalasi berkas APK dari chat (com.whatsapp). " +
                "Analisis dilakukan 100% lokal tanpa mengirim data layar.",
            safeActionHint = "Ketuk Kembali Aman untuk membatalkan instalasi dan kembali ke beranda.",
            detectedAt = now,
            screenHash = "debug-guardian-apk-$now",
        )
        presentAlert(sampleAlert)
    }

    fun triggerSafeReturn() {
        val current = _status.value.activeAlert
        clearActiveAlert()
        _status.update { it.copy(safeReturnsCount = it.safeReturnsCount + 1) }

        if (current != null) {
            emitGuardianTelemetry(current, resolvedAction = "SAFE_RETURN")
        }

        scope.launch {
            val homeResult = runCatching {
                actionExecutor.execute(
                    AgentAction(
                        thought = "Screen Guardian: kembali aman ke layar beranda.",
                        action = AgentActionType.HOME,
                    ),
                )
            }.getOrElse { Result.failure(it) }
            if (homeResult.isFailure) {
                runCatching {
                    actionExecutor.execute(
                        AgentAction(
                            thought = "Screen Guardian: fallback kembali satu layar.",
                            action = AgentActionType.BACK,
                        ),
                    )
                }
            }
        }
        onSpeakSafetyNotice("Kembali ke layar aman.")
    }

    fun dismissActiveAlertOnce() {
        val current = _status.value.activeAlert
        if (current != null) {
            engine.dismissOnce(current)
            emitGuardianTelemetry(current, resolvedAction = "DISMISSED_ONCE")
        }
        clearActiveAlert()
    }

    private fun clearActiveAlert() {
        _status.update { it.copy(activeAlert = null) }
        standaloneHud.renderGuardianAlert(null)
    }

    private fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!enabledFlag.get()) return
        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }

        val eventPkg = event.packageName?.toString()?.trim()?.lowercase()
        if (!eventPkg.isNullOrEmpty() && eventPkg != lastObservedPackage.get()) {
            val prev = lastObservedPackage.getAndSet(eventPkg)
            if (!prev.isNullOrEmpty() && !prev.contains("packageinstaller") && prev != appContext.packageName.lowercase()) {
                previousNonInstallerPackage.set(prev)
            }
        }

        val now = System.currentTimeMillis()
        val prevInspect = lastInspectionMs.get()
        if (now - prevInspect < INSPECT_THROTTLE_MS) return
        if (!lastInspectionMs.compareAndSet(prevInspect, now)) return

        scope.launch {
            val screen = runCatching { screenObserver.captureScreen() }.getOrNull() ?: return@launch
            val alert = runCatching {
                engine.inspectScreen(
                    screen = screen,
                    previousPackageName = previousNonInstallerPackage.get(),
                    nowMs = now,
                )
            }.getOrNull()
            if (alert != null) {
                val existing = _status.value.activeAlert
                if (existing?.screenHash != alert.screenHash || existing.threatType != alert.threatType) {
                    presentAlert(alert)
                }
            } else if (_status.value.activeAlert != null &&
                _status.value.activeAlert?.screenHash != screen.screenHash
            ) {
                clearActiveAlert()
            }
        }
    }

    private fun presentAlert(alert: GuardianAlert) {
        _status.update {
            it.copy(
                activeAlert = alert,
                alertsDetectedCount = it.alertsDetectedCount + 1,
            )
        }
        standaloneHud.renderGuardianAlert(alert)
        emitGuardianTelemetry(alert, resolvedAction = null)
    }

    private fun emitGuardianTelemetry(
        alert: GuardianAlert,
        resolvedAction: String?,
    ) {
        val safePayload = GuardianSanitizer.toSafeTelemetryPayload(
            alert = alert,
            resolvedAction = resolvedAction,
        )
        _telemetryEvents.tryEmit(
            MissionControlEvent(
                type = MissionControlEventType.GUARDIAN_ALERT,
                timestamp = System.currentTimeMillis(),
                status = if (resolvedAction == null) "GUARDIAN_ALERT" else "GUARDIAN_RESOLVED",
                phase = "SCREEN_GUARDIAN",
                activeNode = BrainGraphNode.SCREEN_GUARDIAN,
                targetLabel = safePayload.packageName,
                thought = safePayload.reason,
                actionSummary = if (resolvedAction == null) {
                    "Guardian 0-Token • ${safePayload.title}"
                } else {
                    "Guardian • $resolvedAction"
                },
                stepSource = StepTelemetrySource.GUARDIAN_LOCAL,
                succeeded = true,
                guardianAlert = safePayload,
            ),
        )
    }

    companion object {
        private const val INSPECT_THROTTLE_MS = 450L
    }
}
