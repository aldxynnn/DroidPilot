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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.MainActivity
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecorder
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.overlay.AgentHudCallbacks
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * ForegroundService yang menjaga eksekusi [AgentOrchestrator] dan perekaman [SkillRecorder]
 * tetap berjalan di latar belakang, menampilkan notifikasi kontrol (dengan tombol STOP),
 * serta mengelola [FloatingHudManager].
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var skillRecorder: SkillRecorder
    private lateinit var floatingHudManager: FloatingHudManager
    private lateinit var hudCallbacks: AgentHudCallbacks
    private var notificationManager: NotificationManager? = null

    private var stateObserverJob: Job? = null
    private var recordingObserverJob: Job? = null
    private var activeNotificationJob: Job? = null
    private var hasSeenActiveState = false
    private var stateSnapshotBeforeStart: AgentRunUiState? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as DroidPilotApplication).container
        orchestrator = container.agentOrchestrator
        skillRecorder = container.skillRecorder
        floatingHudManager = container.floatingHudManager
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannels()

        hudCallbacks = AgentHudCallbacks(
            onPauseResume = {
                if (orchestrator.uiState.value.status == AgentState.PAUSED) {
                    orchestrator.resume()
                } else {
                    orchestrator.pause()
                }
            },
            onStop = { stopAgentAndService() },
            onConfirm = { orchestrator.confirmPendingAction() },
            onDeny = { orchestrator.denyPendingAction() },
            onFinishRecording = { finishSkillRecording() },
            onCancelRecording = { cancelSkillRecording() },
        )
        floatingHudManager.bindAgentCallbacks(hudCallbacks)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_TASK -> {
                val goal = intent.getStringExtra(EXTRA_GOAL)?.trim().orEmpty()
                if (goal.isEmpty()) {
                    promoteToForeground(orchestrator.uiState.value)
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                stopRecordingInternals()
                promoteToForeground(orchestrator.uiState.value)
                stateSnapshotBeforeStart = orchestrator.uiState.value
                hasSeenActiveState = false
                observeOrchestratorState()
                orchestrator.startTask(goal = goal)
            }

            ACTION_START_SKILL_REPLAY -> {
                val skillId = intent.getLongExtra(EXTRA_SKILL_ID, -1L)
                if (skillId <= 0L) {
                    promoteToForeground(orchestrator.uiState.value)
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                val paramsJson = intent.getStringExtra(EXTRA_SKILL_PARAMS_JSON).orEmpty()
                val parameters = runCatching {
                    if (paramsJson.isBlank()) emptyMap() else Json.decodeFromString<Map<String, String>>(paramsJson)
                }.getOrDefault(emptyMap())

                stopRecordingInternals()
                promoteToForeground(orchestrator.uiState.value)
                stateSnapshotBeforeStart = orchestrator.uiState.value
                hasSeenActiveState = false
                observeOrchestratorState()
                orchestrator.startSkillReplay(
                    skillId = skillId,
                    parameters = parameters,
                )
            }

            ACTION_START_SKILL_RECORDING -> {
                orchestrator.cancelTask()
                stateObserverJob?.cancel()
                stateObserverJob = null

                skillRecorder.startRecording()
                AgentAccessibilityService.setEventListener { event, width, height ->
                    skillRecorder.onAccessibilityEvent(event, width, height)
                }

                promoteToForeground(
                    AgentRunUiState(
                        status = AgentState.RUNNING,
                        phase = AgentPhase.RECORDING,
                        lastActionSummary = "Recording Teach-by-Showing interactions...",
                    ),
                )
                observeRecordingState()
            }

            ACTION_FINISH_SKILL_RECORDING -> finishSkillRecording()
            ACTION_CANCEL_SKILL_RECORDING -> cancelSkillRecording()
            ACTION_STOP_TASK -> stopAgentAndService()
            ACTION_TOGGLE_PAUSE -> {
                if (orchestrator.uiState.value.status == AgentState.PAUSED) {
                    orchestrator.resume()
                } else {
                    orchestrator.pause()
                }
            }

            else -> {
                promoteToForeground(orchestrator.uiState.value)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopRecordingInternals()
        activeNotificationJob?.cancel()
        activeNotificationJob = null
        stateObserverJob?.cancel()
        floatingHudManager.hide()
        floatingHudManager.unbindAgentCallbacks(hudCallbacks)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeRecordingState() {
        recordingObserverJob?.cancel()
        recordingObserverJob = serviceScope.launch {
            skillRecorder.state.collect { recState ->
                if (recState.isRecording) {
                    floatingHudManager.renderRecording(recState)
                    val notification = buildActiveNotification(
                        AgentRunUiState(
                            status = AgentState.RUNNING,
                            phase = AgentPhase.RECORDING,
                            lastActionSummary = "REC · ${recState.steps.size} steps — ${recState.lastEventSummary}",
                        ),
                    )
                    activeNotificationJob?.cancel()
                    activeNotificationJob = serviceScope.launch(Dispatchers.IO) {
                        runCatching { notificationManager?.notify(NOTIFICATION_ID_ACTIVE, notification) }
                    }
                }
            }
        }
    }

    private fun finishSkillRecording() {
        val draft = skillRecorder.stopRecordingAndPrepareDraft()
        stopRecordingInternals()
        activeNotificationJob?.cancel()
        activeNotificationJob = null
        floatingHudManager.hide()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()

        if (draft != null) {
            val openSkillsIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_SKILLS)
            }
            runCatching { startActivity(openSkillsIntent) }
        }
    }

    private fun cancelSkillRecording() {
        skillRecorder.cancelRecording()
        stopRecordingInternals()
        activeNotificationJob?.cancel()
        activeNotificationJob = null
        floatingHudManager.hide()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopRecordingInternals() {
        AgentAccessibilityService.setEventListener(null)
        recordingObserverJob?.cancel()
        recordingObserverJob = null
    }

    private fun observeOrchestratorState() {
        if (stateObserverJob?.isActive == true) return
        stateObserverJob = serviceScope.launch {
            orchestrator.uiState.collect { state ->
                when (state.status) {
                    AgentState.RUNNING,
                    AgentState.PAUSED,
                    AgentState.WAITING_CONFIRMATION -> {
                        hasSeenActiveState = true
                        floatingHudManager.render(state)
                        val notification = buildActiveNotification(state)
                        activeNotificationJob?.cancel()
                        activeNotificationJob = serviceScope.launch(Dispatchers.IO) {
                            runCatching { notificationManager?.notify(NOTIFICATION_ID_ACTIVE, notification) }
                        }
                    }

                    AgentState.COMPLETED,
                    AgentState.FAILED,
                    AgentState.CANCELLED,
                    AgentState.BLOCKED_BY_SAFETY -> {
                        val isNewTerminalEmission = stateSnapshotBeforeStart?.let { it !== state } ?: false
                        if (hasSeenActiveState || isNewTerminalEmission) {
                            stateSnapshotBeforeStart = null
                            hasSeenActiveState = false
                            activeNotificationJob?.cancel()
                            activeNotificationJob = null
                            postCompletionNotification(state)
                            floatingHudManager.hide()
                            ServiceCompat.stopForeground(this@AgentForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }

                    AgentState.IDLE -> Unit
                }
            }
        }
    }

    private fun stopAgentAndService() {
        hasSeenActiveState = false
        stateSnapshotBeforeStart = null
        activeNotificationJob?.cancel()
        activeNotificationJob = null
        stopRecordingInternals()
        skillRecorder.cancelRecording()
        orchestrator.cancelTask()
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
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID_ACTIVE,
                notification,
                foregroundType,
            )
        }.onFailure { err ->
            Log.e(TAG, "Failed to promote AgentForegroundService to foreground", err)
        }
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
            "Starting task"
        }
        val detailText = when {
            state.phase == AgentPhase.RECORDING -> state.lastActionSummary.ifBlank { "Recording skill..." }
            state.status == AgentState.PAUSED -> "$stepText — Paused"
            state.status == AgentState.WAITING_CONFIRMATION -> "$stepText — Safety pause"
            else -> "${state.phase.hudLabel} · ${state.lastActionSummary.ifBlank { "Reading screen..." }}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (state.phase == AgentPhase.RECORDING) "DroidPilot Recording" else "DroidPilot Active")
            .setContentText(detailText)
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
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
            AgentState.COMPLETED -> "DroidPilot task complete"
            AgentState.CANCELLED -> "DroidPilot task stopped"
            AgentState.BLOCKED_BY_SAFETY -> "Blocked by SafetyGuard"
            else -> "DroidPilot task failed"
        }
        val body = state.finalSummary
            ?: state.errorMessage
            ?: "Finished in ${state.currentStep} steps."

        val notification = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppPendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            notificationManager?.notify(NOTIFICATION_ID_RESULT, notification)
        }
    }

    private fun ensureNotificationChannels() {
        val manager = notificationManager ?: return
        val activeChannel = NotificationChannel(
            CHANNEL_ID,
            "Active Agent",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Live status and Stop control while DroidPilot runs."
        }
        val resultChannel = NotificationChannel(
            RESULT_CHANNEL_ID,
            "Task Results",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Completion summaries and safety alerts from DroidPilot."
        }
        manager.createNotificationChannel(activeChannel)
        manager.createNotificationChannel(resultChannel)
    }

    companion object {
        const val CHANNEL_ID = "droidpilot_agent_active"
        const val RESULT_CHANNEL_ID = "droidpilot_agent_result"

        const val ACTION_START_TASK = "com.aldxynnnn.droidpilot.action.START_TASK"
        const val ACTION_START_SKILL_REPLAY = "com.aldxynnnn.droidpilot.action.START_SKILL_REPLAY"
        const val ACTION_START_SKILL_RECORDING = "com.aldxynnnn.droidpilot.action.START_SKILL_RECORDING"
        const val ACTION_FINISH_SKILL_RECORDING = "com.aldxynnnn.droidpilot.action.FINISH_SKILL_RECORDING"
        const val ACTION_CANCEL_SKILL_RECORDING = "com.aldxynnnn.droidpilot.action.CANCEL_SKILL_RECORDING"
        const val ACTION_STOP_TASK = "com.aldxynnnn.droidpilot.action.STOP_TASK"
        const val ACTION_TOGGLE_PAUSE = "com.aldxynnnn.droidpilot.action.TOGGLE_PAUSE"

        const val EXTRA_GOAL = "extra_goal"
        const val EXTRA_SKILL_ID = "extra_skill_id"
        const val EXTRA_SKILL_PARAMS_JSON = "extra_skill_params_json"

        private const val TAG = "AgentForegroundService"
        private const val NOTIFICATION_ID_ACTIVE = 1001
        private const val NOTIFICATION_ID_RESULT = 1002
        private const val REQUEST_OPEN_APP = 100
        private const val REQUEST_STOP_TASK = 101

        fun startTask(context: Context, goal: String): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_TASK
                putExtra(EXTRA_GOAL, goal)
            }
            return runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startSkillReplay(
            context: Context,
            skillId: Long,
            parameters: Map<String, String> = emptyMap(),
        ): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_SKILL_REPLAY
                putExtra(EXTRA_SKILL_ID, skillId)
                if (parameters.isNotEmpty()) {
                    putExtra(EXTRA_SKILL_PARAMS_JSON, Json.encodeToString(parameters))
                }
            }
            return runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startSkillRecording(context: Context): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_SKILL_RECORDING
            }
            return runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopTask(context: Context): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_STOP_TASK
            }
            return runCatching {
                context.startService(intent)
                Unit
            }
        }
    }
}
