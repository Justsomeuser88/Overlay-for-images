package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.remote.GhostVoiceAudioHelper
import com.example.remote.GhostVoicePlayer
import com.example.remote.GhostVoiceRecorder
import com.example.remote.ProcessedGhostClip
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteLiveState
import com.example.remote.RemoteRole
import com.example.remote.VoiceRecordingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class GhostVoiceUiState(
    val role: RemoteRole = RemoteRole.NONE,
    val liveConnection: RemoteLiveState = RemoteLiveState(),
    val hasMicPermission: Boolean = false,
    val recordingStatus: VoiceRecordingStatus = VoiceRecordingStatus.IDLE,
    val recordingElapsedMs: Long = 0L,
    val liveAmplitude: Float = 0f,
    val isSending: Boolean = false,
    val isPlayingLocally: Boolean = false,
    val lastAdminClip: ProcessedGhostClip? = null,
    val lastReceiverVoicePath: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class GhostVoiceViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val recorder = GhostVoiceRecorder(appContext)

    private val micPermissionFlow = MutableStateFlow(GhostVoiceAudioHelper.hasRecordAudioPermission(appContext))
    private val isSendingFlow = MutableStateFlow(false)
    private val lastAdminClipFlow = MutableStateFlow<ProcessedGhostClip?>(null)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private data class RecorderBundle(
        val status: VoiceRecordingStatus,
        val elapsedMs: Long,
        val amplitude: Float,
        val hasMicPerm: Boolean
    )

    private data class PlaybackBundle(
        val isSending: Boolean,
        val isPlaying: Boolean,
        val lastAdminClip: ProcessedGhostClip?,
        val lastReceiverPath: String?,
        val statusMsg: String?,
        val errorMsg: String?
    )

    private val recorderFlow = combine(
        recorder.status,
        recorder.elapsedMs,
        recorder.amplitude,
        micPermissionFlow
    ) { status, elapsed, amp, hasMic ->
        RecorderBundle(status, elapsed, amp, hasMic)
    }

    private val playbackFlow = combine(
        isSendingFlow,
        GhostVoicePlayer.isPlaying,
        lastAdminClipFlow,
        GhostVoicePlayer.lastReceivedVoicePath,
        statusMessageFlow,
        errorMessageFlow
    ) { values ->
        PlaybackBundle(
            isSending = values[0] as Boolean,
            isPlaying = values[1] as Boolean,
            lastAdminClip = values[2] as ProcessedGhostClip?,
            lastReceiverPath = values[3] as String?,
            statusMsg = values[4] as String?,
            errorMsg = values[5] as String?
        )
    }

    val uiState: StateFlow<GhostVoiceUiState> = combine(
        settingsRepository.settingsFlow,
        RemoteConnectionManager.state,
        recorderFlow,
        playbackFlow
    ) { settings: OverlaySettings, live: RemoteLiveState, rec: RecorderBundle, play: PlaybackBundle ->
        GhostVoiceUiState(
            role = settings.remoteRole,
            liveConnection = live,
            hasMicPermission = rec.hasMicPerm,
            recordingStatus = rec.status,
            recordingElapsedMs = rec.elapsedMs,
            liveAmplitude = rec.amplitude,
            isSending = play.isSending,
            isPlayingLocally = play.isPlaying,
            lastAdminClip = play.lastAdminClip,
            lastReceiverVoicePath = play.lastReceiverPath,
            statusMessage = play.statusMsg,
            errorMessage = play.errorMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GhostVoiceUiState(
            hasMicPermission = GhostVoiceAudioHelper.hasRecordAudioPermission(appContext)
        )
    )

    fun refreshMicPermission() {
        micPermissionFlow.value = GhostVoiceAudioHelper.hasRecordAudioPermission(appContext)
    }

    fun startRecording() {
        refreshMicPermission()
        if (!micPermissionFlow.value) {
            errorMessageFlow.value = "Grant Microphone permission to record voice."
            return
        }
        GhostVoicePlayer.stop()
        errorMessageFlow.value = null
        val result = recorder.startNewRecording(
            onMaxDurationReached = {
                statusMessageFlow.value = "Reached 45-second limit (paused). Tap Finish Recording to send with Ghost Filter."
            }
        )
        result.onFailure { err ->
            errorMessageFlow.value = err.localizedMessage ?: "Could not start microphone recording."
        }
    }

    fun pauseRecording() {
        recorder.pauseRecording()
    }

    fun resumeRecording() {
        refreshMicPermission()
        if (!micPermissionFlow.value) {
            errorMessageFlow.value = "Microphone permission is required to resume recording."
            return
        }
        GhostVoicePlayer.stop()
        errorMessageFlow.value = null
        val result = recorder.resumeRecording(
            onMaxDurationReached = {
                statusMessageFlow.value = "Reached 45-second limit (paused). Tap Finish Recording to send with Ghost Filter."
            }
        )
        result.onFailure { err ->
            errorMessageFlow.value = err.localizedMessage ?: "Could not resume microphone recording."
        }
    }

    fun deleteActiveRecording() {
        recorder.deleteRecording()
        statusMessageFlow.value = "Recording deleted."
    }

    fun deleteSavedClip() {
        GhostVoicePlayer.stop()
        lastAdminClipFlow.value?.let { clip ->
            runCatching { File(clip.wavFilePath).delete() }
        }
        lastAdminClipFlow.value = null
        statusMessageFlow.value = "Saved ghost recording deleted."
    }

    /**
     * Finishes the current recording, applies the Ghost Voice DSP filter, and:
     * - If Admin is connected to Receiver: immediately sends & plays directly on Receiver!
     * - If not yet connected to Receiver: plays a local Ghost Voice preview and keeps it ready to send!
     */
    fun finishRecordingAndPlay() {
        val current = uiState.value
        if (current.recordingStatus != VoiceRecordingStatus.RECORDING &&
            current.recordingStatus != VoiceRecordingStatus.PAUSED
        ) {
            return
        }
        if (isSendingFlow.value) return

        viewModelScope.launch {
            isSendingFlow.value = true
            errorMessageFlow.value = null
            try {
                val processed = recorder.finishAndProcessGhostVoice()
                processed.onSuccess { clip ->
                    lastAdminClipFlow.value = clip
                    val live = RemoteConnectionManager.state.value
                    if (current.role == RemoteRole.ADMIN && live.isConnected) {
                        val sendResult = RemoteConnectionManager.sendGhostVoiceClip(
                            audioBase64 = clip.audioBase64,
                            durationMs = clip.durationMs
                        )
                        sendResult.onSuccess {
                            val peer = live.peerDeviceName.ifBlank { "Receiver" }
                            statusMessageFlow.value = "Playing Ghost Voice directly on $peer!"
                        }.onFailure { err ->
                            errorMessageFlow.value = err.localizedMessage ?: "Failed to send Ghost Voice to Receiver."
                        }
                    } else if (current.role == RemoteRole.ADMIN) {
                        GhostVoicePlayer.playWavFile(clip.wavFilePath)
                        statusMessageFlow.value = "Ghost Voice ready (playing preview here). Connect Receiver to play on the other phone."
                    } else {
                        GhostVoicePlayer.playWavFile(clip.wavFilePath)
                        statusMessageFlow.value = "Ghost Filter applied! Playing preview here. Connect as Admin in Remote tab to play on another phone."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Could not process voice recording."
                }
            } finally {
                isSendingFlow.value = false
            }
        }
    }

    fun replayClipOnReceiver() {
        val clip = lastAdminClipFlow.value
        if (clip == null) {
            errorMessageFlow.value = "Record a voice clip first."
            return
        }
        val live = RemoteConnectionManager.state.value
        if (!live.isConnected) {
            errorMessageFlow.value = "Connect the Receiver phone first in the Remote tab."
            return
        }
        if (isSendingFlow.value) return

        viewModelScope.launch {
            isSendingFlow.value = true
            errorMessageFlow.value = null
            try {
                val result = RemoteConnectionManager.sendGhostVoiceClip(
                    audioBase64 = clip.audioBase64,
                    durationMs = clip.durationMs
                )
                result.onSuccess {
                    val peer = live.peerDeviceName.ifBlank { "Receiver" }
                    statusMessageFlow.value = "Replaying Ghost Voice directly on $peer!"
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Could not replay Ghost Voice on Receiver."
                }
            } finally {
                isSendingFlow.value = false
            }
        }
    }

    fun previewSavedClipLocally() {
        val clip = lastAdminClipFlow.value ?: return
        if (GhostVoicePlayer.isPlaying.value) {
            GhostVoicePlayer.stop()
        } else {
            GhostVoicePlayer.playWavFile(clip.wavFilePath)
        }
    }

    fun stopReceiverPlayback() {
        viewModelScope.launch {
            RemoteConnectionManager.sendStopVoice()
            statusMessageFlow.value = "Sent stop audio command to Receiver."
        }
    }

    fun replayLastReceivedOnThisDevice() {
        val path = GhostVoicePlayer.lastReceivedVoicePath.value ?: return
        if (GhostVoicePlayer.isPlaying.value) {
            GhostVoicePlayer.stop()
        } else {
            GhostVoicePlayer.playWavFile(path)
        }
    }

    fun stopLocalPlayback() {
        GhostVoicePlayer.stop()
    }

    fun clearMessages() {
        statusMessageFlow.value = null
        errorMessageFlow.value = null
    }

    override fun onCleared() {
        recorder.release()
        super.onCleared()
    }
}
