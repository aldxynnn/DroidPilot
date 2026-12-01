package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Menguji konektivitas ke Managed Proxy atau endpoint BYOK secara langsung dari Settings.
 */
class LlmConnectionTester(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun testConnection(config: LlmProviderConfig): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            when (config.mode) {
                LlmMode.MANAGED_PROXY -> testManagedProxy(config)
                LlmMode.BYOK_GEMINI -> testGemini(config)
                LlmMode.BYOK_OPENAI_COMPATIBLE -> testOpenAiCompatible(config)
            }
        }

    private fun testManagedProxy(config: LlmProviderConfig): ConnectionTestResult {
        val normalizedUrl = config.proxyUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(normalizedUrl)) {
            return ConnectionTestResult.Failure("URL Proxy harus diawali http:// atau https://")
        }
        if (normalizedUrl.contains("example.workers.dev", ignoreCase = true)) {
            return ConnectionTestResult.Failure(
                "URL Proxy masih placeholder ($normalizedUrl). Deploy folder proxy/ lalu isi URL Worker Anda atau atur DEFAULT_PROXY_URL di local.properties.",
            )
        }

        val requestBuilder = Request.Builder()
            .url("$normalizedUrl/health")
            .get()
        if (config.deviceId.isNotBlank()) {
            requestBuilder.header("X-Device-Id", config.deviceId)
        }

        return executePing(requestBuilder.build()) { code, latencyMs, remainingQuota ->
            if (code in 200..299) {
                val quotaText = remainingQuota?.let { " • Sisa kuota harian: $it" }.orEmpty()
                ConnectionTestResult.Success(
                    message = "Managed Proxy terhubung ($code)$quotaText",
                    latencyMs = latencyMs,
                    remainingDailyQuota = remainingQuota,
                )
            } else {
                ConnectionTestResult.Failure("Proxy merespons HTTP $code")
            }
        }
    }

    private fun testGemini(config: LlmProviderConfig): ConnectionTestResult {
        val apiKey = config.apiKey.trim()
        if (apiKey.isBlank()) {
            return ConnectionTestResult.Failure("API Key Google Gemini belum diisi")
        }
        val model = config.modelName.trim().ifBlank { LlmProviderConfig.DEFAULT_GEMINI_MODEL }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

        return executePing(request) { code, latencyMs, _ ->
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

        return executePing(request) { code, latencyMs, _ ->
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

    private inline fun executePing(
        request: Request,
        onResponse: (code: Int, latencyMs: Long, remainingQuota: Int?) -> ConnectionTestResult,
    ): ConnectionTestResult {
        val startNanos = System.nanoTime()
        return try {
            client.newCall(request).execute().use { response ->
                val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
                val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull()
                onResponse(response.code, latencyMs, remaining)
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
}
