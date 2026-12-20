package com.aldxynnnn.droidpilot.di

import android.content.Context
import android.os.Build
import android.util.Log
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.bridge.DebugBridgeDataProvider
import com.aldxynnnn.droidpilot.bridge.MissionControlBridge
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
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.planner.RoutingAgentPlanner
import com.aldxynnnn.droidpilot.core.agent.skills.RoomSkillStore
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.data.local.DroidPilotDatabase
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import com.aldxynnnn.droidpilot.overlay.FloatingHudManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Container dependensi manual untuk aplikasi DroidPilot.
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
                    .map { it.blockedPackages }
                    .distinctUntilChanged()
                    .collect { blocked ->
                        activeBlockedPackages.set(blocked)
                    }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.themeMode }
                    .distinctUntilChanged()
                    .collect { themeMode ->
                        floatingHudManager.setThemeMode(themeMode)
                    }
            }
            applicationScope.launch {
                repo.settingsFlow
                    .map { it.language }
                    .distinctUntilChanged()
                    .collect { language ->
                        floatingHudManager.setLanguage(language)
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

    val floatingHudManager: FloatingHudManager by lazy {
        FloatingHudManager(context = appContext)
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
        ).also { orchestrator ->
            llmClient.statusListener = { message ->
                orchestrator.reportTransientStatus(message)
            }
        }
    }

    val missionControlBridge: MissionControlBridge by lazy {
        MissionControlBridge(
            orchestrator = agentOrchestrator,
            dataProvider = object : DebugBridgeDataProvider {
                override fun currentUiState(): AgentRunUiState = agentOrchestrator.uiState.value
                override fun captureUiTreeSnapshot(): CompressedScreen? =
                    screenObserver.captureScreenReadOnly()
            },
            deviceModelProvider = { "${Build.MANUFACTURER} ${Build.MODEL}".trim() },
            scope = applicationScope,
        )
    }
}
