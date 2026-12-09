package com.aldxynnnn.droidpilot.guardian

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.GuardianThreatType
import com.aldxynnnn.droidpilot.core.model.UiNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ScreenGuardianMonitorTest {

    @Test
    fun `guardian uses captureScreenReadOnly and centralized HUD callback without overwriting active agent snapshot`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val mutatingCaptureCalls = AtomicInteger(0)
        val readOnlyCaptureCalls = AtomicInteger(0)
        val renderedAlerts = CopyOnWriteArrayList<GuardianAlert?>()
        val executedActions = CopyOnWriteArrayList<AgentAction>()

        val sideloadScreen = CompressedScreen(
            packageName = "com.google.android.packageinstaller",
            timestamp = 1_740_000_000_000L,
            screenHash = "apk-install-hash",
            nodes = listOf(
                UiNode(id = 1, role = "TextView", text = "Undangan_Resmi.apk"),
                UiNode(id = 2, role = "Button", text = "Install this app", clickable = true),
            ),
        )

        val observer = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen {
                mutatingCaptureCalls.incrementAndGet()
                return sideloadScreen
            }

            override fun captureScreenReadOnly(): CompressedScreen {
                readOnlyCaptureCalls.incrementAndGet()
                return sideloadScreen
            }
        }
        val executor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                return Result.success(Unit)
            }
        }

        try {
            val monitor = ScreenGuardianMonitor(
                hostPackageName = "com.aldxynnnn.droidpilot",
                screenObserver = observer,
                actionExecutor = executor,
                scope = scope,
                onRenderGuardianAlert = { alert -> renderedAlerts += alert },
                isAgentMissionActive = { true },
            )

            monitor.setEnabled(true)
            monitor.recordObservedPackage("com.whatsapp")
            monitor.recordObservedPackage("com.google.android.packageinstaller")
            monitor.inspectCurrentScreen(nowMs = 1_740_000_001_000L)

            assertEquals(
                "ScreenGuardianMonitor MUST NOT call mutating captureScreen() that overwrites ActionExecutor latestSnapshot",
                0,
                mutatingCaptureCalls.get(),
            )
            assertEquals(1, readOnlyCaptureCalls.get())
            assertEquals(sideloadScreen, monitor.latestGuardianSnapshot())

            val activeAlert = monitor.status.value.activeAlert
            assertNotNull(activeAlert)
            assertEquals(GuardianThreatType.APK_SIDELOAD, activeAlert!!.threatType)
            assertEquals(1, renderedAlerts.size)
            assertEquals(activeAlert, renderedAlerts.last())

            // Safe Return harus membersihkan alert via callback HUD tunggal dan menjalankan HOME
            monitor.triggerSafeReturn()
            assertNull(monitor.status.value.activeAlert)
            assertNull(renderedAlerts.last())
            assertTrue(executedActions.any { it.action == AgentActionType.HOME })
        } finally {
            scope.cancel()
        }
    }
}
