package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Klien jaringan LLM berbasis OkHttp + Kotlinx Serialization untuk tiga mode:
 * - [LlmMode.MANAGED_PROXY] (default siap pakai tanpa API key di APK)
 * - [LlmMode.BYOK_GEMINI] (Google Gemini REST API langsung)
 * - [LlmMode.BYOK_OPENAI_COMPATIBLE] (Groq / OpenRouter / endpoint lokal Ollama)
 */
class LlmClient(
    client: OkHttpClient = defaultOkHttpClient(),
    sleeper: suspend (Long) -> Unit = { delay(it) },
) : AgentPlanner {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val requestBuilder = LlmRequestBuilder(json)
    private val responseParser = LlmResponseParser(json)
    private val transport = LlmHttpTransport(client, sleeper, responseParser)

    override suspend fun planNextAction(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse = planNextActionWithContext(config, goal, screen, history, currentStep, maxSteps, null)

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
                goal = requestBuilder.composeProxyGoal(goal = goal, failureContext = failureContext),
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
            )
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                systemPrompt = PromptBuilder.SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildUserPrompt(goal, screen, history, currentStep, maxSteps, failureContext),
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                systemPrompt = PromptBuilder.SYSTEM_PROMPT,
                userPrompt = PromptBuilder.buildUserPrompt(goal, screen, history, currentStep, maxSteps, failureContext),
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
            LlmMode.MANAGED_PROXY -> planViaManagedProxy(
                config = config,
                goal = requestBuilder.composeProxyGoal("[VISION SET-OF-MARK] ${goal.trim()}", failureContext),
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
                visionPayload = visionPayload,
            )
            LlmMode.BYOK_GEMINI -> planViaGemini(config, PromptBuilder.VISION_SYSTEM_PROMPT, visionUserPrompt, visionPayload)
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(config, PromptBuilder.VISION_SYSTEM_PROMPT, visionUserPrompt, visionPayload)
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

    internal fun resolveRetryDelayMs(retryAfterHeader: String?, rawBody: String): Long =
        transport.resolveRetryDelayMs(retryAfterHeader, rawBody)

    private suspend fun planViaManagedProxy(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
        visionPayload: VisionCapturePayload? = null,
    ): LlmPlanResponse {
        val normalizedUrl = transport.validateProxyUrl(config.proxyUrl)
        val request = requestBuilder.buildProxyPlanRequest(
            normalizedUrl, config, goal, screen, history, currentStep, maxSteps, visionPayload,
        )
        val result = transport.executeHttpWithRetry(
            request = request,
            isNonRetryable429 = responseParser::isDailyQuotaExceeded,
        )
        if (result.statusCode == 429) {
            val (quotaMsg, resetAt) = responseParser.extractQuotaExceededDetails(result.body)
            throw LlmClientException.QuotaExceededException(quotaMsg, resetAt)
        }
        if (result.statusCode !in 200..299) {
            val detail = responseParser.extractErrorMessage(result.body) ?: "HTTP ${result.statusCode}"
            throw LlmClientException.NetworkException("Managed Proxy mengembalikan error (${result.statusCode}): $detail")
        }
        return LlmPlanResponse(
            action = AgentActionParser.parse(result.body),
            remainingDailyQuota = result.remainingQuota,
            latencyMs = result.latencyMs,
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
        val request = requestBuilder.buildGeminiRequest(apiKey, model, systemPrompt, userPrompt, visionPayload)
        val result = transport.executeHttpWithRetry(request)
        if (result.statusCode !in 200..299) {
            val detail = responseParser.extractErrorMessage(result.body) ?: "HTTP ${result.statusCode}"
            throw LlmClientException.NetworkException("Gemini API error (${result.statusCode}): $detail")
        }
        val candidateText = responseParser.extractGeminiCandidateText(result.body)
        return LlmPlanResponse(action = AgentActionParser.parse(candidateText), latencyMs = result.latencyMs)
    }

    private suspend fun planViaOpenAiCompatible(
        config: LlmProviderConfig,
        systemPrompt: String,
        userPrompt: String,
        visionPayload: VisionCapturePayload? = null,
    ): LlmPlanResponse {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!transport.isValidHttpUrl(baseUrl)) {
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
        var result = transport.executeHttpWithRetry(
            requestBuilder.buildOpenAiChatRequest(
                baseUrl, apiKey, model, systemPrompt, userPrompt, includeResponseFormat, useMaxCompletionTokens, visionPayload,
            ),
        )
        var adjustments = 0
        while (result.statusCode == 400 && adjustments < 2) {
            adjustments++
            when {
                includeResponseFormat && responseParser.shouldRetryWithoutResponseFormat(result.body) ->
                    includeResponseFormat = false
                !useMaxCompletionTokens && responseParser.shouldRetryWithMaxCompletionTokens(result.body) ->
                    useMaxCompletionTokens = true
                else -> break
            }
            result = transport.executeHttpWithRetry(
                requestBuilder.buildOpenAiChatRequest(
                    baseUrl, apiKey, model, systemPrompt, userPrompt, includeResponseFormat, useMaxCompletionTokens, visionPayload,
                ),
            )
        }
        if (result.statusCode !in 200..299) {
            val detail = responseParser.extractErrorMessage(result.body) ?: "HTTP ${result.statusCode}"
            throw LlmClientException.NetworkException("Provider OpenAI-Compatible error (${result.statusCode}): $detail")
        }
        val contentText = responseParser.extractOpenAiContentText(result.body)
        return LlmPlanResponse(action = AgentActionParser.parse(contentText), latencyMs = result.latencyMs)
    }

    private suspend fun testManagedProxy(config: LlmProviderConfig): ConnectionTestResult {
        val normalizedUrl = try {
            transport.validateProxyUrl(config.proxyUrl)
        } catch (e: LlmClientException.ConfigurationException) {
            return ConnectionTestResult.Failure(e.message)
        }
        val req = Request.Builder().url("$normalizedUrl/health").get().apply {
            if (config.deviceId.isNotBlank()) header("X-Device-Id", config.deviceId.trim())
        }.build()
        return transport.executePing(req) { code, latencyMs, remainingQuota, body ->
            if (code in 200..299) {
                val parsedRemaining = remainingQuota ?: responseParser.extractIntField(body, "remaining")
                val quotaText = parsedRemaining?.let { " • Sisa kuota harian: $it" }.orEmpty()
                ConnectionTestResult.Success("Managed Proxy terhubung ($code)$quotaText", latencyMs, parsedRemaining)
            } else {
                val suffix = responseParser.extractErrorMessage(body)?.let { " ($it)" }.orEmpty()
                ConnectionTestResult.Failure("Proxy merespons HTTP $code$suffix")
            }
        }
    }

    private suspend fun testGemini(config: LlmProviderConfig): ConnectionTestResult {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) return ConnectionTestResult.Failure("API Key Google Gemini belum diisi")
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_GEMINI_MODEL }
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$encodedModel")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()
        return transport.executePing(req) { code, latencyMs, _, _ ->
            when {
                code in 200..299 -> ConnectionTestResult.Success("Google Gemini ($model) siap digunakan", latencyMs)
                code == 401 || code == 403 -> ConnectionTestResult.Failure("API Key Gemini ditolak (HTTP $code)")
                code == 404 -> ConnectionTestResult.Failure("Model '$model' tidak ditemukan (HTTP 404)")
                else -> ConnectionTestResult.Failure("Gemini API merespons HTTP $code")
            }
        }
    }

    private suspend fun testOpenAiCompatible(config: LlmProviderConfig): ConnectionTestResult {
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!transport.isValidHttpUrl(baseUrl)) {
            return ConnectionTestResult.Failure("Base URL harus diawali http:// atau https://")
        }
        val apiKey = config.apiKey.trim()
        val isLocalEndpoint = LlmProviderConfig.isLocalEmulatorEndpoint(baseUrl)
        if (apiKey.isBlank() && !isLocalEndpoint) {
            return ConnectionTestResult.Failure("API Key provider belum diisi")
        }
        val req = Request.Builder().url("$baseUrl/models").get().apply {
            if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey")
        }.build()
        return transport.executePing(req) { code, latencyMs, _, _ ->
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
                    ConnectionTestResult.Success(label, latencyMs)
                }
                code == 401 || code == 403 -> ConnectionTestResult.Failure("API Key ditolak oleh provider (HTTP $code)")
                else -> ConnectionTestResult.Failure("Provider merespons HTTP $code")
            }
        }
    }

    companion object {
        internal const val MIN_OPENAI_MAX_TOKENS = 1536
        internal const val MAX_PROXY_GOAL_LENGTH = 1_950
        internal const val MAX_PROXY_VISION_MARKS = 64

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
