package com.aldxynnnn.droidpilot.core.agent.planner

import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload

/**
 * Router abstraksi modul `planner`:
 * Memilih [MockAiProvider] (khusus build DEBUG saat mode mock aktif) atau [realPlanner] (Managed Proxy / BYOK).
 */
class RoutingAgentPlanner(
    private val realPlanner: AgentPlanner,
    private val mockPlanner: AgentPlanner = MockAiProvider(),
    private val isDebugBuild: Boolean = false,
    private val isMockEnabled: () -> Boolean = { false },
) : AgentPlanner {

    private fun activePlanner(): AgentPlanner {
        return if (isDebugBuild && isMockEnabled()) mockPlanner else realPlanner
    }

    override suspend fun planNextAction(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse = activePlanner().planNextAction(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
    )

    override suspend fun planNextActionWithContext(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse = activePlanner().planNextActionWithContext(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = failureContext,
    )

    override suspend fun planNextActionWithVision(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse = activePlanner().planNextActionWithVision(
        config = config,
        goal = goal,
        screen = screen,
        visionPayload = visionPayload,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = failureContext,
    )
}
