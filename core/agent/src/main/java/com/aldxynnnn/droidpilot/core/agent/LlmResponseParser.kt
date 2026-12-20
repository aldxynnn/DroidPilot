package com.aldxynnnn.droidpilot.core.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Helper parsing respons JSON untuk Managed Proxy, Google Gemini, dan OpenAI-Compatible API.
 */
internal class LlmResponseParser(
    private val json: Json,
) {
    fun extractGeminiCandidateText(rawBody: String): String {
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

    fun extractOpenAiContentText(rawBody: String): String {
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

    fun extractQuotaExceededDetails(rawBody: String): Pair<String, String?> {
        val obj = parseJsonObjectOrNull(rawBody)
        val serverMsg = obj?.get("message")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val resetAt = obj?.get("resetAt")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val friendlyMessage = serverMsg
            ?: "Kuota gratis harian sudah habis (HTTP 429). Silakan tunggu besok atau beralih ke mode BYOK di Settings untuk penggunaan tanpa batas."
        return friendlyMessage to resetAt
    }

    fun extractErrorMessage(rawBody: String): String? {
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

    fun extractIntField(rawBody: String, key: String): Int? {
        val obj = parseJsonObjectOrNull(rawBody) ?: return null
        return (obj[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
    }

    fun isDailyQuotaExceeded(rawBody: String): Boolean {
        val obj = parseJsonObjectOrNull(rawBody) ?: return false
        return (obj["error"] as? JsonPrimitive)?.contentOrNull == "daily_quota_exceeded"
    }

    fun shouldRetryWithoutResponseFormat(rawBody: String): Boolean =
        RESPONSE_FORMAT_FALLBACK_KEYWORDS.any { keyword -> rawBody.contains(keyword, ignoreCase = true) }

    fun shouldRetryWithMaxCompletionTokens(rawBody: String): Boolean =
        rawBody.contains("max_completion_tokens", ignoreCase = true) ||
            (rawBody.contains("max_tokens", ignoreCase = true) && rawBody.contains("unsupported", ignoreCase = true))

    private fun parseJsonObjectOrNull(rawBody: String): JsonObject? = try {
        json.parseToJsonElement(rawBody).jsonObject
    } catch (_: Exception) {
        null
    }

    companion object {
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
    }
}
