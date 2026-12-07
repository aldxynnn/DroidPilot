package com.aldxynnnn.droidpilot.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.MainActivity
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.overlay.ArGuidanceOverlayManager
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import com.aldxynnnn.droidpilot.voice.VoiceSummarySpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * ForegroundService yang menjaga eksekusi [AgentOrchestrator] tetap berjalan di latar belakang,
 * menampilkan notifikasi kontrol (dengan tombol STOP), dan mengelola [FloatingHudManager].
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var voiceSummarySpeaker: VoiceSummarySpeaker
    private lateinit var notificationManager: NotificationManager
    private lateinit var floatingHudManager: FloatingHudManager
    private lateinit var arGuidanceOverlayManager: ArGuidanceOverlayManager

    private var stateObserverJob: Job? = null
    private var hasSeenActiveState = false

    override fun onCreate() {
        super.onCreate()
        val container = (application as DroidPilotApplication).container
        orchestrator = container.agentOrchestrator
        settingsRepository = container.settingsRepository
        voiceSummarySpeaker = container.voiceSummarySpeaker
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannels()

        arGuidanceOverlayManager = ArGuidanceOverlayManager(this)
        floatingHudManager = FloatingHudManager(
            context = this,
            onPauseResume = {
                if (orchestrator.uiState.value.status == AgentState.PAUSED) {
                    orchestrator.resume()
                } else {
                    orchestrator.pause()
                }
            },
            onStop = {
                stopAgentAndService()
            },
            onConfirm = {
                orchestrator.confirmPendingAction()
            },
            onDeny = {
                orchestrator.denyPendingAction()
            },
            onCopilotRescan = {
                orchestrator.requestCopilotRescan()
            },
            onCopilotDone = {
                orchestrator.finishCopilotGuide()
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_TASK -> {
                val goal = intent.getStringExtra(EXTRA_GOAL)?.trim().orEmpty()
                if (goal.isEmpty()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val rawMode = intent.getStringExtra(EXTRA_RUN_MODE)
                val runMode = enumValues<AgentRunMode>().firstOrNull { it.name == rawMode }
                    ?: AgentRunMode.AUTO_ACT
                voiceSummarySpeaker.stop()
                promoteToForeground(orchestrator.uiState.value)
                hasSeenActiveState = false
                observeOrchestratorState()
                orchestrator.startTask(goal, runMode)
            }

            ACTION_STOP_TASK -> {
                stopAgentAndService()
            }

            ACTION_TOGGLE_PAUSE -> {
                if (orchestrator.uiState.value.status == AgentState.PAUSED) {
                    orchestrator.resume()
                } else {
                    orchestrator.pause()
                }
            }

            else -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stateObserverJob?.cancel()
        arGuidanceOverlayManager.hide()
        floatingHudManager.hide()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeOrchestratorState() {
        if (stateObserverJob?.isActive == true) return
        stateObserverJob = serviceScope.launch {
            orchestrator.uiState.collect { state ->
                when (state.status) {
                    AgentState.RUNNING,
                    AgentState.GUIDING,
                    AgentState.PAUSED,
                    AgentState.WAITING_CONFIRMATION -> {
                        hasSeenActiveState = true
                        notificationManager.notify(
                            NOTIFICATION_ID_ACTIVE,
                            buildActiveNotification(state),
                        )
                        floatingHudManager.render(state)
                        if (state.status == AgentState.GUIDING) {
                            arGuidanceOverlayManager.render(state.activeGuidance)
                        } else {
                            arGuidanceOverlayManager.hide()
                        }
                    }

                    AgentState.COMPLETED,
                    AgentState.FAILED,
                    AgentState.CANCELLED,
                    AgentState.BLOCKED_BY_SAFETY -> {
                        if (hasSeenActiveState) {
                            if (state.status == AgentState.COMPLETED) {
                                val voiceEnabled = runCatching {
                                    settingsRepository.getSettings().voiceSummaryEnabled
                                }.getOrDefault(true)
                                if (voiceEnabled) {
                                    val summary = state.finalSummary?.takeIf { it.isNotBlank() }
                                        ?: "Tugas DroidPilot selesai."
                                    voiceSummarySpeaker.speakSummary(summary)
                                }
                            }
                            arGuidanceOverlayManager.hide()
                            floatingHudManager.hide()
                            postCompletionNotification(state)
                            ServiceCompat.stopForeground(this@AgentForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }

                    AgentState.IDLE -> {
                        arGuidanceOverlayManager.hide()
                    }
                }
            }
        }
    }

    private fun stopAgentAndService() {
        hasSeenActiveState = false
        voiceSummarySpeaker.stop()
        orchestrator.cancelTask()
        arGuidanceOverlayManager.hide()
        floatingHudManager.hide()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promoteToForeground(state: AgentRunUiState) {
        val notification = buildActiveNotification(state)
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID_ACTIVE,
            notification,
            foregroundType,
        )
    }

    private fun buildActiveNotification(state: AgentRunUiState): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, AgentForegroundService::class.java).apply {
            action = ACTION_STOP_TASK
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP_TASK,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stepText = if (state.currentStep > 0) {
            "Step ${state.currentStep}/${state.maxSteps}"
        } else {
            "Memulai tugas"
        }
        val detailText = when (state.status) {
            AgentState.PAUSED -> "$stepText — Dijeda"
            AgentState.WAITING_CONFIRMATION -> "$stepText — Safety Pause"
            AgentState.GUIDING -> "Co-Pilot AR — ${state.activeGuidance?.label ?: "Menyorot target"}"
            else -> "${state.phase.hudLabel} • ${state.lastActionSummary.ifBlank { "Mengamati layar..." }}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("DroidPilot Aktif")
            .setContentText(detailText)
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "STOP",
                stopPendingIntent,
            )
            .build()
    }

    private fun postCompletionNotification(state: AgentRunUiState) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = when (state.status) {
            AgentState.COMPLETED -> "Tugas DroidPilot Selesai"
            AgentState.CANCELLED -> "Tugas DroidPilot Dihentikan"
            AgentState.BLOCKED_BY_SAFETY -> "Tugas Diblokir SafetyGuard"
            else -> "Tugas DroidPilot Gagal"
        }
        val body = state.finalSummary
            ?: state.errorMessage
            ?: "Selesai dalam ${state.currentStep} langkah."

        val notification = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppPendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            notificationManager.notify(NOTIFICATION_ID_RESULT, notification)
        }
    }

    private fun ensureNotificationChannels() {
        val activeChannel = NotificationChannel(
            CHANNEL_ID,
            "DroidPilot Agen Aktif",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Notifikasi status eksekusi agen UI otonom DroidPilot."
        }
        val resultChannel = NotificationChannel(
            RESULT_CHANNEL_ID,
            "Hasil Tugas DroidPilot",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Ringkasan hasil akhir atau peringatan tugas DroidPilot."
        }
        notificationManager.createNotificationChannel(activeChannel)
        notificationManager.createNotificationChannel(resultChannel)
    }

    companion object {
        const val CHANNEL_ID = "droidpilot_agent_active"
        const val RESULT_CHANNEL_ID = "droidpilot_agent_result"

        const val ACTION_START_TASK = "com.aldxynnnn.droidpilot.action.START_TASK"
        const val ACTION_STOP_TASK = "com.aldxynnnn.droidpilot.action.STOP_TASK"
        const val ACTION_TOGGLE_PAUSE = "com.aldxynnnn.droidpilot.action.TOGGLE_PAUSE"
        const val EXTRA_GOAL = "extra_goal"
        const val EXTRA_RUN_MODE = "extra_run_mode"

        private const val NOTIFICATION_ID_ACTIVE = 1001
        private const val NOTIFICATION_ID_RESULT = 1002
        private const val REQUEST_OPEN_APP = 100
        private const val REQUEST_STOP_TASK = 101

        fun startTask(
            context: Context,
            goal: String,
            mode: AgentRunMode = AgentRunMode.AUTO_ACT,
        ) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_TASK
                putExtra(EXTRA_GOAL, goal)
                putExtra(EXTRA_RUN_MODE, mode.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startCopilotGuide(context: Context, question: String) {
            startTask(context, question, AgentRunMode.COPILOT_GUIDE)
        }

        fun stopTask(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_STOP_TASK
            }
            runCatching { context.startService(intent) }
        }
    }
}
