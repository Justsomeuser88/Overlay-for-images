package com.example.ui.screens

import android.content.Context
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
        uiState.role == RemoteRole.ADMIN && uiState.screenState.isReceiverSharing && uiState.screenState.isReceiverTouchReady -> "LIVE CONTROL"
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
                        title = "Remote Screen Control",
                        subtitle = "View Receiver's live screen & control it directly"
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
        FullscreenRemoteMirrorDialog(
            frameBitmap = decodedFrameBitmap,
            aspectRatio = (uiState.screenState.remoteScreenWidth.toFloat() /
                uiState.screenState.remoteScreenHeight.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.2f),
            touchReady = uiState.screenState.isReceiverTouchReady,
            onDismiss = { isFullscreen = false },
            onTap = screenViewModel::sendTap,
            onLongPress = screenViewModel::sendLongPress,
            onSwipe = screenViewModel::sendSwipe,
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

@Composable
private fun AdminScreenViewerSection(
    uiState: ScreenControlUiState,
    frameBitmap: ImageBitmap?,
    onRequestStartShare: () -> Unit,
    onRequestStopShare: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit,
    onNavAction: (RemoteTouchAction) -> Unit,
    onNavigateToRemote: () -> Unit
) {
    val isConnected = uiState.liveConnection.isConnected
    val screen = uiState.screenState
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Receiver Phone" }
    val remoteRatio = (screen.remoteScreenWidth.toFloat() / screen.remoteScreenHeight.coerceAtLeast(1).toFloat())
        .coerceIn(0.4f, 1.9f)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Status & Quick Controls Header Card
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
                    .padding(18.dp),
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
                            val fpsLabel = if (screen.isReceiverSharing && screen.estimatedFps > 0.2f) {
                                String.format(Locale.US, "Live • %.1f FPS", screen.estimatedFps)
                            } else if (isConnected) {
                                "Tap 'Start Screen Share' on Receiver's Screen tab"
                            } else {
                                "Connect Receiver in Remote tab first"
                            }
                            Text(
                                text = fpsLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (screen.isReceiverSharing) StatusActiveEmerald else MaterialTheme.colorScheme.onSurfaceVariant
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                                "Touch Control Active — Tap, long-press, or swipe directly on the screen below."
                            } else {
                                "View-only right now. Enable 'Touch Control' on Receiver's Screen tab to tap & swipe remotely."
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
                        OutlinedButton(
                            onClick = onRequestStopShare,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_stop_screen_share_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.StopScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Stop Screen Stream")
                        }
                    }
                }
            }
        }

        // Interactive Live Screen Viewport
        Card(
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0B111E)),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (frameBitmap != null) {
                    InteractiveRemoteViewport(
                        bitmap = frameBitmap,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 280.dp, max = 560.dp)
                            .aspectRatio(remoteRatio, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(18.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                            .testTag("live_remote_screen_viewport"),
                        onTap = onTap,
                        onLongPress = onLongPress,
                        onSwipe = onSwipe
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.ScreenShare,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.7f),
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
                            text = "Open the Screen tab on the Receiver phone and tap 'Start Screen Share' (plus 'Enable Touch Control' to control it from here).",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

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
private fun InteractiveRemoteViewport(
    bitmap: ImageBitmap,
    modifier: Modifier = Modifier,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit
) {
    var feedbackStart by remember { mutableStateOf<Offset?>(null) }
    var feedbackEnd by remember { mutableStateOf<Offset?>(null) }
    var feedbackStamp by remember { mutableStateOf(0L) }

    LaunchedEffect(feedbackStamp) {
        if (feedbackStamp > 0L) {
            delay(380L)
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

                if (distPx >= 24f) {
                    onSwipe(nx1, ny1, nx2, ny2, elapsedMs.coerceIn(130L, 800L))
                } else if (elapsedMs >= 420L) {
                    onLongPress(nx1, ny1)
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
                if (end != null && hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble()) >= 20.0) {
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.85f),
                        start = start,
                        end = end,
                        strokeWidth = 8f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = 14f,
                        center = end
                    )
                }
                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = 0.35f),
                    radius = 28f,
                    center = start
                )
                drawCircle(
                    color = Color.White,
                    radius = 10f,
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
    touchReady: Boolean,
    onDismiss: () -> Unit,
    onTap: (Float, Float) -> Unit,
    onLongPress: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit,
    onNavAction: (RemoteTouchAction) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF060911))
                .padding(horizontal = 10.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (touchReady) "Fullscreen Live Control" else "Fullscreen View Only",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontFamily = MonoFontFamily
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_fullscreen_screen_button")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close fullscreen", tint = Color.White)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                InteractiveRemoteViewport(
                    bitmap = frameBitmap,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp)),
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
        verticalArrangement = Arrangement.spacedBy(4.dp)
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
        // Highlight if Admin requested screen view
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
                            text = "1. Share This Screen Live",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (uiState.isLocalSharing) {
                                "Streaming live to $adminName. You can switch to any app."
                            } else if (isConnected) {
                                "Start sharing so $adminName can see this screen in real time."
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
                                "Enabled! Admin can tap, swipe, and press Back/Home/Recents on this phone."
                            } else {
                                "Turn ON 'Calculator' in Android Accessibility Settings so Admin can tap and swipe this phone."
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
                text = "Connect an Admin phone and a Receiver phone via Wi-Fi / Hotspot or Bluetooth in the Remote tab. Then you can view the Receiver's live screen and control it right from here.",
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
