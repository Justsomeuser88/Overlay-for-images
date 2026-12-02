package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.DiscoveredAdminHost
import com.example.remote.PairedBluetoothDevice
import com.example.remote.RemoteProtocol
import com.example.remote.RemoteRole
import com.example.remote.RemoteTransport
import com.example.ui.MainUiState
import com.example.ui.RemoteControlUiState
import com.example.ui.RemoteControlViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald

@Composable
fun RemoteControlScreen(
    mainUiState: MainUiState,
    onOpenOverlayPermission: () -> Unit,
    onNavigateToScreen: () -> Unit,
    onNavigateToAudioPlayer: () -> Unit,
    onNavigateToVoice: () -> Unit,
    onNavigateToVoiceClips: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
    remoteViewModel: RemoteControlViewModel = viewModel()
) {
    val context = LocalContext.current
    val remoteUiState by remoteViewModel.uiState.collectAsStateWithLifecycle()

    var selectedTransport by rememberSaveable { mutableStateOf(RemoteTransport.WIFI_HOTSPOT) }
    var hostIpInput by rememberSaveable { mutableStateOf("") }
    var hostPortInput by rememberSaveable { mutableStateOf(RemoteProtocol.DEFAULT_TCP_PORT) }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var selectedBtAddress by rememberSaveable { mutableStateOf("") }
    var selectedBtName by rememberSaveable { mutableStateOf("") }

    // Runtime Bluetooth permission launcher (Android 12+ only, requested only when using Bluetooth)
    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        remoteViewModel.refreshConnectivityInfo()
        if (!granted) {
            onShowSnackbar("Bluetooth permission is needed for Bluetooth mode, or switch to Wi-Fi / Hotspot.")
        }
    }

    val requestBluetoothPermissionIfNeeded: () -> Boolean = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !remoteUiState.hasBluetoothPermission) {
            btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            false
        } else {
            true
        }
    }

    // Refresh network/Bluetooth state whenever screen resumes
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        remoteViewModel.refreshConnectivityInfo()
        remoteViewModel.ensureSessionRunning()
    }

    // Run local UDP discovery scanner while unpaired on Wi-Fi/Hotspot mode
    DisposableEffect(remoteUiState.role, selectedTransport) {
        val shouldScan = remoteUiState.role == RemoteRole.NONE &&
            selectedTransport == RemoteTransport.WIFI_HOTSPOT
        remoteViewModel.setWifiDiscoveryActive(shouldScan)
        onDispose {
            remoteViewModel.setWifiDiscoveryActive(false)
        }
    }

    LaunchedEffect(remoteUiState.statusMessage, remoteUiState.errorMessage) {
        val msg = remoteUiState.errorMessage ?: remoteUiState.statusMessage
        if (!msg.isNullOrBlank()) {
            onShowSnackbar(msg)
            remoteViewModel.clearMessages()
        }
    }

    // Zero-permission Admin image pickers
    val adminPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            remoteViewModel.uploadAdminImage(uri)
        }
    }

    val adminFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            remoteViewModel.uploadAdminImage(uri)
        }
    }

    val launchAdminFiles: () -> Unit = {
        runCatching {
            adminFilePicker.launch(arrayOf("image/*"))
        }.onFailure {
            onShowSnackbar("No file manager found on this device.")
        }
    }

    val launchAdminGallery: () -> Unit = {
        val pickerAvailable = runCatching {
            ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
        }.getOrDefault(false)
        if (pickerAvailable) {
            runCatching {
                adminPhotoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }.onFailure {
                launchAdminFiles()
            }
        } else {
            launchAdminFiles()
        }
    }

    val copyToClipboard: (String, String) -> Unit = { label, value ->
        val copied = runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
            clipboard != null
        }.getOrDefault(false)
        if (copied) {
            onShowSnackbar("$label copied: $value")
        } else {
            onShowSnackbar("$label: $value")
        }
    }

    val live = remoteUiState.liveState
    val statusBadge = when {
        remoteUiState.role == RemoteRole.ADMIN && live.overlayActive && live.isConnected -> "OVERLAY LIVE"
        remoteUiState.role == RemoteRole.ADMIN && live.isConnected -> "ADMIN CONNECTED"
        remoteUiState.role == RemoteRole.ADMIN -> "WAITING PEER"
        remoteUiState.role == RemoteRole.RECEIVER && (mainUiState.runtime.isRemoteOverlayActive || live.overlayActive) -> "SHOWING LIVE"
        remoteUiState.role == RemoteRole.RECEIVER && live.isConnected -> "RECEIVER LIVE"
        remoteUiState.role == RemoteRole.RECEIVER -> "RECONNECTING"
        else -> "NO LOGIN NEEDED"
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionHeader(
                        title = "Another Device Control",
                        subtitle = "Direct Wi-Fi, Hotspot, or Bluetooth — no login required"
                    )
                }
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    label = statusBadge,
                    isActive = live.isConnected
                )
            }
        }

        when (remoteUiState.role) {
            RemoteRole.NONE -> {
                item {
                    RoleSetupSection(
                        selectedTransport = selectedTransport,
                        onSelectTransport = { mode ->
                            selectedTransport = mode
                            remoteViewModel.refreshConnectivityInfo()
                            if (mode == RemoteTransport.BLUETOOTH) {
                                requestBluetoothPermissionIfNeeded()
                            }
                        },
                        remoteUiState = remoteUiState,
                        hostIpInput = hostIpInput,
                        onHostIpChange = { hostIpInput = it },
                        pinInput = pinInput,
                        onPinChange = { pinInput = it.filter { c -> c.isDigit() }.take(6) },
                        selectedBtAddress = selectedBtAddress,
                        onSelectDiscoveredAdmin = { discovered ->
                            hostIpInput = discovered.hostAddress
                            hostPortInput = discovered.port
                            onShowSnackbar("Selected ${discovered.deviceName} (${discovered.hostAddress}). Enter its 4-digit PIN.")
                        },
                        onSelectBluetoothDevice = { device ->
                            selectedBtAddress = device.address
                            selectedBtName = device.name
                        },
                        onRefreshDevices = remoteViewModel::refreshConnectivityInfo,
                        onOpenWifiSettings = remoteViewModel::openWifiHotspotSettings,
                        onOpenBluetoothSettings = remoteViewModel::openBluetoothSettings,
                        onRequestBluetoothPermission = { requestBluetoothPermissionIfNeeded() },
                        onStartAsAdmin = {
                            if (selectedTransport == RemoteTransport.BLUETOOTH && !requestBluetoothPermissionIfNeeded()) {
                                return@RoleSetupSection
                            }
                            remoteViewModel.startAsAdmin(selectedTransport)
                        },
                        onConnectAsReceiver = {
                            if (selectedTransport == RemoteTransport.WIFI_HOTSPOT) {
                                remoteViewModel.connectReceiverWifi(
                                    rawHost = hostIpInput,
                                    rawPin = pinInput,
                                    port = hostPortInput,
                                    canDrawOverlays = mainUiState.permissions.canDrawOverlays
                                )
                            } else {
                                if (!requestBluetoothPermissionIfNeeded()) return@RoleSetupSection
                                val chosen = remoteUiState.pairedBluetoothDevices
                                    .firstOrNull { it.address == selectedBtAddress }
                                    ?: if (selectedBtAddress.isNotBlank()) {
                                        PairedBluetoothDevice(
                                            name = selectedBtName.ifBlank { selectedBtAddress },
                                            address = selectedBtAddress
                                        )
                                    } else {
                                        null
                                    }
                                if (chosen == null) {
                                    onShowSnackbar("Select the paired Admin phone from the Bluetooth list first.")
                                } else {
                                    remoteViewModel.connectReceiverBluetooth(
                                        device = chosen,
                                        rawPin = pinInput,
                                        canDrawOverlays = mainUiState.permissions.canDrawOverlays
                                    )
                                }
                            }
                        }
                    )
                }
            }

            RemoteRole.ADMIN -> {
                item {
                    AdminControlPanel(
                        remoteUiState = remoteUiState,
                        onCopyText = copyToClipboard,
                        onRefreshNetwork = remoteViewModel::refreshConnectivityInfo,
                        onOpenNetworkSettings = {
                            if (remoteUiState.transport == RemoteTransport.BLUETOOTH) {
                                remoteViewModel.openBluetoothSettings()
                            } else {
                                remoteViewModel.openWifiHotspotSettings()
                            }
                        },
                        onUploadGallery = launchAdminGallery,
                        onUploadFiles = launchAdminFiles,
                        onToggleOverlay = remoteViewModel::toggleRemoteOverlay,
                        onOpenScreenControl = onNavigateToScreen,
                        onOpenAudioPlayer = onNavigateToAudioPlayer,
                        onOpenVoiceSection = onNavigateToVoice,
                        onOpenVoiceClips = onNavigateToVoiceClips,
                        onLogoutAndDisconnect = remoteViewModel::logoutAndDisconnect
                    )
                }
            }

            RemoteRole.RECEIVER -> {
                item {
                    ReceiverControlPanel(
                        mainUiState = mainUiState,
                        remoteUiState = remoteUiState,
                        onOpenOverlayPermission = onOpenOverlayPermission,
                        onOpenScreenControl = onNavigateToScreen,
                        onOpenAudioPlayer = onNavigateToAudioPlayer,
                        onLogoutAndDisconnect = remoteViewModel::logoutAndDisconnect
                    )
                }
            }
        }
    }
}

@Composable
private fun RoleSetupSection(
    selectedTransport: RemoteTransport,
    onSelectTransport: (RemoteTransport) -> Unit,
    remoteUiState: RemoteControlUiState,
    hostIpInput: String,
    onHostIpChange: (String) -> Unit,
    pinInput: String,
    onPinChange: (String) -> Unit,
    selectedBtAddress: String,
    onSelectDiscoveredAdmin: (DiscoveredAdminHost) -> Unit,
    onSelectBluetoothDevice: (PairedBluetoothDevice) -> Unit,
    onRefreshDevices: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onStartAsAdmin: () -> Unit,
    onConnectAsReceiver: () -> Unit
) {
    val focusManager = LocalFocusManager.current

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Step 1: Choose Connection Method (Wi-Fi / Hotspot or Bluetooth)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "1. Choose Connection Method",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            TransportModeSelector(
                selected = selectedTransport,
                onSelect = onSelectTransport
            )
            Text(
                text = if (selectedTransport == RemoteTransport.WIFI_HOTSPOT) {
                    "Connect both phones to the same Wi-Fi, or turn ON Mobile Hotspot on one phone and connect the other phone to it. Works offline with zero login."
                } else {
                    "Pair both phones once in Android Bluetooth Settings, then connect directly via Bluetooth without Wi-Fi or internet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Option 1: Admin Role Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.AdminPanelSettings,
                                contentDescription = "Admin device",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Admin Device (Controller)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Upload an image and tap to display or remove the overlay immediately on Receiver",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Button(
                    onClick = onStartAsAdmin,
                    enabled = !remoteUiState.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_as_admin_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (remoteUiState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = if (selectedTransport == RemoteTransport.WIFI_HOTSPOT) {
                                Icons.Filled.Wifi
                            } else {
                                Icons.Filled.Bluetooth
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Start as Admin (${selectedTransport.label})")
                    }
                }
            }
        }

        // Option 2: Receiver Role Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.PhoneAndroid,
                                    contentDescription = "Receiver device",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Receiver Device (Display)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Connect to Admin and stay linked until Log Out",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onRefreshDevices,
                        modifier = Modifier.testTag("receiver_refresh_devices_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh nearby devices")
                    }
                }

                if (selectedTransport == RemoteTransport.WIFI_HOTSPOT) {
                    // Auto-discovered nearby Admin hosts on Wi-Fi / Hotspot
                    if (remoteUiState.discoveredAdmins.isNotEmpty()) {
                        Text(
                            text = "Nearby Admin Phones Found (Tap to select):",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusActiveEmerald
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            remoteUiState.discoveredAdmins.forEach { admin ->
                                val isPicked = hostIpInput == admin.hostAddress
                                Surface(
                                    color = if (isPicked) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = if (isPicked) {
                                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                    } else {
                                        null
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectDiscoveredAdmin(admin) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Devices,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = admin.deviceName,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = admin.hostAddress,
                                                fontFamily = MonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (isPicked) {
                                            Icon(
                                                imageVector = Icons.Filled.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = StatusActiveEmerald
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Scanning Wi-Fi / Hotspot for Admin… or enter Admin's IP below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = hostIpInput,
                        onValueChange = onHostIpChange,
                        label = { Text("Admin IP Address (e.g. ${remoteUiState.suggestedHotspotIp})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receiver_host_ip_input"),
                        shape = RoundedCornerShape(16.dp)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = { onHostIpChange(remoteUiState.suggestedHotspotIp) },
                            label = { Text("Use Hotspot IP (${remoteUiState.suggestedHotspotIp})") }
                        )
                        AssistChip(
                            onClick = onOpenWifiSettings,
                            leadingIcon = {
                                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Wi-Fi") }
                        )
                    }
                } else {
                    // Bluetooth Mode Receiver Device Picker
                    if (!remoteUiState.hasBluetoothPermission) {
                        FilledTonalButton(
                            onClick = onRequestBluetoothPermission,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("grant_bluetooth_permission_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Allow Bluetooth Access")
                        }
                    } else if (!remoteUiState.isBluetoothEnabled) {
                        OutlinedButton(
                            onClick = onOpenBluetoothSettings,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Turn ON Bluetooth in Settings")
                        }
                    } else {
                        if (remoteUiState.pairedBluetoothDevices.isEmpty()) {
                            Text(
                                text = "No paired Bluetooth phones found. Pair both phones in Bluetooth Settings first, then tap Refresh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Tap the Admin Phone:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                remoteUiState.pairedBluetoothDevices.forEach { device ->
                                    val isSelected = selectedBtAddress == device.address
                                    Surface(
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = if (isSelected) {
                                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            null
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { onSelectBluetoothDevice(device) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Bluetooth,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = device.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = device.address,
                                                    fontFamily = MonoFontFamily,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = StatusActiveEmerald
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenBluetoothSettings,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pair New Phone in Bluetooth Settings")
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = onPinChange,
                    label = { Text("4-Digit PIN from Admin") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            onConnectAsReceiver()
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("receiver_pin_input"),
                    shape = RoundedCornerShape(16.dp)
                )

                FilledTonalButton(
                    onClick = {
                        focusManager.clearFocus()
                        onConnectAsReceiver()
                    },
                    enabled = !remoteUiState.isBusy && pinInput.length >= 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("connect_as_receiver_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Connect as Receiver", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
