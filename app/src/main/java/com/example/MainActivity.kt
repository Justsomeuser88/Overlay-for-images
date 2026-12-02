package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.RemoteAudioAction
import com.example.remote.RemoteConnectionManager
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.PermissionPromptType
import com.example.ui.screens.CustomizeScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.RemoteControlScreen
import com.example.ui.screens.ScreenControlScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoiceHubScreen
import com.example.ui.screens.VoiceSectionTab
import com.example.ui.theme.VeilCastTheme

private enum class HomeSubTab {
    DASHBOARD,
    STUDIO
}

private enum class AppTab(
    val routeId: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("dashboard", "Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    REMOTE("remote", "Remote", Icons.Filled.Devices, Icons.Outlined.Devices),
    SCREEN("screen", "Screen", Icons.Filled.ScreenShare, Icons.Outlined.ScreenShare),
    VOICE("audio", "Audio", Icons.Filled.MusicNote, Icons.Outlined.MusicNote),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            VeilCastTheme(themeMode = uiState.settings.themeMode) {
                VeilCastApp(
                    uiState = uiState,
                    viewModel = viewModel
                )
            }
        }
    }
}

@Composable
private fun VeilCastApp(
    uiState: MainUiState,
    viewModel: MainViewModel
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    var selectedHomeSubTab by rememberSaveable { mutableStateOf(HomeSubTab.DASHBOARD) }
    var selectedVoiceSection by rememberSaveable { mutableStateOf(VoiceSectionTab.AUDIO_PLAYER) }
    var showResetDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val incomingRemoteAudio by RemoteConnectionManager.remoteAudioCommand.collectAsStateWithLifecycle()
    var lastHandledRemoteAudioId by rememberSaveable { mutableStateOf(0L) }

    // If the connected phone triggers a remote YouTube audio playback, switch to Audio Player
    // so the official YouTube IFrame player loads and plays the requested segment right away.
    LaunchedEffect(incomingRemoteAudio?.commandId) {
        val cmd = incomingRemoteAudio ?: return@LaunchedEffect
        if (cmd.commandId != 0L && cmd.commandId != lastHandledRemoteAudioId) {
            lastHandledRemoteAudioId = cmd.commandId
            if (cmd.action == RemoteAudioAction.PLAY) {
                selectedVoiceSection = VoiceSectionTab.AUDIO_PLAYER
                selectedTab = AppTab.VOICE
            }
        }
    }

    // Refresh permissions & manage background-running lifecycle cleanly
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppForegrounded()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.onAppBackgrounded()
    }

    // Return to Home Dashboard on back press from secondary tabs/sections
    BackHandler(enabled = selectedTab != AppTab.HOME || selectedHomeSubTab != HomeSubTab.DASHBOARD) {
        if (selectedTab == AppTab.HOME && selectedHomeSubTab != HomeSubTab.DASHBOARD) {
            selectedHomeSubTab = HomeSubTab.DASHBOARD
        } else {
            selectedTab = AppTab.HOME
        }
    }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onImageSelected(uri)
        }
    }

    // Zero-permission Storage Access Framework picker (works on all Android devices & folders)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onImageSelected(uri)
        }
    }

    // Runtime notification permission launcher for Android 13+
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !uiState.permissions.hasNotificationPermission
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.openNotificationSettings()
        }
    }

    val launchFilePicker: () -> Unit = {
        runCatching {
            documentPickerLauncher.launch(arrayOf("image/*"))
        }.onFailure {
            viewModel.showMessage("No image picker or file manager was found on this device.")
        }
    }

    val launchPhotoPicker: () -> Unit = {
        val pickerAvailable = runCatching {
            ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
        }.getOrDefault(false)
        if (pickerAvailable) {
            runCatching {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }.onFailure {
                launchFilePicker()
            }
        } else {
            launchFilePicker()
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearSnackbar()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.routeId}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        AppTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.routeId}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)

                    when (selectedTab) {
                        AppTab.HOME -> Column(modifier = contentModifier) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                SegmentedButton(
                                    selected = selectedHomeSubTab == HomeSubTab.DASHBOARD,
                                    onClick = { selectedHomeSubTab = HomeSubTab.DASHBOARD },
                                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                    icon = { Icon(Icons.Filled.Dashboard, contentDescription = null) },
                                    modifier = Modifier.testTag("home_subtab_dashboard")
                                ) {
                                    Text("Dashboard")
                                }
                                SegmentedButton(
                                    selected = selectedHomeSubTab == HomeSubTab.STUDIO,
                                    onClick = { selectedHomeSubTab = HomeSubTab.STUDIO },
                                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                    icon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                    modifier = Modifier.testTag("home_subtab_studio")
                                ) {
                                    Text("Studio")
                                }
                            }

                            when (selectedHomeSubTab) {
                                HomeSubTab.DASHBOARD -> DashboardScreen(
                                    uiState = uiState,
                                    onToggleMaster = viewModel::toggleMaster,
                                    onToggleBackgroundRunning = viewModel::setBackgroundRunningEnabled,
                                    onPickImage = launchPhotoPicker,
                                    onPickFromFiles = launchFilePicker,
                                    onTriggerPreview = viewModel::triggerLivePreview,
                                    onToggleSocialApp = viewModel::setSocialAppEnabled,
                                    onOpenOverlayPermission = viewModel::openOverlayPermissionSettings,
                                    onOpenUsageAccess = viewModel::openUsageAccessSettings,
                                    onRequestNotifications = requestNotifications,
                                    onNavigateToCustomize = { selectedHomeSubTab = HomeSubTab.STUDIO },
                                    onCycleTheme = viewModel::cycleThemeMode,
                                    modifier = Modifier.weight(1f)
                                )

                                HomeSubTab.STUDIO -> CustomizeScreen(
                                    uiState = uiState,
                                    onSetScheduledEnabled = viewModel::setScheduledPopupEnabled,
                                    onSetIntervalMinutes = viewModel::setIntervalMinutes,
                                    onSetDurationSeconds = viewModel::setDurationSeconds,
                                    onSetImageSize = viewModel::setImageSizeFraction,
                                    onSetImageOpacity = viewModel::setImageOpacity,
                                    onSetImagePosition = viewModel::setImagePosition,
                                    onSetVerticalOffset = viewModel::setVerticalOffsetFraction,
                                    onSetCornerRadius = viewModel::setCornerRadiusDp,
                                    onSetShowCountdownBadge = viewModel::setShowCountdownBadge,
                                    onTriggerPreview = viewModel::triggerLivePreview,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        AppTab.REMOTE -> RemoteControlScreen(
                            mainUiState = uiState,
                            onOpenOverlayPermission = viewModel::openOverlayPermissionSettings,
                            onNavigateToScreen = { selectedTab = AppTab.SCREEN },
                            onNavigateToAudioPlayer = {
                                selectedVoiceSection = VoiceSectionTab.AUDIO_PLAYER
                                selectedTab = AppTab.VOICE
                            },
                            onNavigateToVoice = {
                                selectedVoiceSection = VoiceSectionTab.GHOST_VOICE
                                selectedTab = AppTab.VOICE
                            },
                            onNavigateToVoiceClips = {
                                selectedVoiceSection = VoiceSectionTab.SAVED_CLIPS
                                selectedTab = AppTab.VOICE
                            },
                            onShowSnackbar = viewModel::showMessage,
                            modifier = contentModifier
                        )

                        AppTab.SCREEN -> ScreenControlScreen(
                            onNavigateToRemote = { selectedTab = AppTab.REMOTE },
                            onShowSnackbar = viewModel::showMessage,
                            modifier = contentModifier
                        )

                        AppTab.VOICE -> VoiceHubScreen(
                            selectedSection = selectedVoiceSection,
                            onSelectSection = { selectedVoiceSection = it },
                            onNavigateToRemote = { selectedTab = AppTab.REMOTE },
                            onShowSnackbar = viewModel::showMessage,
                            modifier = contentModifier
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            uiState = uiState,
                            onToggleMaster = viewModel::toggleMaster,
                            onToggleBackgroundRunning = viewModel::setBackgroundRunningEnabled,
                            onToggleResumeOnBoot = viewModel::setResumeOnBoot,
                            onToggleSocialApp = viewModel::setSocialAppEnabled,
                            onPickImage = launchPhotoPicker,
                            onRemoveImage = viewModel::removeUploadedImage,
                            onSetThemeMode = viewModel::setThemeMode,
                            onOpenOverlayPermission = viewModel::openOverlayPermissionSettings,
                            onOpenUsageAccess = viewModel::openUsageAccessSettings,
                            onRequestNotifications = requestNotifications,
                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                            onRequestResetDialog = { showResetDialog = true },
                            modifier = contentModifier
                        )
                    }
                }
            }
        }
    }

    // Guided Permission Explanation Dialog
    when (uiState.activePrompt) {
        PermissionPromptType.OVERLAY_REQUIRED -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissPrompt,
                title = { Text("Allow Display Over Other Apps") },
                text = {
                    Text(
                        "Overlay needs Android's \"Display over other apps\" permission to show your uploaded image as a scheduled pop-up, remote overlay, and over Instagram, YouTube, or Facebook. You can revoke this permission anytime in Android Settings."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = viewModel::openOverlayPermissionSettings,
                        modifier = Modifier.testTag("dialog_grant_overlay")
                    ) {
                        Text("Open Settings")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissPrompt) {
                        Text("Not Now")
                    }
                }
            )
        }

        PermissionPromptType.USAGE_ACCESS_RECOMMENDED -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissPrompt,
                title = { Text("Allow Usage Access") },
                text = {
                    Text(
                        "To detect when you open or leave Instagram, YouTube, or Facebook, Android requires \"Usage Access\" permission. Overlay only checks which app is in the foreground and never reads or collects your content."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = viewModel::openUsageAccessSettings,
                        modifier = Modifier.testTag("dialog_grant_usage")
                    ) {
                        Text("Open Usage Settings")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissPrompt) {
                        Text("Later")
                    }
                }
            )
        }

        null -> Unit
    }

    // Reset Settings Confirmation Dialog
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Settings?") },
            text = {
                Text(
                    "This restores the 10-minute interval, 10-second duration, default overlay size/opacity/position, and stops any active overlays."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        viewModel.resetSettings(clearImage = false)
                    },
                    modifier = Modifier.testTag("confirm_reset_keep_image")
                ) {
                    Text("Reset Settings")
                }
            },
            dismissButton = {
                Row {
                    if (uiState.settings.hasUploadedImage) {
                        TextButton(
                            onClick = {
                                showResetDialog = false
                                viewModel.resetSettings(clearImage = true)
                            },
                            modifier = Modifier.testTag("confirm_reset_all")
                        ) {
                            Text("Reset + Clear Image")
                        }
                    }
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}
