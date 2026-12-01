package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.remote.NamedVoiceClip
import com.example.remote.VoiceRecordingStatus
import com.example.ui.VoiceClipsUiState
import com.example.ui.VoiceClipsViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusWarningAmber
import java.util.Locale

@Composable
fun VoiceClipsScreen(
    onNavigateToRemote: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
    clipsViewModel: VoiceClipsViewModel = viewModel()
) {
    val uiState by clipsViewModel.uiState.collectAsStateWithLifecycle()
    var clipNameInput by rememberSaveable { mutableStateOf("") }
    var clipBeingRenamed by remember { mutableStateOf<NamedVoiceClip?>(null) }
    var renameText by remember { mutableStateOf("") }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        clipsViewModel.refreshMicPermission()
        if (granted) {
            clipsViewModel.startRecording()
        } else {
            onShowSnackbar("Microphone permission is needed to record voice clips.")
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        clipsViewModel.refreshMicPermission()
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            onShowSnackbar(msg)
            clipsViewModel.clearMessages()
        }
    }

    val isConnected = uiState.liveConnection.isConnected
    val peerName = uiState.liveConnection.peerDeviceName.ifBlank { "Other Phone" }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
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
                        title = "Named Voice Clips",
                        subtitle = "Record, name & play saved voices on the other phone"
                    )
                }
                Spacer(Modifier.width(10.dp))
                StatusPill(
                    label = if (isConnected) "LINKED" else "${uiState.clips.size} SAVED",
                    isActive = isConnected
                )
            }
        }

        // Recorder + Name Input Card
        item {
            NamedVoiceRecorderCard(
                uiState = uiState,
                clipName = clipNameInput,
                onClipNameChange = { clipNameInput = it.take(48) },
                onSelectGhostMode = clipsViewModel::setUseGhostFilter,
                onStartRecord = {
                    if (uiState.hasMicPermission) {
                        clipsViewModel.startRecording()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onPauseRecord = clipsViewModel::pauseRecording,
                onResumeRecord = {
                    if (uiState.hasMicPermission) {
                        clipsViewModel.resumeRecording()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onDeleteRecording = clipsViewModel::deleteActiveRecording,
                onSaveOnly = {
                    clipsViewModel.finishAndSaveNamedClip(
                        rawName = clipNameInput,
                        playImmediatelyOnOtherPhone = false,
                        onSavedSuccess = { clipNameInput = "" }
                    )
                },
                onSaveAndPlayRemote = {
                    clipsViewModel.finishAndSaveNamedClip(
                        rawName = clipNameInput,
                        playImmediatelyOnOtherPhone = true,
                        onSavedSuccess = { clipNameInput = "" }
                    )
                }
            )
        }

        // Remote Connection Helper / Stop Remote Audio Strip
        item {
            if (isConnected) {
                Surface(
                    color = StatusActiveEmerald.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, StatusActiveEmerald.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connected to $peerName",
                                style = MaterialTheme.typography.titleSmall,
                                color = StatusActiveEmerald
                            )
                            Text(
                                text = "Tap 'Play on Phone' on any clip below",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = clipsViewModel::stopOtherPhoneAudio,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("clips_stop_remote_audio_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Not paired yet",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "You can record & save clips now, then pair in Remote tab to play them on the other phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        FilledTonalButton(
                            onClick = onNavigateToRemote,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("clips_goto_remote_button")
                        ) {
                            Icon(Icons.Filled.Devices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pair")
                        }
                    }
                }
            }
        }

        // Saved Clips Header
        item {
            Text(
                text = "Saved Voice Clips (${uiState.clips.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (uiState.clips.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = "No Saved Voice Clips Yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Record your voice above, give it a name, and save it to build your instant soundboard for the other phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(uiState.clips, key = { it.id }) { clip ->
                NamedVoiceClipCard(
                    clip = clip,
                    isConnected = isConnected,
                    peerName = peerName,
                    isSending = uiState.sendingClipId == clip.id,
                    isPlayingLocally = uiState.playingLocalClipId == clip.id,
                    onPlayOnOtherPhone = { clipsViewModel.playClipOnOtherPhone(clip) },
                    onToggleLocalPreview = { clipsViewModel.toggleLocalPreview(clip) },
                    onRequestRename = {
                        clipBeingRenamed = clip
                        renameText = clip.name
                    },
                    onDelete = { clipsViewModel.deleteClip(clip) }
                )
            }
        }
    }

    // Rename Clip Dialog
    val targetRename = clipBeingRenamed
    if (targetRename != null) {
        AlertDialog(
            onDismissRequest = { clipBeingRenamed = null },
            title = { Text("Rename Voice Clip") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(48) },
                    label = { Text("Clip Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_clip_input"),
                    shape = RoundedCornerShape(14.dp)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = renameText.trim()
                        if (trimmed.isNotEmpty()) {
                            clipsViewModel.renameClip(targetRename, trimmed)
                            clipBeingRenamed = null
                        }
                    },
                    modifier = Modifier.testTag("confirm_rename_clip_button")
                ) {
                    Text("Save Name")
                }
            },
            dismissButton = {
                TextButton(onClick = { clipBeingRenamed = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun NamedVoiceRecorderCard(
    uiState: VoiceClipsUiState,
    clipName: String,
    onClipNameChange: (String) -> Unit,
    onSelectGhostMode: (Boolean) -> Unit,
    onStartRecord: () -> Unit,
    onPauseRecord: () -> Unit,
    onResumeRecord: () -> Unit,
    onDeleteRecording: () -> Unit,
    onSaveOnly: () -> Unit,
    onSaveAndPlayRemote: () -> Unit
) {
    val status = uiState.recordingStatus
    val isRecording = status == VoiceRecordingStatus.RECORDING
    val isPaused = status == VoiceRecordingStatus.PAUSED
    val isProcessing = status == VoiceRecordingStatus.PROCESSING
    val hasActiveTake = isRecording || isPaused

    val borderCol by animateColorAsState(
        targetValue = when {
            isRecording -> MaterialTheme.colorScheme.error
            isPaused -> StatusWarningAmber
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(220),
        label = "named_rec_border"
    )

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (hasActiveTake) 1.5.dp else 1.dp, borderCol)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            if (isRecording) MaterialTheme.colorScheme.error.copy(alpha = 0.1f)
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Mode selector: Normal Voice vs Ghost Filter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceStyleChip(
                    label = "Normal Voice",
                    selected = !uiState.useGhostFilter,
                    enabled = !isProcessing,
                    tag = "clip_mode_normal",
                    onClick = { onSelectGhostMode(false) },
                    modifier = Modifier.weight(1f)
                )
                VoiceStyleChip(
                    label = "Ghost Filter",
                    selected = uiState.useGhostFilter,
                    enabled = !isProcessing,
                    tag = "clip_mode_ghost",
                    onClick = { onSelectGhostMode(true) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Name Field
            OutlinedTextField(
                value = clipName,
                onValueChange = onClipNameChange,
                label = { Text("Recording Name (e.g. Knock Sound, Hello)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_clip_name_input"),
                shape = RoundedCornerShape(16.dp)
            )

            // Timer + compact live waveform
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = formatClipDuration(uiState.recordingElapsedMs),
                        fontFamily = MonoFontFamily,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when (status) {
                            VoiceRecordingStatus.IDLE -> "Tap Record to capture"
                            VoiceRecordingStatus.RECORDING -> "Recording live…"
                            VoiceRecordingStatus.PAUSED -> "Paused — resume or save"
                            VoiceRecordingStatus.PROCESSING -> "Saving audio clip…"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(38.dp)
                ) {
                    val weights = floatArrayOf(0.45f, 0.8f, 1f, 0.7f, 0.95f, 0.6f, 0.85f, 0.5f)
                    weights.forEachIndexed { idx, w ->
                        val hTarget = if (isRecording) {
                            (8f + uiState.liveAmplitude * 28f * w).coerceIn(8f, 36f).dp
                        } else if (isPaused) {
                            (10f + (idx % 3) * 4f).dp
                        } else {
                            7.dp
                        }
                        val barH by animateDpAsState(hTarget, tween(80), label = "clip_bar_$idx")
                        Box(
                            modifier = Modifier
                                .width(5.dp)
                                .height(barH)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isRecording) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                )
                        )
                    }
                }
            }

            // Action Buttons
            if (!hasActiveTake && !isProcessing) {
                Button(
                    onClick = onStartRecord,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("named_clip_start_record_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start Recording", fontWeight = FontWeight.Bold)
                }
            } else if (isProcessing) {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Saving Named Clip…")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = if (isRecording) onPauseRecord else onResumeRecord,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("named_clip_pause_resume_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = if (isRecording) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isRecording) "Pause" else "Resume")
                    }

                    OutlinedButton(
                        onClick = onDeleteRecording,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("named_clip_discard_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onSaveOnly,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("named_clip_save_only_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Clip")
                    }

                    Button(
                        onClick = onSaveAndPlayRemote,
                        modifier = Modifier
                            .weight(1.25f)
                            .height(52.dp)
                            .testTag("named_clip_save_and_play_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save & Play", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceStyleChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (label.contains("Ghost")) Icons.Filled.RecordVoiceOver else Icons.Filled.Mic,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun NamedVoiceClipCard(
    clip: NamedVoiceClip,
    isConnected: Boolean,
    peerName: String,
    isSending: Boolean,
    isPlayingLocally: Boolean,
    onPlayOnOtherPhone: () -> Unit,
    onToggleLocalPreview: () -> Unit,
    onRequestRename: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (clip.isGhostFiltered) MaterialTheme.colorScheme.tertiaryContainer
                    else MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (clip.isGhostFiltered) Icons.Filled.RecordVoiceOver else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = clip.name,
                            tint = if (clip.isGhostFiltered) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = clip.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatClipDuration(clip.durationMs)} • ${if (clip.isGhostFiltered) "Ghost Voice" else "Normal Voice"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onRequestRename,
                    modifier = Modifier.testTag("rename_clip_${clip.id}")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Rename ${clip.name}")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_clip_${clip.id}")
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete ${clip.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPlayOnOtherPhone,
                    enabled = isConnected && !isSending,
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                        .testTag("play_remote_clip_${clip.id}"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Sending…")
                    } else {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isConnected) "Play on $peerName" else "Play on Phone",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onToggleLocalPreview,
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .testTag("preview_local_clip_${clip.id}"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (isPlayingLocally) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPlayingLocally) "Stop" else "Preview")
                }
            }
        }
    }
}

private fun formatClipDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
