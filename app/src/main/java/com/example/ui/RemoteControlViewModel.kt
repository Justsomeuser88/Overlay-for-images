package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LocalImageStorage
import com.example.data.SettingsRepository
import com.example.remote.RemoteControlRepository
import com.example.remote.RemoteRole
import com.example.remote.RemoteRoom
import com.example.remote.RemoteRoomState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RemoteControlUiState(
    val role: RemoteRole = RemoteRole.NONE,
    val roomCode: String = "",
    val roomState: RemoteRoomState = RemoteRoomState.Idle,
    val localAdminPreviewPath: String? = null,
    val localAdminPreviewUpdatedAt: Long = 0L,
    val isBusy: Boolean = false,
    val isUploadingImage: Boolean = false,
    val isTogglingOverlay: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val activeRoom: RemoteRoom?
        get() = (roomState as? RemoteRoomState.Active)?.room
}

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteControlViewModel(
    private val repository: RemoteControlRepository,
    private val settingsRepository: SettingsRepository,
    private val imageStorage: LocalImageStorage,
    private val currentUserId: String,
    private val onStartReceiverService: () -> Unit,
    private val onStopReceiverService: () -> Unit
) : ViewModel() {

    private val isBusyFlow = MutableStateFlow(false)
    private val isUploadingFlow = MutableStateFlow(false)
    private val isTogglingFlow = MutableStateFlow(false)
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    @Volatile
    private var localDisconnectInProgress = false

    private val sessionFlow = settingsRepository.settingsFlow
        .map { it.remoteRole to it.remoteRoomCode }
        .distinctUntilChanged()

    private val roomStateFlow: StateFlow<RemoteRoomState> = sessionFlow
        .flatMapLatest { (role, code) ->
            if (role == RemoteRole.NONE || code.isBlank() || currentUserId.isBlank()) {
                flowOf<RemoteRoomState>(RemoteRoomState.Idle)
            } else {
                repository.observeRoom(code)
                    .map { room ->
                        if (room == null || room.isDisconnected) {
                            handleRemoteSessionEndedByPeer()
                            RemoteRoomState.Idle
                        } else {
                            RemoteRoomState.Active(room)
                        }
                    }
                    .onStart { emit(RemoteRoomState.Loading) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(
                            RemoteRoomState.Error(
                                firestoreError?.localizedMessage
                                    ?: error.localizedMessage
                                    ?: "Could not sync with connected device."
                            )
                        )
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RemoteRoomState.Idle
        )

    val uiState: StateFlow<RemoteControlUiState> = combine(
        settingsRepository.settingsFlow,
        roomStateFlow,
        isBusyFlow,
        isUploadingFlow,
        isTogglingFlow,
        statusMessageFlow,
        errorMessageFlow
    ) { values ->
        val settings = values[0] as com.example.data.OverlaySettings
        val roomState = values[1] as RemoteRoomState
        val busy = values[2] as Boolean
        val uploading = values[3] as Boolean
        val toggling = values[4] as Boolean
        val status = values[5] as String?
        val error = values[6] as String?
        RemoteControlUiState(
            role = settings.remoteRole,
            roomCode = settings.remoteRoomCode,
            roomState = roomState,
            localAdminPreviewPath = settings.remoteAdminImagePath,
            localAdminPreviewUpdatedAt = settings.remoteAdminImageUpdatedAt,
            isBusy = busy,
            isUploadingImage = uploading,
            isTogglingOverlay = toggling,
            statusMessage = status,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RemoteControlUiState()
    )

    fun startAsAdmin() {
        if (isBusyFlow.value) return
        viewModelScope.launch {
            isBusyFlow.value = true
            errorMessageFlow.value = null
            statusMessageFlow.value = null
            try {
                val result = repository.createAdminRoom()
                result.onSuccess { code ->
                    onStopReceiverService()
                    settingsRepository.setRemoteSession(RemoteRole.ADMIN, code)
                    statusMessageFlow.value = "Admin room created. Enter code $code on the Receiver phone."
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage
                        ?: "Could not create Admin session. Check your internet connection."
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun connectAsReceiver(rawCode: String, canDrawOverlays: Boolean) {
        if (isBusyFlow.value) return
        val normalized = RemoteControlRepository.normalizeRoomCode(rawCode)
        if (normalized.length < 6) {
            errorMessageFlow.value = "Enter the 6-character code shown on the Admin device."
            return
        }
        viewModelScope.launch {
            isBusyFlow.value = true
            errorMessageFlow.value = null
            statusMessageFlow.value = null
            try {
                val result = repository.joinRoomAsReceiver(normalized)
                result.onSuccess { joinedCode ->
                    settingsRepository.setRemoteSession(RemoteRole.RECEIVER, joinedCode)
                    if (canDrawOverlays) {
                        onStartReceiverService()
                        statusMessageFlow.value = "Connected as Receiver! Ready to receive instant overlays."
                    } else {
                        statusMessageFlow.value = "Connected as Receiver! Grant 'Display Over Other Apps' to show overlays."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage
                        ?: "Could not connect with code $normalized."
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun ensureReceiverServiceActive(canDrawOverlays: Boolean) {
        val current = uiState.value
        if (current.role == RemoteRole.RECEIVER && current.roomCode.isNotBlank() && canDrawOverlays) {
            onStartReceiverService()
        }
    }

    fun uploadAdminImage(uri: Uri) {
        val current = uiState.value
        if (current.role != RemoteRole.ADMIN || current.roomCode.isBlank()) {
            errorMessageFlow.value = "Start an Admin session before uploading a remote image."
            return
        }
        if (isUploadingFlow.value) return

        viewModelScope.launch {
            isUploadingFlow.value = true
            errorMessageFlow.value = null
            try {
                val encodedResult = imageStorage.encodeUriToRemoteBase64(uri)
                encodedResult.onSuccess { (previewPath, timestamp, base64) ->
                    val currentRoom = uiState.value.activeRoom
                    val nextVersion = ((currentRoom?.imageVersion ?: 0L) + 1L).coerceAtLeast(1L)
                    val keepActive = currentRoom?.overlayActive == true && currentRoom.isConnected

                    val uploadResult = repository.uploadAdminImage(
                        roomCode = current.roomCode,
                        imageBase64 = base64,
                        nextVersion = nextVersion,
                        keepOverlayActive = keepActive
                    )
                    uploadResult.onSuccess {
                        settingsRepository.setRemoteAdminImage(previewPath, timestamp)
                        statusMessageFlow.value = if (keepActive) {
                            "Image updated live on the Receiver screen."
                        } else {
                            "Image uploaded! Tap Display Image Now to show it on the Receiver."
                        }
                    }.onFailure { err ->
                        errorMessageFlow.value = err.localizedMessage
                            ?: "Could not sync image to Receiver."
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
        val room = current.activeRoom
        if (current.role != RemoteRole.ADMIN || current.roomCode.isBlank()) return
        if (room == null || !room.isConnected) {
            errorMessageFlow.value = "Connect the Receiver phone with code ${current.roomCode} first."
            return
        }
        if (show && !room.hasRemoteImage) {
            errorMessageFlow.value = "Upload an image first before displaying it on the Receiver."
            return
        }
        if (isTogglingFlow.value) return

        viewModelScope.launch {
            isTogglingFlow.value = true
            errorMessageFlow.value = null
            try {
                val result = repository.setOverlayActive(current.roomCode, show)
                result.onSuccess {
                    statusMessageFlow.value = if (show) {
                        "Image is now displayed on ${room.receiverDeviceName.ifBlank { "Receiver" }}."
                    } else {
                        "Overlay removed from ${room.receiverDeviceName.ifBlank { "Receiver" }}."
                    }
                }.onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage
                        ?: "Failed to send overlay command."
                }
            } finally {
                isTogglingFlow.value = false
            }
        }
    }

    fun logoutAndDisconnect() {
        viewModelScope.launch {
            disconnectSessionNow(showUserMessage = true)
        }
    }

    suspend fun disconnectSessionNow(showUserMessage: Boolean = false) {
        withContext(NonCancellable) {
            localDisconnectInProgress = true
            isBusyFlow.value = true
            errorMessageFlow.value = null
            try {
                val settings = settingsRepository.getCurrentSettings()
                val code = settings.remoteRoomCode
                onStopReceiverService()
                if (code.isNotBlank()) {
                    repository.disconnectRoom(code)
                }
                settingsRepository.clearRemoteSession()
                imageStorage.clearRemoteCachedImages()
                if (showUserMessage) {
                    statusMessageFlow.value = "Logged out and disconnected. Connect again to pair devices."
                }
            } finally {
                isBusyFlow.value = false
                localDisconnectInProgress = false
            }
        }
    }

    private fun handleRemoteSessionEndedByPeer() {
        if (localDisconnectInProgress) return
        viewModelScope.launch {
            withContext(NonCancellable) {
                onStopReceiverService()
                settingsRepository.clearRemoteSession()
                imageStorage.clearRemoteCachedImages()
                statusMessageFlow.value = "Session ended by the other device. Connect again to pair."
            }
        }
    }

    fun clearMessages() {
        statusMessageFlow.value = null
        errorMessageFlow.value = null
    }
}
