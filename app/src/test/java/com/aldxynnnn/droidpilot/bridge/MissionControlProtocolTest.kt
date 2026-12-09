package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.PendingConfirmation
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.MissionControlCommand
import com.aldxynnnn.droidpilot.core.model.MissionControlCommandType
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

class MissionControlProtocolTest {

    @Test
    fun `bridge enforces strict loopback host 127_0_0_1 and generates unique cryptographic session tokens`() {
        assertEquals("127.0.0.1", MissionControlProtocol.LOOPBACK_BIND_HOST)
        assertEquals(8765, MissionControlProtocol.DEFAULT_PORT)

        val tokenA = MissionControlProtocol.generateSessionToken()
        val tokenB = MissionControlProtocol.generateSessionToken()
        assertTrue(tokenA.length >= 32)
        assertNotEquals(tokenA, tokenB)
        assertTrue(MissionControlProtocol.isTokenValid(tokenA, tokenA))
        assertFalse(MissionControlProtocol.isTokenValid(tokenA, tokenB))
        assertFalse(MissionControlProtocol.isTokenValid(tokenA, null))
        assertFalse(MissionControlProtocol.isTokenValid(tokenA, ""))
    }

    @Test
    fun `extractRequestToken supports query token and X-DroidPilot-Token header and RFC6455 accept key matches standard`() {
        assertEquals(
            "secret-abc-123",
            MissionControlProtocol.extractRequestToken("/?token=secret-abc-123", emptyMap()),
        )
        assertEquals(
            "header-token-99",
            MissionControlProtocol.extractRequestToken("/", mapOf("X-DroidPilot-Token" to "header-token-99")),
        )

        // Official RFC 6455 Section 1.3 test vector
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            MissionControlProtocol.computeWebSocketAcceptKey("dGhlIHNhbXBsZSBub25jZQ=="),
        )
    }

    @Test
    fun `WebSocket frame codec handles masked client frames and rejects oversized DoS frames`() {
        val samplePayload = """{"type":"START_MISSION","goal":"Cek Baterai","mode":"AUTO_ACT"}"""
        val maskedClientBytes = buildMaskedClientTextFrame(samplePayload)
        val decoded = MissionControlProtocol.readFrame(ByteArrayInputStream(maskedClientBytes))
        assertEquals(MissionControlProtocol.OPCODE_TEXT, decoded?.opcode)
        assertEquals(samplePayload, String(decoded!!.payload, StandardCharsets.UTF_8))

        val cmd = MissionControlProtocol.decodeCommand(samplePayload).getOrThrow()
        assertEquals(MissionControlCommandType.START_MISSION, cmd.type)
        assertEquals("Cek Baterai", cmd.goal)

        // Oversized frame header (> 256 KB) must be rejected cleanly
        val oversizedHeader = byteArrayOf(
            0x81.toByte(),
            0x7F.toByte(), // 64-bit length follows
            0, 0, 0, 0, 0, 0x10, 0, 0, // 1 MB > MAX_FRAME_PAYLOAD_BYTES
        )
        var rejected = false
        try {
            MissionControlProtocol.readFrame(ByteArrayInputStream(oversizedHeader))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `SafetyGuard cannot be bypassed via remote APPROVE_SAFETY when blocked or idle`() = runBlocking {
        var liveState = AgentRunUiState(
            status = AgentState.BLOCKED_BY_SAFETY,
            phase = AgentPhase.SAFETY_PAUSE,
            errorMessage = "Blocked banking app com.bca",
        )
        var safetyResolvedCount = 0

        val handler = object : MissionControlCommandHandler {
            override fun currentUiState(): AgentRunUiState = liveState
            override fun startMission(goal: String, mode: AgentRunMode): Result<String> = Result.success("started")
            override fun pauseMission(): Result<String> = Result.success("paused")
            override fun resumeMission(): Result<String> = Result.success("resumed")
            override fun stopMission(): Result<String> = Result.success("stopped")
            override fun resolveSafetyGate(approved: Boolean): Result<String> {
                safetyResolvedCount++
                return Result.success("approved=$approved")
            }
            override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("imported")
        }

        // 1. Blocked app MUST reject remote APPROVE_SAFETY
        val blockedAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(type = MissionControlCommandType.APPROVE_SAFETY, approved = true),
            handler,
        )
        assertEquals(false, blockedAck.accepted)
        assertEquals(0, safetyResolvedCount)

        // 2. Idle state MUST reject remote APPROVE_SAFETY
        liveState = AgentRunUiState(status = AgentState.IDLE)
        val idleAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(type = MissionControlCommandType.APPROVE_SAFETY, approved = true),
            handler,
        )
        assertEquals(false, idleAck.accepted)
        assertEquals(0, safetyResolvedCount)

        // 3. Active WAITING_CONFIRMATION accepts explicit operator approval
        liveState = AgentRunUiState(
            status = AgentState.WAITING_CONFIRMATION,
            phase = AgentPhase.SAFETY_PAUSE,
            pendingConfirmation = PendingConfirmation(
                action = AgentAction("Pay", AgentActionType.CLICK, targetNodeId = 5),
                reason = "Sensitive keyword 'bayar'",
                matchedKeyword = "bayar",
                targetLabel = "Bayar Sekarang",
                isFromSafetyGate = true,
            ),
        )
        val okAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(type = MissionControlCommandType.APPROVE_SAFETY, approved = true),
            handler,
        )
        assertEquals(true, okAck.accepted)
        assertEquals(1, safetyResolvedCount)
    }

    @Test
    fun `live loopback MissionControlBridge rejects invalid token with 401 and executes authenticated commands`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val receivedCommands = mutableListOf<String>()

        val bankingScreen = CompressedScreen(
            packageName = "com.bca",
            timestamp = 1_733_000_000_000L,
            screenHash = "bca-blocked",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Transfer", clickable = true)),
        )

        val orchestrator = AgentOrchestrator(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = bankingScreen
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> = Result.success(Unit)
            },
            planner = MockAiProvider(simulatedLatencyMs = 0L),
            safetyEvaluator = SafetyGuard(),
            settingsProvider = object : AgentSettingsProvider {
                override suspend fun ensureInitialized() = Unit
                override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L)
                override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
            },
            persistence = object : AgentPersistence {
                override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = 1L
                override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
                override suspend fun insertActionStep(step: ActionStepEntity): Long = 1L
            },
            scope = scope,
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )

        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = object : MissionControlCommandHandler {
                override fun currentUiState(): AgentRunUiState = orchestrator.uiState.value
                override fun startMission(goal: String, mode: AgentRunMode): Result<String> {
                    receivedCommands += "START:$goal:$mode"
                    orchestrator.startTask(goal, mode)
                    return Result.success("dispatched")
                }
                override fun pauseMission(): Result<String> {
                    receivedCommands += "PAUSE"
                    return Result.success("paused")
                }
                override fun resumeMission(): Result<String> {
                    receivedCommands += "RESUME"
                    return Result.success("resumed")
                }
                override fun stopMission(): Result<String> {
                    receivedCommands += "STOP"
                    return Result.success("stopped")
                }
                override fun resolveSafetyGate(approved: Boolean): Result<String> {
                    receivedCommands += "SAFETY:$approved"
                    return Result.success("resolved")
                }
                override suspend fun importSkillJson(rawJson: String): Result<String> {
                    receivedCommands += "IMPORT:${rawJson.length}"
                    return Result.success("imported")
                }
            },
            deviceModelProvider = { "Pixel 9 Test" },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken
            assertTrue(bridge.status.value.isRunning)
            assertEquals("127.0.0.1", bridge.status.value.bindHost)

            // 1. Unauthorized connection (wrong token) must get HTTP 401
            Socket("127.0.0.1", port).use { badSocket ->
                badSocket.soTimeout = 3_000
                val out = badSocket.getOutputStream()
                val req = "GET /?token=wrong-token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:$port\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                    "Sec-WebSocket-Version: 13\r\n\r\n"
                out.write(req.toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                val responseLine = badSocket.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 401 Unauthorized, got: $responseLine", responseLine.contains("401"))
            }

            // 2. Authorized connection upgrades to 101 and dispatches commands safely
            Socket("127.0.0.1", port).use { wsSocket ->
                wsSocket.soTimeout = 4_000
                val out = wsSocket.getOutputStream()
                val input = BufferedInputStream(wsSocket.getInputStream())
                val req = "GET /?token=$token HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:$port\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
                    "Sec-WebSocket-Version: 13\r\n\r\n"
                out.write(req.toByteArray(StandardCharsets.US_ASCII))
                out.flush()

                val headers = readHttpResponseHeaders(input)
                assertTrue(headers.contains("101 Switching Protocols"))
                assertTrue(headers.contains("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="))

                // Read HELLO + initial STATE_UPDATE
                val helloFrame = MissionControlProtocol.readFrame(input)!!
                val helloEvt = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(
                    String(helloFrame.payload, StandardCharsets.UTF_8),
                )
                assertEquals(MissionControlEventType.HELLO, helloEvt.type)

                val initStateFrame = MissionControlProtocol.readFrame(input)!!
                val initStateEvt = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(
                    String(initStateFrame.payload, StandardCharsets.UTF_8),
                )
                assertEquals(MissionControlEventType.STATE_UPDATE, initStateEvt.type)

                // Send START_MISSION targeting blocked banking screen -> SafetyGuard MUST block it!
                val startJson = MissionControlProtocol.json.encodeToString(
                    MissionControlCommand(
                        type = MissionControlCommandType.START_MISSION,
                        goal = "Transfer dana",
                        mode = AgentRunMode.AUTO_ACT,
                        requestId = "req-1",
                    ),
                )
                out.write(buildMaskedClientTextFrame(startJson))
                out.flush()

                var sawAck = false
                var sawBlockedState = false
                repeat(8) {
                    if (sawAck && sawBlockedState) return@repeat
                    val frame = MissionControlProtocol.readFrame(input) ?: return@repeat
                    val evt = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(
                        String(frame.payload, StandardCharsets.UTF_8),
                    )
                    if (evt.type == MissionControlEventType.COMMAND_ACK && evt.requestId == "req-1") {
                        sawAck = true
                        assertEquals(true, evt.accepted)
                    }
                    if (evt.type == MissionControlEventType.STATE_UPDATE && evt.status == AgentState.BLOCKED_BY_SAFETY.name) {
                        sawBlockedState = true
                        assertEquals(BrainGraphNode.SAFETY_GATE, evt.activeNode)
                    }
                }
                assertTrue("Expected COMMAND_ACK for START_MISSION", sawAck)
                assertTrue("Expected SafetyGuard BLOCKED_BY_SAFETY broadcast", sawBlockedState)
                assertTrue(receivedCommands.any { it.startsWith("START:Transfer dana") })
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `dispatchCommand returns accepted false ACK when foreground service launch fails`() = runBlocking {
        val failingHandler = object : MissionControlCommandHandler {
            override fun currentUiState(): AgentRunUiState = AgentRunUiState()
            override fun startMission(goal: String, mode: AgentRunMode): Result<String> =
                Result.failure(IllegalStateException("ForegroundServiceStartNotAllowedException"))
            override fun pauseMission(): Result<String> = Result.success("paused")
            override fun resumeMission(): Result<String> = Result.success("resumed")
            override fun stopMission(): Result<String> = Result.success("stopped")
            override fun resolveSafetyGate(approved: Boolean): Result<String> = Result.success("ok")
            override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("ok")
        }

        val ack = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(
                type = MissionControlCommandType.START_MISSION,
                goal = "Cek baterai",
                mode = AgentRunMode.AUTO_ACT,
                requestId = "req-fgs-fail",
            ),
            failingHandler,
        )

        assertEquals(MissionControlEventType.COMMAND_ACK, ack.type)
        assertEquals("req-fgs-fail", ack.requestId)
        assertEquals(false, ack.accepted)
        assertTrue(ack.message?.contains("ForegroundServiceStartNotAllowedException") == true)
    }

    @Test
    fun `encodeEvent always serializes all default MissionControlMetrics fields to prevent partial JSON and NaN`() {
        val defaultStateEvent = MissionControlProtocol.mapUiStateToEvent(
            state = AgentRunUiState(
                currentStep = 0,
                maxSteps = AppSettings.DEFAULT_MAX_STEPS,
                zeroTokenSteps = 0,
                healedSteps = 0,
                visionSteps = 0,
            ),
            deviceModel = "Pixel 9 Test",
            timestamp = 1_733_071_200_000L,
        )

        val encodedDefault = MissionControlProtocol.encodeEvent(defaultStateEvent)
        val defaultMetricsObj = MissionControlProtocol.json
            .parseToJsonElement(encodedDefault)
            .jsonObject["metrics"]
            ?.jsonObject

        assertTrue("Expected metrics object in STATE_UPDATE JSON", defaultMetricsObj != null)
        assertEquals(0, defaultMetricsObj!!["currentStep"]?.jsonPrimitive?.int)
        assertEquals(AppSettings.DEFAULT_MAX_STEPS, defaultMetricsObj["maxSteps"]?.jsonPrimitive?.int)
        assertEquals(0, defaultMetricsObj["zeroTokenSteps"]?.jsonPrimitive?.int)
        assertEquals(0, defaultMetricsObj["healedSteps"]?.jsonPrimitive?.int)
        assertEquals(0, defaultMetricsObj["visionSteps"]?.jsonPrimitive?.int)

        val stepOneStateEvent = MissionControlProtocol.mapUiStateToEvent(
            state = AgentRunUiState(
                currentStep = 1,
                maxSteps = AppSettings.DEFAULT_MAX_STEPS,
                zeroTokenSteps = 0,
                healedSteps = 0,
                visionSteps = 0,
            ),
            deviceModel = "Pixel 9 Test",
            timestamp = 1_733_071_205_000L,
        )
        val encodedStepOne = MissionControlProtocol.encodeEvent(stepOneStateEvent)
        val stepOneMetricsObj = MissionControlProtocol.json
            .parseToJsonElement(encodedStepOne)
            .jsonObject["metrics"]
            ?.jsonObject

        assertTrue("Expected metrics object in Step 1 STATE_UPDATE JSON", stepOneMetricsObj != null)
        assertEquals(1, stepOneMetricsObj!!["currentStep"]?.jsonPrimitive?.int)
        assertEquals(AppSettings.DEFAULT_MAX_STEPS, stepOneMetricsObj["maxSteps"]?.jsonPrimitive?.int)
        assertEquals(0, stepOneMetricsObj["zeroTokenSteps"]?.jsonPrimitive?.int)
        assertEquals(0, stepOneMetricsObj["healedSteps"]?.jsonPrimitive?.int)
        assertEquals(0, stepOneMetricsObj["visionSteps"]?.jsonPrimitive?.int)
    }

    private fun readHttpResponseHeaders(input: BufferedInputStream): String {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            out.write(b)
            matched = when {
                (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        return String(out.toByteArray(), StandardCharsets.US_ASCII)
    }

    private fun buildMaskedClientTextFrame(text: String): ByteArray {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val mask = byteArrayOf(0x37, 0xFA.toByte(), 0x21, 0x3D)
        val out = ByteArrayOutputStream()
        out.write(0x81) // FIN + TEXT
        when {
            payload.size <= 125 -> out.write(0x80 or payload.size)
            else -> {
                out.write(0x80 or 126)
                out.write((payload.size shr 8) and 0xFF)
                out.write(payload.size and 0xFF)
            }
        }
        out.write(mask)
        for (i in payload.indices) {
            out.write(payload[i].toInt() xor mask[i % 4].toInt())
        }
        return out.toByteArray()
    }
}
