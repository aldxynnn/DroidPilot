package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlCommand
import com.aldxynnnn.droidpilot.core.model.MissionControlCommandType
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.PendingSafetyPayload
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class WebSocketFrame(
    val opcode: Int,
    val payload: ByteArray,
)

/**
 * Penyedia data read-only untuk Loopback WebSocket Debug Bridge.
 * Bridge tidak mengeksekusi perintah mutasi atau bypass SafetyGuard.
 */
interface DebugBridgeDataProvider {
    fun currentUiState(): AgentRunUiState
    fun captureUiTreeSnapshot(): CompressedScreen?
}

/**
 * Protokol RFC 6455 ringan, generator token sesi kriptografis 192-bit, validasi token constant-time,
 * dan pemetaan state [AgentRunUiState] -> [MissionControlEvent] untuk streaming debug telemetry.
 */
object MissionControlProtocol {

    /** WAJIB loopback saja agar debug bridge tidak pernah terekspos ke jaringan Wi-Fi lokal. */
    const val LOOPBACK_BIND_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 8765
    const val APP_VERSION = "1.0.0"
    const val MAX_FRAME_PAYLOAD_BYTES = 262_144 // 256 KB
    const val OPCODE_TEXT = 0x1
    const val OPCODE_CLOSE = 0x8
    const val OPCODE_PING = 0x9
    const val OPCODE_PONG = 0xA

    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private val secureRandom = SecureRandom()

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    /**
     * Menghasilkan token sesi acak aman (192-bit entropi, URL-safe Base64 tanpa padding).
     */
    fun generateSessionToken(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /**
     * Mengekstrak token sesi dari query parameter `?token=...` atau header `X-DroidPilot-Token`.
     */
    fun extractRequestToken(
        requestTarget: String,
        headers: Map<String, String>,
    ): String? {
        val queryIndex = requestTarget.indexOf('?')
        if (queryIndex >= 0 && queryIndex < requestTarget.length - 1) {
            val query = requestTarget.substring(queryIndex + 1)
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val key = pair.substring(0, eq).trim()
                    if (key.equals("token", ignoreCase = true)) {
                        val rawVal = pair.substring(eq + 1).trim()
                        if (rawVal.isNotEmpty()) {
                            return runCatching {
                                URLDecoder.decode(rawVal, StandardCharsets.UTF_8.name())
                            }.getOrDefault(rawVal)
                        }
                    }
                }
            }
        }

        return headers.entries
            .firstOrNull { it.key.equals("x-droidpilot-token", ignoreCase = true) }
            ?.value
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    /**
     * Perbandingan token constant-time untuk mencegah timing side-channel.
     */
    fun isTokenValid(expectedToken: String, providedToken: String?): Boolean {
        if (expectedToken.isBlank() || providedToken.isNullOrBlank()) return false
        val expectedBytes = expectedToken.toByteArray(StandardCharsets.UTF_8)
        val providedBytes = providedToken.trim().toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(expectedBytes, providedBytes)
    }

    /**
     * Menghitung header `Sec-WebSocket-Accept` sesuai RFC 6455.
     */
    fun computeWebSocketAcceptKey(secWebSocketKey: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
        val digest = sha1.digest((secWebSocketKey.trim() + WS_GUID).toByteArray(StandardCharsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun encodeEvent(event: MissionControlEvent): String = json.encodeToString(event)

    fun decodeCommand(rawJson: String): Result<MissionControlCommand> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Payload perintah tidak boleh kosong." }
        json.decodeFromString<MissionControlCommand>(trimmed)
    }

    /**
     * Memproses perintah read-only yang diizinkan Debug Bridge ([MissionControlCommandType.PING]
     * dan [MissionControlCommandType.GET_UI_SNAPSHOT]).
     */
    fun dispatchCommand(
        command: MissionControlCommand,
        dataProvider: DebugBridgeDataProvider,
        deviceModel: String = "Android",
        timestamp: Long = System.currentTimeMillis(),
    ): MissionControlEvent {
        return when (command.type) {
            MissionControlCommandType.PING -> MissionControlEvent(
                type = MissionControlEventType.PONG,
                timestamp = timestamp,
                appVersion = APP_VERSION,
                deviceModel = deviceModel,
                command = MissionControlCommandType.PING,
                accepted = true,
                message = "pong",
                requestId = command.requestId,
            )

            MissionControlCommandType.GET_UI_SNAPSHOT -> {
                val snapshot = runCatching { dataProvider.captureUiTreeSnapshot() }.getOrNull()
                MissionControlEvent(
                    type = MissionControlEventType.UI_TREE_SNAPSHOT,
                    timestamp = timestamp,
                    appVersion = APP_VERSION,
                    deviceModel = deviceModel,
                    command = MissionControlCommandType.GET_UI_SNAPSHOT,
                    accepted = snapshot != null,
                    uiTreeSnapshot = snapshot,
                    message = if (snapshot != null) {
                        "UI tree snapshot captured (${snapshot.nodes.size} nodes from ${snapshot.packageName})."
                    } else {
                        "AccessibilityService belum aktif atau tidak dapat membaca layar."
                    },
                    requestId = command.requestId,
                )
            }
        }
    }

    /**
     * Memetakan [AgentRunUiState] live menjadi event JSON `STATE_UPDATE` termasuk status Safety Gate.
     */
    fun mapUiStateToEvent(
        state: AgentRunUiState,
        deviceModel: String = "Android",
        timestamp: Long = System.currentTimeMillis(),
    ): MissionControlEvent {
        val activeNode = resolveBrainGraphNode(state)
        val pending = state.pendingConfirmation?.let {
            PendingSafetyPayload(
                reason = it.reason,
                matchedKeyword = it.matchedKeyword,
                targetLabel = it.targetLabel,
                actionType = it.action.action,
            )
        }
        return MissionControlEvent(
            type = MissionControlEventType.STATE_UPDATE,
            timestamp = timestamp,
            appVersion = APP_VERSION,
            deviceModel = deviceModel,
            taskRunId = state.taskRunId,
            goal = state.goal.takeIf { it.isNotBlank() },
            status = state.status.name,
            phase = state.phase.name,
            activeNode = activeNode,
            targetLabel = state.pendingConfirmation?.targetLabel,
            thought = state.lastThought.takeIf { it.isNotBlank() },
            actionSummary = state.lastActionSummary.takeIf { it.isNotBlank() },
            metrics = MissionControlMetrics(
                currentStep = state.currentStep,
                maxSteps = state.maxSteps,
                zeroTokenSteps = state.zeroTokenSteps,
                healedSteps = state.healedSteps,
                visionSteps = state.visionSteps,
            ),
            pendingSafety = pending,
            finalSummary = state.finalSummary,
            errorMessage = state.errorMessage,
        )
    }

    fun resolveBrainGraphNode(state: AgentRunUiState): BrainGraphNode {
        if (state.status == AgentState.WAITING_CONFIRMATION ||
            state.status == AgentState.BLOCKED_BY_SAFETY ||
            state.phase == AgentPhase.SAFETY_PAUSE
        ) {
            return BrainGraphNode.SAFETY_GATE
        }

        return when (state.phase) {
            AgentPhase.OBSERVING -> BrainGraphNode.OBSERVE
            AgentPhase.FAST_LOCAL -> {
                val summaryLower = state.lastActionSummary.lowercase()
                when {
                    summaryLower.contains("tutup") || summaryLower.contains("pop-up") || summaryLower.contains("popup") ->
                        BrainGraphNode.POPUP_GUARD
                    summaryLower.contains("open_app") || summaryLower.contains("home") || summaryLower.contains("buka ") ->
                        BrainGraphNode.START_NORMALIZER
                    else -> BrainGraphNode.FAST_REPLAY
                }
            }
            AgentPhase.AI_PLANNING -> BrainGraphNode.AI_PLAN
            AgentPhase.VISION_FALLBACK -> BrainGraphNode.VISION_FALLBACK
            AgentPhase.RECOVERING,
            AgentPhase.COMPLETED,
            -> BrainGraphNode.VERIFY
            else -> BrainGraphNode.OBSERVE
        }
    }

    /**
     * Mengenkode payload teks ke frame WebSocket server-to-client (unmasked sesuai RFC 6455).
     */
    fun encodeTextFrame(text: String): ByteArray =
        encodeServerFrame(OPCODE_TEXT, text.toByteArray(StandardCharsets.UTF_8))

    fun encodePongFrame(payload: ByteArray = ByteArray(0)): ByteArray =
        encodeServerFrame(OPCODE_PONG, payload)

    fun encodeCloseFrame(code: Int = 1000): ByteArray {
        val payload = byteArrayOf(((code shr 8) and 0xFF).toByte(), (code and 0xFF).toByte())
        return encodeServerFrame(OPCODE_CLOSE, payload)
    }

    private fun encodeServerFrame(opcode: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 10)
        out.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> out.write(len)
            len <= 65535 -> {
                out.write(126)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(127)
                val longLen = len.toLong()
                for (shift in 56 downTo 0 step 8) {
                    out.write(((longLen ushr shift) and 0xFFL).toInt())
                }
            }
        }
        out.write(payload)
        return out.toByteArray()
    }

    /**
     * Membaca satu frame WebSocket RFC 6455 dari klien (mendukung masking dan validasi ukuran).
     */
    fun readFrame(input: InputStream): WebSocketFrame? {
        val firstByte = input.read()
        if (firstByte == -1) return null
        val secondByte = input.read()
        if (secondByte == -1) return null

        val opcode = firstByte and 0x0F
        val masked = (secondByte and 0x80) != 0
        var payloadLength = (secondByte and 0x7F).toLong()

        if (payloadLength == 126L) {
            val b1 = readByteOrEof(input)
            val b2 = readByteOrEof(input)
            payloadLength = ((b1 shl 8) or b2).toLong()
        } else if (payloadLength == 127L) {
            var length = 0L
            repeat(8) {
                length = (length shl 8) or readByteOrEof(input).toLong()
            }
            payloadLength = length
        }

        if (payloadLength < 0L || payloadLength > MAX_FRAME_PAYLOAD_BYTES.toLong()) {
            throw IllegalArgumentException("Ukuran frame WebSocket ($payloadLength byte) melebihi batas aman.")
        }

        val maskKey = if (masked) readExactBytes(input, 4) else null
        val payload = readExactBytes(input, payloadLength.toInt())
        if (maskKey != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }

        return WebSocketFrame(opcode = opcode, payload = payload)
    }

    private fun readByteOrEof(input: InputStream): Int {
        val b = input.read()
        if (b == -1) throw EOFException("Stream WebSocket berakhir sebelum frame lengkap.")
        return b
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            if (read == -1) throw EOFException("Unexpected EOF while reading WebSocket frame.")
            offset += read
        }
        return buffer
    }
}
