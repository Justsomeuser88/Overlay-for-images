package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.remote.GhostVoiceAudioHelper
import com.example.remote.GhostVoicePlayer
import com.example.remote.GhostVoiceRecorder
import com.example.remote.NamedVoiceClip
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteLiveState
import com.example.remote.RemoteRole
import com.example.remote.VoiceClipRepository
import com.example.remote.VoiceRecordingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class VoiceClipsUiState(
    val role: RemoteRole = RemoteRole.NONE,
    val liveConnection: RemoteLiveState = RemoteLiveState(),
    val hasMicPermission: Boolean = false,
    val recordingStatus: VoiceRecordingStatus = VoiceRecordingStatus.IDLE,
    val recordingElapsedMs: Long = 0L,
    val liveAmplitude: Float = 0f,
    val useGhostFilter: Boolean = false,
    val clips: List<NamedVoiceClip> = emptyList(),
    val sendingClipId: String? = null,
    val playingLocalClipId: String? = null,
    val isPlayingLocally: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class VoiceClipsViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val repository = VoiceClipRepository(appContext)
    private val recorder = GhostVoiceRecorder(appContext)

    private val micPermissionFlow = MutableStateFlow(GhostVoiceAudioHelper.hasRecordAudioPermission(appContext))
    private val useGhostFilterFlow = MutableStateFlow(false)
    private val sendingClipIdFlow = MutableStateFlow<String?>(null)
    private val playingLocalClipIdFlow = MutableStateFlow<String?>(null)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            repository.reloadClips()
        }
    }

    private data class RecorderStateBundle(
        val status: VoiceRecordingStatus,
        val elapsedMs: Long,
        val amplitude: Float,
        val hasMicPerm: Boolean,
        val ghostMode: Boolean
    )

    private data class LibraryStateBundle(
        val clips: List<NamedVoiceClip>,
        val sendingClipId: String?,
        val playingLocalClipId: String?,
        val isPlayingLocally: Boolean,
        val statusMsg: String?,
        val errorMsg: String?
    )

    private val recorderBundleFlow = combine(
        recorder.status,
        recorder.elapsedMs,
        recorder.amplitude,
        micPermissionFlow,
        useGhostFilterFlow
    ) { status, elapsed, amp, hasMic, ghost ->
        RecorderStateBundle(status, elapsed, amp, hasMic, ghost)
    }

    private val libraryBundleFlow = combine(
        repository.clips,
        sendingClipIdFlow,
        playingLocalClipIdFlow,
        GhostVoicePlayer.isPlaying,
        statusMessageFlow,
        errorMessageFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val clips = values[0] as List<NamedVoiceClip>
        val playing = values[3] as Boolean
        val playingId = if (playing) values[2] as String? else null
        LibraryStateBundle(
            clips = clips,
            sendingClipId = values[1] as String?,
            playingLocalClipId = playingId,
            isPlayingLocally = playing,
            statusMsg = values[4] as String?,
            errorMsg = values[5] as String?
        )
    }

    val uiState: StateFlow<VoiceClipsUiState> = combine(
        settingsRepository.settingsFlow,
        RemoteConnectionManager.state,
        recorderBundleFlow,
        libraryBundleFlow
    ) { settings: OverlaySettings, live: RemoteLiveState, rec: RecorderStateBundle, lib: LibraryStateBundle ->
        VoiceClipsUiState(
            role = settings.remoteRole,
            liveConnection = live,
            hasMicPermission = rec.hasMicPerm,
            recordingStatus = rec.status,
            recordingElapsedMs = rec.elapsedMs,
            liveAmplitude = rec.amplitude,
            useGhostFilter = rec.ghostMode,
            clips = lib.clips,
            sendingClipId = lib.sendingClipId,
            playingLocalClipId = lib.playingLocalClipId,
            isPlayingLocally = lib.isPlayingLocally,
            statusMessage = lib.statusMsg,
            errorMessage = lib.errorMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VoiceClipsUiState(
            hasMicPermission = GhostVoiceAudioHelper.hasRecordAudioPermission(appContext)
        )
    )

    fun refreshMicPermission() {
        micPermissionFlow.value = GhostVoiceAudioHelper.hasRecordAudioPermission(appContext)
    }

    fun setUseGhostFilter(enabled: Boolean) {
        useGhostFilterFlow.value = enabled
    }

    fun startRecording() {
        refreshMicPermission()
        if (!micPermissionFlow.value) {
            errorMessageFlow.value = "Grant Microphone permission to record voice clips."
            return
        }
        GhostVoicePlayer.stop()
        playingLocalClipIdFlow.value = null
        errorMessageFlow.value = null
        recorder.startNewRecording(
            onMaxDurationReached = {
                statusMessageFlow.value = "Reached 45-second limit (paused). Give it a name and tap Save."
            }
        ).onFailure { err ->
            errorMessageFlow.value = err.localizedMessage ?: "Could not start recording."
        }
    }

    fun pauseRecording() {
        recorder.pauseRecording()
    }

    fun resumeRecording() {
        refreshMicPermission()
        if (!micPermissionFlow.value) {
            errorMessageFlow.value = "Microphone permission is required to resume."
            return
        }
        GhostVoicePlayer.stop()
        playingLocalClipIdFlow.value = null
        errorMessageFlow.value = null
        recorder.resumeRecording(
            onMaxDurationReached = {
                statusMessageFlow.value = "Reached 45-second limit (paused). Give it a name and tap Save."
            }
        ).onFailure { err ->
            errorMessageFlow.value = err.localizedMessage ?: "Could not resume recording."
        }
    }

    fun deleteActiveRecording() {
        recorder.deleteRecording()
        statusMessageFlow.value = "Active recording discarded."
    }

    fun finishAndSaveNamedClip(
        rawName: String,
        playImmediatelyOnOtherPhone: Boolean,
        onSavedSuccess: () -> Unit = {}
    ) {
        val current = uiState.value
        if (current.recordingStatus != VoiceRecordingStatus.RECORDING &&
            current.recordingStatus != VoiceRecordingStatus.PAUSED
        ) {
            return
        }
        if (sendingClipIdFlow.value != null) return

        val applyGhost = useGhostFilterFlow.value
        viewModelScope.launch {
            errorMessageFlow.value = null
            val encoded = recorder.finishToWavBytes(applyGhostFilter = applyGhost)
            encoded.onSuccess { (wavBytes, durationMs) ->
                val saved = repository.saveClip(
                    name = rawName,
                    wavBytes = wavBytes,
                    durationMs = durationMs,
                    isGhostFiltered = applyGhost
                )
                saved.onSuccess { clip ->
                    onSavedSuccess()
                    if (playImmediatelyOnOtherPhone && RemoteConnectionManager.state.value.isConnected) {
                        playClipOnOtherPhone(clip)
                    } else if (playImmediatelyOnOtherPhone) {
                        statusMessageFlow.value = "Saved \"${clip.name}\"! Connect the other phone in Remote tab to play it remotely."
                    } else {
                        statusMessageFlow.value = "Saved voice clip \"${clip.name}\"!"
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Could not save voice clip."
                }
            }.onFailure { err ->
                errorMessageFlow.value = err.localizedMessage ?: "Could not process voice recording."
            }
        }
    }

    fun playClipOnOtherPhone(clip: NamedVoiceClip) {
        val live = RemoteConnectionManager.state.value
        if (!live.isConnected) {
            errorMessageFlow.value = "Connect the other phone in the Remote tab first."
            return
        }
        if (sendingClipIdFlow.value != null) return

        viewModelScope.launch {
            sendingClipIdFlow.value = clip.id
            errorMessageFlow.value = null
            try {
                val base64Result = repository.readClipAsBase64(clip)
                base64Result.onSuccess { b64 ->
                    val sent = RemoteConnectionManager.sendGhostVoiceClip(
                        audioBase64 = b64,
                        durationMs = clip.durationMs
                    )
                    sent.onSuccess {
                        val peer = live.peerDeviceName.ifBlank { "Other Phone" }
                        statusMessageFlow.value = "Playing \"${clip.name}\" on $peer!"
                    }.onFailure { err ->
                        errorMessageFlow.value = err.localizedMessage ?: "Failed to send \"${clip.name}\"."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Could not read clip audio."
                }
            } finally {
                sendingClipIdFlow.value = null
            }
        }
    }

    fun toggleLocalPreview(clip: NamedVoiceClip) {
        if (GhostVoicePlayer.isPlaying.value && playingLocalClipIdFlow.value == clip.id) {
            GhostVoicePlayer.stop()
            playingLocalClipIdFlow.value = null
        } else {
            playingLocalClipIdFlow.value = clip.id
            GhostVoicePlayer.playWavFile(clip.filePath) {
                if (playingLocalClipIdFlow.value == clip.id) {
                    playingLocalClipIdFlow.value = null
                }
            }
        }
    }

    fun stopOtherPhoneAudio() {
        viewModelScope.launch {
            RemoteConnectionManager.sendStopVoice()
            statusMessageFlow.value = "Stopped audio on other phone."
        }
    }

    fun renameClip(clip: NamedVoiceClip, newName: String) {
        viewModelScope.launch {
            repository.renameClip(clip.id, newName)
                .onSuccess { statusMessageFlow.value = "Renamed to \"${newName.trim()}\"." }
                .onFailure { err -> errorMessageFlow.value = err.localizedMessage ?: "Could not rename clip." }
        }
    }

    fun deleteClip(clip: NamedVoiceClip) {
        viewModelScope.launch {
            if (playingLocalClipIdFlow.value == clip.id) {
                GhostVoicePlayer.stop()
                playingLocalClipIdFlow.value = null
            }
            repository.deleteClip(clip.id)
                .onSuccess { statusMessageFlow.value = "Deleted \"${clip.name}\"." }
                .onFailure { err -> errorMessageFlow.value = err.localizedMessage ?: "Could not delete clip." }
        }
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
