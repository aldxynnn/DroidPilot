package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.agent.AgentPersistence
import com.aldxynnnn.droidpilot.core.agent.AgentPlanner
import com.aldxynnnn.droidpilot.core.agent.AgentRunUiState
import com.aldxynnnn.droidpilot.core.agent.AgentSettingsProvider
import com.aldxynnnn.droidpilot.core.agent.LlmPlanResponse
import com.aldxynnnn.droidpilot.core.agent.StepHistoryItem
import com.aldxynnnn.droidpilot.core.agent.guardian.GuardianSanitizer
import com.aldxynnnn.droidpilot.core.agent.planner.MockAiProvider
import com.aldxynnnn.droidpilot.core.agent.skills.SkillReplayEngine
import com.aldxynnnn.droidpilot.core.agent.skills.SkillStore
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.data.skills.SkillJsonCodec
import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.AgentRunMode
import com.aldxynnnn.droidpilot.core.model.AgentState
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.MeshArtifactStatus
import com.aldxynnnn.droidpilot.core.model.MeshArtifactStructuredPayload
import com.aldxynnnn.droidpilot.core.model.MeshHandshakePayload
import com.aldxynnnn.droidpilot.core.model.MeshSkillSummary
import com.aldxynnnn.droidpilot.core.model.MissionControlCommand
import com.aldxynnnn.droidpilot.core.model.MissionControlCommandType
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import com.aldxynnnn.droidpilot.core.model.ResearchComparisonReport
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import com.aldxynnnn.droidpilot.core.model.UiNode
import com.aldxynnnn.droidpilot.core.safety.SafetyGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MissionControlMeshProtocolTest {

    @Test
    fun `PING_MESH replies with MESH_HANDSHAKE containing readiness flags and availableSkills on wire JSON`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen(
                    packageName = "com.android.launcher",
                    timestamp = 1_740_000_000_000L,
                    screenHash = "home-1",
                    nodes = emptyList(),
                )
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> = Result.success(Unit)
            },
        )
        val catalog = listOf(
            MeshSkillSummary(id = 10L, name = "Cari di Tokopedia", parameterKeys = listOf("produk", "warna")),
            MeshSkillSummary(id = 20L, name = "Buka Pengaturan Wi-Fi", parameterKeys = emptyList()),
        )
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = object : BaseCommandHandler(orchestrator) {
                override suspend fun getMeshHandshake(): MeshHandshakePayload = MeshHandshakePayload(
                    accessibilityReady = true,
                    guardianEnabled = true,
                    availableSkills = catalog,
                )
            },
            deviceModelProvider = { "Google Pixel 9 Pro" },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken

            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 4_000
                val out = ws.getOutputStream()
                val input = BufferedInputStream(ws.getInputStream())
                performUpgrade(out, input, port, queryToken = token)

                val hello = decodeNextEvent(input)
                assertEquals(MissionControlEventType.HELLO, hello.type)
                assertEquals("3.1", hello.protocolVersion)
                assertTrue(hello.message.orEmpty().contains("v3.0"))
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                val pingJson = """{"type":"PING_MESH","requestId":"req-mesh-1","correlationId":"corr-handshake-1"}"""
                out.write(buildMaskedClientTextFrame(pingJson))
                out.flush()

                val rawHandshakeFrame = readNextRawFrameMatching(input, "MESH_HANDSHAKE")
                val rawObj = Json.parseToJsonElement(rawHandshakeFrame).jsonObject
                val payloadObj = rawObj["meshHandshake"]!!.jsonObject

                // Pastikan seluruh field wajib (termasuk nilai default) benar-benar hadir di wire JSON untuk GhostOS
                assertEquals("android", payloadObj["device"]?.jsonPrimitive?.content)
                assertEquals("3.0.1", payloadObj["appVersion"]?.jsonPrimitive?.content)
                assertEquals("3.1", payloadObj["protocolVersion"]?.jsonPrimitive?.content)
                assertEquals("true", payloadObj["accessibilityReady"]?.jsonPrimitive?.content)
                assertEquals("true", payloadObj["guardianEnabled"]?.jsonPrimitive?.content)
                assertEquals(2, payloadObj["availableSkills"]?.jsonArray?.size)

                val decoded = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(rawHandshakeFrame)
                assertEquals(MissionControlEventType.MESH_HANDSHAKE, decoded.type)
                assertEquals("3.1", decoded.protocolVersion)
                assertEquals("req-mesh-1", decoded.requestId)
                assertEquals("corr-handshake-1", decoded.correlationId)
                assertEquals("Google Pixel 9 Pro", decoded.deviceModel)
                assertEquals(true, decoded.accepted)
                assertEquals(catalog, decoded.meshHandshake?.availableSkills)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `RUN_SKILL executes SkillReplayEngine with parameter substitution, normalizer, popup guard, and correlationId`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val stage = AtomicInteger(0)
        val executedActions = CopyOnWriteArrayList<AgentAction>()
        val fakeClock = AtomicLong(1_740_000_100_000L)

        // Stage 0: Home launcher (memicu StartStateNormalizer -> OPEN_APP com.tokopedia.tkpd)
        // Stage 1: Tokopedia dengan pop-up promo (memicu LocalPopupInterceptor -> CLICK "Nanti Saja")
        // Stage 2: Tokopedia siap menerima TYPE {{produk}} {{warna}}
        // Stage 3: Teks sudah terketik, siap CLICK tombol "Cari"
        // Stage 4: Hasil pencarian tampil
        val screenObserver = object : ScreenObserver {
            override fun captureScreen(): CompressedScreen = when (stage.get()) {
                0 -> CompressedScreen(
                    packageName = "com.google.android.apps.nexuslauncher",
                    timestamp = fakeClock.addAndGet(10L),
                    screenHash = "launcher-home",
                    nodes = listOf(UiNode(id = 1, role = "Text", text = "Beranda", clickable = false)),
                )
                1 -> CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = fakeClock.addAndGet(10L),
                    screenHash = "tkpd-promo-popup",
                    nodes = listOf(
                        UiNode(id = 10, role = "Text", text = "Promo Cashback Spesial!"),
                        UiNode(id = 11, role = "Button", text = "Nanti Saja", clickable = true),
                    ),
                )
                2 -> CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = fakeClock.addAndGet(10L),
                    screenHash = "tkpd-search-empty",
                    nodes = listOf(
                        UiNode(
                            id = 20,
                            role = "EditText",
                            text = "Cari di Tokopedia",
                            clickable = true,
                            editable = true,
                        ),
                        UiNode(id = 21, role = "Button", text = "Cari", clickable = true),
                    ),
                )
                3 -> CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = fakeClock.addAndGet(10L),
                    screenHash = "tkpd-search-filled",
                    nodes = listOf(
                        UiNode(
                            id = 20,
                            role = "EditText",
                            text = "TWS ANC hitam",
                            clickable = true,
                            editable = true,
                        ),
                        UiNode(id = 21, role = "Button", text = "Cari", clickable = true),
                    ),
                )
                else -> CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = fakeClock.addAndGet(10L),
                    screenHash = "tkpd-search-results",
                    nodes = listOf(
                        UiNode(id = 30, role = "Text", text = "Sony WF-1000XM5 Hitam"),
                    ),
                )
            }
        }

        val actionExecutor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedActions += action
                when (action.action) {
                    AgentActionType.OPEN_APP -> stage.set(1)
                    AgentActionType.CLICK -> when (action.targetNodeId) {
                        11 -> stage.set(2)
                        21 -> stage.set(4)
                    }
                    AgentActionType.TYPE -> stage.set(3)
                    else -> Unit
                }
                return Result.success(Unit)
            }
        }

        val skill = SkillWithSteps(
            skill = SkillEntity(
                id = 42L,
                name = "Cari Produk Tokopedia",
                description = "Cari produk dengan variabel dinamis",
                targetPackage = "com.tokopedia.tkpd",
            ),
            steps = listOf(
                SkillStepEntity(
                    id = 101L,
                    skillId = 42L,
                    orderIndex = 0,
                    actionType = AgentActionType.TYPE,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.tokopedia.tkpd", text = "Cari di Tokopedia"),
                    ),
                    inputText = "{{produk}} {{warna}}",
                    parameterKey = "produk",
                ),
                SkillStepEntity(
                    id = 102L,
                    skillId = 42L,
                    orderIndex = 1,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.tokopedia.tkpd", text = "Cari"),
                    ),
                ),
            ),
        )
        val store = InMemorySkillStore(listOf(skill))
        val settingsProvider = defaultSettingsProvider()
        val persistence = InMemoryPersistence()
        val replayEngine = SkillReplayEngine(
            screenObserver = screenObserver,
            actionExecutor = actionExecutor,
            planner = MockAiProvider(simulatedLatencyMs = 0L),
            safetyEvaluator = SafetyGuard(),
            settingsProvider = settingsProvider,
            skillStore = store,
            persistence = persistence,
            clock = { fakeClock.addAndGet(50L) },
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = screenObserver,
            actionExecutor = actionExecutor,
            skillReplayEngine = replayEngine,
            clock = { fakeClock.addAndGet(50L) },
        )

        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = object : BaseCommandHandler(orchestrator) {
                override suspend fun runSkill(
                    skillId: Long?,
                    skillName: String?,
                    parameters: Map<String, String>,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    val target = MissionControlProtocol.resolveSkillForExecution(
                        skills = store.allSkills(),
                        skillId = skillId,
                        skillName = skillName,
                        idSelector = { it.skill.id },
                        nameSelector = { it.skill.name },
                    )
                    orchestrator.startSkillReplay(
                        skillId = target.skill.id,
                        parameters = parameters,
                        correlationId = correlationId,
                        emitMeshArtifact = true,
                    )
                    "Skill '${target.skill.name}' (#${target.skill.id}) dimulai."
                }
            },
            deviceModelProvider = { "Pixel 9 Mesh" },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken

            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 5_000
                val out = ws.getOutputStream()
                val input = BufferedInputStream(ws.getInputStream())
                performUpgrade(out, input, port, queryToken = token)

                // Consume HELLO + initial STATE_UPDATE
                assertEquals(MissionControlEventType.HELLO, decodeNextEvent(input).type)
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                val runSkillJson = MissionControlProtocol.json.encodeToString(
                    MissionControlCommand(
                        type = MissionControlCommandType.RUN_SKILL,
                        skillName = "cari produk tokopedia",
                        parameters = mapOf("produk" to "TWS ANC", "warna" to "hitam"),
                        correlationId = "ghost-corr-777",
                        requestId = "req-run-777",
                    ),
                )
                out.write(buildMaskedClientTextFrame(runSkillJson))
                out.flush()

                var ackEvent: MissionControlEvent? = null
                var artifactEvent: MissionControlEvent? = null
                for (attempt in 0 until 40) {
                    val evt = decodeNextEvent(input)
                    if (evt.type == MissionControlEventType.COMMAND_ACK && evt.requestId == "req-run-777") {
                        ackEvent = evt
                    }
                    if (evt.type == MissionControlEventType.MESH_ARTIFACT) {
                        artifactEvent = evt
                    }
                    if (ackEvent != null && artifactEvent != null) break
                }

                assertNotNull("Expected COMMAND_ACK for RUN_SKILL", ackEvent)
                assertEquals(true, ackEvent!!.accepted)
                assertEquals(MissionControlCommandType.RUN_SKILL, ackEvent!!.command)
                assertEquals("ghost-corr-777", ackEvent!!.correlationId)

                // Verifikasi StartStateNormalizer + LocalPopupInterceptor + Substitusi {{produk}} {{warna}}
                assertTrue(
                    "StartStateNormalizer must launch com.tokopedia.tkpd first",
                    executedActions.any { it.action == AgentActionType.OPEN_APP && it.text == "com.tokopedia.tkpd" },
                )
                assertTrue(
                    "LocalPopupInterceptor must dismiss promo popup locally",
                    executedActions.any { it.action == AgentActionType.CLICK && it.targetNodeId == 11 },
                )
                val typedAction = executedActions.firstOrNull { it.action == AgentActionType.TYPE }
                assertNotNull("Expected substituted TYPE action", typedAction)
                assertEquals("TWS ANC hitam", typedAction!!.text)

                assertNotNull("Expected automatic MESH_ARTIFACT upon skill completion", artifactEvent)
                val artifact = artifactEvent!!.meshArtifact
                assertNotNull(artifact)
                assertEquals("ghost-corr-777", artifact!!.correlationId)
                assertEquals("android", artifact.sourceDevice)
                assertEquals("SKILL_REPLAY", artifact.mode)
                assertEquals(MeshArtifactStatus.SUCCESS, artifact.status)
                assertTrue(artifact.timestampMs > 0L)
                assertTrue(artifact.summary.contains("Cari Produk Tokopedia"))

                val structured = MissionControlProtocol.json.decodeFromString<MeshArtifactStructuredPayload>(
                    artifact.structuredPayloadJson,
                )
                assertEquals("SKILL_REPLAY", structured.kind)
                assertEquals(42L, structured.skillId)
                assertEquals("Cari Produk Tokopedia", structured.skillName)
                assertEquals(AgentState.COMPLETED.name, structured.agentState)
                assertEquals(2, structured.totalSteps)
                assertEquals(2, structured.completedSteps)
                assertEquals(2, structured.zeroTokenSteps)
                assertEquals(0, structured.healedByAiSteps)
                assertTrue(structured.stepSummaries.isNotEmpty())
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `RUN_SKILL enforces non-bypassable SafetyGuard blocklist and sensitive confirmation gate`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val executedCount = AtomicInteger(0)

        // 1. Banking App Blocklist (com.bca) MUST fail and emit MESH_ARTIFACT(FAILED / BLOCKED_BY_SAFETY)
        val blockedScreen = CompressedScreen(
            packageName = "com.bca",
            timestamp = 1_740_000_200_000L,
            screenHash = "bca-screen",
            nodes = listOf(UiNode(id = 1, role = "Button", text = "Transfer", clickable = true)),
        )
        val bankSkill = SkillWithSteps(
            skill = SkillEntity(
                id = 99L,
                name = "Transfer Cepat",
                description = "Blocked banking test",
                targetPackage = "com.bca",
            ),
            steps = listOf(
                SkillStepEntity(
                    id = 901L,
                    skillId = 99L,
                    orderIndex = 0,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.bca", text = "Transfer"),
                    ),
                ),
            ),
        )
        val store = InMemorySkillStore(listOf(bankSkill))
        val actionExecutor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                executedCount.incrementAndGet()
                return Result.success(Unit)
            }
        }
        val replayEngine = SkillReplayEngine(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = blockedScreen
            },
            actionExecutor = actionExecutor,
            planner = MockAiProvider(simulatedLatencyMs = 0L),
            safetyEvaluator = SafetyGuard(),
            settingsProvider = defaultSettingsProvider(),
            skillStore = store,
            persistence = InMemoryPersistence(),
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = blockedScreen
            },
            actionExecutor = actionExecutor,
            skillReplayEngine = replayEngine,
        )
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = object : BaseCommandHandler(orchestrator) {
                override suspend fun runSkill(
                    skillId: Long?,
                    skillName: String?,
                    parameters: Map<String, String>,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    orchestrator.startSkillReplay(skillId!!, parameters, correlationId, emitMeshArtifact = true)
                    "started"
                }
            },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken

            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 4_000
                val out = ws.getOutputStream()
                val input = BufferedInputStream(ws.getInputStream())
                performUpgrade(out, input, port, queryToken = token)

                assertEquals(MissionControlEventType.HELLO, decodeNextEvent(input).type)
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                out.write(
                    buildMaskedClientTextFrame(
                        """{"type":"RUN_SKILL","skillId":99,"correlationId":"corr-blocked-bca"}""",
                    ),
                )
                out.flush()

                val artifactEvt = readUntilEventType(input, MissionControlEventType.MESH_ARTIFACT)
                assertEquals(0, executedCount.get())
                val artifact = artifactEvt.meshArtifact!!
                assertEquals("corr-blocked-bca", artifact.correlationId)
                assertEquals(MeshArtifactStatus.FAILED, artifact.status)
                val structured = MissionControlProtocol.json.decodeFromString<MeshArtifactStructuredPayload>(
                    artifact.structuredPayloadJson,
                )
                assertEquals(AgentState.BLOCKED_BY_SAFETY.name, structured.agentState)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }

        // 2. Sensitive keyword ("Bayar Sekarang") MUST pause for Safety Gate; denying emits CANCELLED artifact
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val checkoutExecuted = AtomicInteger(0)
        val checkoutScreen = CompressedScreen(
            packageName = "com.tokopedia.tkpd",
            timestamp = 1_740_000_300_000L,
            screenHash = "tkpd-checkout",
            nodes = listOf(UiNode(id = 7, role = "Button", text = "Bayar Sekarang", clickable = true)),
        )
        val checkoutSkill = SkillWithSteps(
            skill = SkillEntity(
                id = 100L,
                name = "Checkout Aman",
                description = "Sensitive gate test",
                targetPackage = "com.tokopedia.tkpd",
            ),
            steps = listOf(
                SkillStepEntity(
                    id = 902L,
                    skillId = 100L,
                    orderIndex = 0,
                    actionType = AgentActionType.CLICK,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.tokopedia.tkpd", text = "Bayar Sekarang"),
                    ),
                    isSensitive = true,
                ),
            ),
        )
        val checkoutExecutor = object : UiActionExecutor {
            override suspend fun execute(action: AgentAction): Result<Unit> {
                checkoutExecuted.incrementAndGet()
                return Result.success(Unit)
            }
        }
        val checkoutReplay = SkillReplayEngine(
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = checkoutScreen
            },
            actionExecutor = checkoutExecutor,
            planner = MockAiProvider(simulatedLatencyMs = 0L),
            safetyEvaluator = SafetyGuard(),
            settingsProvider = defaultSettingsProvider(),
            skillStore = InMemorySkillStore(listOf(checkoutSkill)),
            persistence = InMemoryPersistence(),
            observeRetryDelayMs = 0L,
            loadingToleranceDelayMs = 0L,
        )
        val checkoutOrch = createOrchestrator(
            scope = scope2,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = checkoutScreen
            },
            actionExecutor = checkoutExecutor,
            skillReplayEngine = checkoutReplay,
        )
        val checkoutBridge = MissionControlBridge(
            orchestrator = checkoutOrch,
            commandHandler = object : BaseCommandHandler(checkoutOrch) {
                override suspend fun runSkill(
                    skillId: Long?,
                    skillName: String?,
                    parameters: Map<String, String>,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    checkoutOrch.startSkillReplay(skillId!!, parameters, correlationId, emitMeshArtifact = true)
                    "started"
                }

                override fun resolveSafetyGate(approved: Boolean): Result<String> = runCatching {
                    if (approved) checkoutOrch.confirmPendingAction() else checkoutOrch.denyPendingAction()
                    "resolved=$approved"
                }
            },
            scope = scope2,
        )

        try {
            val port = checkoutBridge.start(port = 0).getOrThrow()
            val token = checkoutBridge.status.value.sessionToken
            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 4_000
                val out = ws.getOutputStream()
                val input = BufferedInputStream(ws.getInputStream())
                performUpgrade(out, input, port, queryToken = token)

                assertEquals(MissionControlEventType.HELLO, decodeNextEvent(input).type)
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                out.write(
                    buildMaskedClientTextFrame(
                        """{"type":"RUN_SKILL","skillId":100,"correlationId":"corr-sensitive-deny"}""",
                    ),
                )
                out.flush()

                // Tunggu sampai Safety Gate meminta konfirmasi
                var sawWaiting = false
                for (attempt in 0 until 20) {
                    val evt = decodeNextEvent(input)
                    if (evt.type == MissionControlEventType.STATE_UPDATE &&
                        evt.status == AgentState.WAITING_CONFIRMATION.name
                    ) {
                        sawWaiting = true
                        break
                    }
                }
                assertTrue("Expected WAITING_CONFIRMATION Safety Gate pause", sawWaiting)
                assertEquals(0, checkoutExecuted.get())

                // Tolak aksi sensitif -> harus menghasilkan MESH_ARTIFACT(CANCELLED) tanpa mengeksekusi klik
                out.write(
                    buildMaskedClientTextFrame(
                        """{"type":"APPROVE_SAFETY","approved":false,"requestId":"deny-1"}""",
                    ),
                )
                out.flush()

                val artifactEvt = readUntilEventType(input, MissionControlEventType.MESH_ARTIFACT)
                assertEquals(0, checkoutExecuted.get())
                assertEquals("corr-sensitive-deny", artifactEvt.meshArtifact?.correlationId)
                assertEquals(MeshArtifactStatus.CANCELLED, artifactEvt.meshArtifact?.status)
            }
        } finally {
            checkoutBridge.stop()
            scope2.cancel()
        }
    }

    @Test
    fun `MESH_ARTIFACT sanitizes OTP, PIN, CVV, and card numbers while keeping valid JSON and research topPick`() = runBlocking {
        // 1. Unit-level verification of GuardianSanitizer.sanitizeJson & createMeshArtifactEvent
        val leakedStructuredJson = """
            {
              "kind": "RESEARCH_COMPARE",
              "taskRunId": 12345,
              "zeroTokenSteps": 4,
              "healedByAiSteps": 1,
              "durationMs": 1450,
              "otp": "991122",
              "userPin": 4829,
              "card_number": "4532-1234-5678-9012",
              "cvv": 456,
              "unexpectedCode": 887766,
              "topPick": {
                "title": "Sony WF-1000XM5 (OTP 991122)",
                "sourceApp": "Tokopedia",
                "primaryMetric": "Rp 450.000",
                "rating": "4.9/5",
                "highlights": ["PIN 4829 jangan dibagikan", "CVV 456 rahasia", "Kartu 4532 1234 5678 9012"],
                "deepLinkOrPackage": "com.tokopedia.tkpd",
                "isTopPick": true
              }
            }
        """.trimIndent()

        val artifactEvent = MissionControlProtocol.createMeshArtifactEvent(
            correlationId = "corr-sanitize-1",
            mode = AgentRunMode.RESEARCH_COMPARE.name,
            status = MeshArtifactStatus.SUCCESS,
            summary = "Top pick Rp 450.000 — kode OTP 991122, PIN=4829, CVV 456, kartu 4532-1234-5678-9012.",
            structuredPayloadJson = leakedStructuredJson,
            deviceModel = "Pixel 9",
            timestampMs = 1_740_000_500_000L,
            goal = "Cek pesanan OTP 991122",
        )
        val wireJson = MissionControlProtocol.encodeEvent(artifactEvent)

        // Zero-leak assertions across the ENTIRE serialized WebSocket frame
        assertFalse("OTP must NEVER leak", wireJson.contains("991122"))
        assertFalse("PIN must NEVER leak", wireJson.contains("4829"))
        assertFalse("CVV must NEVER leak", wireJson.contains("456"))
        assertFalse("Card number must NEVER leak", wireJson.contains("4532"))
        assertFalse("Card suffix must NEVER leak", wireJson.contains("9012"))
        assertFalse("Unexpected 6-digit numeric secret must NEVER leak", wireJson.contains("887766"))

        // Structured payload must remain valid parseable JSON with safe metrics & price format intact
        val parsedPayload = Json.parseToJsonElement(artifactEvent.meshArtifact!!.structuredPayloadJson).jsonObject
        assertEquals("12345", parsedPayload["taskRunId"]?.jsonPrimitive?.content)
        assertEquals("4", parsedPayload["zeroTokenSteps"]?.jsonPrimitive?.content)
        assertEquals("1", parsedPayload["healedByAiSteps"]?.jsonPrimitive?.content)
        assertEquals("1450", parsedPayload["durationMs"]?.jsonPrimitive?.content)
        assertEquals("[REDACTED]", parsedPayload["otp"]?.jsonPrimitive?.content)
        assertEquals("[REDACTED]", parsedPayload["userPin"]?.jsonPrimitive?.content)
        assertEquals("[REDACTED]", parsedPayload["card_number"]?.jsonPrimitive?.content)
        assertEquals("[REDACTED]", parsedPayload["cvv"]?.jsonPrimitive?.content)
        assertEquals("[REDACTED]", parsedPayload["unexpectedCode"]?.jsonPrimitive?.content)
        assertEquals(
            "Rp 450.000",
            parsedPayload["topPick"]!!.jsonObject["primaryMetric"]?.jsonPrimitive?.content,
        )
        assertEquals("android", artifactEvent.meshArtifact!!.sourceDevice)

        // Malformed non-JSON fallback must still output valid sanitized JSON
        val fallbackJson = GuardianSanitizer.sanitizeJson("raw text OTP 654321 PIN 1122")
        val fallbackObj = Json.parseToJsonElement(fallbackJson).jsonObject
        assertFalse(fallbackJson.contains("654321"))
        assertFalse(fallbackJson.contains("1122"))
        assertTrue(fallbackObj.containsKey("raw"))

        // 2. Live WebSocket START_MISSION (RESEARCH_COMPARE) auto-emits sanitized MESH_ARTIFACT with topPick
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val report = ResearchComparisonReport(
            query = "TWS ANC terbaik",
            topPickTitle = "Sony WF-1000XM5",
            recommendationSummary = "Sony WF-1000XM5 unggul (Rp 450.000). Jangan kirim OTP 778899 atau PIN 3344.",
            findings = listOf(
                ResearchFinding(
                    title = "Sony WF-1000XM5",
                    sourceApp = "Tokopedia",
                    primaryMetric = "Rp 450.000",
                    rating = "4.9/5",
                    highlights = listOf("ANC flagship", "Catatan CVV 321"),
                    deepLinkOrPackage = "com.tokopedia.tkpd",
                    isTopPick = true,
                ),
            ),
            generatedAt = 1_740_000_500_000L,
        )
        val planner = object : AgentPlanner {
            override suspend fun planNextAction(
                config: LlmProviderConfig,
                goal: String,
                screen: CompressedScreen,
                history: List<StepHistoryItem>,
                currentStep: Int,
                maxSteps: Int,
            ): LlmPlanResponse = LlmPlanResponse(
                action = AgentAction(
                    thought = "Perbandingan selesai.",
                    action = AgentActionType.DONE,
                    text = MissionControlProtocol.json.encodeToString(report),
                ),
            )
        }
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen(
                    packageName = "com.tokopedia.tkpd",
                    timestamp = 1_740_000_500_000L,
                    screenHash = "tkpd-research-1",
                    nodes = listOf(UiNode(id = 1, role = "Text", text = "Sony WF-1000XM5 Rp 450.000")),
                )
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> = Result.success(Unit)
            },
            planner = planner,
        )
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = object : BaseCommandHandler(orchestrator) {
                override fun startMission(
                    goal: String,
                    mode: AgentRunMode,
                    correlationId: String?,
                ): Result<String> = runCatching {
                    orchestrator.startTask(goal, mode, correlationId = correlationId, emitMeshArtifact = true)
                    "started"
                }
            },
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken

            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 4_000
                val out = ws.getOutputStream()
                val input = BufferedInputStream(ws.getInputStream())
                performUpgrade(out, input, port, queryToken = token)

                assertEquals(MissionControlEventType.HELLO, decodeNextEvent(input).type)
                assertEquals(MissionControlEventType.STATE_UPDATE, decodeNextEvent(input).type)

                out.write(
                    buildMaskedClientTextFrame(
                        """{"type":"START_MISSION","goal":"Bandingkan TWS ANC","mode":"RESEARCH_COMPARE","correlationId":"corr-research-9"}""",
                    ),
                )
                out.flush()

                val rawArtifactFrame = readNextRawFrameMatching(input, "MESH_ARTIFACT")
                assertFalse("OTP digits must be stripped from MESH_ARTIFACT wire JSON", rawArtifactFrame.contains("778899"))
                assertFalse("PIN digits must be stripped from MESH_ARTIFACT wire JSON", rawArtifactFrame.contains("3344"))
                assertFalse("CVV digits must be stripped from MESH_ARTIFACT wire JSON", rawArtifactFrame.contains("321"))

                val evt = MissionControlProtocol.json.decodeFromString<MissionControlEvent>(rawArtifactFrame)
                val artifact = evt.meshArtifact!!
                assertEquals("corr-research-9", artifact.correlationId)
                assertEquals("android", artifact.sourceDevice)
                assertEquals("RESEARCH_COMPARE", artifact.mode)
                assertEquals(MeshArtifactStatus.SUCCESS, artifact.status)

                val decodedStructured = MissionControlProtocol.json.decodeFromString<MeshArtifactStructuredPayload>(
                    artifact.structuredPayloadJson,
                )
                assertEquals("RESEARCH_COMPARE", decodedStructured.kind)
                assertEquals("Sony WF-1000XM5", decodedStructured.topPick?.title)
                assertEquals("Rp 450.000", decodedStructured.topPick?.primaryMetric)
            }
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    @Test
    fun `RUN_SKILL rejects invalid payloads and resolves skillId before exact or substring skillName`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen("com.android.settings", 1L, "s1", emptyList())
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> = Result.success(Unit)
            },
        )
        val handler = BaseCommandHandler(orchestrator)

        try {
            val missingAck = MissionControlProtocol.dispatchCommand(
                MissionControlCommand(type = MissionControlCommandType.RUN_SKILL, correlationId = "c-1"),
                handler,
            )
            assertEquals(false, missingAck.accepted)
            assertEquals("c-1", missingAck.correlationId)

            val badIdAck = MissionControlProtocol.dispatchCommand(
                MissionControlCommand(type = MissionControlCommandType.RUN_SKILL, skillId = 0L),
                handler,
            )
            assertEquals(false, badIdAck.accepted)

            val skills = listOf(
                MeshSkillSummary(id = 1L, name = "Cari Tokopedia"),
                MeshSkillSummary(id = 2L, name = "Cari Tokopedia Express"),
            )
            assertEquals(
                2L,
                MissionControlProtocol.resolveSkillForExecution(skills, 2L, "Cari Tokopedia", { it.id }, { it.name }).id,
            )
            assertEquals(
                1L,
                MissionControlProtocol.resolveSkillForExecution(skills, null, "cari tokopedia", { it.id }, { it.name }).id,
            )
            assertEquals(
                2L,
                MissionControlProtocol.resolveSkillForExecution(skills, null, "express", { it.id }, { it.name }).id,
            )

            val missingResult = runCatching {
                MissionControlProtocol.resolveSkillForExecution(skills, null, "tidak ada", { it.id }, { it.name })
            }
            assertTrue(missingResult.exceptionOrNull() is NoSuchElementException)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `rejects WebSocket connections lacking valid 192-bit session token with HTTP 401`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val orchestrator = createOrchestrator(
            scope = scope,
            screenObserver = object : ScreenObserver {
                override fun captureScreen(): CompressedScreen = CompressedScreen("com.android.settings", 1L, "s1", emptyList())
            },
            actionExecutor = object : UiActionExecutor {
                override suspend fun execute(action: AgentAction): Result<Unit> = Result.success(Unit)
            },
        )
        val bridge = MissionControlBridge(
            orchestrator = orchestrator,
            commandHandler = BaseCommandHandler(orchestrator),
            scope = scope,
        )

        try {
            val port = bridge.start(port = 0).getOrThrow()
            val token = bridge.status.value.sessionToken
            assertTrue("Session token must have 192-bit entropy (>= 32 Base64url chars)", token.length >= 32)
            assertEquals("127.0.0.1", bridge.status.value.bindHost)

            // 1. Tanpa token -> 401
            assertHttpStatus(port, target = "/", headerToken = null, expectedCode = "401")
            // 2. Token salah -> 401
            assertHttpStatus(port, target = "/?token=invalid-token-value", headerToken = null, expectedCode = "401")
            // 3. Token terpotong (prefix match attack) -> 401
            assertHttpStatus(port, target = "/?token=${token.dropLast(1)}", headerToken = null, expectedCode = "401")

            // 4. Token valid via header X-DroidPilot-Token -> 101 Switching Protocols
            Socket("127.0.0.1", port).use { ws ->
                ws.soTimeout = 3_000
                val headers = performUpgrade(ws.getOutputStream(), BufferedInputStream(ws.getInputStream()), port, headerToken = token)
                assertTrue(headers.contains("101 Switching Protocols"))
            }

            // 5. Setelah rotasi token, token lama harus langsung ditolak dengan 401
            val rotated = bridge.regenerateToken()
            assertTrue(rotated.length >= 32)
            assertFalse(rotated == token)
            assertHttpStatus(port, target = "/?token=$token", headerToken = null, expectedCode = "401")
        } finally {
            bridge.stop()
            scope.cancel()
        }
    }

    private fun assertHttpStatus(port: Int, target: String, headerToken: String?, expectedCode: String) {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3_000
            val req = buildString {
                append("GET $target HTTP/1.1\r\n")
                append("Host: 127.0.0.1:$port\r\n")
                if (headerToken != null) {
                    append("X-DroidPilot-Token: $headerToken\r\n")
                }
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n")
                append("Sec-WebSocket-Version: 13\r\n\r\n")
            }
            socket.getOutputStream().write(req.toByteArray(StandardCharsets.US_ASCII))
            socket.getOutputStream().flush()
            val statusLine = socket.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected HTTP $expectedCode for '$target', got: $statusLine", statusLine.contains(expectedCode))
        }
    }

    private fun performUpgrade(
        out: java.io.OutputStream,
        input: BufferedInputStream,
        port: Int,
        queryToken: String? = null,
        headerToken: String? = null,
    ): String {
        val target = if (queryToken != null) "/?token=$queryToken" else "/"
        val req = buildString {
            append("GET $target HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            if (headerToken != null) {
                append("X-DroidPilot-Token: $headerToken\r\n")
            }
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n")
            append("Sec-WebSocket-Version: 13\r\n\r\n")
        }
        out.write(req.toByteArray(StandardCharsets.US_ASCII))
        out.flush()
        val headers = readHttpResponseHeaders(input)
        assertTrue("Expected 101 Switching Protocols, got: $headers", headers.contains("101 Switching Protocols"))
        return headers
    }

    private fun readUntilEventType(
        input: BufferedInputStream,
        targetType: MissionControlEventType,
        maxFrames: Int = 40,
    ): MissionControlEvent {
        repeat(maxFrames) {
            val evt = decodeNextEvent(input)
            if (evt.type == targetType) return evt
        }
        throw AssertionError("Did not receive expected event $targetType within $maxFrames frames.")
    }

    private fun readNextRawFrameMatching(
        input: BufferedInputStream,
        expectedTypeName: String,
        maxFrames: Int = 40,
    ): String {
        repeat(maxFrames) {
            val frame = MissionControlProtocol.readFrame(input)
                ?: throw AssertionError("Stream closed before receiving $expectedTypeName.")
            val raw = String(frame.payload, StandardCharsets.UTF_8)
            val parsedType = Json.parseToJsonElement(raw).jsonObject["type"]?.jsonPrimitive?.content
            if (parsedType == expectedTypeName) return raw
        }
        throw AssertionError("Did not receive raw frame type $expectedTypeName within $maxFrames frames.")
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

    private fun buildMaskedClientTextFrame(text: String): ByteArray {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val mask = byteArrayOf(0x37, 0xFA.toByte(), 0x21, 0x3D)
        val out = ByteArrayOutputStream()
        out.write(0x81)
        if (payload.size <= 125) {
            out.write(0x80 or payload.size)
        } else {
            out.write(0x80 or 126)
            out.write((payload.size shr 8) and 0xFF)
            out.write(payload.size and 0xFF)
        }
        out.write(mask)
        for (i in payload.indices) {
            out.write(payload[i].toInt() xor mask[i % 4].toInt())
        }
        return out.toByteArray()
    }

    private fun createOrchestrator(
        scope: CoroutineScope,
        screenObserver: ScreenObserver,
        actionExecutor: UiActionExecutor,
        planner: AgentPlanner = MockAiProvider(simulatedLatencyMs = 0L),
        skillReplayEngine: SkillReplayEngine? = null,
        clock: () -> Long = { System.currentTimeMillis() },
    ): AgentOrchestrator = AgentOrchestrator(
        screenObserver = screenObserver,
        actionExecutor = actionExecutor,
        planner = planner,
        safetyEvaluator = SafetyGuard(),
        settingsProvider = defaultSettingsProvider(),
        persistence = InMemoryPersistence(),
        scope = scope,
        clock = clock,
        observeRetryDelayMs = 0L,
        loadingToleranceDelayMs = 0L,
        skillReplayEngine = skillReplayEngine,
    )

    private fun defaultSettingsProvider(): AgentSettingsProvider = object : AgentSettingsProvider {
        override suspend fun ensureInitialized() = Unit
        override suspend fun getSettings(): AppSettings = AppSettings(stepDelayMs = 0L)
        override suspend fun updateRemainingDailyQuota(remaining: Int?) = Unit
    }

    private open class BaseCommandHandler(
        private val orchestrator: AgentOrchestrator,
    ) : MissionControlCommandHandler {
        override fun currentUiState(): AgentRunUiState = orchestrator.uiState.value
        override fun startMission(goal: String, mode: AgentRunMode): Result<String> = Result.success("ok")
        override fun pauseMission(): Result<String> = Result.success("ok")
        override fun resumeMission(): Result<String> = Result.success("ok")
        override fun stopMission(): Result<String> = Result.success("ok")
        override fun resolveSafetyGate(approved: Boolean): Result<String> = Result.success("ok")
        override suspend fun importSkillJson(rawJson: String): Result<String> = Result.success("ok")
    }

    private class InMemoryPersistence : AgentPersistence {
        private val nextRunId = AtomicLong(1L)
        private val nextStepId = AtomicLong(1L)
        override suspend fun insertTaskRun(taskRun: TaskRunEntity): Long = nextRunId.getAndIncrement()
        override suspend fun updateTaskRun(taskRun: TaskRunEntity) = Unit
        override suspend fun insertActionStep(step: ActionStepEntity): Long = nextStepId.getAndIncrement()
    }

    private class InMemorySkillStore(initial: List<SkillWithSteps>) : SkillStore {
        private val items = initial.associateBy { it.skill.id }.toMutableMap()
        fun allSkills(): List<SkillWithSteps> = items.values.toList()
        override suspend fun getSkillWithSteps(skillId: Long): SkillWithSteps? = items[skillId]
        override suspend fun updateStepSelector(stepId: Long, semanticSelectorJson: String) = Unit
        override suspend fun recordSkillRunMetrics(
            skillId: Long,
            succeeded: Boolean,
            zeroTokenSteps: Int,
            healedSteps: Int,
        ) = Unit
    }
}
