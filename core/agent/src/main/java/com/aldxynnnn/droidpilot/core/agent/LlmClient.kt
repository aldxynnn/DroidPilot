package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    suspend fun planGuidance(
        config: LlmProviderConfig,
        question: String,
        screen: CompressedScreen,
    ): LlmPlanResponse = planNextAction(
        config = config,
        goal = "[CO-PILOT GUIDE] $question",
        screen = screen,
        history = emptyList(),
        currentStep = 1,
        maxSteps = 1,
    )

    suspend fun planResearchNextAction(
        config: LlmProviderConfig,
        query: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        workingMemoryContext: String,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String? = null,
    ): LlmPlanResponse = planNextActionWithContext(
        config = config,
        goal = "[RESEARCH COMPARE] $query\n$workingMemoryContext",
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = failureContext,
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

/**
 * Klien jaringan LLM berbasis OkHttp + Kotlinx Serialization untuk tiga mode:
 * - [LlmMode.MANAGED_PROXY] (default siap pakai tanpa API key di APK)
 * - [LlmMode.BYOK_GEMINI] (Google Gemini REST API langsung)
 * - [LlmMode.BYOK_OPENAI_COMPATIBLE] (Groq / OpenRouter / endpoint OpenAI-compatible)
 */
class LlmClient(
    private val client: OkHttpClient = defaultOkHttpClient(),
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) : AgentPlanner {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun planNextAction(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse = planNextActionWithContext(
        config = config,
        goal = goal,
        screen = screen,
        history = history,
        currentStep = currentStep,
        maxSteps = maxSteps,
        failureContext = null,
    )

    override suspend fun planNextActionWithContext(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse = withContext(Dispatchers.IO) {
        when (config.mode) {
            LlmMode.MANAGED_PROXY -> planViaManagedProxy(
                config = config,
                goal = composeProxyGoal(goal = goal, failureContext = failureContext),
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
            )
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                systemPrompt = PromptBuilder.SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildUserPrompt(
                    goal = goal,
                    screen = screen,
                    history = history,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    failureContext = failureContext,
                ),
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                systemPrompt = PromptBuilder.SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildUserPrompt(
                    goal = goal,
                    screen = screen,
                    history = history,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    failureContext = failureContext,
                ),
            )
        }
    }

    override suspend fun planGuidance(
        config: LlmProviderConfig,
        question: String,
        screen: CompressedScreen,
    ): LlmPlanResponse = withContext(Dispatchers.IO) {
        when (config.mode) {
            LlmMode.MANAGED_PROXY -> {
                val guideGoal = "[CO-PILOT GUIDE MODE - DO NOT AUTO-ACT] " +
                    "Answer the user's question concisely in 'text', put a short AR tooltip label in 'thought', " +
                    "and set 'targetNodeId' to the UI node to highlight (or null if none). Question: ${question.trim()}"
                planViaManagedProxy(
                    config = config,
                    goal = guideGoal.take(1_800),
                    screen = screen,
                    history = emptyList(),
                    currentStep = 1,
                    maxSteps = 1,
                )
            }
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                systemPrompt = PromptBuilder.COPILOT_SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildCopilotUserPrompt(question, screen),
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                systemPrompt = PromptBuilder.COPILOT_SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildCopilotUserPrompt(question, screen),
            )
        }
    }

    override suspend fun planResearchNextAction(
        config: LlmProviderConfig,
        query: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        workingMemoryContext: String,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse = withContext(Dispatchers.IO) {
        when (config.mode) {
            LlmMode.MANAGED_PROXY -> {
                val researchGoal = buildString {
                    append("[RESEARCH COMPARE MODE] Collect and compare options for: ")
                    append(query.trim())
                    append(". When ready, return DONE with 'text' as compact JSON: ")
                    append("""{"topPickTitle":"...","recommendationSummary":"...","findings":[{"title":"...","sourceApp":"...","primaryMetric":"...","rating":"4.9","highlights":["..."],"deepLinkOrPackage":"...","isTopPick":true}]}""")
                    if (workingMemoryContext.isNotBlank()) {
                        append("\n").append(workingMemoryContext.take(650))
                    }
                    if (!failureContext.isNullOrBlank()) {
                        append("\n[").append(failureContext.take(350)).append("]")
                    }
                }
                planViaManagedProxy(
                    config = config,
                    goal = researchGoal.take(1_850),
                    screen = screen,
                    history = history,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                )
            }
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                systemPrompt = PromptBuilder.RESEARCH_SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildResearchUserPrompt(
                    query = query,
                    screen = screen,
                    history = history,
                    workingMemoryContext = workingMemoryContext,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    failureContext = failureContext,
                ),
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                systemPrompt = PromptBuilder.RESEARCH_SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildResearchUserPrompt(
                    query = query,
                    screen = screen,
                    history = history,
                    workingMemoryContext = workingMemoryContext,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    failureContext = failureContext,
                ),
            )
        }
    }

    override suspend fun planNextActionWithVision(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        visionPayload: VisionCapturePayload,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        failureContext: String?,
    ): LlmPlanResponse = withContext(Dispatchers.IO) {
        val visionUserPrompt = PromptBuilder.buildVisionUserPrompt(
            goal = goal,
            screen = screen,
            visionPayload = visionPayload,
            history = history,
            currentStep = currentStep,
            maxSteps = maxSteps,
            failureContext = failureContext,
        )
        when (config.mode) {
            LlmMode.MANAGED_PROXY -> {
                val visionGoal = composeProxyGoal(
                    goal = "[VISION SET-OF-MARK] ${goal.trim()}",
                    failureContext = failureContext,
                )
                planViaManagedProxy(
                    config = config,
                    goal = visionGoal,
                    screen = screen,
                    history = history,
                    currentStep = currentStep,
                    maxSteps = maxSteps,
                    visionPayload = visionPayload,
                )
            }
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                systemPrompt = PromptBuilder.VISION_SYSTEM_PROMPT,
                userPrompt = visionUserPrompt,
                visionPayload = visionPayload,
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                systemPrompt = PromptBuilder.VISION_SYSTEM_PROMPT,
                userPrompt = visionUserPrompt,
                visionPayload = visionPayload,
            )
        }
    }

    suspend fun testConnection(config: LlmProviderConfig): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            when (config.mode) {
                LlmMode.MANAGED_PROXY -> testManagedProxy(config)
                LlmMode.BYOK_GEMINI -> testGemini(config)
                LlmMode.BYOK_OPENAI_COMPATIBLE -> testOpenAiCompatible(config)
            }
        }

    private suspend fun planViaManagedProxy(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        visionPayload: VisionCapturePayload? = null,
    ): LlmPlanResponse {
        val normalizedUrl = validateProxyUrl(config.proxyUrl)
        val safeGoal = sanitizeProxyGoal(goal)
        val hasVisionImage = !visionPayload?.imageBase64.isNullOrBlank()
        val proxyVisionMarks = visionPayload?.marks
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_PROXY_VISION_MARKS)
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
        val bodyJson = json.encodeToString(payload)
        val requestBuilder = Request.Builder()
            .url("$normalizedUrl/v1/plan")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
        if (config.deviceId.isNotBlank()) {
            requestBuilder.header("X-Device-Id", config.deviceId.trim())
        }

        val result = executeHttpWithRetry(
            request = requestBuilder.build(),
            isNonRetryable429 = { body -> isDailyQuotaExceeded(body) },
        )
        val statusCode = result.statusCode
        val rawBody = result.body
        val remainingQuota = result.remainingQuota
        val latencyMs = result.latencyMs
        if (statusCode == 429) {
            val (quotaMsg, resetAt) = extractQuotaExceededDetails(rawBody)
            throw LlmClientException.QuotaExceededException(
                message = quotaMsg,
                resetAt = resetAt,
            )
        }
        if (statusCode !in 200..299) {
            val detail = extractErrorMessage(rawBody) ?: "HTTP $statusCode"
            throw LlmClientException.NetworkException(
                "Managed Proxy mengembalikan error ($statusCode): $detail",
            )
        }

        val action = AgentActionParser.parse(rawBody)
        return LlmPlanResponse(
            action = action,
            remainingDailyQuota = remainingQuota,
            latencyMs = latencyMs,
        )
    }

    private suspend fun planViaGemini(
        config: LlmProviderConfig,
        systemPrompt: String,
        userPrompt: String,
        visionPayload: VisionCapturePayload? = null,
    ): LlmPlanResponse {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            throw LlmClientException.ConfigurationException("API Key Google Gemini belum diisi.")
        }
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_GEMINI_MODEL }
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())

        val requestPayload = buildJsonObject {
            put(
                "system_instruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", systemPrompt) })
                        },
                    )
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
                },
            )
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(requestPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val result = executeHttpWithRetry(request)
        val statusCode = result.statusCode
        val rawBody = result.body
        val latencyMs = result.latencyMs
        if (statusCode !in 200..299) {
            val detail = extractErrorMessage(rawBody) ?: "HTTP $statusCode"
            throw LlmClientException.NetworkException("Gemini API error ($statusCode): $detail")
        }

        val candidateText = extractGeminiCandidateText(rawBody)
        val action = AgentActionParser.parse(candidateText)
        return LlmPlanResponse(
            action = action,
            remainingDailyQuota = null,
            latencyMs = latencyMs,
        )
    }

    private suspend fun planViaOpenAiCompatible(
        config: LlmProviderConfig,
        systemPrompt: String,
        userPrompt: String,
        visionPayload: VisionCapturePayload? = null,
    ): LlmPlanResponse {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(baseUrl)) {
            throw LlmClientException.ConfigurationException("Base URL harus diawali http:// atau https://.")
        }
        val apiKey = config.apiKey.trim()
        val isLocalEndpoint = LlmProviderConfig.isLocalEmulatorEndpoint(baseUrl)
        if (apiKey.isBlank() && !isLocalEndpoint) {
            throw LlmClientException.ConfigurationException("API Key provider OpenAI-Compatible belum diisi.")
        }
        val model = config.modelName.trim().ifBlank {
            if (isLocalEndpoint) LlmProviderConfig.EMULATOR_OLLAMA_MODEL else LlmProviderConfig.DEFAULT_OPENAI_MODEL
        }

        var includeResponseFormat = true
        var useMaxCompletionTokens = false
        var result = executeOpenAiChatCompletion(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            includeResponseFormat = includeResponseFormat,
            useMaxCompletionTokens = useMaxCompletionTokens,
            visionPayload = visionPayload,
        )

        var adjustments = 0
        while (result.statusCode == 400 && adjustments < 2) {
            adjustments++
            when {
                includeResponseFormat && shouldRetryWithoutResponseFormat(result.body) -> {
                    includeResponseFormat = false
                }
                !useMaxCompletionTokens && shouldRetryWithMaxCompletionTokens(result.body) -> {
                    useMaxCompletionTokens = true
                }
                else -> break
            }
            result = executeOpenAiChatCompletion(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                includeResponseFormat = includeResponseFormat,
                useMaxCompletionTokens = useMaxCompletionTokens,
                visionPayload = visionPayload,
            )
        }

        if (result.statusCode !in 200..299) {
            val detail = extractErrorMessage(result.body) ?: "HTTP ${result.statusCode}"
            throw LlmClientException.NetworkException(
                "Provider OpenAI-Compatible error (${result.statusCode}): $detail",
            )
        }

        val contentText = extractOpenAiContentText(result.body)
        val action = AgentActionParser.parse(contentText)
        return LlmPlanResponse(
            action = action,
            remainingDailyQuota = null,
            latencyMs = result.latencyMs,
        )
    }

    private suspend fun executeOpenAiChatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        includeResponseFormat: Boolean,
        useMaxCompletionTokens: Boolean = false,
        visionPayload: VisionCapturePayload? = null,
    ): HttpCallResult {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.1)
            if (useMaxCompletionTokens) {
                put("max_completion_tokens", MIN_OPENAI_MAX_TOKENS)
            } else {
                put("max_tokens", MIN_OPENAI_MAX_TOKENS)
            }
            if (includeResponseFormat) {
                put(
                    "response_format",
                    buildJsonObject {
                        put("type", "json_object")
                    },
                )
            }
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            if (visionPayload != null && visionPayload.imageBase64.isNotBlank()) {
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("type", "text")
                                                put("text", userPrompt)
                                            },
                                        )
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

        return executeHttpWithRetry(requestBuilder.build())
    }

    private suspend fun testManagedProxy(config: LlmProviderConfig): ConnectionTestResult {
        val normalizedUrl = try {
            validateProxyUrl(config.proxyUrl)
        } catch (e: LlmClientException.ConfigurationException) {
            return ConnectionTestResult.Failure(e.message)
        }

        val requestBuilder = Request.Builder()
            .url("$normalizedUrl/health")
            .get()
        if (config.deviceId.isNotBlank()) {
            requestBuilder.header("X-Device-Id", config.deviceId.trim())
        }

        return executePing(requestBuilder.build()) { code, latencyMs, remainingQuota, body ->
            if (code in 200..299) {
                val parsedRemaining = remainingQuota ?: extractIntField(body, "remaining")
                val quotaText = parsedRemaining?.let { " • Sisa kuota harian: $it" }.orEmpty()
                ConnectionTestResult.Success(
                    message = "Managed Proxy terhubung ($code)$quotaText",
                    latencyMs = latencyMs,
                    remainingDailyQuota = parsedRemaining,
                )
            } else {
                val detail = extractErrorMessage(body)
                val suffix = if (detail != null) " ($detail)" else ""
                ConnectionTestResult.Failure("Proxy merespons HTTP $code$suffix")
            }
        }
    }

    private suspend fun testGemini(config: LlmProviderConfig): ConnectionTestResult {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            return ConnectionTestResult.Failure("API Key Google Gemini belum diisi")
        }
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_GEMINI_MODEL }
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

        return executePing(request) { code, latencyMs, _, _ ->
            when {
                code in 200..299 -> ConnectionTestResult.Success(
                    message = "Google Gemini ($model) siap digunakan",
                    latencyMs = latencyMs,
                )
                code == 401 || code == 403 -> ConnectionTestResult.Failure(
                    "API Key Gemini ditolak (HTTP $code)",
                )
                code == 404 -> ConnectionTestResult.Failure(
                    "Model '$model' tidak ditemukan (HTTP 404)",
                )
                else -> ConnectionTestResult.Failure("Gemini API merespons HTTP $code")
            }
        }
    }

    private suspend fun testOpenAiCompatible(config: LlmProviderConfig): ConnectionTestResult {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(baseUrl)) {
            return ConnectionTestResult.Failure("Base URL harus diawali http:// atau https://")
        }
        val apiKey = config.apiKey.trim()
        val isLocalEndpoint = LlmProviderConfig.isLocalEmulatorEndpoint(baseUrl)
        if (apiKey.isBlank() && !isLocalEndpoint) {
            return ConnectionTestResult.Failure("API Key provider belum diisi")
        }

        val requestBuilder = Request.Builder()
            .url("$baseUrl/models")
            .get()
        if (apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer $apiKey")
        }

        return executePing(requestBuilder.build()) { code, latencyMs, _, _ ->
            when {
                code in 200..299 -> {
                    val model = config.modelName.trim().ifBlank {
                        if (isLocalEndpoint) LlmProviderConfig.EMULATOR_OLLAMA_MODEL else LlmProviderConfig.DEFAULT_OPENAI_MODEL
                    }
                    val label = if (isLocalEndpoint) {
                        "Endpoint Lokal Emulator terhubung ($model)"
                    } else {
                        "Endpoint OpenAI-Compatible terhubung ($model)"
                    }
                    ConnectionTestResult.Success(
                        message = label,
                        latencyMs = latencyMs,
                    )
                }
                code == 401 || code == 403 -> ConnectionTestResult.Failure(
                    "API Key ditolak oleh provider (HTTP $code)",
                )
                else -> ConnectionTestResult.Failure("Provider merespons HTTP $code")
            }
        }
    }

    private fun validateProxyUrl(rawProxyUrl: String): String {
        val normalizedUrl = rawProxyUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(normalizedUrl)) {
            throw LlmClientException.ConfigurationException(
                "URL Proxy harus diawali http:// atau https://",
            )
        }
        if (normalizedUrl.contains("example.workers.dev", ignoreCase = true)) {
            throw LlmClientException.ConfigurationException(
                "URL Proxy default belum dikonfigurasi. Isi URL Worker Anda di Settings atau beralih ke mode BYOK.",
            )
        }
        return normalizedUrl
    }

    private fun extractGeminiCandidateText(rawBody: String): String {
        val root = parseJsonObjectOrNull(rawBody)
            ?: throw LlmClientException.ParseException("Respons Gemini tidak valid JSON.")
        val candidates = root["candidates"] as? JsonArray
        val firstCandidate = candidates?.firstOrNull() as? JsonObject
        val content = firstCandidate?.get("content") as? JsonObject
        val parts = content?.get("parts") as? JsonArray
            ?: throw LlmClientException.ParseException("Gemini tidak mengembalikan candidate parts.")

        val text = parts.mapNotNull { element ->
            val partObj = element as? JsonObject ?: return@mapNotNull null
            val isThought = (partObj["thought"] as? JsonPrimitive)?.booleanOrNull == true
            if (isThought) return@mapNotNull null
            (partObj["text"] as? JsonPrimitive)?.contentOrNull
        }.joinToString("\n").trim()

        if (text.isEmpty()) {
            throw LlmClientException.ParseException("Respons Gemini tidak memiliki konten teks aksi.")
        }
        return text
    }

    private fun extractOpenAiContentText(rawBody: String): String {
        val root = parseJsonObjectOrNull(rawBody)
            ?: throw LlmClientException.ParseException("Respons OpenAI-Compatible tidak valid JSON.")
        val choices = root["choices"] as? JsonArray
        val firstChoice = choices?.firstOrNull() as? JsonObject
        val message = firstChoice?.get("message") as? JsonObject
            ?: throw LlmClientException.ParseException("Field 'choices[0].message' tidak ditemukan.")

        val contentElement = message["content"]
        val primaryText = when (contentElement) {
            is JsonPrimitive -> contentElement.contentOrNull.orEmpty()
            is JsonArray -> contentElement.mapNotNull { item ->
                (item as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            }.joinToString("\n")
            else -> contentElement?.toString().orEmpty()
        }.trim()

        if (primaryText.isNotEmpty()) {
            return primaryText
        }

        val reasoningFallback = listOf("reasoning_content", "reasoning")
            .firstNotNullOfOrNull { key ->
                (message[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.contains('{') }
            }

        if (!reasoningFallback.isNullOrEmpty()) {
            return reasoningFallback
        }

        throw LlmClientException.ParseException("Konten respons model kosong.")
    }

    private fun extractQuotaExceededDetails(rawBody: String): Pair<String, String?> {
        val obj = parseJsonObjectOrNull(rawBody)
        val serverMsg = obj?.get("message")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val resetAt = obj?.get("resetAt")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val friendlyMessage = serverMsg
            ?: "Kuota gratis harian sudah habis (HTTP 429). Silakan tunggu besok atau beralih ke mode BYOK di Settings untuk penggunaan tanpa batas."
        return friendlyMessage to resetAt
    }

    private fun extractErrorMessage(rawBody: String): String? {
        val obj = parseJsonObjectOrNull(rawBody) ?: return rawBody.trim().take(200).ifEmpty { null }
        val directMsg = (obj["message"] as? JsonPrimitive)?.contentOrNull
        if (!directMsg.isNullOrBlank()) return directMsg

        val nestedError = obj["error"]
        if (nestedError is JsonObject) {
            val nestedMsg = (nestedError["message"] as? JsonPrimitive)?.contentOrNull
            if (!nestedMsg.isNullOrBlank()) return nestedMsg
        } else if (nestedError is JsonPrimitive) {
            val errStr = nestedError.contentOrNull
            if (!errStr.isNullOrBlank()) return errStr
        }
        return null
    }

    private fun extractIntField(rawBody: String, key: String): Int? {
        val obj = parseJsonObjectOrNull(rawBody) ?: return null
        return (obj[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
    }

    private fun shouldRetryWithoutResponseFormat(rawBody: String): Boolean {
        return RESPONSE_FORMAT_FALLBACK_KEYWORDS.any { keyword ->
            rawBody.contains(keyword, ignoreCase = true)
        }
    }

    private fun shouldRetryWithMaxCompletionTokens(rawBody: String): Boolean {
        return rawBody.contains("max_completion_tokens", ignoreCase = true) ||
            (rawBody.contains("max_tokens", ignoreCase = true) && rawBody.contains("unsupported", ignoreCase = true))
    }

    private fun parseJsonObjectOrNull(rawBody: String): JsonObject? {
        return try {
            json.parseToJsonElement(rawBody).jsonObject
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun executeHttpWithRetry(
        request: Request,
        isNonRetryable429: (String) -> Boolean = { false },
    ): HttpCallResult {
        var attempt = 0
        while (true) {
            val result = executeHttp(request)
            val isRetryable = result.statusCode == 503 ||
                (result.statusCode == 429 && !isNonRetryable429(result.body))
            if (!isRetryable || attempt >= MAX_RETRY_ATTEMPTS) {
                return result
            }
            val delayMs = resolveRetryDelayMs(result.retryAfterHeader, result.body)
            sleeper(delayMs)
            attempt++
        }
    }

    internal fun resolveRetryDelayMs(retryAfterHeader: String?, rawBody: String): Long {
        val headerSeconds = retryAfterHeader?.trim()?.toDoubleOrNull()
        if (headerSeconds != null && headerSeconds > 0.0) {
            return (headerSeconds * 1_000.0).toLong().coerceIn(1L, MAX_RETRY_DELAY_MS)
        }

        val searchText = extractErrorMessage(rawBody) ?: rawBody
        val contextualMatch = RETRY_CONTEXT_REGEX.find(searchText)
        if (contextualMatch != null) {
            val value = contextualMatch.groupValues[1].toDoubleOrNull()
            val unit = contextualMatch.groupValues[2].lowercase()
            if (value != null && value > 0.0) {
                val ms = if (unit == "ms") value.toLong() else (value * 1_000.0).toLong()
                if (ms > 0L) return ms.coerceIn(1L, MAX_RETRY_DELAY_MS)
            }
        }

        val secondsMatch = RETRY_SECONDS_REGEX.find(searchText)
        if (secondsMatch != null) {
            val seconds = secondsMatch.groupValues[1].toDoubleOrNull()
            if (seconds != null && seconds > 0.0) {
                return (seconds * 1_000.0).toLong().coerceIn(1L, MAX_RETRY_DELAY_MS)
            }
        }

        return DEFAULT_RETRY_DELAY_MS
    }

    private fun isDailyQuotaExceeded(rawBody: String): Boolean {
        val obj = parseJsonObjectOrNull(rawBody) ?: return false
        return (obj["error"] as? JsonPrimitive)?.contentOrNull == "daily_quota_exceeded"
    }

    private suspend fun executeHttp(request: Request): HttpCallResult {
        val startNanos = System.nanoTime()
        return try {
            suspendCancellableCoroutine { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation {
                    runCatching { call.cancel() }
                }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    LlmClientException.NetworkException(
                                        friendlyNetworkErrorMessage(e),
                                        e,
                                    ),
                                )
                            }
                        }

                        override fun onResponse(call: Call, response: Response) {
                            try {
                                response.use { res ->
                                    val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
                                    val remaining = res.header("X-RateLimit-Remaining")?.toIntOrNull()
                                    val retryAfterHeader = res.header("Retry-After")
                                    val bodyString = res.body?.string().orEmpty()
                                    val result = HttpCallResult(
                                        statusCode = res.code,
                                        body = bodyString,
                                        remainingQuota = remaining,
                                        latencyMs = latencyMs,
                                        retryAfterHeader = retryAfterHeader,
                                    )
                                    if (continuation.isActive) {
                                        continuation.resume(result)
                                    }
                                }
                            } catch (e: IOException) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(
                                        LlmClientException.NetworkException(
                                            friendlyNetworkErrorMessage(e),
                                            e,
                                        ),
                                    )
                                }
                            } catch (t: Throwable) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(t)
                                }
                            }
                        }
                    },
                )
            }
        } catch (e: IllegalArgumentException) {
            throw LlmClientException.ConfigurationException(
                "Alamat URL server tidak valid. Periksa format URL di Settings.",
            )
        }
    }

    private suspend fun executePing(
        request: Request,
        onResponse: (code: Int, latencyMs: Long, remainingQuota: Int?, body: String) -> ConnectionTestResult,
    ): ConnectionTestResult {
        return try {
            val result = executeHttp(request)
            onResponse(result.statusCode, result.latencyMs, result.remainingQuota, result.body)
        } catch (e: LlmClientException.NetworkException) {
            ConnectionTestResult.Failure(e.message)
        } catch (e: LlmClientException.ConfigurationException) {
            ConnectionTestResult.Failure(e.message)
        }
    }

    private fun friendlyNetworkErrorMessage(e: IOException): String = when (e) {
        is UnknownHostException ->
            "Tidak dapat menjangkau server AI. Periksa koneksi internet atau URL server di Settings."
        is SocketTimeoutException ->
            "Koneksi ke server AI habis waktu (timeout). Periksa jaringan Anda lalu coba lagi."
        is ConnectException ->
            "Server AI sedang tidak dapat dihubungi. Coba beberapa saat lagi."
        is SSLException ->
            "Koneksi aman (HTTPS) ke server AI gagal. Periksa koneksi atau tanggal perangkat Anda."
        else ->
            "Gangguan jaringan saat menghubungi server AI. Periksa koneksi internet Anda lalu coba lagi."
    }

    private fun isValidHttpUrl(url: String): Boolean {
        return url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true)
    }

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

    private fun composeProxyGoal(
        goal: String,
        failureContext: String? = null,
        maxLength: Int = MAX_PROXY_GOAL_LENGTH,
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

        // Prioritaskan konteks recovery / koreksi suara agar tidak terpotong habis
        val wrapperOverhead = 4 // "\n\n[]"
        val maxContextBudget = (maxLength / 2).coerceAtMost(900)
        val trimmedContext = cleanContext.take(maxContextBudget)
        val goalBudget = (maxLength - trimmedContext.length - wrapperOverhead).coerceAtLeast(1)
        val trimmedGoal = cleanGoal.take(goalBudget)
        return sanitizeProxyGoal("$trimmedGoal\n\n[$trimmedContext]", maxLength)
    }

    private fun sanitizeProxyGoal(
        rawGoal: String,
        maxLength: Int = MAX_PROXY_GOAL_LENGTH,
    ): String {
        val trimmed = rawGoal.trim()
        val candidate = if (trimmed.isNotEmpty()) trimmed else rawGoal
        return candidate.take(maxLength)
    }

    private data class HttpCallResult(
        val statusCode: Int,
        val body: String,
        val remainingQuota: Int?,
        val latencyMs: Long,
        val retryAfterHeader: String? = null,
    )

    companion object {
        internal const val MIN_OPENAI_MAX_TOKENS = 1536
        internal const val MAX_PROXY_GOAL_LENGTH = 1_950
        internal const val MAX_PROXY_VISION_MARKS = 64
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val DEFAULT_RETRY_DELAY_MS = 4_000L
        private const val MAX_RETRY_DELAY_MS = 15_000L
        private val RESPONSE_FORMAT_FALLBACK_KEYWORDS = listOf(
            "failed to validate json",
            "json_validate_failed",
            "failed_generation",
            "response_format",
            "json_object",
            "json mode",
            "json_mode",
            "structured output",
            "could not parse",
        )
        private val RETRY_CONTEXT_REGEX = Regex(
            """(?i)(?:try again in|retry(?:\s+after|\s+in)?|wait(?:\s+for)?|retryDelay["']?\s*[:=]\s*["']?)\s*(\d+(?:\.\d+)?)\s*(ms|seconds?|secs?|s\b)""",
        )
        private val RETRY_SECONDS_REGEX = Regex(
            """(?i)(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s\b)""",
        )

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
