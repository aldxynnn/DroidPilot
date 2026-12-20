package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload

data class LlmPlanResponse(
    val action: AgentAction,
    val remainingDailyQuota: Int? = null,
    val latencyMs: Long = 0L,
)

sealed class LlmClientException(
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class QuotaExceededException(
        message: String,
        val resetAt: String? = null,
    ) : LlmClientException(message)

    class ConfigurationException(message: String) : LlmClientException(message)

    class NetworkException(
        message: String,
        cause: Throwable? = null,
    ) : LlmClientException(message, cause)

    class ParseException(
        message: String,
        cause: Throwable? = null,
    ) : LlmClientException(message, cause)
}

interface AgentPlanner {
    suspend fun planNextAction(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse

    suspend fun planNextActionWithContext(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
    ): LlmPlanResponse = planNextAction(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
    )

    suspend fun planNextActionWithVision(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
    ): LlmPlanResponse = planNextActionWithContext(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = failureContext,
    )
}
