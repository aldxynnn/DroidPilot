package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.guardian.GuardianSanitizer
import com.aldxynnnn.droidpilot.core.agent.mesh.MeshArtifactFactory
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import com.aldxynnnn.droidpilot.core.model.MeshArtifactStatus
import com.aldxynnnn.droidpilot.core.model.MeshHandshakePayload
import com.aldxynnnn.droidpilot.core.model.MissionControlCommand
import com.aldxynnnn.droidpilot.core.model.MissionControlCommandType
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.MissionControlMetrics
import com.aldxynnnn.droidpilot.core.model.PendingSafetyPayload
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.core.model.VoiceInterruptPayload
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
 * Handler perintah remote yang dieksekusi oleh [MissionControlBridge].
 * Seluruh aksi misi tetap melewati `AgentOrchestrator` + `SafetyGuard` (tidak ada jalur bypass).
 */
interface MissionControlCommandHandler {
    fun currentUiState(): AgentRunUiState
    fun startMission(goal: String, mode: AgentRunMode): Result<String>
    fun startMission(
        goal: String,
        mode: AgentRunMode,
        correlationId: String?,
    ): Result<String> = startMission(goal, mode)
    fun pauseMission(): Result<String>
    fun resumeMission(): Result<String>
    fun stopMission(): Result<String>
    fun resolveSafetyGate(approved: Boolean): Result<String>
    suspend fun importSkillJson(rawJson: String): Result<String>
    fun submitVoiceInterrupt(correctionText: String): Result<String> =
        Result.failure(UnsupportedOperationException("Voice interrupt belum dikonfigurasi."))
    fun resolveGuardianAction(action: String): Result<String> =
        Result.failure(UnsupportedOperationException("Screen Guardian belum dikonfigurasi."))
    suspend fun getMeshHandshake(): MeshHandshakePayload = MeshHandshakePayload()
    suspend fun runSkill(
        skillId: Long? = null,
        skillName: String? = null,
        parameters: Map<String, String> = emptyMap(),
        correlationId: String? = null,
    ): Result<String> =
        Result.failure(UnsupportedOperationException("Remote RUN_SKILL belum dikonfigurasi."))
}

/**
 * Protokol RFC 6455 ringan, generator token sesi kriptografis, validasi loopback,
 * dan pemetaan state [AgentRunUiState] -> [MissionControlEvent] untuk DroidPilot v2.0.
 */
object MissionControlProtocol {

    /** WAJIB loopback saja agar bridge tidak pernah terekspos ke jaringan Wi-Fi lokal. */
    const val LOOPBACK_BIND_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 8765
    const val APP_VERSION = MeshArtifactFactory.APP_VERSION
    const val MESH_PROTOCOL_VERSION = MeshArtifactFactory.PROTOCOL_VERSION
    const val MESH_SOURCE_DEVICE_ANDROID = MeshArtifactFactory.SOURCE_DEVICE_ANDROID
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

        val headerToken = headers.entries
            .firstOrNull { it.key.equals("x-droidpilot-token", ignoreCase = true) }
            ?.value
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (headerToken != null) return headerToken

        return null
    }

    /**
     * Perbandingan token konstan-waktu untuk mencegah timing side-channel.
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
     * Mengeksekusi perintah terstruktur dari Web Mission Control / GhostOS Mesh dengan validasi keamanan ketat.
     */
    suspend fun dispatchCommand(
        command: MissionControlCommand,
        handler: MissionControlCommandHandler,
        deviceModel: String = "Android",
    ): MissionControlEvent {
        val cleanCorrelationId = command.correlationId?.trim()?.takeIf { it.isNotEmpty() }

        if (command.type == MissionControlCommandType.PING) {
            return MissionControlEvent(
                type = MissionControlEventType.PONG,
                command = MissionControlCommandType.PING,
                accepted = true,
                message = "pong",
                requestId = command.requestId,
                correlationId = cleanCorrelationId,
            )
        }

        if (command.type == MissionControlCommandType.PING_MESH) {
            val handshake = runCatching { handler.getMeshHandshake() }
                .getOrElse { MeshHandshakePayload() }
            return createMeshHandshakeEvent(
                handshake = handshake,
                deviceModel = deviceModel,
                requestId = command.requestId,
                correlationId = cleanCorrelationId,
            )
        }

        val outcome: Result<String> = when (command.type) {
            MissionControlCommandType.START_MISSION -> {
                val goal = command.goal?.trim().orEmpty()
                if (goal.isEmpty()) {
                    Result.failure(IllegalArgumentException("Field 'goal' wajib diisi untuk START_MISSION."))
                } else {
                    handler.startMission(goal, command.mode, cleanCorrelationId)
                }
            }

            MissionControlCommandType.RUN_SKILL -> {
                val requestedId = command.skillId
                val requestedName = command.skillName?.trim()?.takeIf { it.isNotEmpty() }
                when {
                    requestedId != null && requestedId <= 0L ->
                        Result.failure(IllegalArgumentException("Field 'skillId' harus bernilai > 0 untuk RUN_SKILL."))
                    requestedId == null && requestedName == null ->
                        Result.failure(IllegalArgumentException("Field 'skillId' atau 'skillName' wajib diisi untuk RUN_SKILL."))
                    else -> {
                        val normalizedParams = command.parameters.entries
                            .mapNotNull { (k, v) -> k.trim().takeIf { it.isNotEmpty() }?.to(v) }
                            .toMap()
                        handler.runSkill(
                            skillId = requestedId,
                            skillName = requestedName,
                            parameters = normalizedParams,
                            correlationId = cleanCorrelationId,
                        )
                    }
                }
            }

            MissionControlCommandType.PAUSE -> handler.pauseMission()

            MissionControlCommandType.RESUME -> handler.resumeMission()

            MissionControlCommandType.STOP -> handler.stopMission()

            MissionControlCommandType.APPROVE_SAFETY -> {
                val liveState = handler.currentUiState()
                if (liveState.status == AgentState.BLOCKED_BY_SAFETY) {
                    Result.failure(
                        SecurityException("App Blocklist SafetyGuard tidak dapat di-bypass melalui perintah remote."),
                    )
                } else if (liveState.status != AgentState.WAITING_CONFIRMATION || liveState.pendingConfirmation == null) {
                    Result.failure(
                        IllegalStateException("Tidak ada konfirmasi Safety Gate yang sedang menunggu persetujuan."),
                    )
                } else {
                    handler.resolveSafetyGate(command.approved)
                }
            }

            MissionControlCommandType.IMPORT_SKILL -> {
                val rawSkill = command.skillJson?.trim().orEmpty()
                if (rawSkill.isEmpty()) {
                    Result.failure(IllegalArgumentException("Field 'skillJson' wajib diisi untuk IMPORT_SKILL."))
                } else {
                    handler.importSkillJson(rawSkill)
                }
            }

            MissionControlCommandType.VOICE_INTERRUPT -> {
                val liveState = handler.currentUiState()
                val correction = command.correctionText?.trim().orEmpty()
                when {
                    correction.isEmpty() ->
                        Result.failure(IllegalArgumentException("Field 'correctionText' wajib diisi untuk VOICE_INTERRUPT."))
                    liveState.status == AgentState.BLOCKED_BY_SAFETY ->
                        Result.failure(SecurityException("App Blocklist SafetyGuard tidak dapat di-bypass melalui VOICE_INTERRUPT."))
                    liveState.status != AgentState.RUNNING &&
                        liveState.status != AgentState.PAUSED &&
                        liveState.status != AgentState.WAITING_CONFIRMATION ->
                        Result.failure(IllegalStateException("Tidak ada misi aktif untuk dipotong dengan koreksi suara."))
                    else -> handler.submitVoiceInterrupt(correction)
                }
            }

            MissionControlCommandType.GUARDIAN_ACTION -> {
                val guardianAction = command.guardianAction?.trim()?.uppercase().orEmpty()
                if (guardianAction != GUARDIAN_ACTION_SAFE_RETURN && guardianAction != GUARDIAN_ACTION_DISMISS_ONCE) {
                    Result.failure(
                        IllegalArgumentException("Field 'guardianAction' harus SAFE_RETURN atau DISMISS_ONCE."),
                    )
                } else {
                    handler.resolveGuardianAction(guardianAction)
                }
            }

            MissionControlCommandType.PING,
            MissionControlCommandType.PING_MESH,
            -> Result.success("pong")
        }

        return MissionControlEvent(
            type = MissionControlEventType.COMMAND_ACK,
            command = command.type,
            accepted = outcome.isSuccess,
            message = outcome.getOrNull() ?: outcome.exceptionOrNull()?.message ?: "Perintah ditolak.",
            requestId = command.requestId,
            correlationId = cleanCorrelationId,
        )
    }

    /**
     * Memilih skill target dari katalog berdasarkan `skillId` (prioritas utama) atau `skillName`
     * (exact case-insensitive terlebih dahulu, lalu fallback substring).
     */
    fun <T> resolveSkillForExecution(
        skills: List<T>,
        skillId: Long?,
        skillName: String?,
        idSelector: (T) -> Long,
        nameSelector: (T) -> String,
    ): T {
        if (skillId != null) {
            require(skillId > 0L) { "Field 'skillId' harus bernilai > 0." }
            return skills.firstOrNull { idSelector(it) == skillId }
                ?: throw NoSuchElementException("Skill dengan id=$skillId tidak ditemukan.")
        }
        val query = skillName?.trim().orEmpty()
        require(query.isNotEmpty()) { "Field 'skillId' atau 'skillName' wajib diisi." }
        return skills.firstOrNull { nameSelector(it).trim().equals(query, ignoreCase = true) }
            ?: skills.firstOrNull { nameSelector(it).contains(query, ignoreCase = true) }
            ?: throw NoSuchElementException("Skill '$query' tidak ditemukan.")
    }

    /**
     * Membuat event `MESH_HANDSHAKE` (protokol v3.1) sebagai balasan perintah `PING_MESH`.
     */
    fun createMeshHandshakeEvent(
        handshake: MeshHandshakePayload,
        deviceModel: String = "Android",
        requestId: String? = null,
        correlationId: String? = null,
        timestamp: Long = System.currentTimeMillis(),
    ): MissionControlEvent {
        val normalized = handshake.copy(
            device = MESH_SOURCE_DEVICE_ANDROID,
            appVersion = APP_VERSION,
            protocolVersion = MESH_PROTOCOL_VERSION,
        )
        return MissionControlEvent(
            type = MissionControlEventType.MESH_HANDSHAKE,
            timestamp = timestamp,
            appVersion = APP_VERSION,
            deviceModel = deviceModel,
            command = MissionControlCommandType.PING_MESH,
            accepted = true,
            message = "Mesh handshake ready (protocol v$MESH_PROTOCOL_VERSION).",
            requestId = requestId,
            protocolVersion = MESH_PROTOCOL_VERSION,
            correlationId = correlationId?.trim()?.takeIf { it.isNotEmpty() },
            meshHandshake = normalized,
        )
    }

    /**
     * Membuat event `MESH_ARTIFACT` tersanitasi (zero-leak via [GuardianSanitizer])
     * untuk konsumsi orkestrator lintas perangkat GhostOS.
     */
    fun createMeshArtifactEvent(
        correlationId: String?,
        mode: String,
        status: MeshArtifactStatus,
        summary: String,
        structuredPayloadJson: String,
        deviceModel: String = "Android",
        timestampMs: Long = System.currentTimeMillis(),
        taskRunId: Long? = null,
        goal: String? = null,
        runMode: AgentRunMode? = null,
        metrics: MissionControlMetrics? = null,
    ): MissionControlEvent = MeshArtifactFactory.createArtifactEvent(
        correlationId = correlationId,
        mode = mode,
        status = status,
        summary = summary,
        structuredPayloadJson = structuredPayloadJson,
        timestampMs = timestampMs,
        deviceModel = deviceModel,
        taskRunId = taskRunId,
        goal = goal,
        runMode = runMode,
        metrics = metrics,
    )

    /**
     * Sanitasi ulang defense-in-depth pada batas WebSocket untuk event `MESH_ARTIFACT`.
     */
    fun sanitizeMeshArtifactEvent(
        event: MissionControlEvent,
        deviceModel: String = "Android",
    ): MissionControlEvent = MeshArtifactFactory.sanitizeArtifactEvent(
        event = event,
        fallbackDeviceModel = deviceModel,
    )

    /**
     * Memetakan [AgentRunUiState] live menjadi event JSON real-time untuk Live AI Brain Graph.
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
            deviceModel = deviceModel,
            taskRunId = state.taskRunId,
            goal = state.goal.takeIf { it.isNotBlank() },
            runMode = state.runMode,
            status = state.status.name,
            phase = state.phase.name,
            activeNode = activeNode,
            targetLabel = state.activeGuidance?.label ?: state.pendingConfirmation?.targetLabel,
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
            researchComparison = state.researchComparison,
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
            AgentPhase.AI_PLANNING,
            AgentPhase.GUIDING,
            AgentPhase.RESEARCHING,
            -> BrainGraphNode.AI_PLAN
            AgentPhase.VISION_FALLBACK -> BrainGraphNode.VISION_FALLBACK
            AgentPhase.INTERRUPTED_REPLAN -> BrainGraphNode.VOICE_INTERRUPT
            AgentPhase.RECOVERING,
            AgentPhase.COMPLETED,
            -> BrainGraphNode.VERIFY
            else -> BrainGraphNode.OBSERVE
        }
    }

    /**
     * Membuat event `VOICE_INTERRUPT` yang aman untuk disiarkan ke Web Mission Control Studio v3.0.
     */
    fun createVoiceInterruptEvent(
        correction: LiveCorrectionContext,
        deviceModel: String = "Android",
        timestamp: Long = System.currentTimeMillis(),
    ): MissionControlEvent {
        return MissionControlEvent(
            type = MissionControlEventType.VOICE_INTERRUPT,
            timestamp = timestamp,
            deviceModel = deviceModel,
            goal = correction.originalGoal,
            status = AgentState.RUNNING.name,
            phase = AgentPhase.INTERRUPTED_REPLAN.name,
            activeNode = BrainGraphNode.VOICE_INTERRUPT,
            targetLabel = correction.targetHint ?: "Live Voice Re-Plan",
            thought = "Mid-flight voice interrupt: \"${correction.correctionInstruction}\" -> ${correction.spokenAcknowledgment}",
            actionSummary = "Re-Plan • ${correction.spokenAcknowledgment}",
            stepSource = StepTelemetrySource.VOICE_INTERRUPT,
            stepNumber = correction.interruptedStepNumber,
            succeeded = true,
            voiceInterrupt = VoiceInterruptPayload(
                originalGoal = correction.originalGoal,
                correctionText = correction.correctionInstruction,
                spokenAcknowledgment = correction.spokenAcknowledgment,
                interruptedStep = correction.interruptedStepNumber,
                cancelledQueuedAction = correction.cancelledQueuedAction,
                isAbortToHome = correction.isAbortToHome,
            ),
        )
    }

    /**
     * Membuat event `GUARDIAN_ALERT` tersanitasi — menjamin angka OTP/PIN/CVV dan teks mentah
     * layar TIDAK PERNAH ikut disiarkan ke WebSocket.
     */
    fun createGuardianAlertEvent(
        alert: GuardianAlert,
        resolvedAction: String? = null,
        deviceModel: String = "Android",
        timestamp: Long = System.currentTimeMillis(),
    ): MissionControlEvent {
        val safePayload = GuardianSanitizer.toSafeTelemetryPayload(alert, resolvedAction)
        return MissionControlEvent(
            type = MissionControlEventType.GUARDIAN_ALERT,
            timestamp = timestamp,
            deviceModel = deviceModel,
            status = if (resolvedAction == null) "GUARDIAN_ALERT" else "GUARDIAN_RESOLVED",
            phase = "SCREEN_GUARDIAN",
            activeNode = BrainGraphNode.SCREEN_GUARDIAN,
            targetLabel = safePayload.packageName,
            thought = safePayload.reason,
            actionSummary = if (resolvedAction == null) {
                "Guardian 0-Token • ${safePayload.title}"
            } else {
                "Guardian • $resolvedAction"
            },
            stepSource = StepTelemetrySource.GUARDIAN_LOCAL,
            succeeded = true,
            guardianAlert = safePayload,
        )
    }

    const val GUARDIAN_ACTION_SAFE_RETURN = "SAFE_RETURN"
    const val GUARDIAN_ACTION_DISMISS_ONCE = "DISMISS_ONCE"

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
