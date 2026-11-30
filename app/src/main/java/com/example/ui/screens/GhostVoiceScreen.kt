package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.RemoteRole
import com.example.remote.VoiceRecordingStatus
import com.example.ui.GhostVoiceUiState
import com.example.ui.GhostVoiceViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusWarningAmber
import java.util.Locale

@Composable
fun GhostVoiceScreen(
    onNavigateToRemote: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
    voiceViewModel: GhostVoiceViewModel = viewModel()
) {
    val uiState by voiceViewModel.uiState.collectAsStateWithLifecycle()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        voiceViewModel.refreshMicPermission()
        if (granted) {
            voiceViewModel.startRecording()
        } else {
            onShowSnackbar("Microphone permission is needed to record Ghost Voice.")
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        voiceViewModel.refreshMicPermission()
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            onShowSnackbar(msg)
            voiceViewModel.clearMessages()
        }
    }

    val isConnected = uiState.liveConnection.isConnected
    val badgeText = when {
        uiState.role == RemoteRole.RECEIVER && uiState.isPlayingLocally -> "PLAYING GHOST"
        uiState.role == RemoteRole.RECEIVER && isConnected -> "RECEIVER READY"
        uiState.role == RemoteRole.RECEIVER -> "RECONNECTING"
        uiState.role == RemoteRole.ADMIN && uiState.recordingStatus == VoiceRecordingStatus.RECORDING -> "RECORDING"
        uiState.role == RemoteRole.ADMIN && uiState.recordingStatus == VoiceRecordingStatus.PAUSED -> "PAUSED"
        uiState.role == RemoteRole.ADMIN && isConnected -> "ADMIN LINKED"
        uiState.role == RemoteRole.ADMIN -> "WAITING PEER"
        else -> "TEST MODE"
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
                        title = "Ghost Voice",
                        subtitle = "Record on Admin and play directly on Receiver with eerie Ghost Filter"
                    )
                }
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    label = badgeText,
                    isActive = isConnected || uiState.recordingStatus == VoiceRecordingStatus.RECORDING
                )
            }
        }

        if (uiState.role == RemoteRole.RECEIVER) {
            item {
                ReceiverVoiceStandbyCard(
                    uiState = uiState,
                    onReplayLast = voiceViewModel::replayLastReceivedOnThisDevice,
                    onStopPlayback = voiceViewModel::stopLocalPlayback
                )
            }
        } else {
            if (uiState.role == RemoteRole.NONE) {
                item {
                    PairDevicesBannerCard(onNavigateToRemote = onNavigateToRemote)
                }
            }

            item {
                AdminGhostRecorderCard(
                    uiState = uiState,
                    onStartRecording = {
                        if (uiState.hasMicPermission) {
                            voiceViewModel.startRecording()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onPauseRecording = voiceViewModel::pauseRecording,
                    onResumeRecording = voiceViewModel::resumeRecording,
                    onDeleteRecording = voiceViewModel::deleteActiveRecording,
                    onFinishAndPlay = voiceViewModel::finishRecordingAndPlay
                )
            }

            val savedClip = uiState.lastAdminClip
            if (savedClip != null) {
                item {
                    LastGhostClipCard(
                        durationMs = savedClip.durationMs,
                        canPlayOnReceiver = uiState.role == RemoteRole.ADMIN && isConnected,
                        peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Receiver" },
                        isSending = uiState.isSending,
                        isPlayingLocally = uiState.isPlayingLocally,
                        onReplayOnReceiver = voiceViewModel::replayClipOnReceiver,
                        onStopReceiverPlayback = voiceViewModel::stopReceiverPlayback,
                        onPreviewLocally = voiceViewModel::previewSavedClipLocally,
                        onDeleteClip = voiceViewModel::deleteSavedClip
                    )
                }
            }
        }
    }
}

@Composable
private fun PairDevicesBannerCard(
    onNavigateToRemote: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Devices,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Connect Two Phones First",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "Pair an Admin phone and Receiver phone via Wi-Fi/Hotspot or Bluetooth in the Remote tab so finished recordings play immediately on the other device. You can also test the Ghost Filter below right now.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(
                onClick = onNavigateToRemote,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("voice_go_to_remote_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open Remote Pairing")
            }
        }
    }
}

@Composable
private fun AdminGhostRecorderCard(
    uiState: GhostVoiceUiState,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onDeleteRecording: () -> Unit,
    onFinishAndPlay: () -> Unit
) {
    val status = uiState.recordingStatus
    val isRecording = status == VoiceRecordingStatus.RECORDING
    val isPaused = status == VoiceRecordingStatus.PAUSED
    val isProcessing = status == VoiceRecordingStatus.PROCESSING || uiState.isSending
    val hasActiveTake = isRecording || isPaused
    val isAdminConnected = uiState.role == RemoteRole.ADMIN && uiState.liveConnection.isConnected
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Receiver Phone" }

    val borderColor by animateColorAsState(
        targetValue = when {
            isRecording -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
            isPaused -> StatusWarningAmber.copy(alpha = 0.7f)
            isAdminConnected -> StatusActiveEmerald.copy(alpha = 0.5f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(220),
        label = "voice_card_border"
    )

    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            when {
                                isRecording -> MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                                isPaused -> StatusWarningAmber.copy(alpha = 0.10f)
                                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                            },
                            Color.Transparent
                        )
                    )
                )
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Ghost Filter Badge
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                shape = RoundedCornerShape(50)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.RecordVoiceOver,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Ghost Filter ON • Deep Pitch + Haunting Echo",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Live Waveform Visualizer
            LiveVoiceLevelBars(
                amplitude = uiState.liveAmplitude,
                isRecording = isRecording,
                isPaused = isPaused
            )

            // Monospace Recording Timer
            Text(
                text = formatVoiceDuration(uiState.recordingElapsedMs),
                fontFamily = MonoFontFamily,
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    isRecording -> MaterialTheme.colorScheme.error
                    isPaused -> StatusWarningAmber
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )

            Text(
                text = when {
                    isProcessing -> "Applying Ghost Filter & sending audio…"
                    isRecording -> "Recording voice… Pause anytime or tap Finish Recording."
                    isPaused -> "Recording paused. Resume to keep talking, Delete, or Finish Recording."
                    isAdminConnected -> "Connected to $peerName. Tap Record, then Finish Recording to play Ghost Voice directly on $peerName."
                    uiState.role == RemoteRole.ADMIN -> "Waiting for Receiver to connect. You can still record & preview Ghost Voice."
                    else -> "Tap Record to test the Ghost Voice filter locally."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!hasActiveTake) {
                // Idle: Start New Recording Button
                Button(
                    onClick = onStartRecording,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("voice_record_button"),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Processing Ghost Voice…")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = "Start Recording",
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Start Recording",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                // Active Recording or Paused: Pause/Resume + Delete Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRecording) {
                        FilledTonalButton(
                            onClick = onPauseRecording,
                            enabled = !isProcessing,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("voice_pause_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = "Pause", modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pause")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onResumeRecording,
                            enabled = !isProcessing,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("voice_resume_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = "Resume", modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Resume")
                        }
                    }

                    OutlinedButton(
                        onClick = onDeleteRecording,
                        enabled = !isProcessing,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("voice_delete_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete")
                    }
                }

                // Finish Recording -> Apply Ghost Filter & Play Directly on Receiver!
                Button(
                    onClick = onFinishAndPlay,
                    enabled = !isProcessing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAdminConnected) StatusActiveEmerald else MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("voice_finish_play_button"),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Finish Recording",
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (isAdminConnected) {
                            "Finish Recording & Play Ghost Voice"
                        } else {
                            "Finish Recording & Preview Ghost"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveVoiceLevelBars(
    amplitude: Float,
    isRecording: Boolean,
    isPaused: Boolean
) {
    val barMultipliers = listOf(0.45f, 0.72f, 1.0f, 0.85f, 1.0f, 0.68f, 0.42f)
    Row(
        modifier = Modifier
            .height(54.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        barMultipliers.forEachIndexed { idx, mult ->
            val targetHeight = when {
                isRecording -> (12f + (amplitude * 40f * mult)).coerceIn(10f, 52f).dp
                isPaused -> (14f + (idx % 3) * 4f).dp
                else -> 12.dp
            }
            val animatedHeight by animateDpAsState(
                targetValue = targetHeight,
                animationSpec = tween(110),
                label = "bar_$idx"
            )
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(animatedHeight)
                    .clip(CircleShape)
                    .background(
                        when {
                            isRecording -> MaterialTheme.colorScheme.error
                            isPaused -> StatusWarningAmber
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    )
            )
        }
    }
}

@Composable
private fun LastGhostClipCard(
    durationMs: Long,
    canPlayOnReceiver: Boolean,
    peerName: String,
    isSending: Boolean,
    isPlayingLocally: Boolean,
    onReplayOnReceiver: () -> Unit,
    onStopReceiverPlayback: () -> Unit,
    onPreviewLocally: () -> Unit,
    onDeleteClip: () -> Unit
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Last Ghost Voice Clip",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Duration: ${formatVoiceDuration(durationMs)} • Ghost Filter Applied",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (canPlayOnReceiver) {
                Button(
                    onClick = onReplayOnReceiver,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("voice_replay_receiver_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Play Ghost Voice on $peerName Again")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onPreviewLocally,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("voice_preview_local_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (isPlayingLocally) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPlayingLocally) "Stop" else "Preview Here")
                }

                if (canPlayOnReceiver) {
                    OutlinedButton(
                        onClick = onStopReceiverPlayback,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("voice_stop_receiver_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop Peer")
                    }
                }
            }

            OutlinedButton(
                onClick = onDeleteClip,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("voice_delete_saved_clip_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete Recording")
            }
        }
    }
}

@Composable
private fun ReceiverVoiceStandbyCard(
    uiState: GhostVoiceUiState,
    onReplayLast: () -> Unit,
    onStopPlayback: () -> Unit
) {
    val isConnected = uiState.liveConnection.isConnected
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Admin Phone" }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isConnected) StatusActiveEmerald.copy(alpha = 0.55f)
            else StatusWarningAmber.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = if (uiState.isPlayingLocally) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else if (isConnected) {
                        StatusActiveEmerald.copy(alpha = 0.18f)
                    } else {
                        StatusWarningAmber.copy(alpha = 0.18f)
                    },
                    shape = CircleShape,
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (uiState.isPlayingLocally) {
                                Icons.AutoMirrored.Filled.VolumeUp
                            } else {
                                Icons.Filled.CheckCircle
                            },
                            contentDescription = "Receiver voice status",
                            tint = if (uiState.isPlayingLocally) {
                                MaterialTheme.colorScheme.primary
                            } else if (isConnected) {
                                StatusActiveEmerald
                            } else {
                                StatusWarningAmber
                            }
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = when {
                            uiState.isPlayingLocally -> "Playing Ghost Voice Now!"
                            isConnected -> "Listening for Admin Voice"
                            else -> "Reconnecting to Admin…"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Connected to $peerName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "Make sure your media volume is turned up. Whenever Admin finishes recording a voice clip, it automatically plays right on this phone with the Ghost Filter — even while you're in other apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (uiState.isPlayingLocally) {
                Button(
                    onClick = onStopPlayback,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("receiver_stop_voice_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Stop Playback")
                }
            } else if (!uiState.lastReceiverVoicePath.isNullOrBlank()) {
                FilledTonalButton(
                    onClick = onReplayLast,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("receiver_replay_voice_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Replay Last Received Ghost Voice")
                }
            }
        }
    }
}

private fun formatVoiceDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
