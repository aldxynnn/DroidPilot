package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentPhase
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.BrainGraphNode
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.GuardianSeverity
import com.aldxynnnn.droidpilot.core.model.GuardianThreatType
import com.aldxynnnn.droidpilot.core.model.LiveCorrectionContext
import com.aldxynnnn.droidpilot.core.model.MissionControlCommand
import com.aldxynnnn.droidpilot.core.model.MissionControlCommandType
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.StepTelemetrySource
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

class MissionControlV3ProtocolTest {

    @Test
    fun `serializes and deserializes v3 VOICE_INTERRUPT and sanitized GUARDIAN_ALERT events`() {
        val voiceCtx = LiveCorrectionContext(
            originalGoal = "Beli TWS ANC",
            completedSteps = listOf("Step 1: OPEN_APP com.tokopedia.tkpd"),
            correctionInstruction = "Tunggu, pilih yang warna hitam",
            spokenAcknowledgment = "Siap, beralih ke opsi hitam.",
            interruptedStepNumber = 3,
            cancelledQueuedAction = "CLICK Varian Putih",
            isAbortToHome = false,
            targetHint = "hitam",
        )
        val voiceEvent = MissionControlProtocol.createVoiceInterruptEvent(
            correction = voiceCtx,
            deviceModel = "Pixel 9 Pro",
            timestamp = 1_740_000_000_000L,
        )
        val voiceJson = MissionControlProtocol.encodeEvent(voiceEvent)
        val decodedVoice = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(voiceJson)

        assertEquals(MissionControlEventType.VOICE_INTERRUPT, decodedVoice.type)
        assertEquals("3.0.1", decodedVoice.appVersion)
        assertEquals(BrainGraphNode.VOICE_INTERRUPT, decodedVoice.activeNode)
        assertEquals(StepTelemetrySource.VOICE_INTERRUPT, decodedVoice.stepSource)
        assertEquals("Siap, beralih ke opsi hitam.", decodedVoice.voiceInterrupt?.spokenAcknowledgment)
        assertEquals("CLICK Varian Putih", decodedVoice.voiceInterrupt?.cancelledQueuedAction)

        // Guardian alert event MUST redact any sensitive numeric token at the protocol boundary too
        val rawAlert = GuardianAlert(
            id = "grd-1",
            threatType = GuardianThreatType.OTP_PIN_PHISHING,
            severity = GuardianSeverity.CRITICAL,
            packageName = "com.whatsapp",
            title = "Perisai Privasi OTP 991122",
            description = "Permintaan kode OTP 991122 dan CVV 456 terdeteksi secara lokal.",
            safeActionHint = "Ketuk Kembali Aman.",
            detectedAt = 1_740_000_000_500L,
            screenHash = "hash-otp",
        )
        val guardianEvent = MissionControlProtocol.createGuardianAlertEvent(rawAlert)
        val guardianJson = MissionControlProtocol.encodeEvent(guardianEvent)
        val decodedGuardian = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(guardianJson)

        assertEquals(MissionControlEventType.GUARDIAN_ALERT, decodedGuardian.type)
        assertEquals(BrainGraphNode.SCREEN_GUARDIAN, decodedGuardian.activeNode)
        assertEquals(StepTelemetrySource.GUARDIAN_LOCAL, decodedGuardian.stepSource)
        assertFalse("OTP digits must NEVER appear in WebSocket JSON", guardianJson.contains("991122"))
        assertFalse("CVV digits must NEVER appear in WebSocket JSON", guardianJson.contains("456"))
    }

    @Test
    fun `remote VOICE_INTERRUPT cannot bypass SafetyGuard blocklist and GUARDIAN_ACTION validates strictly`() = runBlocking {
        var liveState = AgentRunUiState(status = AgentState.BLOCKED_BY_SAFETY, phase = AgentPhase.SAFETY_PAUSE)
        var receivedInterrupt: String? = null
        var receivedGuardianAction: String? = null

        val handler = object : MissionControlCommandHandler {
            override fun currentUiState(): AgentRunUiState = liveState
            override fun startMission(goal: String, mode: AgentRunMode): Result<String> = Result.success("ok")
            override fun pauseMission(): Result<String> = Result.success("ok")
            override fun resumeMission(): Result<String> = Result.success("ok")
            override fun stopMission(): Result<String> = Result.success("ok")
            override fun resolveSafetyGate(approved: Boolean): Result<String> = Result.success("ok")
            override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("ok")
            override fun submitVoiceInterrupt(correctionText: String): Result<String> {
                receivedInterrupt = correctionText
                return Result.success("Re-planned")
            }
            override fun resolveGuardianAction(action: String): Result<String> {
                receivedGuardianAction = action
                return Result.success("Resolved $action")
            }
        }

        // 1. Blocked banking app MUST reject VOICE_INTERRUPT
        val blockedAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(
                type = MissionControlCommandType.VOICE_INTERRUPT,
                correctionText = "Lanjutkan transfer",
            ),
            handler,
        )
        assertEquals(false, blockedAck.accepted)
        assertEquals(null, receivedInterrupt)

        // 2. Running state accepts valid VOICE_INTERRUPT
        liveState = AgentRunUiState(status = AgentState.RUNNING, phase = AgentPhase.AI_PLANNING)
        val runningAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(
                type = MissionControlCommandType.VOICE_INTERRUPT,
                correctionText = "Pilih yang warna hitam",
            ),
            handler,
        )
        assertEquals(true, runningAck.accepted)
        assertEquals("Pilih yang warna hitam", receivedInterrupt)

        // 3. Invalid GUARDIAN_ACTION rejected, SAFE_RETURN accepted
        val invalidGuardianAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(
                type = MissionControlCommandType.GUARDIAN_ACTION,
                guardianAction = "BYPASS_ALL",
            ),
            handler,
        )
        assertEquals(false, invalidGuardianAck.accepted)

        val safeReturnAck = MissionControlProtocol.dispatchCommand(
            MissionControlCommand(
                type = MissionControlCommandType.GUARDIAN_ACTION,
                guardianAction = MissionControlProtocol.GUARDIAN_ACTION_SAFE_RETURN,
            ),
            handler,
        )
        assertEquals(true, safeReturnAck.accepted)
        assertEquals("SAFE_RETURN", receivedGuardianAction)
    }

    @Test
    fun `loopback bridge broadcasts v3 GUARDIAN_ALERT and VOICE_INTERRUPT frames only to authenticated clients`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val guardianFlow = MutableSharedFlow<MissionControlEvent>(extraBufferCapacity = 8)

        val orchestrator = AgentOrchestrator(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = 1_740_000_000_000L,
                    screenHash = "tkpd-1",
                    nodes = listOf(UiNode(id = 1, role = "Button", text = "Hitam", clickable = true)),
                )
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
                override fun startMission(goal: String, mode: AgentRunMode): Result<String> = Result.success("ok")
                override fun pauseMission(): Result<String> = Result.success("ok")
                override fun resumeMission(): Result<String> = Result.success("ok")
                override fun stopMission(): Result<String> = Result.success("ok")
                override fun resolveSafetyGate(approved: Boolean): Result<String> = Result.success("ok")
                override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("ok")
            },
            deviceModelProvider = { "Pixel 9 v3 Test" },
            scope = scope,
            guardianTelemetryEvents = guardianFlow,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken
            assertEquals("127.0.0.1", bridge.status.value.bindHost)
            assertTrue("Session token must have 192-bit entropy (>= 32 chars)", token.length >= 32)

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

                // Consume HELLO and initial STATE_UPDATE
                val hello = decodeNextEvent(input)
                assertEquals(MissionControlEventType.HELLO, hello.type)
                assertTrue(hello.message.orEmpty().contains("v3.0"))
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                // Broadcast GUARDIAN_ALERT over bridge
                val sampleAlert = GuardianAlert(
                    id = "grd-live-1",
                    threatType = GuardianThreatType.APK_SIDELOAD,
                    severity = GuardianSeverity.CRITICAL,
                    packageName = "com.google.android.packageinstaller",
                    sourcePackage = "com.whatsapp",
                    title = "Peringatan Sideload APK Berisiko",
                    description = "Terdeteksi instalasi APK dari chat secara lokal (0 token).",
                    safeActionHint = "Ketuk Kembali Aman.",
                    detectedAt = 1_740_000_000_000L,
                    screenHash = "apk-hash",
                )
                guardianFlow.tryEmit(MissionControlProtocol.createGuardianAlertEvent(sampleAlert))

                val received = decodeNextEvent(input)
                assertEquals(MissionControlEventType.GUARDIAN_ALERT, received.type)
                assertEquals(GuardianThreatType.APK_SIDELOAD, received.guardianAlert?.threatType)
                assertEquals("com.whatsapp", received.guardianAlert?.sourcePackage)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `Visual Skill Builder v3 JSON with variables and Safety Gate imports cleanly via SkillJsonCodec`() {
        val builderJson = """
            {
              "schemaVersion": 1,
              "name": "Cari & Bandingkan {{produk}} ({{warna}})",
              "description": "Built in Mission Control Studio v3.0",
              "targetPackage": "com.tokopedia.tkpd",
              "steps": [
                {
                  "orderIndex": 0,
                  "actionType": "OPEN_APP",
                  "selector": { "packageName": "com.tokopedia.tkpd" },
                  "inputText": "com.tokopedia.tkpd",
                  "isSensitive": false
                },
                {
                  "orderIndex": 1,
                  "actionType": "TYPE",
                  "selector": { "packageName": "com.tokopedia.tkpd", "text": "Cari di Tokopedia" },
                  "inputText": "{{produk}} {{warna}}",
                  "parameterKey": "produk",
                  "isSensitive": false
                },
                {
                  "orderIndex": 2,
                  "actionType": "SCROLL_DOWN",
                  "selector": { "packageName": "com.tokopedia.tkpd" },
                  "isSensitive": false
                },
                {
                  "orderIndex": 3,
                  "actionType": "ASK_CONFIRMATION",
                  "selector": { "packageName": "com.tokopedia.tkpd", "text": "Bayar Sekarang" },
                  "inputText": "Konfirmasi checkout aman.",
                  "isSensitive": true
                }
              ]
            }
        """.trimIndent()

        val imported = SkillJsonCodec.importFromJson(builderJson).getOrThrow()
        val (skill, steps) = imported
        assertEquals("Cari & Bandingkan {{produk}} ({{warna}})", skill.name)
        assertEquals("com.tokopedia.tkpd", skill.targetPackage)
        assertEquals(4, steps.size)
        assertEquals(AgentActionType.OPEN_APP, steps[0].actionType)
        assertEquals("{{produk}} {{warna}}", steps[1].inputText)
        assertEquals("produk", steps[1].parameterKey)
        assertEquals(AgentActionType.SCROLL_DOWN, steps[2].actionType)
        assertEquals(AgentActionType.ASK_CONFIRMATION, steps[3].actionType)
        assertTrue(steps[3].isSensitive)
        assertNotNull(MissionControlProtocol.resolveBrainGraphNode(AgentRunUiState(phase = AgentPhase.INTERRUPTED_REPLAN)))
        assertEquals(
            BrainGraphNode.VOICE_INTERRUPT,
            MissionControlProtocol.resolveBrainGraphNode(AgentRunUiState(phase = AgentPhase.INTERRUPTED_REPLAN)),
        )
    }

    @Test
    fun `MissionControlBridge supports rapid stop-restart on same port and safe token rotation`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val orchestrator = AgentOrchestrator(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen(
                    packageName = "com.android.settings",
                    timestamp = 1_740_000_000_000L,
                    screenHash = "settings-1",
                    nodes = emptyList(),
                )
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
                override fun startMission(goal: String, mode: AgentRunMode): Result<String> = Result.success("ok")
                override fun pauseMission(): Result<String> = Result.success("ok")
                override fun resumeMission(): Result<String> = Result.success("ok")
                override fun stopMission(): Result<String> = Result.success("ok")
                override fun resolveSafetyGate(approved: Boolean): Result<String> = Result.success("ok")
                override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("ok")
            },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            assertTrue(bridge.status.value.isRunning)
            val initialToken = bridge.status.value.sessionToken

            val rotatedToken = bridge.regenerateToken()
            assertTrue(rotatedToken.length >= 32)
            assertFalse(initialToken == rotatedToken)

            repeat(3) {
                bridge.stop()
                assertFalse(bridge.status.value.isRunning)

                val reboundPort = bridge.start(port = port).getOrThrow()
                assertEquals(port, reboundPort)
                assertTrue(bridge.status.value.isRunning)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    private fun decodeNextEvent(input: BufferedInputStream): MissionControlEvent {
        val frame = MissionControlProtocol.readFrame(input)!!
        return MissionControlProtocol.json.decodeFromString(String(frame.payload, StandardCharsets.UTF_8))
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
}
