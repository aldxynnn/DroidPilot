package com.aldxynnnn.droidpilot.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.DroidPilotApplication
import com.aldxynnnn.droidpilot.MainActivity
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecorder
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.voice.LiveVoiceSessionController
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianMonitor
import com.aldxynnnn.droidpilot.overlay.AgentHudCallbacks
import com.aldxynnnn.droidpilot.overlay.ArGuidanceOverlayManager
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import com.aldxynnnn.droidpilot.util.PermissionChecker
import com.aldxynnnn.droidpilot.voice.VoiceSummarySpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * ForegroundService yang menjaga eksekusi [AgentOrchestrator] (Auto-Act, Co-Pilot AR, Research Compare,
 * & Skill Replay) dan mode perekaman Teach-by-Showing [SkillRecorder] tetap berjalan di latar belakang,
 * menampilkan notifikasi kontrol (dengan tombol STOP), serta mengelola [FloatingHudManager].
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var skillRecorder: SkillRecorder
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var voiceSummarySpeaker: VoiceSummarySpeaker
    private lateinit var liveVoiceSessionController: LiveVoiceSessionController
    private lateinit var screenGuardianMonitor: ScreenGuardianMonitor
    private var notificationManager: NotificationManager? = null
    private lateinit var floatingHudManager: FloatingHudManager
    private lateinit var hudCallbacks: AgentHudCallbacks
    private lateinit var arGuidanceOverlayManager: ArGuidanceOverlayManager

    private var stateObserverJob: Job? = null
    private var recordingObserverJob: Job? = null
    private var voiceSessionObserverJob: Job? = null
    private var hasSeenActiveState = false
    private var hasSpokenCompletionForRunId: Long? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as DroidPilotApplication).container
        orchestrator = container.agentOrchestrator
        skillRecorder = container.skillRecorder
        settingsRepository = container.settingsRepository
        voiceSummarySpeaker = container.voiceSummarySpeaker
        liveVoiceSessionController = container.liveVoiceSessionController
        screenGuardianMonitor = container.screenGuardianMonitor
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannels()

        arGuidanceOverlayManager = ArGuidanceOverlayManager(this)
        floatingHudManager = container.floatingHudManager
        hudCallbacks = AgentHudCallbacks(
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
            onOpenResearchSource = { finding ->
                openResearchSource(finding)
                dismissComparisonAndStop()
            },
            onDismissComparison = {
                dismissComparisonAndStop()
            },
            onFinishRecording = {
                finishSkillRecording()
            },
            onCancelRecording = {
                cancelSkillRecording()
            },
            onVoiceInterrupt = {
                handleHudVoiceInterruptTrigger()
            },
        )
        floatingHudManager.bindAgentCallbacks(hudCallbacks)
        floatingHudManager.bindGuardianCallbacks(
            onSafeReturn = { screenGuardianMonitor.triggerSafeReturn() },
            onDismissOnce = { screenGuardianMonitor.dismissActiveAlertOnce() },
        )
        floatingHudManager.setVoiceBargeInEnabled(liveVoiceSessionController.state.value.isLiveModeEnabled)
        observeVoiceSessionState()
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
                val rawMode = intent.getStringExtra(EXTRA_RUN_MODE)
                val runMode = enumValues<AgentRunMode>().firstOrNull { it.name == rawMode }
                    ?: AgentRunMode.AUTO_ACT
                val correlationId = intent.getStringExtra(EXTRA_CORRELATION_ID)?.trim()?.takeIf { it.isNotEmpty() }
                val emitMeshArtifact = intent.getBooleanExtra(EXTRA_EMIT_MESH_ARTIFACT, correlationId != null)
                stopRecordingInternals()
                voiceSummarySpeaker.stop()
                promoteToForeground(orchestrator.uiState.value)
                hasSeenActiveState = false
                hasSpokenCompletionForRunId = null
                observeOrchestratorState()
                orchestrator.startTask(
                    goal = goal,
                    mode = runMode,
                    correlationId = correlationId,
                    emitMeshArtifact = emitMeshArtifact,
                )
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
                val correlationId = intent.getStringExtra(EXTRA_CORRELATION_ID)?.trim()?.takeIf { it.isNotEmpty() }
                val emitMeshArtifact = intent.getBooleanExtra(EXTRA_EMIT_MESH_ARTIFACT, correlationId != null)

                stopRecordingInternals()
                voiceSummarySpeaker.stop()
                promoteToForeground(orchestrator.uiState.value)
                hasSeenActiveState = false
                hasSpokenCompletionForRunId = null
                observeOrchestratorState()
                orchestrator.startSkillReplay(
                    skillId = skillId,
                    parameters = parameters,
                    correlationId = correlationId,
                    emitMeshArtifact = emitMeshArtifact,
                )
            }

            ACTION_START_SKILL_RECORDING -> {
                voiceSummarySpeaker.stop()
                orchestrator.cancelTask()
                arGuidanceOverlayManager.hide()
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
                        lastActionSummary = "Merekam interaksi Teach-by-Showing...",
                    ),
                )
                observeRecordingState()
            }

            ACTION_FINISH_SKILL_RECORDING -> {
                finishSkillRecording()
            }

            ACTION_CANCEL_SKILL_RECORDING -> {
                cancelSkillRecording()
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
                promoteToForeground(orchestrator.uiState.value)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        liveVoiceSessionController.cancelBargeInCapture()
        stopRecordingInternals()
        stateObserverJob?.cancel()
        voiceSessionObserverJob?.cancel()
        arGuidanceOverlayManager.hide()
        floatingHudManager.hideAgentHud()
        floatingHudManager.unbindAgentCallbacks(hudCallbacks)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeVoiceSessionState() {
        voiceSessionObserverJob?.cancel()
        voiceSessionObserverJob = serviceScope.launch {
            var lastDisplayedError: String? = null
            liveVoiceSessionController.state.collect { voiceState ->
                val freshError = voiceState.lastError?.takeIf { it != lastDisplayedError }
                lastDisplayedError = voiceState.lastError
                floatingHudManager.renderVoiceBargeInState(
                    isEnabled = voiceState.isLiveModeEnabled,
                    isListening = voiceState.isListeningForCorrection,
                    partialTranscript = voiceState.partialTranscript,
                    errorMessage = freshError,
                )
            }
        }
    }

    private fun handleHudVoiceInterruptTrigger() {
        val currentVoiceState = liveVoiceSessionController.state.value
        if (!currentVoiceState.isLiveModeEnabled) {
            floatingHudManager.setVoiceBargeInEnabled(false)
            return
        }
        if (currentVoiceState.isListeningForCorrection) {
            liveVoiceSessionController.finishBargeInCapture()
            return
        }
        if (!PermissionChecker.isRecordAudioGranted(this)) {
            val permissionError = "Izin mikrofon (RECORD_AUDIO) diperlukan untuk Potong & Koreksi."
            liveVoiceSessionController.reportError(permissionError)
            floatingHudManager.renderVoiceBargeInError(permissionError)
            return
        }
        val startedMic = liveVoiceSessionController.beginBargeInCapture()
        if (!startedMic && BuildConfig.DEBUG) {
            // Fallback simulasi Emulator DEBUG saat layanan SpeechRecognizer tidak tersedia.
            serviceScope.launch {
                val useMock = runCatching { settingsRepository.getSettings().useMockAiInDebug }.getOrDefault(false)
                if (useMock && liveVoiceSessionController.state.value.isLiveModeEnabled) {
                    liveVoiceSessionController.submitSpokenCorrection(
                        "Tunggu, jangan yang itu, pilih yang warna hitam",
                    )
                }
            }
        }
    }

    private fun observeRecordingState() {
        recordingObserverJob?.cancel()
        recordingObserverJob = serviceScope.launch {
            skillRecorder.state.collect { recState ->
                if (recState.isRecording) {
                    floatingHudManager.renderRecording(recState)
                    runCatching {
                        notificationManager?.notify(
                            NOTIFICATION_ID_ACTIVE,
                            buildActiveNotification(
                                AgentRunUiState(
                                    status = AgentState.RUNNING,
                                    phase = AgentPhase.RECORDING,
                                    lastActionSummary = "REC • ${recState.steps.size} langkah — ${recState.lastEventSummary}",
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun finishSkillRecording() {
        val draft = skillRecorder.stopRecordingAndPrepareDraft()
        stopRecordingInternals()
        floatingHudManager.hideAgentHud()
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
        floatingHudManager.hideAgentHud()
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
                    AgentState.GUIDING,
                    AgentState.PAUSED,
                    AgentState.WAITING_CONFIRMATION -> {
                        hasSeenActiveState = true
                        runCatching {
                            notificationManager?.notify(
                                NOTIFICATION_ID_ACTIVE,
                                buildActiveNotification(state),
                            )
                        }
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
                            if (state.status == AgentState.COMPLETED && hasSpokenCompletionForRunId != state.taskRunId) {
                                hasSpokenCompletionForRunId = state.taskRunId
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
                            postCompletionNotification(state)

                            // Untuk mode Research Comparison v1.5, biarkan Floating Comparison Card
                            // tetap terbuka sampai pengguna menekan Tutup atau Buka Sumber.
                            if (state.status == AgentState.COMPLETED && state.researchComparison != null) {
                                floatingHudManager.render(state)
                            } else {
                                floatingHudManager.hideAgentHud()
                                ServiceCompat.stopForeground(this@AgentForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            }
                        }
                    }

                    AgentState.IDLE -> {
                        arGuidanceOverlayManager.hide()
                    }
                }
            }
        }
    }

    private fun openResearchSource(finding: ResearchFinding) {
        val target = finding.deepLinkOrPackage.trim()
        val intent = when {
            target.startsWith("http://", ignoreCase = true) || target.startsWith("https://", ignoreCase = true) -> {
                Intent(Intent.ACTION_VIEW, Uri.parse(target))
            }
            target.isNotEmpty() -> {
                packageManager.getLaunchIntentForPackage(target)
                    ?: Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q=${Uri.encode("${finding.title} ${finding.sourceApp}")}"),
                    )
            }
            else -> {
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=${Uri.encode("${finding.title} ${finding.sourceApp}")}"),
                )
            }
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
    }

    private fun dismissComparisonAndStop() {
        hasSeenActiveState = false
        orchestrator.dismissResearchComparison()
        floatingHudManager.hideAgentHud()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopAgentAndService() {
        hasSeenActiveState = false
        stopRecordingInternals()
        skillRecorder.cancelRecording()
        voiceSummarySpeaker.stop()
        orchestrator.cancelTask()
        orchestrator.dismissResearchComparison()
        arGuidanceOverlayManager.hide()
        floatingHudManager.hideAgentHud()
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
            "Memulai tugas"
        }
        val detailText = when {
            state.phase == AgentPhase.RECORDING -> state.lastActionSummary.ifBlank { "Merekam Skill..." }
            state.status == AgentState.PAUSED -> "$stepText — Dijeda"
            state.status == AgentState.WAITING_CONFIRMATION -> "$stepText — Safety Pause"
            state.status == AgentState.GUIDING -> "Co-Pilot AR — ${state.activeGuidance?.label ?: "Menyorot target"}"
            state.runMode == AgentRunMode.RESEARCH_COMPARE -> "Research • ${state.lastActionSummary.ifBlank { "Mengumpulkan perbandingan..." }}"
            else -> "${state.phase.hudLabel} • ${state.lastActionSummary.ifBlank { "Mengamati layar..." }}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (state.phase == AgentPhase.RECORDING) "DroidPilot Recording" else "DroidPilot Aktif")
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
            AgentState.COMPLETED -> if (state.researchComparison != null) {
                "Perbandingan DroidPilot Siap"
            } else {
                "Tugas DroidPilot Selesai"
            }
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
            notificationManager?.notify(NOTIFICATION_ID_RESULT, notification)
        }
    }

    private fun ensureNotificationChannels() {
        val manager = notificationManager ?: return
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
        const val EXTRA_RUN_MODE = "extra_run_mode"
        const val EXTRA_SKILL_ID = "extra_skill_id"
        const val EXTRA_SKILL_PARAMS_JSON = "extra_skill_params_json"
        const val EXTRA_CORRELATION_ID = "extra_correlation_id"
        const val EXTRA_EMIT_MESH_ARTIFACT = "extra_emit_mesh_artifact"

        private const val TAG = "AgentForegroundService"
        private const val NOTIFICATION_ID_ACTIVE = 1001
        private const val NOTIFICATION_ID_RESULT = 1002
        private const val REQUEST_OPEN_APP = 100
        private const val REQUEST_STOP_TASK = 101

        fun startTask(
            context: Context,
            goal: String,
            mode: AgentRunMode = AgentRunMode.AUTO_ACT,
            correlationId: String? = null,
            emitMeshArtifact: Boolean = correlationId != null,
        ): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_TASK
                putExtra(EXTRA_GOAL, goal)
                putExtra(EXTRA_RUN_MODE, mode.name)
                correlationId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    putExtra(EXTRA_CORRELATION_ID, it)
                }
                if (emitMeshArtifact) {
                    putExtra(EXTRA_EMIT_MESH_ARTIFACT, true)
                }
            }
            return runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startCopilotGuide(context: Context, question: String): Result<Unit> {
            return startTask(context, question, AgentRunMode.COPILOT_GUIDE)
        }

        fun startResearchCompare(context: Context, query: String): Result<Unit> {
            return startTask(context, query, AgentRunMode.RESEARCH_COMPARE)
        }

        fun startSkillReplay(
            context: Context,
            skillId: Long,
            parameters: Map<String, String> = emptyMap(),
            correlationId: String? = null,
            emitMeshArtifact: Boolean = correlationId != null,
        ): Result<Unit> {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_SKILL_REPLAY
                putExtra(EXTRA_SKILL_ID, skillId)
                if (parameters.isNotEmpty()) {
                    putExtra(EXTRA_SKILL_PARAMS_JSON, Json.encodeToString(parameters))
                }
                correlationId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    putExtra(EXTRA_CORRELATION_ID, it)
                }
                if (emitMeshArtifact) {
                    putExtra(EXTRA_EMIT_MESH_ARTIFACT, true)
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
