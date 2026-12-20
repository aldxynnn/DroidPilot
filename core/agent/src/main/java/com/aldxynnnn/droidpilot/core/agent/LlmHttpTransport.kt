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
 * OkHttp transport layer for [LlmClient] with bounded, responsive retries on HTTP 429/503,
 * `Retry-After` parsing, URL validation, and user-facing retry/error status messages.
 */
internal class LlmHttpTransport(
    private val client: OkHttpClient,
    private val sleeper: suspend (Long) -> Unit,
    private val responseParser: LlmResponseParser,
) {
    suspend fun executeHttpWithRetry(
        request: Request,
        isNonRetryable429: (String) -> Boolean = { false },
        onRetry: ((attempt: Int, maxAttempts: Int, delayMs: Long, statusCode: Int) -> Unit)? = null,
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
            val nextAttempt = attempt + 1
            onRetry?.invoke(nextAttempt, MAX_RETRY_ATTEMPTS, delayMs, result.statusCode)
            sleeper(delayMs)
            attempt = nextAttempt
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
                "Invalid server URL. Check the URL format in Settings.",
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
                "Proxy URL must start with http:// or https://.",
            )
        }
        if (normalizedUrl.contains("example.workers.dev", ignoreCase = true)) {
            throw LlmClientException.ConfigurationException(
                "Default proxy URL is not configured. Enter your Worker URL in Settings or switch to BYOK.",
            )
        }
        return normalizedUrl
    }

    fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    private fun friendlyNetworkErrorMessage(e: IOException): String = when (e) {
        is UnknownHostException ->
            "Unable to reach the AI server. Check your internet connection or server URL in Settings."
        is SocketTimeoutException ->
            "AI server request timed out. Check your connection and try again."
        is ConnectException ->
            "AI server is currently unreachable. Try again shortly."
        is SSLException ->
            "Secure connection (HTTPS) to the AI server failed. Check your connection or device clock."
        else ->
            "Network error while contacting the AI server. Check your internet connection and try again."
    }

    companion object {
        internal const val MAX_RETRY_ATTEMPTS = 2
        internal const val DEFAULT_RETRY_DELAY_MS = 3_000L
        internal const val MAX_RETRY_DELAY_MS = 8_000L
        private val RETRY_CONTEXT_REGEX = Regex(
            """(?i)(?:try again in|retry(?:\s+after|\s+in)?|wait(?:\s+for)?|retryDelay["']?\s*[:=]\s*["']?)\s*(\d+(?:\.\d+)?)\s*(ms|seconds?|secs?|s\b)""",
        )
        private val RETRY_SECONDS_REGEX = Regex(
            """(?i)(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s\b)""",
        )
    }
}
