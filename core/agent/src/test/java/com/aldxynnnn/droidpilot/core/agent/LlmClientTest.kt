package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.SetOfMarkItem
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.model.VisionCapturePayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class LlmClientTest {

    private val sampleScreen = CompressedScreen(
        packageName = "com.example.shop",
        timestamp = 1_733_071_200_000L,
        screenHash = "abc123",
        nodes = listOf(
            UiNode(id = 1, role = "EditText", text = "Cari...", editable = true, clickable = true),
        ),
    )

    private fun buildClient(
        sleeper: suspend (Long) -> Unit = {},
        handler: (Request, String) -> Response,
    ): LlmClient {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val bodyBuffer = Buffer()
            request.body?.writeTo(bodyBuffer)
            handler(request, bodyBuffer.readUtf8())
        }
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
        return LlmClient(okHttp, sleeper = sleeper)
    }

    private fun jsonResponse(
        request: Request,
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    @Test
    fun `managed proxy sends X-Device-Id, parses action, and reads X-RateLimit-Remaining`() = runBlocking {
        var capturedDeviceId: String? = null
        var capturedUrl: String? = null
        var capturedBody = ""

        val client = buildClient { request, body ->
            capturedDeviceId = request.header("X-Device-Id")
            capturedUrl = request.url.toString()
            capturedBody = body
            jsonResponse(
                request = request,
                code = 200,
                body = """
                    {
                      "thought": "Ketik keyboard di kolom pencarian",
                      "action": "TYPE",
                      "targetNodeId": 1,
                      "text": "keyboard mechanical",
                      "requiresConfirmation": false
                    }
                """.trimIndent(),
                headers = mapOf("X-RateLimit-Remaining" to "19"),
            )
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.MANAGED_PROXY,
                proxyUrl = "https://droidpilot.workers.dev/",
                deviceId = "dev-uuid-123",
            ),
            goal = "Cari keyboard mechanical",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals("https://droidpilot.workers.dev/v1/plan", capturedUrl)
        assertEquals("dev-uuid-123", capturedDeviceId)
        assertTrue(capturedBody.contains("Cari keyboard mechanical"))
        assertEquals(AgentActionType.TYPE, response.action.action)
        assertEquals(1, response.action.targetNodeId)
        assertEquals("keyboard mechanical", response.action.text)
        assertEquals(19, response.remainingDailyQuota)
    }

    @Test
    fun `managed proxy throws QuotaExceededException with friendly message on HTTP 429`() = runBlocking {
        val client = buildClient { request, _ ->
            jsonResponse(
                request = request,
                code = 429,
                body = """
                    {
                      "error": "daily_quota_exceeded",
                      "message": "Kuota gratis harian (20 request/hari) sudah habis. Silakan tunggu besok atau beralih ke mode BYOK.",
                      "resetAt": "2026-12-03T00:00:00.000Z"
                    }
                """.trimIndent(),
                headers = mapOf("X-RateLimit-Remaining" to "0"),
            )
        }

        var caught: LlmClientException.QuotaExceededException? = null
        try {
            client.planNextAction(
                config = LlmProviderConfig(
                    mode = LlmMode.MANAGED_PROXY,
                    proxyUrl = "https://droidpilot.workers.dev",
                    deviceId = "dev-1",
                ),
                goal = "Cek baterai",
                screen = sampleScreen,
                history = emptyList(),
                currentStep = 1,
                maxSteps = 15,
            )
        } catch (e: LlmClientException.QuotaExceededException) {
            caught = e
        }

        assertTrue(caught != null)
        assertTrue(caught!!.message.contains("BYOK"))
        assertEquals("2026-12-03T00:00:00.000Z", caught.resetAt)
    }

    @Test
    fun `managed proxy rejects placeholder workers url`() = runBlocking {
        val client = LlmClient()
        var caught: LlmClientException.ConfigurationException? = null
        try {
            client.planNextAction(
                config = LlmProviderConfig(
                    mode = LlmMode.MANAGED_PROXY,
                    proxyUrl = "https://droidpilot-proxy.example.workers.dev",
                ),
                goal = "Tes",
                screen = sampleScreen,
                history = emptyList(),
                currentStep = 1,
                maxSteps = 15,
            )
        } catch (e: LlmClientException.ConfigurationException) {
            caught = e
        }
        assertTrue(caught != null)
    }

    @Test
    fun `byok gemini sends x-goog-api-key, responseMimeType json, and ignores thought parts`() = runBlocking {
        var capturedApiKey: String? = null
        var capturedBody = ""

        val client = buildClient { request, body ->
            capturedApiKey = request.header("x-goog-api-key")
            capturedBody = body
            jsonResponse(
                request = request,
                code = 200,
                body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              {"text": "internal reasoning", "thought": true},
                              {"text": "{\"thought\":\"Selesai\",\"action\":\"DONE\",\"targetNodeId\":null,\"text\":\"Baterai 85%\",\"requiresConfirmation\":false}"}
                            ]
                          }
                        }
                      ]
                    }
                """.trimIndent(),
            )
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_GEMINI,
                apiKey = "gemini-secret-key",
                modelName = "gemini-2.5-flash",
            ),
            goal = "Cek baterai",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals("gemini-secret-key", capturedApiKey)
        assertTrue(capturedBody.contains("\"responseMimeType\":\"application/json\""))
        assertEquals(AgentActionType.DONE, response.action.action)
        assertEquals("Baterai 85%", response.action.text)
        assertNull(response.remainingDailyQuota)
    }

    @Test
    fun `byok openai compatible parses fenced JSON and retries without response_format on 400`() = runBlocking {
        var callCount = 0
        val bodies = mutableListOf<String>()

        val client = buildClient { request, body ->
            callCount++
            bodies += body
            if (callCount == 1) {
                jsonResponse(
                    request = request,
                    code = 400,
                    body = """{"error":{"message":"response_format json_object is not supported for this model"}}""",
                )
            } else {
                jsonResponse(
                    request = request,
                    code = 200,
                    body = """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "Berikut aksinya:\n```json\n{\"thought\":\"Scroll ke bawah\",\"action\":\"SCROLL_DOWN\",\"targetNodeId\":\"1\",\"text\":null,\"requiresConfirmation\":false}\n```"
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "groq-key",
                baseUrl = "https://api.groq.com/openai/v1",
                modelName = "llama-3.3-70b-versatile",
            ),
            goal = "Scroll daftar",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 2,
            maxSteps = 15,
        )

        assertEquals(2, callCount)
        assertTrue(bodies[0].contains("response_format"))
        assertTrue(!bodies[1].contains("response_format"))
        assertEquals(AgentActionType.SCROLL_DOWN, response.action.action)
        assertEquals(1, response.action.targetNodeId)
    }

    @Test
    fun `testConnection returns quota for managed proxy and verifies gemini and openai modes`() = runBlocking {
        val client = buildClient { request, _ ->
            when {
                request.url.encodedPath.endsWith("/health") -> jsonResponse(
                    request = request,
                    code = 200,
                    body = """{"ok":true,"remaining":17}""",
                    headers = mapOf("X-RateLimit-Remaining" to "17"),
                )
                request.url.host.contains("googleapis.com") -> jsonResponse(
                    request = request,
                    code = 200,
                    body = """{"name":"models/gemini-2.5-flash"}""",
                )
                else -> jsonResponse(
                    request = request,
                    code = 401,
                    body = """{"error":{"message":"Invalid API key"}}""",
                )
            }
        }

        val proxyResult = client.testConnection(
            LlmProviderConfig(
                mode = LlmMode.MANAGED_PROXY,
                proxyUrl = "https://droidpilot.workers.dev",
                deviceId = "dev-1",
            ),
        )
        assertTrue(proxyResult is ConnectionTestResult.Success)
        assertEquals(17, (proxyResult as ConnectionTestResult.Success).remainingDailyQuota)

        val geminiResult = client.testConnection(
            LlmProviderConfig(
                mode = LlmMode.BYOK_GEMINI,
                apiKey = "valid-key",
                modelName = "gemini-2.5-flash",
            ),
        )
        assertTrue(geminiResult is ConnectionTestResult.Success)

        val openAiResult = client.testConnection(
            LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "bad-key",
                baseUrl = "https://api.groq.com/openai/v1",
            ),
        )
        assertTrue(openAiResult is ConnectionTestResult.Failure)
        assertTrue((openAiResult as ConnectionTestResult.Failure).message.contains("401"))
    }

    @Test
    fun `byok gemini retries on HTTP 503 using Retry-After header and succeeds`() = runBlocking {
        var callCount = 0
        val recordedDelays = mutableListOf<Long>()

        val client = buildClient(sleeper = { recordedDelays += it }) { request, _ ->
            callCount++
            if (callCount == 1) {
                jsonResponse(
                    request = request,
                    code = 503,
                    body = """{"error":{"message":"Service temporarily overloaded"}}""",
                    headers = mapOf("Retry-After" to "6"),
                )
            } else {
                jsonResponse(
                    request = request,
                    code = 200,
                    body = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  {"text": "{\"thought\":\"OK\",\"action\":\"DONE\",\"targetNodeId\":null,\"text\":\"Selesai\",\"requiresConfirmation\":false}"}
                                ]
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_GEMINI,
                apiKey = "gemini-key",
            ),
            goal = "Tes retry",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals(2, callCount)
        assertEquals(listOf(6_000L), recordedDelays)
        assertEquals(AgentActionType.DONE, response.action.action)
    }

    @Test
    fun `byok openai retries on HTTP 429 parsing seconds from error message with 8s cap and reports retry status`() = runBlocking {
        var callCount = 0
        val recordedDelays = mutableListOf<Long>()
        val statusUpdates = mutableListOf<String>()

        val client = buildClient(sleeper = { recordedDelays += it }) { request, _ ->
            callCount++
            when (callCount) {
                1 -> jsonResponse(
                    request = request,
                    code = 429,
                    body = """{"error":{"message":"Rate limit reached for TPM. Please try again in 7.5s."}}""",
                )
                2 -> jsonResponse(
                    request = request,
                    code = 429,
                    body = """{"error":{"message":"Too many requests. Please try again in 45 seconds."}}""",
                )
                else -> jsonResponse(
                    request = request,
                    code = 200,
                    body = """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "{\"thought\":\"Lanjut\",\"action\":\"BACK\",\"targetNodeId\":null,\"text\":null,\"requiresConfirmation\":false}"
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }
        client.statusListener = { statusUpdates += it }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "groq-key",
                baseUrl = "https://api.groq.com/openai/v1",
            ),
            goal = "Kembali",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals(3, callCount)
        assertEquals(listOf(7_500L, 8_000L), recordedDelays)
        assertTrue(statusUpdates.any { it.contains("Waiting for AI response") })
        assertTrue(statusUpdates.any { it.contains("retrying") })
        assertEquals(AgentActionType.BACK, response.action.action)
    }

    @Test
    fun `byok gemini throws NetworkException after exhausting 2 retries on HTTP 503`() = runBlocking {
        var callCount = 0
        val recordedDelays = mutableListOf<Long>()

        val client = buildClient(sleeper = { recordedDelays += it }) { request, _ ->
            callCount++
            jsonResponse(
                request = request,
                code = 503,
                body = """{"error":{"message":"High demand"}}""",
            )
        }

        var caught: LlmClientException.NetworkException? = null
        try {
            client.planNextAction(
                config = LlmProviderConfig(
                    mode = LlmMode.BYOK_GEMINI,
                    apiKey = "gemini-key",
                ),
                goal = "Tes gagal",
                screen = sampleScreen,
                history = emptyList(),
                currentStep = 1,
                maxSteps = 15,
            )
        } catch (e: LlmClientException.NetworkException) {
            caught = e
        }

        assertTrue(caught != null)
        assertEquals(3, callCount)
        assertEquals(listOf(3_000L, 3_000L), recordedDelays)
    }

    @Test
    fun `managed proxy retries on HTTP 503 while failing fast on daily_quota_exceeded 429`() = runBlocking {
        var callCount = 0
        val recordedDelays = mutableListOf<Long>()

        val client = buildClient(sleeper = { recordedDelays += it }) { request, _ ->
            callCount++
            if (callCount == 1) {
                jsonResponse(
                    request = request,
                    code = 503,
                    body = """{"error":"upstream_overloaded","message":"High demand"}""",
                )
            } else {
                jsonResponse(
                    request = request,
                    code = 429,
                    body = """{"error":"daily_quota_exceeded","message":"Kuota harian habis","resetAt":"2026-12-03T00:00:00.000Z"}""",
                )
            }
        }

        var caught: LlmClientException.QuotaExceededException? = null
        try {
            client.planNextAction(
                config = LlmProviderConfig(
                    mode = LlmMode.MANAGED_PROXY,
                    proxyUrl = "https://droidpilot.workers.dev",
                    deviceId = "dev-1",
                ),
                goal = "Tes proxy",
                screen = sampleScreen,
                history = emptyList(),
                currentStep = 1,
                maxSteps = 15,
            )
        } catch (e: LlmClientException.QuotaExceededException) {
            caught = e
        }

        assertTrue(caught != null)
        assertEquals(2, callCount)
        assertEquals(listOf(3_000L), recordedDelays)
    }

    @Test
    fun `default model constants match gemini-3_8-flash and openai gpt-oss-20b`() {
        assertEquals("gemini-3.8-flash", LlmProviderConfig.DEFAULT_GEMINI_MODEL)
        assertEquals("openai/gpt-oss-20b", LlmProviderConfig.DEFAULT_OPENAI_MODEL)
    }

    @Test
    fun `byok openai compatible sends max_tokens at least 1024 and retries without response_format on json_validate_failed`() = runBlocking {
        var callCount = 0
        val bodies = mutableListOf<String>()

        val client = buildClient { request, body ->
            callCount++
            bodies += body
            if (callCount == 1) {
                jsonResponse(
                    request = request,
                    code = 400,
                    body = """{"error":{"message":"Failed to validate JSON. Please adjust your prompt.","type":"invalid_request_error","code":"json_validate_failed"}}""",
                )
            } else {
                jsonResponse(
                    request = request,
                    code = 200,
                    body = """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "<think>Analyzing node {id: 1} before outputting JSON.</think>\n{\"thought\":\"Buka Chrome\",\"action\":\"OPEN_APP\",\"targetNodeId\":null,\"text\":\"Chrome\",\"requiresConfirmation\":false}"
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "groq-key",
                baseUrl = "https://api.groq.com/openai/v1",
                modelName = "openai/gpt-oss-120b",
            ),
            goal = "Buka Chrome",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals(2, callCount)
        assertTrue(bodies[0].contains("\"max_tokens\":${LlmClient.MIN_OPENAI_MAX_TOKENS}"))
        assertTrue(LlmClient.MIN_OPENAI_MAX_TOKENS >= 1024)
        assertTrue(bodies[0].contains("response_format"))
        assertTrue(!bodies[1].contains("response_format"))
        assertEquals(AgentActionType.OPEN_APP, response.action.action)
        assertEquals("Chrome", response.action.text)
    }

    @Test
    fun `byok openai compatible switches to max_completion_tokens when max_tokens is unsupported`() = runBlocking {
        var callCount = 0
        val bodies = mutableListOf<String>()

        val client = buildClient { request, body ->
            callCount++
            bodies += body
            if (callCount == 1) {
                jsonResponse(
                    request = request,
                    code = 400,
                    body = """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."}}""",
                )
            } else {
                jsonResponse(
                    request = request,
                    code = 200,
                    body = """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "{\"thought\":\"Selesai\",\"action\":\"DONE\",\"targetNodeId\":null,\"text\":\"Siap\",\"requiresConfirmation\":false}"
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }

        val response = client.planNextAction(
            config = LlmProviderConfig(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                apiKey = "openai-key",
                baseUrl = "https://api.openai.com/v1",
                modelName = "o3-mini",
            ),
            goal = "Tes parameter",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals(2, callCount)
        assertTrue(bodies[0].contains("\"max_tokens\":"))
        assertTrue(bodies[1].contains("\"max_completion_tokens\":${LlmClient.MIN_OPENAI_MAX_TOKENS}"))
        assertEquals(AgentActionType.DONE, response.action.action)
        assertEquals("Siap", response.action.text)
    }

    @Test
    fun `network errors return friendly messages without leaking raw exception details`() = runBlocking {
        val unknownHostClient = LlmClient(
            OkHttpClient.Builder()
                .addInterceptor { throw UnknownHostException("raw-dns-leak.internal") }
                .build(),
        )
        val unknownHostPing = unknownHostClient.testConnection(
            LlmProviderConfig(
                mode = LlmMode.MANAGED_PROXY,
                proxyUrl = "https://droidpilot.workers.dev",
            ),
        )
        assertTrue(unknownHostPing is ConnectionTestResult.Failure)
        val unknownMsg = (unknownHostPing as ConnectionTestResult.Failure).message
        assertTrue(unknownMsg.contains("Unable to reach the AI server"))
        assertFalse(unknownMsg.contains("raw-dns-leak.internal"))

        val timeoutClient = LlmClient(
            OkHttpClient.Builder()
                .addInterceptor { throw SocketTimeoutException("read timed out after 60000ms") }
                .build(),
        )
        var caughtTimeout: LlmClientException.NetworkException? = null
        try {
            timeoutClient.planNextAction(
                config = LlmProviderConfig(
                    mode = LlmMode.MANAGED_PROXY,
                    proxyUrl = "https://droidpilot.workers.dev",
                ),
                goal = "Tes timeout",
                screen = sampleScreen,
                history = emptyList(),
                currentStep = 1,
                maxSteps = 15,
            )
        } catch (e: LlmClientException.NetworkException) {
            caughtTimeout = e
        }
        assertTrue(caughtTimeout != null)
        assertTrue(caughtTimeout!!.message.contains("timed out"))
        assertFalse(caughtTimeout.message.contains("60000ms"))
    }

    @Test
    fun `byok openai compatible accepts local emulator endpoint 10_0_2_2_11434 without api key`() = runBlocking {
        var capturedUrl: String? = null
        var capturedAuthHeader: String? = "unset"

        val client = buildClient { request, _ ->
            capturedUrl = request.url.toString()
            capturedAuthHeader = request.header("Authorization")
            if (request.url.encodedPath.endsWith("/models")) {
                jsonResponse(request, 200, """{"data":[{"id":"qwen2.5:7b"}]}""")
            } else {
                jsonResponse(
                    request,
                    200,
                    """
                        {
                          "choices": [
                            {
                              "message": {
                                "content": "{\"thought\":\"Lokal OK\",\"action\":\"DONE\",\"targetNodeId\":null,\"text\":\"Terhubung Ollama lokal\",\"requiresConfirmation\":false}"
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                )
            }
        }

        val localConfig = LlmProviderConfig(
            mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
            apiKey = "",
            baseUrl = "http://10.0.2.2:11434/v1",
            modelName = "qwen2.5:7b",
        )

        val ping = client.testConnection(localConfig)
        assertTrue(ping is ConnectionTestResult.Success)
        assertEquals("http://10.0.2.2:11434/v1/models", capturedUrl)
        assertNull(capturedAuthHeader)

        val plan = client.planNextAction(
            config = localConfig,
            goal = "Tes lokal",
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 10,
        )
        assertEquals("http://10.0.2.2:11434/v1/chat/completions", capturedUrl)
        assertNull(capturedAuthHeader)
        assertEquals(AgentActionType.DONE, plan.action.action)
    }

    @Test
    fun `cancelling coroutine aborts hanging OkHttp call immediately instead of blocking for 60s readTimeout`() = runBlocking {
        val connectionAccepted = CountDownLatch(1)
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            runCatching {
                server.accept().use { socket ->
                    connectionAccepted.countDown()
                    // Tahan koneksi tanpa merespons untuk mensimulasikan server hang
                    socket.getInputStream().read()
                    Thread.sleep(10_000L)
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val okHttp = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            val client = LlmClient(okHttp)
            val caughtCancellation = AtomicBoolean(false)

            val job = launch(Dispatchers.IO) {
                try {
                    client.planNextAction(
                        config = LlmProviderConfig(
                            mode = LlmMode.MANAGED_PROXY,
                            proxyUrl = "http://127.0.0.1:${server.localPort}",
                            deviceId = "cancel-test",
                        ),
                        goal = "Tes Emergency Stop",
                        screen = sampleScreen,
                        history = emptyList(),
                        currentStep = 1,
                        maxSteps = 5,
                    )
                } catch (_: CancellationException) {
                    caughtCancellation.set(true)
                }
            }

            assertTrue("Expected OkHttp request to reach local socket", connectionAccepted.await(3, TimeUnit.SECONDS))
            val cancelStartMs = System.currentTimeMillis()
            job.cancel()
            withTimeout(2_000L) {
                job.join()
            }
            val elapsedMs = System.currentTimeMillis() - cancelStartMs

            assertTrue("Coroutine should observe CancellationException on Emergency Stop", caughtCancellation.get())
            assertTrue("Emergency Stop must abort immediately, took ${elapsedMs}ms", elapsedMs < 2_000L)
        } finally {
            runCatching { server.close() }
            acceptThread.interrupt()
        }
    }

    @Test
    fun `managed proxy sends visionMarks legend with bounds and coordinates during Vision Fallback`() = runBlocking {
        var capturedBody = ""
        val client = buildClient { request, body ->
            capturedBody = body
            jsonResponse(
                request = request,
                code = 200,
                body = """
                    {
                      "thought": "Ketuk marker [2] pada WebView checkout",
                      "action": "CLICK",
                      "targetNodeId": 2,
                      "text": null,
                      "requiresConfirmation": false
                    }
                """.trimIndent(),
            )
        }

        val visionPayload = VisionCapturePayload(
            imageBase64 = "ZmFrZS1qcGVnLWJ5dGVz",
            mimeType = VisionCapturePayload.MIME_JPEG,
            width = 720,
            height = 1280,
            marks = listOf(
                SetOfMarkItem(
                    markId = 1,
                    bounds = listOf(40, 120, 320, 220),
                    label = "Promo Banner",
                    sourceNodeId = 10,
                    isSyntheticGrid = false,
                ),
                SetOfMarkItem(
                    markId = 2,
                    bounds = listOf(360, 500, 680, 620),
                    label = "Region R2C2",
                    sourceNodeId = null,
                    isSyntheticGrid = true,
                ),
            ),
            reason = "Opaque WebView surface",
        )

        val response = client.planNextActionWithVision(
            config = LlmProviderConfig(
                mode = LlmMode.MANAGED_PROXY,
                proxyUrl = "https://droidpilot.workers.dev",
                deviceId = "dev-vision-1",
            ),
            goal = "Ketuk tombol lanjut pada WebView",
            screen = sampleScreen,
            visionPayload = visionPayload,
            history = emptyList(),
            currentStep = 3,
            maxSteps = 15,
            failureContext = "Previous text click missed opaque WebView",
        )

        val root = Json.parseToJsonElement(capturedBody).jsonObject
        assertEquals("ZmFrZS1qcGVnLWJ5dGVz", root["visionImageBase64"]?.jsonPrimitive?.content)
        assertEquals("image/jpeg", root["visionMimeType"]?.jsonPrimitive?.content)
        val marks = root["visionMarks"]?.jsonArray
        assertTrue("Expected visionMarks array in proxy payload", marks != null && marks.size == 2)
        val firstMark = marks!![0].jsonObject
        assertEquals(1, firstMark["markId"]?.jsonPrimitive?.int)
        assertEquals("Promo Banner", firstMark["label"]?.jsonPrimitive?.content)
        assertEquals(180, firstMark["centerX"]?.jsonPrimitive?.int)
        assertEquals(170, firstMark["centerY"]?.jsonPrimitive?.int)
        assertEquals(10, firstMark["sourceNodeId"]?.jsonPrimitive?.int)

        val secondMark = marks[1].jsonObject
        assertEquals(2, secondMark["markId"]?.jsonPrimitive?.int)
        assertEquals("Region R2C2", secondMark["label"]?.jsonPrimitive?.content)
        assertEquals(520, secondMark["centerX"]?.jsonPrimitive?.int)
        assertEquals(560, secondMark["centerY"]?.jsonPrimitive?.int)
        assertEquals("true", secondMark["isSyntheticGrid"]?.jsonPrimitive?.content)
        assertEquals(2, response.action.targetNodeId)
    }

    @Test
    fun `managed proxy truncates goal and failureContext safely under proxy 2000-char limit`() = runBlocking {
        val capturedGoals = mutableListOf<String>()
        val client = buildClient { request, body ->
            val root = Json.parseToJsonElement(body).jsonObject
            capturedGoals += root["goal"]?.jsonPrimitive?.content.orEmpty()
            jsonResponse(
                request = request,
                code = 200,
                body = """{"thought":"OK","action":"WAIT","targetNodeId":null,"text":null,"requiresConfirmation":false}""",
            )
        }

        val proxyConfig = LlmProviderConfig(
            mode = LlmMode.MANAGED_PROXY,
            proxyUrl = "https://droidpilot.workers.dev",
            deviceId = "dev-goal-cap",
        )

        val hugeGoal = "Cari produk terbaik " + "A".repeat(2_400)
        val hugeFailureContext = "RECOVERY_CONTEXT: coba scroll ke bawah " + "B".repeat(1_200)

        client.planNextActionWithContext(
            config = proxyConfig,
            goal = hugeGoal,
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 2,
            maxSteps = 15,
            failureContext = hugeFailureContext,
        )

        client.planNextAction(
            config = proxyConfig,
            goal = hugeGoal,
            screen = sampleScreen,
            history = emptyList(),
            currentStep = 1,
            maxSteps = 15,
        )

        assertEquals(2, capturedGoals.size)
        capturedGoals.forEach { sentGoal ->
            assertTrue(
                "Proxy goal length (${sentGoal.length}) must stay <= 2000 (MAX_GOAL_LENGTH)",
                sentGoal.length <= 2_000,
            )
            assertTrue(
                "Proxy goal length (${sentGoal.length}) must stay <= MAX_PROXY_GOAL_LENGTH",
                sentGoal.length <= LlmClient.MAX_PROXY_GOAL_LENGTH,
            )
            assertTrue(sentGoal.isNotBlank())
        }
        assertTrue(
            "Recovery failure context should be preserved when goal is truncated",
            capturedGoals[0].contains("RECOVERY_CONTEXT"),
        )
    }
}
