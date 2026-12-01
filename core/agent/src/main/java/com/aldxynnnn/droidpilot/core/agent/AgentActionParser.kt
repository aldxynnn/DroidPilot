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

    private val leadingFenceRegex = Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE)
    private val trailingFenceRegex = Regex("\\s*```$")

    fun parse(rawOutput: String): AgentAction {
        val candidateJson = extractJsonObjectText(rawOutput)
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
        )
    }

    internal fun extractJsonObjectText(raw: String): String {
        val stripped = raw
            .trim()
            .replace(leadingFenceRegex, "")
            .replace(trailingFenceRegex, "")
            .trim()

        val firstBrace = stripped.indexOf('{')
        if (firstBrace < 0) return stripped

        var depth = 0
        var inString = false
        var escaped = false

        for (i in firstBrace until stripped.length) {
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
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return stripped.substring(firstBrace, i + 1)
                    }
                }
            }
        }

        return stripped.substring(firstBrace)
    }

    private fun parseNullableInt(element: JsonElement?): Int? {
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }
}
