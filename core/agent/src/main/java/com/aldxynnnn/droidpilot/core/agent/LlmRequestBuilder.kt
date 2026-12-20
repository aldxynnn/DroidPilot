package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pembangun payload HTTP untuk Managed Proxy, Google Gemini REST API, dan endpoint OpenAI-Compatible.
 */
internal class LlmRequestBuilder(
    private val json: Json,
) {
    @Serializable
    private data class ProxyVisionMark(
        val markId: Int,
        val label: String? = null,
        val bounds: List<Int> = emptyList(),
        val centerX: Int? = null,
        val centerY: Int? = null,
        val sourceNodeId: Int? = null,
        val isSyntheticGrid: Boolean = false,
    )

    @Serializable
    private data class ProxyPlanRequest(
        val goal: String,
        val screen: CompressedScreen,
        val history: List<StepHistoryItem>,
        val currentStep: Int,
        val maxSteps: Int,
        val visionImageBase64: String? = null,
        val visionMimeType: String? = null,
        val visionMarks: List<ProxyVisionMark>? = null,
    )

    fun buildProxyPlanRequest(
        normalizedUrl: String,
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        visionPayload: VisionCapturePayload? = null,
    ): Request {
        val safeGoal = sanitizeProxyGoal(goal)
        val hasVisionImage = !visionPayload?.imageBase64.isNullOrBlank()
        val proxyVisionMarks = visionPayload?.marks
            ?.takeIf { it.isNotEmpty() }
            ?.take(LlmClient.MAX_PROXY_VISION_MARKS)
            ?.map { mark ->
                ProxyVisionMark(
                    markId = mark.markId,
                    label = mark.label?.trim()?.take(64),
                    bounds = mark.bounds,
                    centerX = if (mark.hasValidBounds) mark.centerX else null,
                    centerY = if (mark.hasValidBounds) mark.centerY else null,
                    sourceNodeId = mark.sourceNodeId,
                    isSyntheticGrid = mark.isSyntheticGrid,
                )
            }
        val payload = ProxyPlanRequest(
            goal = safeGoal,
            screen = screen,
            history = history.takeLast(PromptBuilder.MAX_HISTORY_STEPS),
            currentStep = currentStep,
            maxSteps = maxSteps,
            visionImageBase64 = if (hasVisionImage) visionPayload?.imageBase64 else null,
            visionMimeType = if (hasVisionImage) visionPayload?.mimeType else null,
            visionMarks = proxyVisionMarks,
        )
        val requestBuilder = Request.Builder()
            .url("$normalizedUrl/v1/plan")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
        if (config.deviceId.isNotBlank()) {
            requestBuilder.header("X-Device-Id", config.deviceId.trim())
        }
        return requestBuilder.build()
    }

    fun buildGeminiRequest(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        visionPayload: VisionCapturePayload? = null,
    ): Request {
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())
        val requestPayload = buildJsonObject {
            put(
                "system_instruction",
                buildJsonObject {
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) })
                },
            )
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", userPrompt) })
                                    if (visionPayload != null && visionPayload.imageBase64.isNotBlank()) {
                                        add(
                                            buildJsonObject {
                                                put(
                                                    "inline_data",
                                                    buildJsonObject {
                                                        put("mime_type", visionPayload.mimeType)
                                                        put("data", visionPayload.imageBase64)
                                                    },
                                                )
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", 0.1)
                    put("responseMimeType", "application/json")
                    if (model.trim().lowercase().startsWith("gemini-3")) {
                        put(
                            "thinkingConfig",
                            buildJsonObject {
                                put("thinkingLevel", "LOW")
                            },
                        )
                    }
                },
            )
        }
        return Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(requestPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    fun buildOpenAiChatRequest(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        includeResponseFormat: Boolean,
        useMaxCompletionTokens: Boolean,
        visionPayload: VisionCapturePayload? = null,
    ): Request {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.1)
            if (useMaxCompletionTokens) {
                put("max_completion_tokens", LlmClient.MIN_OPENAI_MAX_TOKENS)
            } else {
                put("max_tokens", LlmClient.MIN_OPENAI_MAX_TOKENS)
            }
            if (includeResponseFormat) {
                put("response_format", buildJsonObject { put("type", "json_object") })
            }
            put(
                "messages",
                buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                    add(
                        buildJsonObject {
                            put("role", "user")
                            if (visionPayload != null && visionPayload.imageBase64.isNotBlank()) {
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(buildJsonObject { put("type", "text"); put("text", userPrompt) })
                                        add(
                                            buildJsonObject {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    buildJsonObject {
                                                        put("url", "data:${visionPayload.mimeType};base64,${visionPayload.imageBase64}")
                                                        put("detail", "low")
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            } else {
                                put("content", userPrompt)
                            }
                        },
                    )
                },
            )
        }
        val requestBuilder = Request.Builder()
            .url("$baseUrl/chat/completions")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer $apiKey")
        }
        return requestBuilder.build()
    }

    fun composeProxyGoal(
        goal: String,
        failureContext: String? = null,
        maxLength: Int = LlmClient.MAX_PROXY_GOAL_LENGTH,
    ): String {
        val cleanGoal = goal.trim()
        val cleanContext = failureContext?.trim().orEmpty()
        if (cleanContext.isEmpty()) {
            return sanitizeProxyGoal(cleanGoal, maxLength)
        }
        val combined = "$cleanGoal\n\n[$cleanContext]"
        if (combined.length <= maxLength) {
            return combined
        }
        val wrapperOverhead = 4 // "\n\n[]"
        val maxContextBudget = (maxLength / 2).coerceAtMost(900)
        val trimmedContext = cleanContext.take(maxContextBudget)
        val goalBudget = (maxLength - trimmedContext.length - wrapperOverhead).coerceAtLeast(1)
        val trimmedGoal = cleanGoal.take(goalBudget)
        return sanitizeProxyGoal("$trimmedGoal\n\n[$trimmedContext]", maxLength)
    }

    fun sanitizeProxyGoal(
        rawGoal: String,
        maxLength: Int = LlmClient.MAX_PROXY_GOAL_LENGTH,
    ): String {
        val trimmed = rawGoal.trim()
        val candidate = if (trimmed.isNotEmpty()) trimmed else rawGoal
        return candidate.take(maxLength)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
