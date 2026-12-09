package com.aldxynnnn.droidpilot.di

import android.content.Context
import android.os.Build
import android.util.Log
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.bridge.MissionControlBridge
import com.aldxynnnn.droidpilot.bridge.MissionControlCommandHandler
import com.aldxynnnn.droidpilot.bridge.MissionControlProtocol
import com.aldxynnnn.droidpilot.core.accessibility.AccessibilityBridge
import com.aldxynnnn.droidpilot.core.accessibility.AgentAccessibilityService
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.observer.UiTreeObserver
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecorder
import com.aldxynnnn.droidpilot.core.accessibility.vision.ScreenVisionCapture
import com.aldxynnnn.droidpilot.core.accessibility.vision.VisionScreenCapturer
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.LlmClient
import com.aldxynnnn.droidpilot.core.agent.LlmConnectionTester
import com.aldxynnnn.droidpilot.core.agent.RepositoryAgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.RoomAgentPersistence
import com.aldxynnnn.droidpilot.core.agent.guardian.ScreenGuardianEngine
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.planner.RoutingAgentPlanner
import com.aldxynnnn.droidpilot.core.agent.skills.RoomSkillStore
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.voice.LiveVoiceSessionController
import com.aldxynnnn.droidpilot.core.agent.voice.MidFlightInterruptCoordinator
import com.aldxynnnn.droidpilot.core.data.local.DroidPilotDatabase
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.MeshHandshakePayload
import com.aldxynnnn.droidpilot.core.model.MeshSkillSummary
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianMonitor
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import com.aldxynnnn.droidpilot.service.AgentForegroundService
import com.aldxynnnn.droidpilot.voice.AndroidLiveVoiceInputAdapter
import com.aldxynnnn.droidpilot.voice.AndroidVoiceAcknowledgmentAdapter
import com.aldxynnnn.droidpilot.voice.VoiceSummarySpeaker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Container dependensi manual untuk seluruh aplikasi DroidPilot v3.0 ("True Jarvis").
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("DroidPilotContainer", "Uncaught coroutine error in AppContainer", throwable)
    }
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + appScopeExceptionHandler)
    private val useMockAiFlag = AtomicBoolean(false)
    private val activeBlockedPackages = AtomicReference<Set<String>>(DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES)

    init {
        AgentAccessibilityService.setPackageBlockChecker { packageName ->
            safetyGuard.isPackageBlocked(packageName, activeBlockedPackages.get())
        }
    }

    val database: DroidPilotDatabase by lazy {
        DroidPilotDatabase.getInstance(appContext)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(
            context = appContext,
            defaultProxyUrl = BuildConfig.DEFAULT_PROXY_URL,
        ).also { repo ->
            if (BuildConfig.DEBUG) {
                applicationScope.launch {
                    repo.settingsFlow.collect { settings ->
                        useMockAiFlag.set(settings.useMockAiInDebug)
                    }
                }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.missionControlEnabled to it.missionControlPort }
                    .distinctUntilChanged()
                    .collect { (enabled, port) ->
                        if (enabled) {
                            missionControlBridge.start(port)
                        } else {
                            missionControlBridge.stop()
                        }
                    }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.screenGuardianEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        screenGuardianMonitor.setEnabled(enabled)
                    }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.blockedPackages }
                    .distinctUntilChanged()
                    .collect { blocked ->
                        activeBlockedPackages.set(blocked)
                    }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.liveVoiceBargeInEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        liveVoiceSessionController.setLiveModeEnabled(enabled)
                        floatingHudManager.setVoiceBargeInEnabled(enabled)
                    }
            }
        }
    }

    val safetyGuard: SafetyGuard by lazy {
        SafetyGuard()
    }

    val llmClient: LlmClient by lazy {
        LlmClient()
    }

    val agentPlanner: AgentPlanner by lazy {
        RoutingAgentPlanner(
            realPlanner = llmClient,
            mockPlanner = MockAiProvider(),
            isDebugBuild = BuildConfig.DEBUG,
            isMockEnabled = { useMockAiFlag.get() },
        )
    }

    val connectionTester: LlmConnectionTester by lazy {
        LlmConnectionTester(llmClient)
    }

    val voiceSummarySpeaker: VoiceSummarySpeaker by lazy {
        VoiceSummarySpeaker(appContext)
    }

    val screenObserver: ScreenObserver by lazy {
        UiTreeObserver(AccessibilityBridge)
    }

    val visionCapturer: VisionScreenCapturer by lazy {
        ScreenVisionCapture(
            serviceProvider = { AgentAccessibilityService.getInstance() },
        )
    }

    val actionExecutor: UiActionExecutor
        get() = AccessibilityBridge

    val skillRecorder: SkillRecorder by lazy {
        SkillRecorder(hostPackageName = appContext.packageName)
    }

    val skillReplayEngine: SkillReplayEngine by lazy {
        SkillReplayEngine(
            screenObserver = screenObserver,
            actionExecutor = actionExecutor,
            planner = agentPlanner,
            safetyEvaluator = safetyGuard,
            settingsProvider = RepositoryAgentSettingsProvider(settingsRepository),
            skillStore = RoomSkillStore(database.skillDao()),
            persistence = RoomAgentPersistence(
                taskRunDao = database.taskRunDao(),
                actionStepDao = database.actionStepDao(),
            ),
            visionCapturer = visionCapturer,
        )
    }

    val midFlightInterruptCoordinator: MidFlightInterruptCoordinator by lazy {
        MidFlightInterruptCoordinator()
    }

    val screenGuardianEngine: ScreenGuardianEngine by lazy {
        ScreenGuardianEngine(hostPackageName = appContext.packageName)
    }

    val floatingHudManager: FloatingHudManager by lazy {
        FloatingHudManager(
            context = appContext,
            onGuardianSafeReturn = { screenGuardianMonitor.triggerSafeReturn() },
            onGuardianDismissOnce = { screenGuardianMonitor.dismissActiveAlertOnce() },
        )
    }

    val screenGuardianMonitor: ScreenGuardianMonitor by lazy {
        ScreenGuardianMonitor(
            context = appContext,
            screenObserver = screenObserver,
            actionExecutor = actionExecutor,
            engine = screenGuardianEngine,
            scope = applicationScope,
            onSpeakSafetyNotice = { text ->
                applicationScope.launch {
                    val voiceEnabled = runCatching {
                        settingsRepository.getSettings().voiceSummaryEnabled
                    }.getOrDefault(true)
                    if (voiceEnabled) {
                        voiceSummarySpeaker.speakAcknowledgment(text)
                    }
                }
            },
            onRenderGuardianAlert = { alert ->
                floatingHudManager.renderGuardianAlert(alert)
            },
            isAgentMissionActive = {
                agentOrchestrator.isAgentActive()
            },
        )
    }

    val agentOrchestrator: AgentOrchestrator by lazy {
        AgentOrchestrator(
            screenObserver = screenObserver,
            actionExecutor = actionExecutor,
            planner = agentPlanner,
            safetyGuard = safetyGuard,
            settingsRepository = settingsRepository,
            taskRunDao = database.taskRunDao(),
            actionStepDao = database.actionStepDao(),
            scope = applicationScope,
            skillReplayEngine = skillReplayEngine,
            visionCapturer = visionCapturer,
            midFlightInterruptCoordinator = midFlightInterruptCoordinator,
        )
    }

    val liveVoiceSessionController: LiveVoiceSessionController by lazy {
        LiveVoiceSessionController(
            voiceInput = AndroidLiveVoiceInputAdapter(appContext),
            voiceSpeaker = AndroidVoiceAcknowledgmentAdapter(voiceSummarySpeaker),
            agentPort = agentOrchestrator,
        )
    }

    val missionControlBridge: MissionControlBridge by lazy {
        MissionControlBridge(
            orchestrator = agentOrchestrator,
            commandHandler = object : MissionControlCommandHandler {
                override fun currentUiState(): AgentRunUiState = agentOrchestrator.uiState.value

                override fun startMission(goal: String, mode: AgentRunMode): Result<String> =
                    startMission(goal = goal, mode = mode, correlationId = null)

                override fun startMission(
                    goal: String,
                    mode: AgentRunMode,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    AgentForegroundService.startTask(
                        context = appContext,
                        goal = goal,
                        mode = mode,
                        correlationId = correlationId,
                        emitMeshArtifact = true,
                    ).getOrThrow()
                    "Misi '${goal.take(64)}' dimulai (${mode.name})."
                }

                override fun pauseMission(): Result<String> = runCatching {
                    agentOrchestrator.pause()
                    "Agen dijeda."
                }

                override fun resumeMission(): Result<String> = runCatching {
                    agentOrchestrator.resume()
                    "Agen dilanjutkan."
                }

                override fun stopMission(): Result<String> = runCatching {
                    AgentForegroundService.stopTask(appContext)
                    agentOrchestrator.cancelTask()
                    "Agen dihentikan."
                }

                override fun resolveSafetyGate(approved: Boolean): Result<String> = runCatching {
                    if (approved) {
                        agentOrchestrator.confirmPendingAction()
                        "Konfirmasi Safety Gate disetujui oleh operator."
                    } else {
                        agentOrchestrator.denyPendingAction()
                        "Aksi sensitif dibatalkan oleh operator di Safety Gate."
                    }
                }

                override suspend fun importSkillJson(rawJson: String): Result<String> {
                    return SkillJsonCodec.importFromJson(rawJson).mapCatching { (skill, steps) ->
                        database.skillDao().saveSkillWithSteps(skill, steps)
                        "Skill '${skill.name}' (${steps.size} langkah) berhasil diimpor ke Android."
                    }
                }

                override fun submitVoiceInterrupt(correctionText: String): Result<String> = runCatching {
                    val correction = liveVoiceSessionController.submitSpokenCorrection(correctionText)
                        ?: throw IllegalStateException("Tidak dapat memotong misi pada status saat ini.")
                    "Voice Interrupt diterima: ${correction.spokenAcknowledgment}"
                }

                override fun resolveGuardianAction(action: String): Result<String> = runCatching {
                    when (action) {
                        MissionControlProtocol.GUARDIAN_ACTION_SAFE_RETURN -> {
                            screenGuardianMonitor.triggerSafeReturn()
                            "Screen Guardian menjalankan Kembali Aman (Home)."
                        }
                        MissionControlProtocol.GUARDIAN_ACTION_DISMISS_ONCE -> {
                            screenGuardianMonitor.dismissActiveAlertOnce()
                            "Peringatan Screen Guardian diabaikan sekali."
                        }
                        else -> throw IllegalArgumentException("Aksi Guardian tidak dikenali: $action")
                    }
                }

                override suspend fun getMeshHandshake(): MeshHandshakePayload {
                    val skills = runCatching {
                        database.skillDao().observeAllSkillsWithSteps().first()
                    }.getOrDefault(emptyList()).map { entry ->
                        MeshSkillSummary(
                            id = entry.skill.id,
                            name = entry.skill.name,
                            parameterKeys = entry.parameterKeys,
                        )
                    }
                    return MeshHandshakePayload(
                        device = MissionControlProtocol.MESH_SOURCE_DEVICE_ANDROID,
                        appVersion = MissionControlProtocol.APP_VERSION,
                        protocolVersion = MissionControlProtocol.MESH_PROTOCOL_VERSION,
                        accessibilityReady = AgentAccessibilityService.isConnected.value,
                        guardianEnabled = screenGuardianMonitor.status.value.isEnabled,
                        availableSkills = skills,
                    )
                }

                override suspend fun runSkill(
                    skillId: Long?,
                    skillName: String?,
                    parameters: Map<String, String>,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    val allSkills = database.skillDao().observeAllSkillsWithSteps().first()
                    val target = MissionControlProtocol.resolveSkillForExecution(
                        skills = allSkills,
                        skillId = skillId,
                        skillName = skillName,
                        idSelector = { it.skill.id },
                        nameSelector = { it.skill.name },
                    )
                    AgentForegroundService.startSkillReplay(
                        context = appContext,
                        skillId = target.skill.id,
                        parameters = parameters,
                        correlationId = correlationId,
                        emitMeshArtifact = true,
                    ).getOrThrow()
                    val paramInfo = if (parameters.isEmpty()) "" else " (${parameters.size} parameter)"
                    "Skill '${target.skill.name}' (#${target.skill.id}) dimulai$paramInfo."
                }
            },
            deviceModelProvider = { "${Build.MANUFACTURER} ${Build.MODEL}".trim() },
            scope = applicationScope,
            guardianTelemetryEvents = screenGuardianMonitor.telemetryEvents,
        )
    }
}
