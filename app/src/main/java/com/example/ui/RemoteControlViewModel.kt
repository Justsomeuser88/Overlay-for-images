package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LocalImageStorage
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.remote.DiscoveredAdminHost
import com.example.remote.LocalNetworkHelper
import com.example.remote.PairedBluetoothDevice
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteLiveState
import com.example.remote.RemoteProtocol
import com.example.remote.RemoteRole
import com.example.remote.RemoteTransport
import com.example.service.OverlayForegroundService
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemoteControlUiState(
    val role: RemoteRole = RemoteRole.NONE,
    val transport: RemoteTransport = RemoteTransport.WIFI_HOTSPOT,
    val pinCode: String = "",
    val targetHost: String = "",
    val targetPort: Int = RemoteProtocol.DEFAULT_TCP_PORT,
    val targetBtAddress: String = "",
    val targetBtName: String = "",
    val localAdminPreviewPath: String? = null,
    val localAdminPreviewUpdatedAt: Long = 0L,
    val liveState: RemoteLiveState = RemoteLiveState(),
    val discoveredAdmins: List<DiscoveredAdminHost> = emptyList(),
    val pairedBluetoothDevices: List<PairedBluetoothDevice> = emptyList(),
    val hasBluetoothPermission: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val suggestedHotspotIp: String = "192.168.43.1",
    val isBusy: Boolean = false,
    val isUploadingImage: Boolean = false,
    val isTogglingOverlay: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class RemoteControlViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val imageStorage = LocalImageStorage(appContext)

    private val pairedBluetoothFlow = MutableStateFlow<List<PairedBluetoothDevice>>(emptyList())
    private val btPermissionFlow = MutableStateFlow(LocalNetworkHelper.hasBluetoothConnectPermission(appContext))
    private val btEnabledFlow = MutableStateFlow(LocalNetworkHelper.isBluetoothEnabled(appContext))
    private val suggestedHostIpFlow = MutableStateFlow(LocalNetworkHelper.suggestHotspotHostIp())

    private val isBusyFlow = MutableStateFlow(false)
    private val isUploadingFlow = MutableStateFlow(false)
    private val isTogglingFlow = MutableStateFlow(false)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private data class DeviceScanBundle(
        val discovered: List<DiscoveredAdminHost>,
        val pairedBt: List<PairedBluetoothDevice>,
        val hasBtPerm: Boolean,
        val isBtOn: Boolean,
        val suggestedIp: String
    )

    private data class ActionFlagsBundle(
        val busy: Boolean,
        val uploading: Boolean,
        val toggling: Boolean,
        val status: String?,
        val error: String?
    )

    private val deviceScanFlow = combine(
        RemoteConnectionManager.discoveredAdmins,
        pairedBluetoothFlow,
        btPermissionFlow,
        btEnabledFlow,
        suggestedHostIpFlow
    ) { discovered, pairedBt, hasBtPerm, isBtOn, suggestedIp ->
        DeviceScanBundle(discovered, pairedBt, hasBtPerm, isBtOn, suggestedIp)
    }

    private val actionFlagsFlow = combine(
        isBusyFlow,
        isUploadingFlow,
        isTogglingFlow,
        statusMessageFlow,
        errorMessageFlow
    ) { busy, uploading, toggling, status, error ->
        ActionFlagsBundle(busy, uploading, toggling, status, error)
    }

    val uiState: StateFlow<RemoteControlUiState> = combine(
        settingsRepository.settingsFlow,
        RemoteConnectionManager.state,
        deviceScanFlow,
        actionFlagsFlow
    ) { settings: OverlaySettings, live: RemoteLiveState, scan: DeviceScanBundle, flags: ActionFlagsBundle ->
        RemoteControlUiState(
            role = settings.remoteRole,
            transport = settings.remoteTransport,
            pinCode = settings.remoteRoomCode,
            targetHost = settings.remoteTargetHost,
            targetPort = settings.remoteTargetPort,
            targetBtAddress = settings.remoteTargetBtAddress,
            targetBtName = settings.remoteTargetBtName,
            localAdminPreviewPath = settings.remoteAdminImagePath,
            localAdminPreviewUpdatedAt = settings.remoteAdminImageUpdatedAt,
            liveState = live,
            discoveredAdmins = scan.discovered,
            pairedBluetoothDevices = scan.pairedBt,
            hasBluetoothPermission = scan.hasBtPerm,
            isBluetoothEnabled = scan.isBtOn,
            suggestedHotspotIp = scan.suggestedIp,
            isBusy = flags.busy,
            isUploadingImage = flags.uploading,
            isTogglingOverlay = flags.toggling,
            statusMessage = flags.status,
            errorMessage = flags.error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RemoteControlUiState(
            hasBluetoothPermission = LocalNetworkHelper.hasBluetoothConnectPermission(appContext),
            isBluetoothEnabled = LocalNetworkHelper.isBluetoothEnabled(appContext),
            suggestedHotspotIp = LocalNetworkHelper.suggestHotspotHostIp()
        )
    )

    init {
        refreshConnectivityInfo()
    }

    fun refreshConnectivityInfo() {
        RemoteConnectionManager.refreshLocalIps()
        val hasPerm = LocalNetworkHelper.hasBluetoothConnectPermission(appContext)
        btPermissionFlow.value = hasPerm
        btEnabledFlow.value = LocalNetworkHelper.isBluetoothEnabled(appContext)
        pairedBluetoothFlow.value = if (hasPerm) {
            LocalNetworkHelper.getPairedBluetoothDevices(appContext)
        } else {
            emptyList()
        }
        suggestedHostIpFlow.value = LocalNetworkHelper.suggestHotspotHostIp()
    }

    fun setWifiDiscoveryActive(active: Boolean) {
        if (active) {
            RemoteConnectionManager.startDiscoveryScanner()
        } else {
            RemoteConnectionManager.stopDiscoveryScanner()
        }
    }

    fun startAsAdmin(transport: RemoteTransport) {
        if (isBusyFlow.value) return
        if (transport == RemoteTransport.BLUETOOTH) {
            refreshConnectivityInfo()
            if (!btPermissionFlow.value) {
                errorMessageFlow.value = "Grant Bluetooth permission first to host via Bluetooth."
                return
            }
            if (!btEnabledFlow.value) {
                errorMessageFlow.value = "Turn ON Bluetooth in Android Settings before starting Bluetooth Admin."
                return
            }
        }

        viewModelScope.launch {
            isBusyFlow.value = true
            errorMessageFlow.value = null
            statusMessageFlow.value = null
            try {
                val pin = RemoteConnectionManager.generatePinCode()
                settingsRepository.setRemoteAdminSession(transport = transport, pinCode = pin)
                RemoteConnectionManager.startAdminHost(
                    context = appContext,
                    transport = transport,
                    pinCode = pin
                )
                OverlayForegroundService.startRemoteSession(appContext)
                statusMessageFlow.value = when (transport) {
                    RemoteTransport.WIFI_HOTSPOT ->
                        "Admin started on Wi-Fi / Hotspot! Connect Receiver with PIN $pin."
                    RemoteTransport.BLUETOOTH ->
                        "Admin started on Bluetooth! Connect paired Receiver with PIN $pin."
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun connectReceiverWifi(
        rawHost: String,
        rawPin: String,
        port: Int = RemoteProtocol.DEFAULT_TCP_PORT,
        canDrawOverlays: Boolean
    ) {
        if (isBusyFlow.value) return
        val host = rawHost.trim()
        val pin = rawPin.filter { it.isDigit() }
        if (host.isBlank()) {
            errorMessageFlow.value = "Tap a discovered Admin phone or enter the Admin IP address."
            return
        }
        if (pin.length < 4) {
            errorMessageFlow.value = "Enter the 4-digit PIN shown on the Admin phone."
            return
        }

        viewModelScope.launch {
            isBusyFlow.value = true
            errorMessageFlow.value = null
            statusMessageFlow.value = null
            try {
                RemoteConnectionManager.stopDiscoveryScanner()
                settingsRepository.setRemoteReceiverWifiSession(
                    host = host,
                    port = port,
                    pinCode = pin
                )
                RemoteConnectionManager.startReceiverClient(
                    context = appContext,
                    transport = RemoteTransport.WIFI_HOTSPOT,
                    pinCode = pin,
                    targetHost = host,
                    targetPort = port
                )
                OverlayForegroundService.startRemoteSession(appContext)
                statusMessageFlow.value = if (canDrawOverlays) {
                    "Connecting to Admin at $host…"
                } else {
                    "Connecting to $host. Grant 'Display Over Other Apps' to show overlays."
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun connectReceiverBluetooth(
        device: PairedBluetoothDevice,
        rawPin: String,
        canDrawOverlays: Boolean
    ) {
        if (isBusyFlow.value) return
        refreshConnectivityInfo()
        if (!btPermissionFlow.value) {
            errorMessageFlow.value = "Grant Bluetooth permission first to connect via Bluetooth."
            return
        }
        if (!btEnabledFlow.value) {
            errorMessageFlow.value = "Turn ON Bluetooth first."
            return
        }
        val pin = rawPin.filter { it.isDigit() }
        if (pin.length < 4) {
            errorMessageFlow.value = "Enter the 4-digit PIN shown on the Admin phone."
            return
        }

        viewModelScope.launch {
            isBusyFlow.value = true
            errorMessageFlow.value = null
            statusMessageFlow.value = null
            try {
                settingsRepository.setRemoteReceiverBluetoothSession(
                    btAddress = device.address,
                    btName = device.name,
                    pinCode = pin
                )
                RemoteConnectionManager.startReceiverClient(
                    context = appContext,
                    transport = RemoteTransport.BLUETOOTH,
                    pinCode = pin,
                    targetHost = "",
                    targetBluetoothAddress = device.address,
                    targetBluetoothName = device.name
                )
                OverlayForegroundService.startRemoteSession(appContext)
                statusMessageFlow.value = if (canDrawOverlays) {
                    "Connecting via Bluetooth to ${device.name}…"
                } else {
                    "Connecting to ${device.name}. Grant 'Display Over Other Apps' to show overlays."
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun ensureSessionRunning() {
        viewModelScope.launch {
            val settings = settingsRepository.getCurrentSettings()
            if (settings.isRemotePaired) {
                OverlayForegroundService.startRemoteSession(appContext)
            }
        }
    }

    fun uploadAdminImage(uri: Uri) {
        val current = uiState.value
        if (current.role != RemoteRole.ADMIN) {
            errorMessageFlow.value = "Start an Admin session first."
            return
        }
        if (isUploadingFlow.value) return

        viewModelScope.launch {
            isUploadingFlow.value = true
            errorMessageFlow.value = null
            try {
                val encodedResult = imageStorage.encodeUriToRemoteBase64(uri)
                encodedResult.onSuccess { (previewPath, timestamp, base64) ->
                    val keepActive = current.liveState.overlayActive && current.liveState.isConnected
                    val pushResult = RemoteConnectionManager.pushAdminImage(
                        imageBase64 = base64,
                        keepOverlayActive = keepActive
                    )
                    pushResult.onSuccess {
                        settingsRepository.setRemoteAdminImage(previewPath, timestamp)
                        statusMessageFlow.value = when {
                            keepActive -> "Image updated live on Receiver!"
                            current.liveState.isConnected -> "Image sent! Tap Display Image Now to show it immediately."
                            else -> "Image ready! It will sync automatically once Receiver connects."
                        }
                    }.onFailure { err ->
                        errorMessageFlow.value = err.localizedMessage ?: "Failed to send image to Receiver."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage
                        ?: "Could not read selected image. Try another photo or Files."
                }
            } finally {
                isUploadingFlow.value = false
            }
        }
    }

    fun toggleRemoteOverlay(show: Boolean) {
        val current = uiState.value
        if (current.role != RemoteRole.ADMIN) return
        if (!current.liveState.isConnected) {
            errorMessageFlow.value = "Connect the Receiver phone first before displaying the overlay."
            return
        }
        if (show && !current.liveState.hasImage && current.localAdminPreviewPath.isNullOrBlank()) {
            errorMessageFlow.value = "Upload an image first before tapping Display Image Now."
            return
        }
        if (isTogglingFlow.value) return

        viewModelScope.launch {
            isTogglingFlow.value = true
            errorMessageFlow.value = null
            try {
                val result = RemoteConnectionManager.sendOverlayToggle(show)
                result.onSuccess {
                    val peer = current.liveState.peerDeviceName.ifBlank { "Receiver" }
                    statusMessageFlow.value = if (show) {
                        "Image displayed immediately on $peer!"
                    } else {
                        "Overlay removed from $peer."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Could not send command to Receiver."
                }
            } finally {
                isTogglingFlow.value = false
            }
        }
    }

    fun logoutAndDisconnect() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                isBusyFlow.value = true
                errorMessageFlow.value = null
                try {
                    com.example.service.ScreenCaptureService.stopCapture(appContext)
                    RemoteConnectionManager.logoutAndDisconnect()
                    OverlayForegroundService.stopRemoteSession(appContext)
                    settingsRepository.clearRemoteSession()
                    imageStorage.clearRemoteCachedImages()
                    statusMessageFlow.value = "Logged out and disconnected. Connect again to pair."
                } finally {
                    isBusyFlow.value = false
                }
            }
        }
    }

    fun openBluetoothSettings() {
        LocalNetworkHelper.openBluetoothSettings(appContext)
    }

    fun openWifiHotspotSettings() {
        LocalNetworkHelper.openWifiOrHotspotSettings(appContext)
    }

    fun clearMessages() {
        statusMessageFlow.value = null
        errorMessageFlow.value = null
    }

    override fun onCleared() {
        RemoteConnectionManager.stopDiscoveryScanner()
        super.onCleared()
    }
}
