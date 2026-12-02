package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.RemoteRole
import com.example.remote.RemoteScreenFrame
import com.example.remote.RemoteTouchAction
import com.example.remote.ScreenQualityPreset
import com.example.ui.ScreenControlUiState
import com.example.ui.ScreenControlViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusWarningAmber
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun ScreenControlScreen(
    onNavigateToRemote: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
    screenViewModel: ScreenControlViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by screenViewModel.uiState.collectAsStateWithLifecycle()
    var isFullscreen by rememberSaveable { mutableStateOf(false) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        screenViewModel.onMediaProjectionResult(result.resultCode, result.data)
    }

    val launchScreenSharePrompt: () -> Unit = {
        val pm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (pm == null) {
            onShowSnackbar("Screen sharing is not supported on this device.")
        } else {
            runCatching {
                screenCaptureLauncher.launch(pm.createScreenCaptureIntent())
            }.onFailure {
                onShowSnackbar("Could not open Android screen share prompt.")
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        screenViewModel.refreshLocalStatus()
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            onShowSnackbar(msg)
            screenViewModel.clearMessages()
        }
    }

    val isConnected = uiState.liveConnection.isConnected
    val badgeText = when {
        uiState.role == RemoteRole.ADMIN && uiState.screenState.isReceiverSharing && uiState.screenState.isReceiverLocked -> "LOCKED (ALIVE)"
        uiState.role == RemoteRole.ADMIN && uiState.screenState.isReceiverSharing && uiState.screenState.isReceiverTouchReady -> "HD CONTROL"
        uiState.role == RemoteRole.ADMIN && uiState.screenState.isReceiverSharing -> "VIEWING LIVE"
        uiState.role == RemoteRole.ADMIN && isConnected -> "ADMIN LINKED"
        uiState.role == RemoteRole.RECEIVER && uiState.isLocalSharing -> "SHARING LIVE"
        uiState.role == RemoteRole.RECEIVER && isConnected -> "RECEIVER READY"
        else -> "NOT PAIRED"
    }

    val decodedFrameBitmap: ImageBitmap? = remember(uiState.screenState.latestFrame?.frameNumber) {
        decodeFrameBitmap(uiState.screenState.latestFrame)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionHeader(
                        title = "Remote Screen Control",
                        subtitle = "HD game-ready mirror, touch, rotation & volume control"
                    )
                }
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    label = badgeText,
                    isActive = (uiState.role == RemoteRole.ADMIN && uiState.screenState.isReceiverSharing) ||
                        (uiState.role == RemoteRole.RECEIVER && uiState.isLocalSharing)
                )
            }
        }

        when (uiState.role) {
            RemoteRole.ADMIN -> {
                item {
                    AdminScreenViewerSection(
                        uiState = uiState,
                        frameBitmap = decodedFrameBitmap,
                        onSelectQuality = screenViewModel::setQualityPreset,
                        onVolumeUp = screenViewModel::volumeUp,
                        onVolumeDown = screenViewModel::volumeDown,
                        onToggleMute = screenViewModel::toggleMute,
                        onSetVolumePercent = screenViewModel::setVolumePercent,
                        onRequestStartShare = { screenViewModel.requestReceiverScreen(true) },
                        onRequestStopShare = { screenViewModel.requestReceiverScreen(false) },
                        onOpenFullscreen = { isFullscreen = true },
                        onTap = screenViewModel::sendTap,
                        onLongPress = screenViewModel::sendLongPress,
                        onSwipe = screenViewModel::sendSwipe,
                        onNavAction = screenViewModel::sendNavigationAction,
                        onNavigateToRemote = onNavigateToRemote
                    )
                }
            }

            RemoteRole.RECEIVER -> {
                item {
                    ReceiverScreenShareSection(
                        uiState = uiState,
                        onStartScreenShare = launchScreenSharePrompt,
                        onStopScreenShare = screenViewModel::stopLocalScreenShare,
                        onOpenAccessibilitySettings = screenViewModel::openAccessibilitySettings
                    )
                }
            }

            RemoteRole.NONE -> {
                item {
                    UnpairedScreenControlCard(onNavigateToRemote = onNavigateToRemote)
                }
            }
        }
    }

    if (isFullscreen && uiState.role == RemoteRole.ADMIN && decodedFrameBitmap != null) {
        val frameW = (uiState.screenState.latestFrame?.width ?: uiState.screenState.remoteScreenWidth).coerceAtLeast(320)
        val frameH = (uiState.screenState.latestFrame?.height ?: uiState.screenState.remoteScreenHeight).coerceAtLeast(320)
        FullscreenRemoteMirrorDialog(
            frameBitmap = decodedFrameBitmap,
            aspectRatio = (frameW.toFloat() / frameH.toFloat()).coerceIn(0.35f, 2.6f),
            isLandscapeStream = frameW > frameH,
            touchReady = uiState.screenState.isReceiverTouchReady,
            onDismiss = { isFullscreen = false },
            onTap = screenViewModel::sendTap,
            onLongPress = screenViewModel::sendLongPress,
            onSwipe = screenViewModel::sendSwipe,
            onVolumeDown = screenViewModel::volumeDown,
            onVolumeUp = screenViewModel::volumeUp,
            onNavAction = screenViewModel::sendNavigationAction
        )
    }
}

private fun decodeFrameBitmap(frame: RemoteScreenFrame?): ImageBitmap? {
    if (frame == null || frame.jpegBytes.isEmpty()) return null
    return runCatching {
        BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
private fun AdminScreenViewerSection(
    uiState: ScreenControlUiState,
    frameBitmap: ImageBitmap?,
    onSelectQuality: (ScreenQualityPreset) -> Unit,
    onVolumeUp: () -> Unit,
    onVolumeDown: () -> Unit,
    onToggleMute: () -> Unit,
    onSetVolumePercent: (Int) -> Unit,
    onRequestStartShare: () -> Unit,
    onRequestStopShare: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float, Long) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit,
    onNavAction: (RemoteTouchAction) -> Unit,
    onNavigateToRemote: () -> Unit
) {
    val isConnected = uiState.liveConnection.isConnected
    val screen = uiState.screenState
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Receiver Phone" }
    val frameW = (screen.latestFrame?.width ?: screen.remoteScreenWidth).coerceAtLeast(320)
    val frameH = (screen.latestFrame?.height ?: screen.remoteScreenHeight).coerceAtLeast(320)
    val remoteRatio = (frameW.toFloat() / frameH.toFloat()).coerceIn(0.35f, 2.6f)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Status, Quality Selector & Share Request Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (screen.isReceiverSharing) StatusActiveEmerald.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            color = if (screen.isReceiverSharing) StatusActiveEmerald.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (screen.isReceiverSharing) Icons.Filled.CastConnected else Icons.Filled.Cast,
                                    contentDescription = "Screen status",
                                    tint = if (screen.isReceiverSharing) StatusActiveEmerald else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isConnected) peerName else "Waiting for Receiver…",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val subtitle = when {
                                screen.isReceiverSharing && screen.isReceiverLocked ->
                                    "Phone locked — stream staying alive until unlock"
                                screen.isReceiverSharing && screen.estimatedFps > 0.2f ->
                                    String.format(
                                        Locale.US,
                                        "%s • %.1f FPS • %s",
                                        if (screen.isLandscape) "Landscape" else "Portrait",
                                        screen.estimatedFps,
                                        screen.qualityPreset.label
                                    )
                                isConnected -> "Tap 'Start Screen Share' on Receiver's Screen tab"
                                else -> "Connect Receiver in Remote tab first"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    screen.isReceiverLocked -> StatusWarningAmber
                                    screen.isReceiverSharing -> StatusActiveEmerald
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    if (frameBitmap != null) {
                        FilledTonalIconButton(
                            onClick = onOpenFullscreen,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("screen_fullscreen_button")
                        ) {
                            Icon(Icons.Filled.Fullscreen, contentDescription = "Fullscreen remote control")
                        }
                    }
                }

                // Quality Preset Selector (HD Game / Balanced / Fast)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScreenQualityPreset.entries.forEach { preset ->
                        val selected = screen.qualityPreset == preset
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                if (selected) 1.5.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = isConnected) { onSelectQuality(preset) }
                                .testTag("quality_${preset.wireKey.lowercase()}")
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }

                // Touch control status strip
                Surface(
                    color = if (screen.isReceiverTouchReady) {
                        StatusActiveEmerald.copy(alpha = 0.14f)
                    } else {
                        StatusWarningAmber.copy(alpha = 0.14f)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (screen.isReceiverTouchReady) Icons.Filled.TouchApp else Icons.Filled.Devices,
                            contentDescription = null,
                            tint = if (screen.isReceiverTouchReady) StatusActiveEmerald else StatusWarningAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (screen.isReceiverTouchReady) {
                                "Game Touch Ready — Tap, hold (for Fire/Scope), or swipe. Use Fullscreen for landscape games!"
                            } else {
                                "View-only right now. Enable 'Touch Control' on Receiver's Screen tab to control buttons."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Request / Stop buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!isConnected) {
                        Button(
                            onClick = onNavigateToRemote,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("screen_goto_remote_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Go to Remote Pairing")
                        }
                    } else if (!screen.isReceiverSharing) {
                        Button(
                            onClick = onRequestStartShare,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_request_screen_share_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Request Receiver Screen")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onOpenFullscreen,
                            enabled = frameBitmap != null,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("admin_open_fullscreen_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (screen.isLandscape) "Landscape Full" else "Fullscreen")
                        }

                        OutlinedButton(
                            onClick = onRequestStopShare,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_stop_screen_share_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.StopScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                }
            }
        }

        // Interactive Live Screen Viewport (exact Portrait & Landscape aspect fitting, zero stretching)
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0B111E)),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (frameBitmap != null) {
                    val maxViewportHeight = if (screen.isLandscape) 260.dp else 520.dp
                    val fitWidth = minOf(maxWidth, maxViewportHeight * remoteRatio)
                    val fitHeight = fitWidth / remoteRatio

                    Box(
                        modifier = Modifier
                            .width(fitWidth)
                            .height(fitHeight)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                    ) {
                        InteractiveRemoteViewport(
                            bitmap = frameBitmap,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("live_remote_screen_viewport"),
                            onTap = onTap,
                            onLongPress = onLongPress,
                            onSwipe = onSwipe
                        )

                        if (screen.isReceiverLocked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.62f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = "Receiver locked",
                                        tint = StatusWarningAmber,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = "Receiver Screen Locked",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Screen share is still active and will resume automatically when unlocked.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.8f),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 44.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = CircleShape,
                            modifier = Modifier.size(62.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.ScreenShare,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Text(
                            text = "Waiting for Live Receiver Screen",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Open the Screen tab on Receiver and tap 'Start Screen Share' + 'Enable Touch Control'. Works in portrait, landscape games, and survives phone lock.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Receiver Volume Control Card (Volume Down / Slider / Volume Up / Mute)
        ReceiverVolumeControlCard(
            enabled = isConnected,
            volumePercent = screen.volumePercent,
            isMuted = screen.isMuted,
            onVolumeDown = onVolumeDown,
            onVolumeUp = onVolumeUp,
            onToggleMute = onToggleMute,
            onSetVolumePercent = onSetVolumePercent
        )

        // System Navigation Control Bar (Back / Home / Recents / Notifications / Lock)
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Remote Navigation Controls",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    RemoteNavKeyButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = "Back",
                        enabled = isConnected,
                        tag = "remote_nav_back",
                        onClick = { onNavAction(RemoteTouchAction.GLOBAL_BACK) }
                    )
                    RemoteNavKeyButton(
                        icon = Icons.Filled.Home,
                        label = "Home",
                        enabled = isConnected,
                        tag = "remote_nav_home",
                        onClick = { onNavAction(RemoteTouchAction.GLOBAL_HOME) }
                    )
                    RemoteNavKeyButton(
                        icon = Icons.Filled.ViewAgenda,
                        label = "Recents",
                        enabled = isConnected,
                        tag = "remote_nav_recents",
                        onClick = { onNavAction(RemoteTouchAction.GLOBAL_RECENTS) }
                    )
                    RemoteNavKeyButton(
                        icon = Icons.Filled.Notifications,
                        label = "Notifs",
                        enabled = isConnected,
                        tag = "remote_nav_notifications",
                        onClick = { onNavAction(RemoteTouchAction.GLOBAL_NOTIFICATIONS) }
                    )
                    RemoteNavKeyButton(
                        icon = Icons.Filled.Lock,
                        label = "Lock",
                        enabled = isConnected,
                        tag = "remote_nav_lock",
                        onClick = { onNavAction(RemoteTouchAction.GLOBAL_LOCK) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiverVolumeControlCard(
    enabled: Boolean,
    volumePercent: Int,
    isMuted: Boolean,
    onVolumeDown: () -> Unit,
    onVolumeUp: () -> Unit,
    onToggleMute: () -> Unit,
    onSetVolumePercent: (Int) -> Unit
) {
    var sliderVal by remember(volumePercent) { mutableFloatStateOf(volumePercent.toFloat()) }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Receiver Volume",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isMuted || sliderVal.roundToInt() == 0) "Muted (0%)" else "${sliderVal.roundToInt()}%",
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(
                    onClick = onToggleMute,
                    enabled = enabled,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("remote_volume_mute_button")
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Mute or unmute Receiver"
                    )
                }

                FilledTonalIconButton(
                    onClick = onVolumeDown,
                    enabled = enabled,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("remote_volume_down_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeDown,
                        contentDescription = "Decrease Receiver volume"
                    )
                }

                Slider(
                    value = sliderVal,
                    onValueChange = { sliderVal = it },
                    onValueChangeFinished = { onSetVolumePercent(sliderVal.roundToInt()) },
                    valueRange = 0f..100f,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("remote_volume_slider")
                )

                FilledTonalIconButton(
                    onClick = onVolumeUp,
                    enabled = enabled,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("remote_volume_up_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Increase Receiver volume"
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveRemoteViewport(
    bitmap: ImageBitmap,
    modifier: Modifier = Modifier,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float, Long) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit
) {
    var feedbackStart by remember { mutableStateOf<Offset?>(null) }
    var feedbackEnd by remember { mutableStateOf<Offset?>(null) }
    var feedbackStamp by remember { mutableStateOf(0L) }

    LaunchedEffect(feedbackStamp) {
        if (feedbackStamp > 0L) {
            delay(360L)
            feedbackStart = null
            feedbackEnd = null
        }
    }

    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startPos = down.position
                val startTime = System.currentTimeMillis()
                var lastPos = startPos
                feedbackStart = startPos
                feedbackEnd = startPos

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    lastPos = change.position
                    feedbackEnd = lastPos
                    if (!change.pressed) {
                        break
                    }
                    change.consume()
                }

                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                val dx = lastPos.x - startPos.x
                val dy = lastPos.y - startPos.y
                val distPx = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                val elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(40L)

                val nx1 = (startPos.x / w).coerceIn(0f, 1f)
                val ny1 = (startPos.y / h).coerceIn(0f, 1f)
                val nx2 = (lastPos.x / w).coerceIn(0f, 1f)
                val ny2 = (lastPos.y / h).coerceIn(0f, 1f)

                if (distPx >= 26f) {
                    onSwipe(nx1, ny1, nx2, ny2, elapsedMs.coerceIn(110L, 950L))
                } else if (elapsedMs >= 290L) {
                    onLongPress(nx1, ny1, elapsedMs.coerceIn(340L, 2_400L))
                } else {
                    onTap(nx1, ny1)
                }
                feedbackStamp = System.currentTimeMillis()
            }
        }
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = "Live Receiver screen",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize()
        )

        val start = feedbackStart
        val end = feedbackEnd
        if (start != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (end != null && hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble()) >= 22.0) {
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.85f),
                        start = start,
                        end = end,
                        strokeWidth = 7f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = 12f,
                        center = end
                    )
                }
                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = 0.35f),
                    radius = 24f,
                    center = start
                )
                drawCircle(
                    color = Color.White,
                    radius = 8f,
                    center = start
                )
            }
        }
    }
}

@Composable
private fun FullscreenRemoteMirrorDialog(
    frameBitmap: ImageBitmap,
    aspectRatio: Float,
    isLandscapeStream: Boolean,
    touchReady: Boolean,
    onDismiss: () -> Unit,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float, Long) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit,
    onVolumeDown: () -> Unit,
    onVolumeUp: () -> Unit,
    onNavAction: (RemoteTouchAction) -> Unit
) {
    val context = LocalContext.current
    var forceLandscape by remember { mutableStateOf(isLandscapeStream) }

    // Automatically rotate fullscreen view into landscape when playing landscape games (e.g. Free Fire)
    DisposableEffect(forceLandscape) {
        val activity = context.findActivity()
        val prev = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (activity != null) {
            activity.requestedOrientation = if (forceLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        onDispose {
            activity?.requestedOrientation = prev
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF060911))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (touchReady) "HD Live Control" else "View Only",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontFamily = MonoFontFamily
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { forceLandscape = !forceLandscape },
                        modifier = Modifier.testTag("fs_toggle_rotate_button")
                    ) {
                        Icon(Icons.Filled.ScreenRotation, contentDescription = "Toggle landscape rotation", tint = Color.White)
                    }
                    IconButton(
                        onClick = onVolumeDown,
                        modifier = Modifier.testTag("fs_vol_down_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = "Volume down", tint = Color.White)
                    }
                    IconButton(
                        onClick = onVolumeUp,
                        modifier = Modifier.testTag("fs_vol_up_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Volume up", tint = Color.White)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_fullscreen_screen_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close fullscreen", tint = Color.White)
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val fitW = minOf(maxWidth, maxHeight * aspectRatio)
                val fitH = fitW / aspectRatio

                InteractiveRemoteViewport(
                    bitmap = frameBitmap,
                    modifier = Modifier
                        .width(fitW)
                        .height(fitH)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp)),
                    onTap = onTap,
                    onLongPress = onLongPress,
                    onSwipe = onSwipe
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                RemoteNavKeyButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "Back",
                    enabled = true,
                    tag = "fs_nav_back",
                    onClick = { onNavAction(RemoteTouchAction.GLOBAL_BACK) }
                )
                RemoteNavKeyButton(
                    icon = Icons.Filled.Home,
                    label = "Home",
                    enabled = true,
                    tag = "fs_nav_home",
                    onClick = { onNavAction(RemoteTouchAction.GLOBAL_HOME) }
                )
                RemoteNavKeyButton(
                    icon = Icons.Filled.ViewAgenda,
                    label = "Recents",
                    enabled = true,
                    tag = "fs_nav_recents",
                    onClick = { onNavAction(RemoteTouchAction.GLOBAL_RECENTS) }
                )
                RemoteNavKeyButton(
                    icon = Icons.Filled.Notifications,
                    label = "Notifs",
                    enabled = true,
                    tag = "fs_nav_notifs",
                    onClick = { onNavAction(RemoteTouchAction.GLOBAL_NOTIFICATIONS) }
                )
            }
        }
    }
}

@Composable
private fun RemoteNavKeyButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(48.dp)
                .testTag(tag)
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReceiverScreenShareSection(
    uiState: ScreenControlUiState,
    onStartScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val isConnected = uiState.liveConnection.isConnected
    val adminName = uiState.liveConnection.peerDeviceName.ifBlank { "Admin Phone" }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (uiState.screenState.adminRequestedShareAtMs > 0L && !uiState.isLocalSharing) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ScreenShare,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$adminName requested to view your screen. Tap Start Screen Share below!",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Step 1: Screen Sharing Card
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (uiState.isLocalSharing) StatusActiveEmerald.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                if (uiState.isLocalSharing) StatusActiveEmerald.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (uiState.isLocalSharing) StatusActiveEmerald.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (uiState.isLocalSharing) Icons.Filled.CastConnected else Icons.Filled.ScreenShare,
                                contentDescription = "Screen Share",
                                tint = if (uiState.isLocalSharing) StatusActiveEmerald else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "1. Share This Screen Live (HD)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (uiState.isLocalSharing) {
                                "Streaming live to $adminName. Automatically adapts to landscape games and stays active when you lock your phone."
                            } else if (isConnected) {
                                "Start sharing so $adminName can see this screen in HD (auto-rotates for games & stays alive when locked)."
                            } else {
                                "Waiting to connect to Admin phone…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.isLocalSharing) StatusActiveEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.isLocalSharing) {
                    Button(
                        onClick = onStopScreenShare,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("receiver_stop_screen_share_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.StopScreenShare, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Stop Screen Sharing", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onStartScreenShare,
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("receiver_start_screen_share_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Start Screen Share", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Step 2: Remote Touch Control (Accessibility Service)
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (uiState.isLocalAccessibilityEnabled) StatusActiveEmerald.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (uiState.isLocalAccessibilityEnabled) StatusActiveEmerald.copy(alpha = 0.18f)
                        else MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (uiState.isLocalAccessibilityEnabled) Icons.Filled.CheckCircle else Icons.Filled.TouchApp,
                                contentDescription = "Touch control",
                                tint = if (uiState.isLocalAccessibilityEnabled) StatusActiveEmerald else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "2. Allow Remote Touch Control",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (uiState.isLocalAccessibilityEnabled) {
                                "Enabled! Admin can tap game buttons, hold, swipe, and navigate in both Portrait and Landscape."
                            } else {
                                "Turn ON 'Calculator' in Android Accessibility Settings so Admin can tap and control buttons accurately."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.isLocalAccessibilityEnabled) StatusActiveEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("receiver_open_accessibility_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (uiState.isLocalAccessibilityEnabled) "Touch Control Settings (Active)"
                        else "Enable Touch Control in Settings"
                    )
                }
            }
        }
    }
}

@Composable
private fun UnpairedScreenControlCard(onNavigateToRemote: () -> Unit) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.ScreenShare,
                        contentDescription = "Remote Screen Control",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = "Pair Two Phones First",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Connect an Admin phone and a Receiver phone via Wi-Fi / Hotspot or Bluetooth in the Remote tab. Then you can view Receiver's screen in HD (including landscape games), control buttons, and adjust volume from here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onNavigateToRemote,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("unpaired_screen_goto_remote"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.Devices, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Remote Pairing")
            }
        }
    }
}
