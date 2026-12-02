package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.remote.RemoteAudioAction
import com.example.remote.RemoteAudioCommand
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteLiveState
import com.example.remote.SavedYouTubeAudioPart
import com.example.remote.YouTubeAudioRepository
import com.example.remote.YouTubeUrlParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActiveAudioPlaybackSpec(
    val videoId: String = "",
    val title: String = "",
    val startSeconds: Int = 0,
    val endSeconds: Int = 0, // 0 = play to end
    val loopSegment: Boolean = false,
    val isPlaying: Boolean = false,
    val playToken: Long = 0L
)

data class AudioPlayerUiState(
    val liveConnection: RemoteLiveState = RemoteLiveState(),
    val activeSpec: ActiveAudioPlaybackSpec = ActiveAudioPlaybackSpec(),
    val savedParts: List<SavedYouTubeAudioPart> = emptyList(),
    val currentTimeSeconds: Int = 0,
    val totalDurationSeconds: Int = 0,
    val playerError: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class AudioPlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = YouTubeAudioRepository(appContext)

    private val activeSpecFlow = MutableStateFlow(ActiveAudioPlaybackSpec())
    private val currentTimeFlow = MutableStateFlow(0)
    private val totalDurationFlow = MutableStateFlow(0)
    private val playerErrorFlow = MutableStateFlow<String?>(null)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private var lastHandledRemoteCmdId: Long = 0L

    init {
        viewModelScope.launch {
            repository.reload()
        }
        // Automatically follow remote Play/Pause/Stop commands sent from the paired phone!
        viewModelScope.launch {
            RemoteConnectionManager.remoteAudioCommand.collect { cmd ->
                if (cmd != null && cmd.commandId != lastHandledRemoteCmdId) {
                    lastHandledRemoteCmdId = cmd.commandId
                    applyIncomingRemoteCommand(cmd)
                }
            }
        }
    }

    private data class PlaybackTelemetry(
        val spec: ActiveAudioPlaybackSpec,
        val curSec: Int,
        val totalSec: Int,
        val playerErr: String?,
        val statusMsg: String?,
        val errMsg: String?
    )

    private val telemetryFlow = combine(
        activeSpecFlow,
        currentTimeFlow,
        totalDurationFlow,
        playerErrorFlow,
        statusMessageFlow,
        errorMessageFlow
    ) { vals ->
        PlaybackTelemetry(
            spec = vals[0] as ActiveAudioPlaybackSpec,
            curSec = vals[1] as Int,
            totalSec = vals[2] as Int,
            playerErr = vals[3] as String?,
            statusMsg = vals[4] as String?,
            errMsg = vals[5] as String?
        )
    }

    val uiState: StateFlow<AudioPlayerUiState> = combine(
        RemoteConnectionManager.state,
        repository.savedParts,
        telemetryFlow
    ) { live, saved, tel ->
        AudioPlayerUiState(
            liveConnection = live,
            activeSpec = tel.spec,
            savedParts = saved,
            currentTimeSeconds = tel.curSec,
            totalDurationSeconds = tel.totalSec,
            playerError = tel.playerErr,
            statusMessage = tel.statusMsg,
            errorMessage = tel.errMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AudioPlayerUiState()
    )

    private fun applyIncomingRemoteCommand(cmd: RemoteAudioCommand) {
        when (cmd.action) {
            RemoteAudioAction.PLAY -> {
                playerErrorFlow.value = null
                activeSpecFlow.value = ActiveAudioPlaybackSpec(
                    videoId = cmd.videoId,
                    title = cmd.label.ifBlank { "Remote YouTube Audio" },
                    startSeconds = cmd.startSeconds,
                    endSeconds = cmd.endSeconds,
                    loopSegment = cmd.loopSegment,
                    isPlaying = true,
                    playToken = cmd.commandId
                )
                statusMessageFlow.value = "Playing \"${cmd.label.ifBlank { "YouTube Audio" }}\" from paired phone!"
            }
            RemoteAudioAction.PAUSE -> {
                activeSpecFlow.value = activeSpecFlow.value.copy(
                    isPlaying = false,
                    playToken = cmd.commandId
                )
            }
            RemoteAudioAction.STOP -> {
                activeSpecFlow.value = activeSpecFlow.value.copy(
                    isPlaying = false,
                    playToken = cmd.commandId
                )
            }
        }
    }

    fun playLocally(
        rawUrl: String,
        title: String,
        startText: String,
        endText: String,
        loopSegment: Boolean
    ) {
        val parsed = validateInput(rawUrl, startText, endText) ?: return
        val (videoId, startSec, endSec) = parsed
        playerErrorFlow.value = null
        activeSpecFlow.value = ActiveAudioPlaybackSpec(
            videoId = videoId,
            title = title.trim().ifBlank { "YouTube Audio ($videoId)" },
            startSeconds = startSec,
            endSeconds = endSec,
            loopSegment = loopSegment,
            isPlaying = true,
            playToken = System.currentTimeMillis()
        )
        statusMessageFlow.value = if (endSec > startSec) {
            "Playing part ${YouTubeUrlParser.formatSeconds(startSec)} – ${YouTubeUrlParser.formatSeconds(endSec)}"
        } else if (startSec > 0) {
            "Playing from ${YouTubeUrlParser.formatSeconds(startSec)}"
        } else {
            "Playing YouTube audio…"
        }
    }

    fun playSavedPartLocally(part: SavedYouTubeAudioPart) {
        playerErrorFlow.value = null
        activeSpecFlow.value = ActiveAudioPlaybackSpec(
            videoId = part.videoId,
            title = part.title,
            startSeconds = part.startSeconds,
            endSeconds = part.endSeconds,
            loopSegment = part.loopSegment,
            isPlaying = true,
            playToken = System.currentTimeMillis()
        )
    }

    fun playOnOtherPhone(
        rawUrl: String,
        title: String,
        startText: String,
        endText: String,
        loopSegment: Boolean
    ) {
        if (!RemoteConnectionManager.state.value.isConnected) {
            errorMessageFlow.value = "Pair both phones in the Remote tab first to play on the other phone."
            return
        }
        val parsed = validateInput(rawUrl, startText, endText) ?: return
        val (videoId, startSec, endSec) = parsed
        val cleanTitle = title.trim().ifBlank { "YouTube Audio" }
        sendRemoteCommand(
            RemoteAudioCommand(
                action = RemoteAudioAction.PLAY,
                videoId = videoId,
                label = cleanTitle,
                startSeconds = startSec,
                endSeconds = endSec,
                loopSegment = loopSegment
            )
        )
    }

    fun playSavedPartOnOtherPhone(part: SavedYouTubeAudioPart) {
        if (!RemoteConnectionManager.state.value.isConnected) {
            errorMessageFlow.value = "Pair both phones in the Remote tab first to play on the other phone."
            return
        }
        sendRemoteCommand(
            RemoteAudioCommand(
                action = RemoteAudioAction.PLAY,
                videoId = part.videoId,
                label = part.title,
                startSeconds = part.startSeconds,
                endSeconds = part.endSeconds,
                loopSegment = part.loopSegment
            )
        )
    }

    fun stopOtherPhoneAudio() {
        if (!RemoteConnectionManager.state.value.isConnected) return
        sendRemoteCommand(RemoteAudioCommand(action = RemoteAudioAction.STOP))
    }

    private fun sendRemoteCommand(cmd: RemoteAudioCommand) {
        viewModelScope.launch {
            RemoteConnectionManager.sendRemoteAudioCommand(cmd)
                .onSuccess {
                    val peer = RemoteConnectionManager.state.value.peerDeviceName.ifBlank { "Other Phone" }
                    statusMessageFlow.value = when (cmd.action) {
                        RemoteAudioAction.PLAY -> "Sent \"${cmd.label}\" to $peer!"
                        RemoteAudioAction.PAUSE -> "Paused YouTube audio on $peer."
                        RemoteAudioAction.STOP -> "Stopped YouTube audio on $peer."
                    }
                }
                .onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Failed to reach paired phone."
                }
        }
    }

    fun toggleLocalPlayPause() {
        val current = activeSpecFlow.value
        if (current.videoId.isBlank()) return
        activeSpecFlow.value = current.copy(
            isPlaying = !current.isPlaying,
            playToken = System.currentTimeMillis()
        )
    }

    fun restartLocalSegment() {
        val current = activeSpecFlow.value
        if (current.videoId.isBlank()) return
        activeSpecFlow.value = current.copy(
            isPlaying = true,
            playToken = System.currentTimeMillis()
        )
    }

    fun savePart(
        rawUrl: String,
        title: String,
        startText: String,
        endText: String,
        loopSegment: Boolean,
        onSaved: () -> Unit = {}
    ) {
        val parsed = validateInput(rawUrl, startText, endText) ?: return
        val (videoId, startSec, endSec) = parsed
        viewModelScope.launch {
            repository.savePart(
                title = title,
                videoId = videoId,
                sourceUrl = rawUrl,
                startSeconds = startSec,
                endSeconds = endSec,
                loopSegment = loopSegment
            ).onSuccess { saved ->
                statusMessageFlow.value = "Saved \"${saved.title}\" to your Audio Player list!"
                onSaved()
            }.onFailure { err ->
                errorMessageFlow.value = err.localizedMessage ?: "Could not save audio part."
            }
        }
    }

    fun deleteSavedPart(part: SavedYouTubeAudioPart) {
        viewModelScope.launch {
            repository.deletePart(part.id)
                .onSuccess { statusMessageFlow.value = "Removed \"${part.title}\"." }
                .onFailure { err -> errorMessageFlow.value = err.localizedMessage ?: "Could not delete saved part." }
        }
    }

    fun onWebViewProgressUpdate(currentSec: Int, durationSec: Int, isPlayingNow: Boolean) {
        currentTimeFlow.value = currentSec.coerceAtLeast(0)
        if (durationSec > 0) {
            totalDurationFlow.value = durationSec
        }
        if (activeSpecFlow.value.isPlaying != isPlayingNow && activeSpecFlow.value.videoId.isNotBlank()) {
            activeSpecFlow.value = activeSpecFlow.value.copy(isPlaying = isPlayingNow)
        }
    }

    fun onWebViewPlayerError(code: Int) {
        playerErrorFlow.value = when (code) {
            101, 150 -> "This video's owner restricted embedded playback. Try another YouTube link or open it in YouTube."
            100 -> "This YouTube video was not found or is private."
            2 -> "Invalid YouTube video ID. Check the pasted link."
            else -> "YouTube playback error (code $code). Check internet connection or try another video."
        }
    }

    fun openActiveVideoInYouTubeApp() {
        val spec = activeSpecFlow.value
        if (spec.videoId.isBlank()) return
        val url = buildString {
            append("https://www.youtube.com/watch?v=").append(spec.videoId)
            if (spec.startSeconds > 0) append("&t=").append(spec.startSeconds).append("s")
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }.onFailure {
            errorMessageFlow.value = "No YouTube app or browser found."
        }
    }

    private fun validateInput(
        rawUrl: String,
        startText: String,
        endText: String
    ): Triple<String, Int, Int>? {
        val videoId = YouTubeUrlParser.extractVideoId(rawUrl)
        if (videoId == null) {
            errorMessageFlow.value = "Paste a valid YouTube link (youtube.com/watch?v=... or youtu.be/...)."
            return null
        }
        val startSec = YouTubeUrlParser.parseTimeToSeconds(startText)
        if (startSec == null) {
            errorMessageFlow.value = "Start Time must be MM:SS (e.g. 00:45) or seconds (e.g. 45)."
            return null
        }
        val endSec = if (endText.isBlank()) {
            0
        } else {
            val parsedEnd = YouTubeUrlParser.parseTimeToSeconds(endText)
            if (parsedEnd == null) {
                errorMessageFlow.value = "End Time must be MM:SS (e.g. 01:30) or left empty."
                return null
            }
            if (parsedEnd <= startSec) {
                errorMessageFlow.value = "End Time must be greater than Start Time."
                return null
            }
            parsedEnd
        }
        return Triple(videoId, startSec, endSec)
    }

    fun clearMessages() {
        statusMessageFlow.value = null
        errorMessageFlow.value = null
    }
}
