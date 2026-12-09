package com.aldxynnnn.droidpilot.bridge

import com.aldxynnnn.droidpilot.core.agent.AgentOrchestrator
import com.aldxynnnn.droidpilot.core.model.MissionControlEvent
import com.aldxynnnn.droidpilot.core.model.MissionControlEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Status reaktif dari server WebSocket lokal [MissionControlBridge] untuk ditampilkan di SettingsScreen.
 */
data class MissionControlBridgeStatus(
    val isRunning: Boolean = false,
    val bindHost: String = MissionControlProtocol.LOOPBACK_BIND_HOST,
    val port: Int = MissionControlProtocol.DEFAULT_PORT,
    val sessionToken: String = "",
    val connectedClients: Int = 0,
    val lastError: String? = null,
) {
    val adbForwardCommand: String
        get() = "adb forward tcp:$port tcp:$port"

    val wsUrlWithToken: String
        get() = "ws://$bindHost:$port?token=$sessionToken"
}

/**
 * Server WebSocket lokal ringan (**Real-Time Mission Control Bridge** v3.0.1) untuk DroidPilot Android.
 *
 * Keamanan ketat:
 * - **WAJIB** hanya bind ke loopback `127.0.0.1` (tidak dapat diakses perangkat lain di Wi-Fi;
 *   diakses dari komputer pengembang secara aman melalui `adb forward tcp:8765 tcp:8765`).
 * - **WAJIB** autentikasi menggunakan token sesi acak (`?token=<token>` atau header `X-DroidPilot-Token`);
 *   koneksi tanpa token valid langsung ditolak dengan `HTTP/1.1 401 Unauthorized`.
 * - Seluruh perintah remote (`START_MISSION`, `PAUSE`, `RESUME`, `STOP`, `APPROVE_SAFETY`, `IMPORT_SKILL`)
 *   dieksekusi melalui [MissionControlCommandHandler] yang mempertahankan `SafetyGuard` tanpa bypass.
 */
class MissionControlBridge(
    private val orchestrator: AgentOrchestrator,
    private val commandHandler: MissionControlCommandHandler,
    private val deviceModelProvider: () -> String = { "Android" },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val guardianTelemetryEvents: SharedFlow<MissionControlEvent>? = null,
) {

    private val _status = MutableStateFlow(
        MissionControlBridgeStatus(
            sessionToken = MissionControlProtocol.generateSessionToken(),
        ),
    )
    val status: StateFlow<MissionControlBridgeStatus> = _status.asStateFlow()

    private val clients = CopyOnWriteArraySet<ClientSession>()
    private val ioExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "droidpilot-mc-bridge").apply { isDaemon = true }
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    private var acceptFuture: Future<*>? = null

    private var stateObserverJob: Job? = null
    private var telemetryObserverJob: Job? = null
    private var guardianObserverJob: Job? = null

    @Synchronized
    fun start(port: Int = MissionControlProtocol.DEFAULT_PORT): Result<Int> = runCatching {
        val currentSocket = serverSocket
        if (currentSocket != null && !currentSocket.isClosed && _status.value.port == port) {
            return@runCatching currentSocket.localPort
        }

        stop()

        val loopbackAddress = InetAddress.getByName(MissionControlProtocol.LOOPBACK_BIND_HOST)
        val socket = bindLoopbackServerSocket(loopbackAddress, port)
        val actualPort = socket.localPort
        val token = _status.value.sessionToken.ifBlank { MissionControlProtocol.generateSessionToken() }
        serverSocket = socket

        _status.value = MissionControlBridgeStatus(
            isRunning = true,
            bindHost = MissionControlProtocol.LOOPBACK_BIND_HOST,
            port = actualPort,
            sessionToken = token,
            connectedClients = 0,
            lastError = null,
        )

        startOrchestratorObservers()

        acceptFuture = ioExecutor.submit { acceptLoop(socket) }
        actualPort
    }.onFailure { err ->
        _status.update {
            it.copy(
                isRunning = false,
                connectedClients = 0,
                lastError = err.message ?: "Gagal memulai MissionControlBridge.",
            )
        }
    }

    @Synchronized
    fun stop() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        telemetryObserverJob?.cancel()
        telemetryObserverJob = null
        guardianObserverJob?.cancel()
        guardianObserverJob = null

        val socket = serverSocket
        serverSocket = null
        val pendingAccept = acceptFuture
        acceptFuture = null
        runCatching { socket?.close() }

        clients.forEach { it.closeQuietly() }
        clients.clear()

        awaitAcceptLoopExit(pendingAccept)

        _status.update {
            it.copy(
                isRunning = false,
                connectedClients = 0,
            )
        }
    }

    /**
     * Memutar ulang token sesi acak dan memutus klien lama agar sesi segera ter-rotasi.
     */
    @Synchronized
    fun regenerateToken(): String {
        val freshToken = MissionControlProtocol.generateSessionToken()
        val staleClients = clients.toList()
        clients.clear()
        if (staleClients.isNotEmpty()) {
            ioExecutor.execute {
                staleClients.forEach { it.closeQuietly() }
            }
        }
        _status.update {
            it.copy(
                sessionToken = freshToken,
                connectedClients = 0,
            )
        }
        return freshToken
    }

    fun broadcastEvent(event: MissionControlEvent) {
        if (clients.isEmpty()) return
        val frame = MissionControlProtocol.encodeTextFrame(MissionControlProtocol.encodeEvent(event))
        clients.forEach { session ->
            if (!session.sendRaw(frame)) {
                clients.remove(session)
                session.closeQuietly()
            }
        }
        updateClientCount()
    }

    private fun startOrchestratorObservers() {
        stateObserverJob?.cancel()
        stateObserverJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            orchestrator.uiState.collect { uiState ->
                val event = MissionControlProtocol.mapUiStateToEvent(
                    state = uiState,
                    deviceModel = deviceModelProvider(),
                )
                broadcastEvent(event)
            }
        }

        telemetryObserverJob?.cancel()
        telemetryObserverJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            orchestrator.telemetryEvents.collect { event ->
                val outgoing = when (event.type) {
                    MissionControlEventType.MESH_ARTIFACT ->
                        MissionControlProtocol.sanitizeMeshArtifactEvent(
                            event = event,
                            deviceModel = deviceModelProvider(),
                        )
                    else -> if (event.deviceModel == null) {
                        event.copy(deviceModel = deviceModelProvider())
                    } else {
                        event
                    }
                }
                broadcastEvent(outgoing)
            }
        }

        guardianObserverJob?.cancel()
        guardianTelemetryEvents?.let { events ->
            guardianObserverJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                events.collect { event ->
                    broadcastEvent(event.copy(deviceModel = event.deviceModel ?: deviceModelProvider()))
                }
            }
        }
    }

    private fun bindLoopbackServerSocket(loopbackAddress: InetAddress, port: Int): ServerSocket {
        var lastBindError: BindException? = null
        val maxAttempts = if (port == 0) 1 else BIND_RETRY_ATTEMPTS
        for (attempt in 0 until maxAttempts) {
            val candidate = ServerSocket()
            try {
                candidate.reuseAddress = true
                candidate.bind(InetSocketAddress(loopbackAddress, port), 16)
                return candidate
            } catch (err: BindException) {
                runCatching { candidate.close() }
                lastBindError = err
                if (attempt + 1 < maxAttempts) {
                    try {
                        Thread.sleep(BIND_RETRY_DELAY_MS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw err
                    }
                }
            } catch (err: Throwable) {
                runCatching { candidate.close() }
                throw err
            }
        }
        throw lastBindError ?: BindException("Gagal bind port $port di ${loopbackAddress.hostAddress}.")
    }

    private fun awaitAcceptLoopExit(pendingAccept: Future<*>?) {
        if (pendingAccept == null || Thread.currentThread() === acceptThread) return
        try {
            pendingAccept.get(ACCEPT_STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Throwable) {
            // Bounded wait ensures stop() never hangs if accept thread shutdown is delayed
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        acceptThread = Thread.currentThread()
        try {
            while (!socket.isClosed) {
                val clientSocket = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Throwable) {
                    break
                }
                if (socket.isClosed || serverSocket !== socket) {
                    runCatching { clientSocket.close() }
                    break
                }
                ioExecutor.execute { handleClientConnection(clientSocket) }
            }
        } finally {
            if (acceptThread === Thread.currentThread()) {
                acceptThread = null
            }
        }
    }

    private fun handleClientConnection(socket: Socket) {
        var session: ClientSession? = null
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val handshake = readHttpHandshake(input)
            if (handshake == null) {
                writeHttpError(output, 400, "Bad Request", "Malformed WebSocket upgrade request.")
                return
            }

            // 1. Validasi token sesi kriptografis (WAJIB)
            val expectedToken = _status.value.sessionToken
            val providedToken = MissionControlProtocol.extractRequestToken(handshake.requestTarget, handshake.headers)
            if (!MissionControlProtocol.isTokenValid(expectedToken, providedToken)) {
                writeHttpError(output, 401, "Unauthorized", "Invalid or missing DroidPilot session token.")
                return
            }

            // 2. Validasi header upgrade WebSocket RFC 6455
            val wsKey = handshake.headers["sec-websocket-key"]
            val upgradeHeader = handshake.headers["upgrade"]
            if (wsKey.isNullOrBlank() || !upgradeHeader.equals("websocket", ignoreCase = true)) {
                writeHttpError(output, 426, "Upgrade Required", "Expected WebSocket Upgrade handshake.")
                return
            }

            val acceptKey = MissionControlProtocol.computeWebSocketAcceptKey(wsKey)
            val upgradeResponse = buildString {
                append("HTTP/1.1 101 Switching Protocols\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Accept: $acceptKey\r\n")
                append("\r\n")
            }
            output.write(upgradeResponse.toByteArray(StandardCharsets.US_ASCII))
            output.flush()

            // Nonaktifkan read timeout setelah handshake agar koneksi persistent tetap terbuka
            socket.soTimeout = 0

            val activeSession = ClientSession(socket, output)
            session = activeSession

            // Kirim event HELLO + snapshot state terkini sebelum mendaftarkan ke broadcast list
            // agar event broadcast konkuren tidak pernah mendahului handshake HELLO.
            val helloEvent = MissionControlEvent(
                type = MissionControlEventType.HELLO,
                deviceModel = deviceModelProvider(),
                protocolVersion = MissionControlProtocol.MESH_PROTOCOL_VERSION,
                message = "Connected to DroidPilot v3.0.1 Mission Control Bridge (${MissionControlProtocol.LOOPBACK_BIND_HOST}:${_status.value.port}).",
            )
            activeSession.sendText(MissionControlProtocol.encodeEvent(helloEvent))

            val initialSnapshot = MissionControlProtocol.mapUiStateToEvent(
                state = commandHandler.currentUiState(),
                deviceModel = deviceModelProvider(),
            )
            activeSession.sendText(MissionControlProtocol.encodeEvent(initialSnapshot))

            clients.add(activeSession)
            updateClientCount()

            // Loop baca frame perintah dari Web Mission Control
            while (!socket.isClosed) {
                val frame = MissionControlProtocol.readFrame(input) ?: break
                when (frame.opcode) {
                    MissionControlProtocol.OPCODE_TEXT -> {
                        val rawJson = String(frame.payload, StandardCharsets.UTF_8)
                        val parsed = MissionControlProtocol.decodeCommand(rawJson)
                        parsed.onSuccess { cmd ->
                            scope.launch {
                                val response = MissionControlProtocol.dispatchCommand(
                                    command = cmd,
                                    handler = commandHandler,
                                    deviceModel = deviceModelProvider(),
                                )
                                activeSession.sendText(MissionControlProtocol.encodeEvent(response))
                            }
                        }.onFailure { err ->
                            val ack = MissionControlEvent(
                                type = MissionControlEventType.COMMAND_ACK,
                                accepted = false,
                                message = "Format perintah tidak valid: ${err.message}",
                            )
                            activeSession.sendText(MissionControlProtocol.encodeEvent(ack))
                        }
                    }

                    MissionControlProtocol.OPCODE_PING -> {
                        activeSession.sendRaw(MissionControlProtocol.encodePongFrame(frame.payload))
                    }

                    MissionControlProtocol.OPCODE_CLOSE -> {
                        activeSession.sendRaw(MissionControlProtocol.encodeCloseFrame(1000))
                        break
                    }
                }
            }
        } catch (_: Throwable) {
            // Koneksi terputus / timeout / frame invalid: tutup bersih tanpa crash app
        } finally {
            if (session != null) {
                clients.remove(session)
                session.closeQuietly()
                updateClientCount()
            } else {
                runCatching { socket.close() }
            }
        }
    }

    private fun updateClientCount() {
        _status.update { it.copy(connectedClients = clients.size) }
    }

    private data class HttpHandshakeRequest(
        val method: String,
        val requestTarget: String,
        val headers: Map<String, String>,
    )

    private fun readHttpHandshake(input: BufferedInputStream): HttpHandshakeRequest? {
        val headerBytes = ByteArrayOutputStream()
        var matchedEnd = 0
        while (headerBytes.size() < MAX_HANDSHAKE_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            matchedEnd = when {
                (matchedEnd == 0 || matchedEnd == 2) && b == '\r'.code -> matchedEnd + 1
                (matchedEnd == 1 || matchedEnd == 3) && b == '\n'.code -> matchedEnd + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (matchedEnd == 4) break
        }
        if (matchedEnd != 4) return null

        val raw = String(headerBytes.toByteArray(), StandardCharsets.US_ASCII)
        val lines = raw.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestLineParts = lines[0].split(' ')
        if (requestLineParts.size < 2) return null
        val method = requestLineParts[0].trim()
        val target = requestLineParts[1].trim()
        if (!method.equals("GET", ignoreCase = true)) return null

        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val colon = lines[i].indexOf(':')
            if (colon > 0) {
                val key = lines[i].substring(0, colon).trim().lowercase()
                val value = lines[i].substring(colon + 1).trim()
                headers[key] = value
            }
        }
        return HttpHandshakeRequest(method = method, requestTarget = target, headers = headers)
    }

    private fun writeHttpError(
        output: BufferedOutputStream,
        statusCode: Int,
        reasonPhrase: String,
        body: String,
    ) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $statusCode $reasonPhrase\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        runCatching {
            output.write(response.toByteArray(StandardCharsets.US_ASCII))
            output.write(bodyBytes)
            output.flush()
        }
    }

    private class ClientSession(
        private val socket: Socket,
        private val output: BufferedOutputStream,
    ) {
        private val writeLock = Any()

        fun sendText(text: String): Boolean {
            return sendRaw(MissionControlProtocol.encodeTextFrame(text))
        }

        fun sendRaw(frameBytes: ByteArray): Boolean {
            return synchronized(writeLock) {
                if (socket.isClosed) return@synchronized false
                runCatching {
                    output.write(frameBytes)
                    output.flush()
                    true
                }.getOrDefault(false)
            }
        }

        fun closeQuietly() {
            runCatching { socket.close() }
        }
    }

    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
        private const val MAX_HANDSHAKE_BYTES = 16_384
        private const val ACCEPT_STOP_TIMEOUT_MS = 1_000L
        private const val BIND_RETRY_ATTEMPTS = 10
        private const val BIND_RETRY_DELAY_MS = 25L
    }
}
