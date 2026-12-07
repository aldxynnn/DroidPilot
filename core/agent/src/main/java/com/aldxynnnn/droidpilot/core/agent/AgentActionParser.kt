package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Parser tangguh untuk respons JSON [AgentAction] dari Managed Proxy, Gemini, maupun OpenAI-compatible providers.
 * Menangani markdown code fence, teks pengantar/penutup di sekitar JSON, dan coercion tipe ringan.
 */
object AgentActionParser {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val thinkBlockRegex = Regex("<think>.*?</think>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val leadingFenceRegex = Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE)
    private val trailingFenceRegex = Regex("\\s*```$")

    fun parse(rawOutput: String): AgentAction {
        val candidates = extractJsonObjectCandidates(rawOutput)
        if (candidates.isEmpty()) {
            val fallback = extractJsonObjectText(rawOutput)
            return parseSingleCandidate(fallback)
        }

        var lastException: LlmClientException.ParseException? = null
        for (candidate in candidates.asReversed()) {
            try {
                return parseSingleCandidate(candidate)
            } catch (e: LlmClientException.ParseException) {
                lastException = e
            }
        }
        throw lastException ?: LlmClientException.ParseException(
            "Gagal mem-parsing JSON AgentAction dari respons model.",
        )
    }

    private fun parseSingleCandidate(candidateJson: String): AgentAction {
        val rootElement: JsonElement = try {
            lenientJson.parseToJsonElement(candidateJson)
        } catch (e: Exception) {
            throw LlmClientException.ParseException(
                "Gagal mem-parsing JSON AgentAction dari respons model: ${e.message ?: e.javaClass.simpleName}",
                e,
            )
        }

        val rootObject = (rootElement as? JsonObject)
            ?: throw LlmClientException.ParseException("Respons model bukan objek JSON AgentAction.")

        // Dukungan opsional jika provider membungkus hasil di dalam key "action": { ... }
        val payloadObj = (rootObject["action"] as? JsonObject) ?: rootObject

        val actionPrimitive = payloadObj["action"] as? JsonPrimitive
            ?: throw LlmClientException.ParseException("Field 'action' tidak ditemukan pada respons JSON.")
        val rawActionName = actionPrimitive.contentOrNull?.trim()?.uppercase().orEmpty()
        val actionType = enumValues<AgentActionType>().firstOrNull { it.name == rawActionName }
            ?: throw LlmClientException.ParseException("Nilai action '$rawActionName' tidak dikenal.")

        val thought = (payloadObj["thought"] as? JsonPrimitive)
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Melanjutkan langkah berikutnya sesuai kondisi layar saat ini."

        val targetNodeId = parseNullableInt(payloadObj["targetNodeId"])
            ?: parseNullableInt(payloadObj["targetMarkId"])
            ?: parseNullableInt(payloadObj["markId"])

        val tapX = parseNullableInt(payloadObj["tapX"])
        val tapY = parseNullableInt(payloadObj["tapY"])

        val text = (payloadObj["text"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull

        val requiresConfirmation = (payloadObj["requiresConfirmation"] as? JsonPrimitive)
            ?.let { primitive ->
                primitive.booleanOrNull ?: primitive.contentOrNull?.equals("true", ignoreCase = true)
            }
            ?: false

        return AgentAction(
            thought = thought,
            action = actionType,
            targetNodeId = targetNodeId,
            text = text,
            requiresConfirmation = requiresConfirmation,
            tapX = tapX,
            tapY = tapY,
        )
    }

    internal fun extractJsonObjectText(raw: String): String {
        val candidates = extractJsonObjectCandidates(raw)
        if (candidates.isNotEmpty()) return candidates.last()

        val stripped = stripReasoningAndFences(raw)
        val firstBrace = stripped.indexOf('{')
        return if (firstBrace >= 0) stripped.substring(firstBrace) else stripped
    }

    internal fun extractJsonObjectCandidates(raw: String): List<String> {
        val stripped = stripReasoningAndFences(raw)
        val candidates = mutableListOf<String>()

        var depth = 0
        var startIdx = -1
        var inString = false
        var escaped = false

        for (i in stripped.indices) {
            val ch = stripped[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }

            when (ch) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) {
                        startIdx = i
                    }
                    depth++
                }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && startIdx >= 0) {
                            candidates += stripped.substring(startIdx, i + 1)
                            startIdx = -1
                        }
                    }
                }
            }
        }

        return candidates
    }

    private fun stripReasoningAndFences(raw: String): String {
        return raw
            .replace(thinkBlockRegex, "")
            .trim()
            .replace(leadingFenceRegex, "")
            .replace(trailingFenceRegex, "")
            .trim()
    }

    private fun parseNullableInt(element: JsonElement?): Int? {
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }
}
