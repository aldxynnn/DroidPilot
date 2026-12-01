package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.UiNode
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmClientTest {

    private val sampleScreen = CompressedScreen(
        packageName = "com.example.shop",
        timestamp = 1_733_071_200_000L,
        screenHash = "abc123",
        nodes = listOf(
            UiNode(id = 1, role = "EditText", text = "Cari...", editable = true, clickable = true),
        ),
    )

    private fun buildClient(handler: (Request, String) -> Response): LlmClient {
        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val bodyBuffer = Buffer()
            request.body?.writeTo(bodyBuffer)
            handler(request, bodyBuffer.readUtf8())
        }
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
        return LlmClient(okHttp)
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
}
