package com.aldxynnnn.droidpilot.di

import android.content.Context
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.accessibility.AccessibilityBridge
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.accessibility.observer.UiTreeObserver
import com.aldxynnnn.droidpilot.core.accessibility.skills.SkillRecorder
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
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
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import com.aldxynnnn.droidpilot.voice.VoiceSummarySpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Container dependensi manual untuk seluruh aplikasi.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val useMockAiFlag = AtomicBoolean(false)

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
        )
    }
}
