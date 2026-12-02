package com.example.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

interface RemoteReceiverCallbacks {
    suspend fun onRemoteImageReceived(base64: String, version: Long, showImmediately: Boolean)
    suspend fun onRemoteOverlayCommand(active: Boolean)
    suspend fun onRemoteVoiceReceived(base64: String, version: Long, durationMs: Long)
    suspend fun onRemoteVoiceStop()
    suspend fun onRemoteTouchCommand(command: RemoteTouchCommand)
    suspend fun onRemoteVolumeCommand(action: RemoteTouchAction, volumePercent: Int)
    suspend fun onRemoteQualityChanged(preset: ScreenQualityPreset)
    suspend fun onRemoteScreenRequest(start: Boolean)
    suspend fun onRemoteAudioCommand(command: RemoteAudioCommand)
    suspend fun onRemotePeerLoggedOut()
    suspend fun onRemoteConnectionChanged(connected: Boolean, peerName: String?)
}

/**
 * Direct peer-to-peer connection engine supporting:
 * 1) Wi-Fi / Mobile Hotspot (TCP socket + UDP local auto-discovery)
 * 2) Bluetooth Classic RFCOMM (paired phones, zero Wi-Fi/internet needed)
 *
 * Connections stay alive with heartbeat and automatic reconnect until either Admin
 * or Receiver explicitly taps Log Out & Disconnect.
 */
object RemoteConnectionManager {

    private const val TAG = "RemoteConnectionMgr"
    private const val HEARTBEAT_INTERVAL_MS = 5_000L
    private const val RECONNECT_DELAY_MS = 2_200L
    private const val SOCKET_CONNECT_TIMEOUT_MS = 5_000
    private const val SOCKET_READ_TIMEOUT_MS = 35_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val random = SecureRandom()
    private val writeLock = Any()

    private val _state = MutableStateFlow(RemoteLiveState())
    val state: StateFlow<RemoteLiveState> = _state.asStateFlow()

    private val _discoveredAdmins = MutableStateFlow<List<DiscoveredAdminHost>>(emptyList())
    val discoveredAdmins: StateFlow<List<DiscoveredAdminHost>> = _discoveredAdmins.asStateFlow()

    private val _screenState = MutableStateFlow(RemoteScreenLiveState())
    val screenState: StateFlow<RemoteScreenLiveState> = _screenState.asStateFlow()

    private val _remoteAudioCommand = MutableStateFlow<RemoteAudioCommand?>(null)
    val remoteAudioCommand: StateFlow<RemoteAudioCommand?> = _remoteAudioCommand.asStateFlow()

    private val isSendingScreenFrame = AtomicBoolean(false)

    @Volatile
    private var incomingFrameCounter: Long = 0L

    @Volatile
    private var lastFrameArrivalMs: Long = 0L

    @Volatile
    private var receiverCallbacks: RemoteReceiverCallbacks? = null

    private var activeSessionJob: Job? = null
    private var udpBeaconJob: Job? = null
    private var udpScannerJob: Job? = null

    @Volatile
    private var activeTcpServer: ServerSocket? = null

    @Volatile
    private var activeBtServer: BluetoothServerSocket? = null

    @Volatile
    private var activeConnection: PeerStream? = null

    // Admin current image & overlay state so reconnecting Receivers sync immediately
    @Volatile
    private var adminImageBase64: String = ""

    @Volatile
    private var adminImageVersion: Long = 0L

    @Volatile
    private var adminOverlayActive: Boolean = false

    private val isLoggedOutByLocal = AtomicBoolean(false)

    private class PeerStream(
        private val closeable: Closeable,
        val input: InputStream,
        val output: OutputStream
    ) {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(output, Charsets.UTF_8))

        fun closeQuietly() {
            runCatching { closeable.close() }
        }
    }

    fun generatePinCode(): String {
        val num = 1000 + random.nextInt(9000)
        return num.toString()
    }

    fun setReceiverCallbacks(callbacks: RemoteReceiverCallbacks?) {
        receiverCallbacks = callbacks
    }

    fun refreshLocalIps() {
        val ips = LocalNetworkHelper.getLocalIpv4Addresses()
        _state.update { it.copy(localIpAddresses = ips) }
    }

    /**
     * Loads a previously saved Admin image file into memory so if Admin restarts the app
     * while still paired, Receiver automatically gets the latest image upon reconnect.
     */
    fun preloadAdminImageFromFile(filePath: String?, version: Long) {
        if (filePath.isNullOrBlank()) return
        scope.launch {
            runCatching {
                val file = File(filePath)
                if (file.exists() && file.length() > 0L) {
                    val bytes = file.readBytes()
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    adminImageBase64 = b64
                    adminImageVersion = version.coerceAtLeast(1L)
                    _state.update {
                        it.copy(
                            hasImage = true,
                            imageVersion = adminImageVersion
                        )
                    }
                }
            }
        }
    }

    /**
     * Starts Admin host listening on Wi-Fi/Hotspot TCP (plus UDP discovery beacon)
     * or Bluetooth RFCOMM server.
     */
    fun startAdminHost(
        context: Context,
        transport: RemoteTransport,
        pinCode: String
    ) {
        val current = _state.value
        if (current.role == RemoteRole.ADMIN &&
            current.transport == transport &&
            current.pinCode == pinCode &&
            activeSessionJob?.isActive == true
        ) {
            refreshLocalIps()
            return
        }

        stopAllConnectionsInternal(clearState = false)
        isLoggedOutByLocal.set(false)

        val appContext = context.applicationContext
        val localIps = LocalNetworkHelper.getLocalIpv4Addresses()
        val effectivePin = pinCode.filter { it.isDigit() }.take(6).ifBlank { generatePinCode() }

        _state.value = RemoteLiveState(
            role = RemoteRole.ADMIN,
            transport = transport,
            pinCode = effectivePin,
            isServerListening = false,
            isConnected = false,
            isConnecting = false,
            peerDeviceName = "",
            localIpAddresses = localIps,
            localPort = RemoteProtocol.DEFAULT_TCP_PORT,
            overlayActive = adminOverlayActive,
            hasImage = adminImageBase64.isNotBlank(),
            imageVersion = adminImageVersion,
            statusText = when (transport) {
                RemoteTransport.WIFI_HOTSPOT -> "Starting Wi-Fi / Hotspot host…"
                RemoteTransport.BLUETOOTH -> "Starting Bluetooth listener…"
            },
            lastError = null
        )

        activeSessionJob = scope.launch {
            when (transport) {
                RemoteTransport.WIFI_HOTSPOT -> runAdminTcpServerLoop(effectivePin)
                RemoteTransport.BLUETOOTH -> runAdminBluetoothServerLoop(appContext, effectivePin)
            }
        }
    }

    /**
     * Starts persistent Receiver client connecting to Admin via Wi-Fi/Hotspot TCP or Bluetooth RFCOMM.
     * Automatically reconnects on network drops until either device logs out.
     */
    fun startReceiverClient(
        context: Context,
        transport: RemoteTransport,
        pinCode: String,
        targetHost: String,
        targetPort: Int = RemoteProtocol.DEFAULT_TCP_PORT,
        targetBluetoothAddress: String = "",
        targetBluetoothName: String = ""
    ) {
        val current = _state.value
        val sameTarget = current.role == RemoteRole.RECEIVER &&
            current.transport == transport &&
            current.pinCode == pinCode &&
            ((transport == RemoteTransport.WIFI_HOTSPOT && current.targetHost == targetHost && current.localPort == targetPort) ||
                (transport == RemoteTransport.BLUETOOTH && current.targetBluetoothAddress == targetBluetoothAddress))
        if (sameTarget && activeSessionJob?.isActive == true) {
            return
        }

        stopAllConnectionsInternal(clearState = false)
        isLoggedOutByLocal.set(false)

        val appContext = context.applicationContext
        val safePort = targetPort.takeIf { it in 1024..65535 } ?: RemoteProtocol.DEFAULT_TCP_PORT

        _state.value = RemoteLiveState(
            role = RemoteRole.RECEIVER,
            transport = transport,
            pinCode = pinCode.trim(),
            isServerListening = false,
            isConnected = false,
            isConnecting = true,
            peerDeviceName = targetBluetoothName,
            localIpAddresses = LocalNetworkHelper.getLocalIpv4Addresses(),
            localPort = safePort,
            targetHost = targetHost.trim(),
            targetBluetoothAddress = targetBluetoothAddress.trim(),
            targetBluetoothName = targetBluetoothName.trim(),
            statusText = when (transport) {
                RemoteTransport.WIFI_HOTSPOT -> "Connecting to $targetHost…"
                RemoteTransport.BLUETOOTH -> "Connecting to ${targetBluetoothName.ifBlank { targetBluetoothAddress }}…"
            },
            lastError = null
        )

        activeSessionJob = scope.launch {
            when (transport) {
                RemoteTransport.WIFI_HOTSPOT -> runReceiverTcpLoop(targetHost.trim(), safePort, pinCode.trim())
                RemoteTransport.BLUETOOTH -> runReceiverBluetoothLoop(appContext, targetBluetoothAddress.trim(), targetBluetoothName.trim(), pinCode.trim())
            }
        }
    }

    /**
     * Admin uploads a new Base64 image and sends it immediately over the socket if Receiver is connected.
     */
    suspend fun pushAdminImage(
        imageBase64: String,
        keepOverlayActive: Boolean
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val nextVersion = (adminImageVersion + 1L).coerceAtLeast(1L)
            adminImageBase64 = imageBase64
            adminImageVersion = nextVersion
            adminOverlayActive = keepOverlayActive && _state.value.isConnected

            _state.update {
                it.copy(
                    hasImage = true,
                    imageVersion = nextVersion,
                    overlayActive = adminOverlayActive,
                    lastError = null
                )
            }

            val conn = activeConnection
            if (conn != null) {
                val msg = JSONObject().apply {
                    put("type", "IMAGE")
                    put("imageVersion", nextVersion)
                    put("overlayActive", adminOverlayActive)
                    put("imageBase64", imageBase64)
                }
                sendJsonLine(conn, msg)
            }
            nextVersion
        }
    }

    /**
     * Admin taps Display Image Now or Remove Overlay -> sent in < 5ms directly to Receiver.
     */
    suspend fun sendOverlayToggle(active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(IllegalStateException("Receiver phone is not currently connected."))
        if (active && adminImageBase64.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Upload an image first before displaying it."))
        }
        runCatching {
            adminOverlayActive = active
            val msg = JSONObject().apply {
                put("type", "OVERLAY")
                put("active", active)
            }
            sendJsonLine(conn, msg)
            _state.update {
                it.copy(
                    overlayActive = active,
                    lastError = null
                )
            }
        }.onFailure { err ->
            _state.update { it.copy(lastError = "Connection interrupted: ${err.localizedMessage ?: "retry"}") }
        }
    }

    /**
     * Admin sends a ghost-filtered WAV clip directly to Receiver for immediate playback.
     */
    suspend fun sendGhostVoiceClip(
        audioBase64: String,
        durationMs: Long
    ): Result<Long> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(
                IllegalStateException("Receiver phone is not currently connected. Connect both phones in the Remote tab first.")
            )
        if (audioBase64.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Voice recording is empty."))
        }
        runCatching {
            val version = System.currentTimeMillis()
            val msg = JSONObject().apply {
                put("type", "VOICE")
                put("voiceVersion", version)
                put("durationMs", durationMs)
                put("audioBase64", audioBase64)
            }
            sendJsonLine(conn, msg)
            _state.update { it.copy(lastError = null) }
            version
        }.onFailure { err ->
            _state.update { it.copy(lastError = "Failed to send voice: ${err.localizedMessage ?: "retry"}") }
        }
    }

    /**
     * Admin requests Receiver to stop any currently playing ghost voice clip.
     */
    suspend fun sendStopVoice(): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection ?: return@withContext Result.success(Unit)
        runCatching {
            sendJsonLine(conn, JSONObject().put("type", "STOP_VOICE"))
        }
    }

    /**
     * Receiver streams a compressed JPEG screen frame directly to Admin without stalling capture.
     */
    fun sendScreenFrameAsync(jpegBase64: String, width: Int, height: Int) {
        val conn = activeConnection ?: return
        if (jpegBase64.isBlank()) return
        if (!isSendingScreenFrame.compareAndSet(false, true)) return
        scope.launch {
            try {
                val msg = JSONObject().apply {
                    put("type", "SCREEN_FRAME")
                    put("width", width)
                    put("height", height)
                    put("imageBase64", jpegBase64)
                }
                sendJsonLine(conn, msg)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to send screen frame: ${e.message}")
            } finally {
                isSendingScreenFrame.set(false)
            }
        }
    }

    /**
     * Receiver notifies Admin whenever screen sharing, lock state, volume, or touch status changes.
     */
    fun notifyReceiverScreenStatus(
        sharing: Boolean,
        touchReady: Boolean,
        width: Int,
        height: Int,
        locked: Boolean = false,
        volumePercent: Int = 50,
        isMuted: Boolean = false
    ) {
        val conn = activeConnection ?: return
        scope.launch {
            runCatching {
                val msg = JSONObject().apply {
                    put("type", "SCREEN_STATUS")
                    put("sharing", sharing)
                    put("touchReady", touchReady)
                    put("locked", locked)
                    put("width", width)
                    put("height", height)
                    put("volumePercent", volumePercent.coerceIn(0, 100))
                    put("isMuted", isMuted)
                }
                sendJsonLine(conn, msg)
            }
        }
    }

    /**
     * Admin changes Receiver screen capture quality (HD Game / Balanced / Fast).
     */
    suspend fun sendScreenQuality(preset: ScreenQualityPreset): Result<Unit> = withContext(Dispatchers.IO) {
        _screenState.update { it.copy(qualityPreset = preset) }
        val conn = activeConnection ?: return@withContext Result.success(Unit)
        runCatching {
            sendJsonLine(
                conn,
                JSONObject().apply {
                    put("type", "SCREEN_QUALITY")
                    put("preset", preset.wireKey)
                }
            )
        }
    }

    /**
     * Admin adjusts Receiver media volume directly (Up, Down, Mute, or exact % slider).
     */
    suspend fun sendVolumeCommand(
        action: RemoteTouchAction,
        volumePercent: Int = -1
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(IllegalStateException("Receiver phone is not connected."))
        runCatching {
            val msg = JSONObject().apply {
                put("type", "VOLUME")
                put("action", action.wireKey)
                put("volumePercent", volumePercent)
            }
            sendJsonLine(conn, msg)
        }
    }

    /**
     * Bi-directional YouTube Audio Player command (Play/Pause/Stop specific Start-End part on other phone).
     */
    suspend fun sendRemoteAudioCommand(command: RemoteAudioCommand): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(IllegalStateException("Other phone is not connected. Pair in Remote tab first."))
        runCatching {
            val msg = JSONObject().apply {
                put("type", "AUDIO_PLAYER")
                put("action", command.action.wireKey)
                put("videoId", command.videoId)
                put("label", command.label)
                put("startSeconds", command.startSeconds)
                put("endSeconds", command.endSeconds)
                put("loopSegment", command.loopSegment)
                put("commandId", command.commandId)
            }
            sendJsonLine(conn, msg)
        }
    }

    /**
     * Admin sends a tap, long-press, swipe, or Back/Home/Recents/Notifications/Lock command to Receiver.
     */
    suspend fun sendTouchCommand(command: RemoteTouchCommand): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(IllegalStateException("Receiver phone is not connected."))
        runCatching {
            val msg = JSONObject().apply {
                put("type", "TOUCH")
                put("action", command.action.wireKey)
                put("x1", command.x1.toDouble())
                put("y1", command.y1.toDouble())
                put("x2", command.x2.toDouble())
                put("y2", command.y2.toDouble())
                put("durationMs", command.durationMs)
            }
            sendJsonLine(conn, msg)
        }
    }

    /**
     * Admin asks Receiver to start or stop screen sharing.
     */
    suspend fun sendScreenRequest(start: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val conn = activeConnection
            ?: return@withContext Result.failure(IllegalStateException("Receiver phone is not connected."))
        runCatching {
            val msg = JSONObject().apply {
                put("type", "SCREEN_REQUEST")
                put("start", start)
            }
            sendJsonLine(conn, msg)
            if (!start) {
                _screenState.update {
                    it.copy(
                        isReceiverSharing = false,
                        isReceiverLocked = false,
                        latestFrame = null,
                        estimatedFps = 0f,
                        statusNote = "Stopped screen stream."
                    )
                }
            }
        }
    }

    /**
     * Sends LOGOUT to the connected peer and completely shuts down sockets/servers.
     */
    suspend fun logoutAndDisconnect() = withContext(Dispatchers.IO) {
        isLoggedOutByLocal.set(true)
        val conn = activeConnection
        if (conn != null) {
            runCatching {
                sendJsonLine(conn, JSONObject().put("type", "LOGOUT"))
            }
        }
        adminImageBase64 = ""
        adminImageVersion = 0L
        adminOverlayActive = false
        GhostVoicePlayer.stop()
        _screenState.value = RemoteScreenLiveState()
        _remoteAudioCommand.value = null
        stopAllConnectionsInternal(clearState = true)
    }

    /**
     * Starts listening for UDP Admin discovery beacons on Wi-Fi / Mobile Hotspot.
     */
    fun startDiscoveryScanner() {
        if (udpScannerJob?.isActive == true) return
        _discoveredAdmins.value = emptyList()
        udpScannerJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(RemoteProtocol.DISCOVERY_UDP_PORT))
                    soTimeout = 1_500
                }
                val buffer = ByteArray(1024)
                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                        val payload = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                        val json = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        if (json.optString("magic") != RemoteProtocol.DISCOVERY_MAGIC) continue
                        val hostAddr = packet.address?.hostAddress.orEmpty()
                        if (hostAddr.isBlank()) continue
                        // Ignore our own device's local IPs
                        if (hostAddr in LocalNetworkHelper.getLocalIpv4Addresses()) continue

                        val deviceName = json.optString("deviceName", "Admin Phone")
                        val port = json.optInt("port", RemoteProtocol.DEFAULT_TCP_PORT)
                        val now = System.currentTimeMillis()
                        val host = DiscoveredAdminHost(
                            deviceName = deviceName,
                            hostAddress = hostAddr,
                            port = port,
                            lastSeenMs = now
                        )
                        _discoveredAdmins.update { list ->
                            val filtered = list.filter {
                                it.hostAddress != hostAddr && (now - it.lastSeenMs) < 9_000L
                            }
                            (filtered + host).sortedBy { it.deviceName.lowercase() }
                        }
                    } catch (_: SocketTimeoutException) {
                        val now = System.currentTimeMillis()
                        _discoveredAdmins.update { list ->
                            list.filter { (now - it.lastSeenMs) < 9_000L }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "UDP discovery scanner stopped: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }
    }

    fun stopDiscoveryScanner() {
        udpScannerJob?.cancel()
        udpScannerJob = null
    }

    private fun stopAllConnectionsInternal(clearState: Boolean) {
        udpBeaconJob?.cancel()
        udpBeaconJob = null
        activeSessionJob?.cancel()
        activeSessionJob = null
        activeConnection?.closeQuietly()
        activeConnection = null
        runCatching { activeTcpServer?.close() }
        activeTcpServer = null
        runCatching { activeBtServer?.close() }
        activeBtServer = null
        if (clearState) {
            _state.value = RemoteLiveState(localIpAddresses = LocalNetworkHelper.getLocalIpv4Addresses())
        }
    }

    // =========================================================================
    // ADMIN SERVERS (Wi-Fi / Hotspot TCP + UDP Beacon, and Bluetooth RFCOMM)
    // =========================================================================

    private suspend fun runAdminTcpServerLoop(pinCode: String) {
        var server: ServerSocket? = null
        try {
            server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(RemoteProtocol.DEFAULT_TCP_PORT))
            }
            activeTcpServer = server
            val boundPort = server.localPort
            startUdpAdminBeacon(boundPort)

            _state.update {
                it.copy(
                    isServerListening = true,
                    localPort = boundPort,
                    localIpAddresses = LocalNetworkHelper.getLocalIpv4Addresses(),
                    statusText = "Waiting for Receiver on Wi-Fi / Hotspot…",
                    lastError = null
                )
            }

            while (scope.isActive && !isLoggedOutByLocal.get()) {
                val clientSocket: Socket = try {
                    server.accept()
                } catch (e: Exception) {
                    if (isLoggedOutByLocal.get() || !scope.isActive) break
                    delay(500L)
                    continue
                }
                clientSocket.tcpNoDelay = true
                clientSocket.soTimeout = SOCKET_READ_TIMEOUT_MS
                val peer = PeerStream(
                    closeable = clientSocket,
                    input = clientSocket.getInputStream(),
                    output = clientSocket.getOutputStream()
                )
                handleAdminPeerSession(peer, pinCode)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isLoggedOutByLocal.get()) {
                Log.e(TAG, "Admin TCP server error", e)
                _state.update {
                    it.copy(
                        isServerListening = false,
                        isConnected = false,
                        lastError = "Could not start Wi-Fi/Hotspot host: ${e.localizedMessage ?: "port busy"}",
                        statusText = "Host stopped"
                    )
                }
            }
        } finally {
            udpBeaconJob?.cancel()
            udpBeaconJob = null
            runCatching { server?.close() }
            if (activeTcpServer === server) activeTcpServer = null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runAdminBluetoothServerLoop(context: Context, pinCode: String) {
        if (!LocalNetworkHelper.hasBluetoothConnectPermission(context)) {
            _state.update {
                it.copy(
                    isServerListening = false,
                    lastError = "Bluetooth permission is required to host via Bluetooth.",
                    statusText = "Permission needed"
                )
            }
            return
        }
        val adapter = LocalNetworkHelper.getBluetoothAdapter(context)
        if (adapter == null || !runCatching { adapter.isEnabled }.getOrDefault(false)) {
            _state.update {
                it.copy(
                    isServerListening = false,
                    lastError = "Turn ON Bluetooth on this phone, then try again.",
                    statusText = "Bluetooth is OFF"
                )
            }
            return
        }

        var btServer: BluetoothServerSocket? = null
        try {
            val uuid = UUID.fromString(RemoteProtocol.BLUETOOTH_UUID_STRING)
            btServer = adapter.listenUsingRfcommWithServiceRecord(
                RemoteProtocol.BLUETOOTH_SERVICE_NAME,
                uuid
            )
            activeBtServer = btServer

            _state.update {
                it.copy(
                    isServerListening = true,
                    statusText = "Waiting for paired Receiver via Bluetooth…",
                    lastError = null
                )
            }

            while (scope.isActive && !isLoggedOutByLocal.get()) {
                val clientSocket: BluetoothSocket = try {
                    btServer.accept()
                } catch (e: Exception) {
                    if (isLoggedOutByLocal.get() || !scope.isActive) break
                    delay(800L)
                    continue
                }
                val peer = PeerStream(
                    closeable = clientSocket,
                    input = clientSocket.inputStream,
                    output = clientSocket.outputStream
                )
                handleAdminPeerSession(peer, pinCode)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isLoggedOutByLocal.get()) {
                Log.e(TAG, "Admin Bluetooth server error", e)
                _state.update {
                    it.copy(
                        isServerListening = false,
                        isConnected = false,
                        lastError = "Bluetooth host error: ${e.localizedMessage ?: "make sure Bluetooth is ON"}",
                        statusText = "Bluetooth host stopped"
                    )
                }
            }
        } finally {
            runCatching { btServer?.close() }
            if (activeBtServer === btServer) activeBtServer = null
        }
    }

    private suspend fun handleAdminPeerSession(peer: PeerStream, expectedPin: String) {
        var accepted = false
        try {
            // Read initial HELLO line with PIN verification
            val helloLine = peer.reader.readLine() ?: return
            val hello = runCatching { JSONObject(helloLine) }.getOrNull() ?: return
            if (hello.optString("type") != "HELLO") return

            val providedPin = hello.optString("pin").trim()
            if (expectedPin.isNotBlank() && providedPin != expectedPin) {
                sendJsonLine(
                    peer,
                    JSONObject().apply {
                        put("type", "REJECT")
                        put("reason", "Incorrect 4-digit PIN. Check the PIN shown on Admin.")
                    }
                )
                return
            }

            val peerName = hello.optString("deviceName", "Receiver Phone").take(48)
            // Replace any stale socket cleanly
            activeConnection?.closeQuietly()
            activeConnection = peer
            accepted = true

            // Send WELCOME + latest Admin image & overlay state immediately
            val welcome = JSONObject().apply {
                put("type", "WELCOME")
                put("deviceName", RemoteProtocol.currentDeviceDisplayName())
                put("overlayActive", adminOverlayActive && adminImageBase64.isNotBlank())
                put("imageVersion", adminImageVersion)
                if (adminImageBase64.isNotBlank()) {
                    put("imageBase64", adminImageBase64)
                }
            }
            sendJsonLine(peer, welcome)

            _state.update {
                it.copy(
                    isConnected = true,
                    isConnecting = false,
                    peerDeviceName = peerName,
                    statusText = "Connected to $peerName",
                    lastError = null
                )
            }

            // Keep reading heartbeat & LOGOUT frames until disconnect
            while (scope.isActive && !isLoggedOutByLocal.get()) {
                val line = try {
                    peer.reader.readLine()
                } catch (_: SocketTimeoutException) {
                    // Timeout without heartbeat -> treat as disconnected so Receiver can reconnect cleanly
                    break
                } ?: break

                val msg = runCatching { JSONObject(line) }.getOrNull() ?: continue
                when (msg.optString("type")) {
                    "PING" -> {
                        sendJsonLine(peer, JSONObject().put("type", "PONG"))
                    }
                    "SCREEN_STATUS" -> {
                        val sharing = msg.optBoolean("sharing", false)
                        val touchReady = msg.optBoolean("touchReady", false)
                        val locked = msg.optBoolean("locked", false)
                        val w = msg.optInt("width", 1080).coerceAtLeast(320)
                        val h = msg.optInt("height", 2400).coerceAtLeast(320)
                        val volPct = msg.optInt("volumePercent", _screenState.value.volumePercent).coerceIn(0, 100)
                        val muted = msg.optBoolean("isMuted", volPct == 0)
                        _screenState.update { current ->
                            current.copy(
                                isReceiverSharing = sharing,
                                isReceiverTouchReady = touchReady,
                                isReceiverLocked = locked,
                                remoteScreenWidth = w,
                                remoteScreenHeight = h,
                                volumePercent = volPct,
                                isMuted = muted,
                                latestFrame = if (sharing) current.latestFrame else null,
                                estimatedFps = if (sharing && !locked) current.estimatedFps else 0f,
                                statusNote = when {
                                    sharing && locked -> "Receiver phone locked — stream staying alive, resumes on unlock"
                                    sharing && touchReady -> "Live HD screen & touch control active"
                                    sharing -> "Live screen active (enable Touch Control on Receiver to tap)"
                                    else -> "Receiver connected — tap Start Screen Share on Receiver"
                                }
                            )
                        }
                    }
                    "SCREEN_FRAME" -> {
                        val b64 = msg.optString("imageBase64", "")
                        if (b64.isNotBlank()) {
                            val jpegBytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                            if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                                val w = msg.optInt("width", 1080).coerceAtLeast(320)
                                val h = msg.optInt("height", 2400).coerceAtLeast(320)
                                val now = System.currentTimeMillis()
                                val delta = (now - lastFrameArrivalMs).coerceAtLeast(1L)
                                val instantFps = if (lastFrameArrivalMs > 0L) (1000f / delta).coerceIn(0.2f, 30f) else 1f
                                lastFrameArrivalMs = now
                                val frameId = ++incomingFrameCounter
                                _screenState.update { cur ->
                                    val smoothedFps = if (cur.estimatedFps <= 0.1f) instantFps else cur.estimatedFps * 0.7f + instantFps * 0.3f
                                    cur.copy(
                                        isReceiverSharing = true,
                                        isReceiverLocked = false,
                                        remoteScreenWidth = w,
                                        remoteScreenHeight = h,
                                        latestFrame = RemoteScreenFrame(
                                            jpegBytes = jpegBytes,
                                            width = w,
                                            height = h,
                                            frameNumber = frameId,
                                            timestampMs = now
                                        ),
                                        estimatedFps = smoothedFps
                                    )
                                }
                            }
                        }
                    }
                    "VOICE" -> {
                        val audioB64 = msg.optString("audioBase64", "")
                        val version = msg.optLong("voiceVersion", System.currentTimeMillis())
                        val durationMs = msg.optLong("durationMs", 0L)
                        if (audioB64.isNotBlank()) {
                            receiverCallbacks?.onRemoteVoiceReceived(audioB64, version, durationMs)
                        }
                    }
                    "STOP_VOICE" -> {
                        receiverCallbacks?.onRemoteVoiceStop()
                    }
                    "AUDIO_PLAYER" -> {
                        parseAndDispatchAudioCommand(msg)
                    }
                    "LOGOUT" -> {
                        adminOverlayActive = false
                        adminImageBase64 = ""
                        adminImageVersion = 0L
                        isLoggedOutByLocal.set(true)
                        peer.closeQuietly()
                        activeConnection = null
                        _screenState.value = RemoteScreenLiveState()
                        _state.value = RemoteLiveState(
                            localIpAddresses = LocalNetworkHelper.getLocalIpv4Addresses(),
                            statusText = "Receiver logged out. Pair again to reconnect."
                        )
                        receiverCallbacks?.onRemotePeerLoggedOut()
                        return
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Admin peer session ended: ${e.message}")
        } finally {
            peer.closeQuietly()
            if (accepted && activeConnection === peer) {
                activeConnection = null
                if (!isLoggedOutByLocal.get()) {
                    _screenState.update {
                        it.copy(
                            isReceiverSharing = false,
                            latestFrame = null,
                            estimatedFps = 0f,
                            statusNote = "Receiver disconnected — waiting to reconnect…"
                        )
                    }
                    _state.update {
                        it.copy(
                            isConnected = false,
                            statusText = "Receiver disconnected — waiting to reconnect…"
                        )
                    }
                }
            }
        }
    }

    private fun startUdpAdminBeacon(tcpPort: Int) {
        udpBeaconJob?.cancel()
        udpBeaconJob = scope.launch {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (isActive && !isLoggedOutByLocal.get()) {
                    val ips = LocalNetworkHelper.getLocalIpv4Addresses()
                    _state.update { it.copy(localIpAddresses = ips) }

                    val payload = JSONObject().apply {
                        put("magic", RemoteProtocol.DISCOVERY_MAGIC)
                        put("deviceName", RemoteProtocol.currentDeviceDisplayName())
                        put("port", tcpPort)
                    }.toString().toByteArray(Charsets.UTF_8)

                    val targets = LocalNetworkHelper.getBroadcastAddresses()
                    for (addr in targets) {
                        runCatching {
                            val packet = DatagramPacket(
                                payload,
                                payload.size,
                                addr,
                                RemoteProtocol.DISCOVERY_UDP_PORT
                            )
                            socket.send(packet)
                        }
                    }
                    delay(1_600L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "UDP admin beacon stopped: ${e.message}")
            } finally {
                runCatching { socket?.close() }
            }
        }
    }

    // =========================================================================
    // RECEIVER CLIENTS (Persistent Auto-Reconnect for Wi-Fi/Hotspot & Bluetooth)
    // =========================================================================

    private suspend fun runReceiverTcpLoop(host: String, port: Int, pinCode: String) {
        while (scope.isActive && !isLoggedOutByLocal.get()) {
            _state.update {
                it.copy(
                    isConnecting = !it.isConnected,
                    statusText = if (it.isConnected) it.statusText else "Connecting to $host…"
                )
            }

            var socket: Socket? = null
            try {
                socket = Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(host, port), SOCKET_CONNECT_TIMEOUT_MS)
                    soTimeout = SOCKET_READ_TIMEOUT_MS
                }
                val peer = PeerStream(
                    closeable = socket,
                    input = socket.getInputStream(),
                    output = socket.getOutputStream()
                )
                val shouldKeepReconnecting = handleReceiverPeerSession(peer, pinCode)
                if (!shouldKeepReconnecting) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Receiver TCP connect attempt failed ($host:$port): ${e.message}")
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = true,
                        statusText = "Waiting for Admin at $host (retrying…)",
                        lastError = null
                    )
                }
                receiverCallbacks?.onRemoteConnectionChanged(false, null)
            } finally {
                runCatching { socket?.close() }
            }

            if (!isLoggedOutByLocal.get()) {
                delay(RECONNECT_DELAY_MS)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runReceiverBluetoothLoop(
        context: Context,
        btAddress: String,
        btName: String,
        pinCode: String
    ) {
        val label = btName.ifBlank { btAddress }
        while (scope.isActive && !isLoggedOutByLocal.get()) {
            if (!LocalNetworkHelper.hasBluetoothConnectPermission(context)) {
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = false,
                        lastError = "Bluetooth permission is required to connect to $label.",
                        statusText = "Permission needed"
                    )
                }
                return
            }
            val adapter = LocalNetworkHelper.getBluetoothAdapter(context)
            if (adapter == null || !runCatching { adapter.isEnabled }.getOrDefault(false)) {
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = true,
                        statusText = "Turn ON Bluetooth to reconnect to $label…"
                    )
                }
                delay(RECONNECT_DELAY_MS)
                continue
            }

            _state.update {
                it.copy(
                    isConnecting = !it.isConnected,
                    statusText = if (it.isConnected) it.statusText else "Connecting via Bluetooth to $label…"
                )
            }

            var btSocket: BluetoothSocket? = null
            try {
                val device = adapter.getRemoteDevice(btAddress)
                val uuid = UUID.fromString(RemoteProtocol.BLUETOOTH_UUID_STRING)
                btSocket = device.createRfcommSocketToServiceRecord(uuid)
                btSocket.connect()

                val peer = PeerStream(
                    closeable = btSocket,
                    input = btSocket.inputStream,
                    output = btSocket.outputStream
                )
                val shouldKeepReconnecting = handleReceiverPeerSession(peer, pinCode)
                if (!shouldKeepReconnecting) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Receiver Bluetooth connect attempt failed ($btAddress): ${e.message}")
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = true,
                        statusText = "Waiting for Admin on $label (retrying…)"
                    )
                }
                receiverCallbacks?.onRemoteConnectionChanged(false, null)
            } finally {
                runCatching { btSocket?.close() }
            }

            if (!isLoggedOutByLocal.get()) {
                delay(RECONNECT_DELAY_MS)
            }
        }
    }

    /**
     * Handles a single Receiver connection session.
     * Returns true if auto-reconnect should continue, false if rejected (bad PIN) or logged out.
     */
    private suspend fun handleReceiverPeerSession(peer: PeerStream, pinCode: String): Boolean {
        activeConnection?.closeQuietly()
        activeConnection = peer
        var heartbeatJob: Job? = null
        try {
            // Send HELLO with PIN & device name
            sendJsonLine(
                peer,
                JSONObject().apply {
                    put("type", "HELLO")
                    put("pin", pinCode)
                    put("deviceName", RemoteProtocol.currentDeviceDisplayName())
                }
            )

            // Wait for WELCOME or REJECT
            val firstLine = peer.reader.readLine() ?: return true
            val firstMsg = runCatching { JSONObject(firstLine) }.getOrNull() ?: return true
            when (firstMsg.optString("type")) {
                "REJECT" -> {
                    val reason = firstMsg.optString("reason", "Connection rejected by Admin.")
                    _state.update {
                        it.copy(
                            isConnected = false,
                            isConnecting = false,
                            lastError = reason,
                            statusText = reason
                        )
                    }
                    receiverCallbacks?.onRemotePeerLoggedOut()
                    return false
                }
                "WELCOME" -> {
                    val adminName = firstMsg.optString("deviceName", "Admin Phone").take(48)
                    val initialOverlay = firstMsg.optBoolean("overlayActive", false)
                    val initialVersion = firstMsg.optLong("imageVersion", 0L)
                    val initialImage = firstMsg.optString("imageBase64", "")

                    _state.update {
                        it.copy(
                            isConnected = true,
                            isConnecting = false,
                            peerDeviceName = adminName,
                            overlayActive = initialOverlay && initialImage.isNotBlank(),
                            hasImage = initialImage.isNotBlank(),
                            imageVersion = initialVersion,
                            statusText = "Connected to $adminName",
                            lastError = null
                        )
                    }
                    receiverCallbacks?.onRemoteConnectionChanged(true, adminName)

                    if (initialImage.isNotBlank()) {
                        receiverCallbacks?.onRemoteImageReceived(
                            base64 = initialImage,
                            version = initialVersion.coerceAtLeast(1L),
                            showImmediately = initialOverlay
                        )
                    } else {
                        receiverCallbacks?.onRemoteOverlayCommand(false)
                    }
                }
                else -> return true
            }

            // Start periodic PING heartbeat so broken links are detected quickly
            heartbeatJob = scope.launch {
                while (isActive && !isLoggedOutByLocal.get()) {
                    delay(HEARTBEAT_INTERVAL_MS)
                    val ok = runCatching {
                        sendJsonLine(peer, JSONObject().put("type", "PING"))
                    }.isSuccess
                    if (!ok) {
                        peer.closeQuietly()
                        break
                    }
                }
            }

            // Read incoming commands from Admin in real time
            while (scope.isActive && !isLoggedOutByLocal.get()) {
                val line = try {
                    peer.reader.readLine()
                } catch (_: SocketTimeoutException) {
                    // Timeout waiting for PONG or commands -> reconnect
                    break
                } ?: break

                val msg = runCatching { JSONObject(line) }.getOrNull() ?: continue
                when (msg.optString("type")) {
                    "IMAGE" -> {
                        val b64 = msg.optString("imageBase64", "")
                        val version = msg.optLong("imageVersion", System.currentTimeMillis())
                        val showNow = msg.optBoolean("overlayActive", false)
                        if (b64.isNotBlank()) {
                            _state.update {
                                it.copy(
                                    hasImage = true,
                                    imageVersion = version,
                                    overlayActive = showNow
                                )
                            }
                            receiverCallbacks?.onRemoteImageReceived(b64, version, showNow)
                        }
                    }
                    "OVERLAY" -> {
                        val active = msg.optBoolean("active", false)
                        _state.update { it.copy(overlayActive = active) }
                        receiverCallbacks?.onRemoteOverlayCommand(active)
                    }
                    "VOICE" -> {
                        val audioB64 = msg.optString("audioBase64", "")
                        val version = msg.optLong("voiceVersion", System.currentTimeMillis())
                        val durationMs = msg.optLong("durationMs", 0L)
                        if (audioB64.isNotBlank()) {
                            receiverCallbacks?.onRemoteVoiceReceived(audioB64, version, durationMs)
                        }
                    }
                    "STOP_VOICE" -> {
                        receiverCallbacks?.onRemoteVoiceStop()
                    }
                    "TOUCH" -> {
                        val action = RemoteTouchAction.fromWireKey(msg.optString("action"))
                        if (action != null) {
                            val cmd = RemoteTouchCommand(
                                action = action,
                                x1 = msg.optDouble("x1", 0.5).toFloat(),
                                y1 = msg.optDouble("y1", 0.5).toFloat(),
                                x2 = msg.optDouble("x2", 0.5).toFloat(),
                                y2 = msg.optDouble("y2", 0.5).toFloat(),
                                durationMs = msg.optLong("durationMs", 180L)
                            )
                            receiverCallbacks?.onRemoteTouchCommand(cmd)
                        }
                    }
                    "VOLUME" -> {
                        val action = RemoteTouchAction.fromWireKey(msg.optString("action"))
                        if (action != null) {
                            val volPct = msg.optInt("volumePercent", -1)
                            receiverCallbacks?.onRemoteVolumeCommand(action, volPct)
                        }
                    }
                    "SCREEN_QUALITY" -> {
                        val preset = ScreenQualityPreset.fromWireKey(msg.optString("preset"))
                        _screenState.update { it.copy(qualityPreset = preset) }
                        receiverCallbacks?.onRemoteQualityChanged(preset)
                    }
                    "SCREEN_REQUEST" -> {
                        val start = msg.optBoolean("start", true)
                        if (start) {
                            _screenState.update {
                                it.copy(
                                    adminRequestedShareAtMs = System.currentTimeMillis(),
                                    statusNote = "Admin requested live screen view! Tap Start Screen Share."
                                )
                            }
                        }
                        receiverCallbacks?.onRemoteScreenRequest(start)
                    }
                    "AUDIO_PLAYER" -> {
                        parseAndDispatchAudioCommand(msg)
                    }
                    "PONG" -> {
                        // Heartbeat acknowledged
                    }
                    "LOGOUT" -> {
                        isLoggedOutByLocal.set(true)
                        _screenState.value = RemoteScreenLiveState()
                        _remoteAudioCommand.value = null
                        _state.value = RemoteLiveState(
                            localIpAddresses = LocalNetworkHelper.getLocalIpv4Addresses(),
                            statusText = "Admin logged out. Connect again to pair."
                        )
                        receiverCallbacks?.onRemotePeerLoggedOut()
                        return false
                    }
                }
            }
            return !isLoggedOutByLocal.get()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Receiver peer stream error: ${e.message}")
            return !isLoggedOutByLocal.get()
        } finally {
            heartbeatJob?.cancel()
            peer.closeQuietly()
            if (activeConnection === peer) {
                activeConnection = null
            }
            if (!isLoggedOutByLocal.get()) {
                _state.update {
                    it.copy(
                        isConnected = false,
                        isConnecting = true,
                        statusText = "Reconnecting to Admin…"
                    )
                }
                receiverCallbacks?.onRemoteConnectionChanged(false, null)
            }
        }
    }

    private suspend fun parseAndDispatchAudioCommand(msg: JSONObject) {
        val action = RemoteAudioAction.fromWireKey(msg.optString("action")) ?: return
        val rawVideoId = msg.optString("videoId", "")
        val safeVideoId = YouTubeUrlParser.extractVideoId(rawVideoId).orEmpty()
        if (action == RemoteAudioAction.PLAY && safeVideoId.isBlank()) return
        val cmd = RemoteAudioCommand(
            action = action,
            videoId = safeVideoId,
            label = msg.optString("label", "").take(60),
            startSeconds = msg.optInt("startSeconds", 0).coerceAtLeast(0),
            endSeconds = msg.optInt("endSeconds", 0).coerceAtLeast(0),
            loopSegment = msg.optBoolean("loopSegment", false),
            commandId = msg.optLong("commandId", System.currentTimeMillis())
        )
        _remoteAudioCommand.value = cmd
        receiverCallbacks?.onRemoteAudioCommand(cmd)
    }

    private fun sendJsonLine(peer: PeerStream, json: JSONObject) {
        val text = json.toString()
        synchronized(writeLock) {
            peer.writer.write(text)
            peer.writer.newLine()
            peer.writer.flush()
        }
    }
}
