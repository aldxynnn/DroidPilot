package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class HttpCallResult(
    val statusCode: Int,
    val body: String,
    val remainingQuota: Int?,
    val latencyMs: Long,
    val retryAfterHeader: String? = null,
)

/**
 * Lapisan transport OkHttp untuk [LlmClient] dengan retry terbatas (429/503),
 * parsing `Retry-After`, validasi URL, dan pesan gangguan jaringan yang jelas.
 */
internal class LlmHttpTransport(
    private val client: OkHttpClient,
    private val sleeper: suspend (Long) -> Unit,
    private val responseParser: LlmResponseParser,
) {
    suspend fun executeHttpWithRetry(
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

    suspend fun executePing(
        request: Request,
        onResponse: (code: Int, latencyMs: Long, remainingQuota: Int?, body: String) -> ConnectionTestResult,
    ): ConnectionTestResult = try {
        val result = executeHttp(request)
        onResponse(result.statusCode, result.latencyMs, result.remainingQuota, result.body)
    } catch (e: LlmClientException.NetworkException) {
        ConnectionTestResult.Failure(e.message)
    } catch (e: LlmClientException.ConfigurationException) {
        ConnectionTestResult.Failure(e.message)
    }

    suspend fun executeHttp(request: Request): HttpCallResult {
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
                                    LlmClientException.NetworkException(friendlyNetworkErrorMessage(e), e),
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
                                        LlmClientException.NetworkException(friendlyNetworkErrorMessage(e), e),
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
        } catch (_: IllegalArgumentException) {
            throw LlmClientException.ConfigurationException(
                "Alamat URL server tidak valid. Periksa format URL di Settings.",
            )
        }
    }

    fun resolveRetryDelayMs(retryAfterHeader: String?, rawBody: String): Long {
        val headerSeconds = retryAfterHeader?.trim()?.toDoubleOrNull()
        if (headerSeconds != null && headerSeconds > 0.0) {
            return (headerSeconds * 1_000.0).toLong().coerceIn(1L, MAX_RETRY_DELAY_MS)
        }

        val searchText = responseParser.extractErrorMessage(rawBody) ?: rawBody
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

    fun validateProxyUrl(rawProxyUrl: String): String {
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

    fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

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

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val DEFAULT_RETRY_DELAY_MS = 4_000L
        private const val MAX_RETRY_DELAY_MS = 15_000L
        private val RETRY_CONTEXT_REGEX = Regex(
            """(?i)(?:try again in|retry(?:\s+after|\s+in)?|wait(?:\s+for)?|retryDelay["']?\s*[:=]\s*["']?)\s*(\d+(?:\.\d+)?)\s*(ms|seconds?|secs?|s\b)""",
        )
        private val RETRY_SECONDS_REGEX = Regex(
            """(?i)(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s\b)""",
        )
    }
}
