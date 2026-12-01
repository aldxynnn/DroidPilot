package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import kotlinx.coroutines.Dispatchers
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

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
}

/**
 * Klien jaringan LLM berbasis OkHttp + Kotlinx Serialization untuk tiga mode:
 * - [LlmMode.MANAGED_PROXY] (default siap pakai tanpa API key di APK)
 * - [LlmMode.BYOK_GEMINI] (Google Gemini REST API langsung)
 * - [LlmMode.BYOK_OPENAI_COMPATIBLE] (Groq / OpenRouter / endpoint OpenAI-compatible)
 */
class LlmClient(
    private val client: OkHttpClient = defaultOkHttpClient(),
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
    ): LlmPlanResponse = withContext(Dispatchers.IO) {
        when (config.mode) {
            LlmMode.MANAGED_PROXY -> planViaManagedProxy(
                config = config,
                goal = goal,
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
            )
            LlmMode.BYOK_GEMINI -> planViaGemini(
                config = config,
                goal = goal,
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
            )
            LlmMode.BYOK_OPENAI_COMPATIBLE -> planViaOpenAiCompatible(
                config = config,
                goal = goal,
                screen = screen,
                history = history,
                currentStep = currentStep,
                maxSteps = maxSteps,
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

    private fun planViaManagedProxy(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse {
        val normalizedUrl = validateProxyUrl(config.proxyUrl)
        val payload = ProxyPlanRequest(
            goal = goal,
            screen = screen,
            history = history.takeLast(PromptBuilder.MAX_HISTORY_STEPS),
            currentStep = currentStep,
            maxSteps = maxSteps,
        )
        val bodyJson = json.encodeToString(payload)
        val requestBuilder = Request.Builder()
            .url("$normalizedUrl/v1/plan")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
        if (config.deviceId.isNotBlank()) {
            requestBuilder.header("X-Device-Id", config.deviceId.trim())
        }

        val (statusCode, rawBody, remainingQuota, latencyMs) = executeHttp(requestBuilder.build())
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

    private fun planViaGemini(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            throw LlmClientException.ConfigurationException("API Key Google Gemini belum diisi.")
        }
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_GEMINI_MODEL }
        val encodedModel = URLEncoder.encode(model, StandardCharsets.UTF_8.name())
        val userPrompt = PromptBuilder.buildUserPrompt(
            goal = goal,
            screen = screen,
            history = history,
            currentStep = currentStep,
            maxSteps = maxSteps,
        )

        val requestPayload = buildJsonObject {
            put(
                "system_instruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", PromptBuilder.SYSTEM_PROMPT) })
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

        val (statusCode, rawBody, _, latencyMs) = executeHttp(request)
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

    private fun planViaOpenAiCompatible(
        config: LlmProviderConfig,
        goal: String,
        screen: CompressedScreen,
        history: List<StepHistoryItem>,
        currentStep: Int,
        maxSteps: Int,
    ): LlmPlanResponse {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            throw LlmClientException.ConfigurationException("API Key provider OpenAI-Compatible belum diisi.")
        }
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(baseUrl)) {
            throw LlmClientException.ConfigurationException("Base URL harus diawali http:// atau https://.")
        }
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_OPENAI_MODEL }
        val userPrompt = PromptBuilder.buildUserPrompt(
            goal = goal,
            screen = screen,
            history = history,
            currentStep = currentStep,
            maxSteps = maxSteps,
        )

        var result = executeOpenAiChatCompletion(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            userPrompt = userPrompt,
            includeResponseFormat = true,
        )

        if (result.statusCode == 400 && isResponseFormatUnsupportedError(result.body)) {
            result = executeOpenAiChatCompletion(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                userPrompt = userPrompt,
                includeResponseFormat = false,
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

    private fun executeOpenAiChatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        userPrompt: String,
        includeResponseFormat: Boolean,
    ): HttpCallResult {
        val payload = buildJsonObject {
            put("model", model)
            put("temperature", 0.1)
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
                            put("content", PromptBuilder.SYSTEM_PROMPT)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", userPrompt)
                        },
                    )
                },
            )
        }

        val request = Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return executeHttp(request)
    }

    private fun testManagedProxy(config: LlmProviderConfig): ConnectionTestResult {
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

    private fun testGemini(config: LlmProviderConfig): ConnectionTestResult {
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

    private fun testOpenAiCompatible(config: LlmProviderConfig): ConnectionTestResult {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            return ConnectionTestResult.Failure("API Key provider belum diisi")
        }
        val baseUrl = config.baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(baseUrl)) {
            return ConnectionTestResult.Failure("Base URL harus diawali http:// atau https://")
        }

        val request = Request.Builder()
            .url("$baseUrl/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()

        return executePing(request) { code, latencyMs, _, _ ->
            when {
                code in 200..299 -> {
                    val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_OPENAI_MODEL }
                    ConnectionTestResult.Success(
                        message = "Endpoint OpenAI-Compatible terhubung ($model)",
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
                "URL Proxy masih placeholder ($normalizedUrl). Deploy folder proxy/ lalu isi URL Worker Anda atau atur DEFAULT_PROXY_URL di local.properties.",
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
            ?: throw LlmClientException.ParseException("Field 'message.content' kosong.")

        val text = when (contentElement) {
            is JsonPrimitive -> contentElement.contentOrNull.orEmpty()
            is JsonArray -> contentElement.mapNotNull { item ->
                (item as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            }.joinToString("\n")
            else -> contentElement.toString()
        }.trim()

        if (text.isEmpty()) {
            throw LlmClientException.ParseException("Konten respons model kosong.")
        }
        return text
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

    private fun isResponseFormatUnsupportedError(rawBody: String): Boolean {
        return rawBody.contains("response_format", ignoreCase = true) ||
            rawBody.contains("json_object", ignoreCase = true)
    }

    private fun parseJsonObjectOrNull(rawBody: String): JsonObject? {
        return try {
            json.parseToJsonElement(rawBody).jsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun executeHttp(request: Request): HttpCallResult {
        val startNanos = System.nanoTime()
        return try {
            client.newCall(request).execute().use { response ->
                val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
                val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull()
                val bodyString = response.body?.string().orEmpty()
                HttpCallResult(
                    statusCode = response.code,
                    body = bodyString,
                    remainingQuota = remaining,
                    latencyMs = latencyMs,
                )
            }
        } catch (e: IOException) {
            throw LlmClientException.NetworkException(
                "Gagal terhubung ke server AI: ${e.message ?: e.javaClass.simpleName}",
                e,
            )
        } catch (e: IllegalArgumentException) {
            throw LlmClientException.ConfigurationException(
                "Konfigurasi URL tidak valid: ${e.message ?: "cek URL"}",
            )
        }
    }

    private inline fun executePing(
        request: Request,
        onResponse: (code: Int, latencyMs: Long, remainingQuota: Int?, body: String) -> ConnectionTestResult,
    ): ConnectionTestResult {
        val startNanos = System.nanoTime()
        return try {
            client.newCall(request).execute().use { response ->
                val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
                val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull()
                val body = response.body?.string().orEmpty()
                onResponse(response.code, latencyMs, remaining, body)
            }
        } catch (e: IOException) {
            ConnectionTestResult.Failure("Gagal terhubung: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            ConnectionTestResult.Failure("Konfigurasi URL tidak valid: ${e.message ?: "cek URL"}")
        }
    }

    private fun isValidHttpUrl(url: String): Boolean {
        return url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true)
    }

    @Serializable
    private data class ProxyPlanRequest(
        val goal: String,
        val screen: CompressedScreen,
        val history: List<StepHistoryItem>,
        val currentStep: Int,
        val maxSteps: Int,
    )

    private data class HttpCallResult(
        val statusCode: Int,
        val body: String,
        val remainingQuota: Int?,
        val latencyMs: Long,
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
