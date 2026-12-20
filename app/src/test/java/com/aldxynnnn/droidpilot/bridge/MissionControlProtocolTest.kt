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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

class MissionControlProtocolTest {

    @Test
    fun `bridge enforces strict loopback host 127_0_0_1 and generates unique 192-bit session tokens`() {
        assertEquals("127.0.0.1", MissionControlProtocol.LOOPBACK_BIND_HOST)
        assertEquals(8765, MissionControlProtocol.DEFAULT_PORT)
        assertEquals("1.0.0", MissionControlProtocol.APP_VERSION)

        val tokenA = MissionControlProtocol.generateSessionToken()
        val tokenB = MissionControlProtocol.generateSessionToken()
        assertEquals(32, tokenA.length)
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
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            MissionControlProtocol.computeWebSocketAcceptKey("dGhlIHNhbXBsZSBub25jZQ=="),
        )
    }

    @Test
    fun `WebSocket frame codec handles masked client frames rejects oversized DoS frames and rejects mutating commands`() {
        val samplePayload = """{"type":"GET_UI_SNAPSHOT","requestId":"snap-1"}"""
        val maskedClientBytes = buildMaskedClientTextFrame(samplePayload)
        val decoded = MissionControlProtocol.readFrame(ByteArrayInputStream(maskedClientBytes))
        assertEquals(MissionControlProtocol.OPCODE_TEXT, decoded?.opcode)
        assertEquals(samplePayload, String(decoded!!.payload, StandardCharsets.UTF_8))

        val cmd = MissionControlProtocol.decodeCommand(samplePayload).getOrThrow()
        assertEquals(MissionControlCommandType.GET_UI_SNAPSHOT, cmd.type)
        assertEquals("snap-1", cmd.requestId)

        // Mutating or legacy commands must be rejected at decode time
        listOf(
            """{"type":"APPROVE_SAFETY","approved":true}""",
            """{"type":"START_MISSION","goal":"transfer"}""",
            """{"type":"PING_MESH"}""",
            """{"type":"VOICE_INTERRUPT"}""",
            """{"type":"RUN_SKILL"}""",
        ).forEach { forbidden ->
            assertTrue("Expected decode failure for $forbidden", MissionControlProtocol.decodeCommand(forbidden).isFailure)
        }

        // Oversized frame header (> 256 KB) must be rejected cleanly
        val oversizedHeader = byteArrayOf(
            0x81.toByte(),
            0x7F.toByte(),
            0, 0, 0, 0, 0, 0x10, 0, 0,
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
    fun `read-only dispatchCommand serves PING and GET_UI_SNAPSHOT accurately`() {
        val sampleScreen = CompressedScreen(
            packageName = "com.android.settings",
            timestamp = 1_733_000_000_000L,
            screenHash = "settings-home",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Battery", clickable = true)),
        )
        val provider = object : DebugBridgeDataProvider {
            override fun currentUiState(): AgentRunUiState = AgentRunUiState()
            override fun captureUiTreeSnapshot(): CompressedScreen = sampleScreen
        }

        val pong = MissionControlProtocol.dispatchCommand(
            command = MissionControlCommand(type = MissionControlCommandType.PING, requestId = "p-1"),
            dataProvider = provider,
            deviceModel = "Pixel Test",
        )
        assertEquals(MissionControlEventType.PONG, pong.type)
        assertEquals("p-1", pong.requestId)
        assertEquals(true, pong.accepted)
        assertEquals("1.0.0", pong.appVersion)

        val snap = MissionControlProtocol.dispatchCommand(
            command = MissionControlCommand(type = MissionControlCommandType.GET_UI_SNAPSHOT, requestId = "s-1"),
            dataProvider = provider,
            deviceModel = "Pixel Test",
        )
        assertEquals(MissionControlEventType.UI_TREE_SNAPSHOT, snap.type)
        assertEquals("s-1", snap.requestId)
        assertEquals(true, snap.accepted)
        assertEquals("com.android.settings", snap.uiTreeSnapshot?.packageName)
        assertEquals(1, snap.uiTreeSnapshot?.nodes?.size)

        val emptyProvider = object : DebugBridgeDataProvider {
            override fun currentUiState(): AgentRunUiState = AgentRunUiState()
            override fun captureUiTreeSnapshot(): CompressedScreen? = null
        }
        val missingSnap = MissionControlProtocol.dispatchCommand(
            command = MissionControlCommand(type = MissionControlCommandType.GET_UI_SNAPSHOT, requestId = "s-2"),
            dataProvider = emptyProvider,
        )
        assertEquals(MissionControlEventType.UI_TREE_SNAPSHOT, missingSnap.type)
        assertEquals(false, missingSnap.accepted)
        assertNull(missingSnap.uiTreeSnapshot)
    }

    @Test
    fun `live loopback bridge enforces auth streams safety state and rejects mutating commands`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bankingScreen = CompressedScreen(
            packageName = "com.bca",
            timestamp = 1_733_000_000_000L,
            screenHash = "bca-blocked",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Transfer", clickable = true)),
        )
        val orchestrator = createTestOrchestrator(bankingScreen, scope)
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            dataProvider = object : DebugBridgeDataProvider {
                override fun currentUiState(): AgentRunUiState = orchestrator.uiState.value
                override fun captureUiTreeSnapshot(): CompressedScreen = bankingScreen
            },
            deviceModelProvider = { "Pixel 9 Test" },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken
            assertTrue(bridge.status.value.isRunning)
            assertEquals("127.0.0.1", bridge.status.value.bindHost)

            // 1. Wrong token must receive HTTP 401
            Socket("127.0.0.1", port).use { badSocket ->
                badSocket.soTimeout = 3_000
                writeUpgradeRequest(badSocket, port, "/?token=wrong-token")
                val responseLine = badSocket.getInputStream().bufferedReader().readLine()
                assertTrue("Expected 401 Unauthorized, got: $responseLine", responseLine.contains("401"))
            }

            // 2. Valid token upgrades and receives HELLO, STATE_UPDATE, and initial UI_TREE_SNAPSHOT
            Socket("127.0.0.1", port).use { wsSocket ->
                wsSocket.soTimeout = 4_000
                val out = wsSocket.getOutputStream()
                val input = BufferedInputStream(wsSocket.getInputStream())
                writeUpgradeRequest(wsSocket, port, "/?token=$token")

                val headers = readHttpResponseHeaders(input)
                assertTrue(headers.contains("101 Switching Protocols"))
                assertTrue(headers.contains("s3pPLMBiTxaQ9kYGzzhZRbK+xOo="))

                val hello = decodeNextEvent(input)
                assertEquals(MissionControlEventType.HELLO, hello.type)
                assertEquals("1.0.0", hello.appVersion)

                val initState = decodeNextEvent(input)
                assertEquals(MissionControlEventType.STATE_UPDATE, initState.type)

                val initSnap = decodeNextEvent(input)
                assertEquals(MissionControlEventType.UI_TREE_SNAPSHOT, initSnap.type)
                assertEquals("com.bca", initSnap.uiTreeSnapshot?.packageName)

                // Read-only PING -> PONG
                val pingJson = MissionControlProtocol.json.encodeToString(
                    MissionControlCommand(type = MissionControlCommandType.PING, requestId = "ping-1"),
                )
                out.write(buildMaskedClientTextFrame(pingJson))
                out.flush()
                val pong = decodeNextEvent(input)
                assertEquals(MissionControlEventType.PONG, pong.type)
                assertEquals("ping-1", pong.requestId)

                // Mutating command must be rejected with accepted = false
                out.write(buildMaskedClientTextFrame("""{"type":"APPROVE_SAFETY","approved":true}"""))
                out.flush()
                val rejectedAck = decodeNextEvent(input)
                assertEquals(MissionControlEventType.COMMAND_ACK, rejectedAck.type)
                assertEquals(false, rejectedAck.accepted)

                // Explicit GET_UI_SNAPSHOT returns fresh snapshot
                val snapCmd = MissionControlProtocol.json.encodeToString(
                    MissionControlCommand(type = MissionControlCommandType.GET_UI_SNAPSHOT, requestId = "snap-2"),
                )
                out.write(buildMaskedClientTextFrame(snapCmd))
                out.flush()
                val snapEvt = decodeNextEvent(input)
                assertEquals(MissionControlEventType.UI_TREE_SNAPSHOT, snapEvt.type)
                assertEquals("snap-2", snapEvt.requestId)
                assertEquals("bca-blocked", snapEvt.uiTreeSnapshot?.screenHash)

                // Orchestrator safety gate transition must broadcast BLOCKED_BY_SAFETY
                orchestrator.startTask("Transfer dana")
                var sawBlockedState = false
                repeat(8) {
                    if (sawBlockedState) return@repeat
                    val evt = decodeNextEvent(input)
                    if (evt.type == MissionControlEventType.STATE_UPDATE && evt.status == AgentState.BLOCKED_BY_SAFETY.name) {
                        sawBlockedState = true
                        assertEquals(BrainGraphNode.SAFETY_GATE, evt.activeNode)
                    }
                }
                assertTrue("Expected SafetyGuard BLOCKED_BY_SAFETY broadcast", sawBlockedState)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `bridge supports rapid stop restart on same port and safe token rotation`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val screen = CompressedScreen(packageName = "com.android.settings", timestamp = 1L, screenHash = "s", nodes = emptyList())
        val orchestrator = createTestOrchestrator(screen, scope)
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            dataProvider = object : DebugBridgeDataProvider {
                override fun currentUiState(): AgentRunUiState = orchestrator.uiState.value
                override fun captureUiTreeSnapshot(): CompressedScreen = screen
            },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            bridge.stop()
            val restartedPort = bridge.start(port = port).getOrThrow()
            assertEquals(port, restartedPort)

            val oldToken = bridge.status.value.sessionToken
            val newToken = bridge.regenerateToken()
            assertNotEquals(oldToken, newToken)
            assertEquals(newToken, bridge.status.value.sessionToken)
            assertEquals(0, bridge.status.value.connectedClients)
            assertTrue(MissionControlProtocol.isTokenValid(newToken, newToken))
            assertFalse(MissionControlProtocol.isTokenValid(newToken, oldToken))
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `encodeEvent always serializes all default MissionControlMetrics fields and waiting safety payload`() {
        val waitingState = MissionControlProtocol.mapUiStateToEvent(
            state = AgentRunUiState(
                status = AgentState.WAITING_CONFIRMATION,
                phase = AgentPhase.SAFETY_PAUSE,
                currentStep = 0,
                maxSteps = AppSettings.DEFAULT_MAX_STEPS,
                pendingConfirmation = PendingConfirmation(
                    action = AgentAction("Pay", AgentActionType.CLICK, targetNodeId = 5),
                    reason = "Sensitive keyword 'bayar'",
                    matchedKeyword = "bayar",
                    targetLabel = "Bayar Sekarang",
                    isFromSafetyGate = true,
                ),
            ),
            deviceModel = "Pixel 9 Test",
            timestamp = 1_733_071_200_000L,
        )

        assertEquals(BrainGraphNode.SAFETY_GATE, waitingState.activeNode)
        assertEquals("bayar", waitingState.pendingSafety?.matchedKeyword)

        val encoded = MissionControlProtocol.encodeEvent(waitingState)
        val metricsObj = MissionControlProtocol.json
            .parseToJsonElement(encoded)
            .jsonObject["metrics"]
            ?.jsonObject

        assertNotNull("Expected metrics object in STATE_UPDATE JSON", metricsObj)
        assertEquals(0, metricsObj!!["currentStep"]?.jsonPrimitive?.int)
        assertEquals(AppSettings.DEFAULT_MAX_STEPS, metricsObj["maxSteps"]?.jsonPrimitive?.int)
        assertEquals(0, metricsObj["zeroTokenSteps"]?.jsonPrimitive?.int)
        assertEquals(0, metricsObj["healedSteps"]?.jsonPrimitive?.int)
        assertEquals(0, metricsObj["visionSteps"]?.jsonPrimitive?.int)
    }

    private fun createTestOrchestrator(
        screen: CompressedScreen,
        scope: CoroutineScope,
    ): AgentOrchestrator = AgentOrchestrator(
        screenObserver = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = screen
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

    private fun writeUpgradeRequest(socket: Socket, port: Int, target: String) {
        val out = socket.getOutputStream()
        val req = "GET $target HTTP/1.1\r\n" +
            "Host: 127.0.0.1:$port\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
            "Sec-WebSocket-Version: 13\r\n\r\n"
        out.write(req.toByteArray(StandardCharsets.US_ASCII))
        out.flush()
    }

    private fun decodeNextEvent(input: BufferedInputStream): MissionControlEvent {
        val frame = MissionControlProtocol.readFrame(input)!!
        return MissionControlProtocol.json.decodeFromString<MissionControlEvent>(
            String(frame.payload, StandardCharsets.UTF_8),
        )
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

    @Test
    fun `encodeEvent always includes timestamp and appVersion even with encodeDefaults false`() {
        val event = MissionControlEvent(
            type = MissionControlEventType.PONG,
            deviceModel = "Pixel",
        )
        val encoded = MissionControlProtocol.encodeEvent(event)
        val jsonObj = MissionControlProtocol.json.parseToJsonElement(encoded).jsonObject
        assertNotNull("timestamp must always be serialized", jsonObj["timestamp"])
        assertEquals("1.0.0", jsonObj["appVersion"]?.jsonPrimitive?.content)
    }

    private fun buildMaskedClientTextFrame(text: String): ByteArray {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val mask = byteArrayOf(0x37, 0xFA.toByte(), 0x21, 0x3D)
        val out = ByteArrayOutputStream()
        out.write(0x81)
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
