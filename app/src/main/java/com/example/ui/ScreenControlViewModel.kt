package com.example.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteLiveState
import com.example.remote.RemoteRole
import com.example.remote.RemoteScreenLiveState
import com.example.remote.RemoteTouchAction
import com.example.remote.RemoteTouchCommand
import com.example.remote.ScreenQualityPreset
import com.example.service.RemoteControlAccessibilityService
import com.example.service.ScreenCaptureService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ScreenControlUiState(
    val role: RemoteRole = RemoteRole.NONE,
    val liveConnection: RemoteLiveState = RemoteLiveState(),
    val screenState: RemoteScreenLiveState = RemoteScreenLiveState(),
    val isLocalSharing: Boolean = false,
    val isLocalAccessibilityEnabled: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class ScreenControlViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)

    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private data class LocalServiceBundle(
        val isSharing: Boolean,
        val isA11yEnabled: Boolean,
        val captureError: String?,
        val statusMsg: String?,
        val errorMsg: String?
    )

    private val localBundleFlow = combine(
        ScreenCaptureService.isSharing,
        RemoteControlAccessibilityService.isEnabled,
        ScreenCaptureService.lastError,
        statusMessageFlow,
        errorMessageFlow
    ) { sharing, a11y, captureErr, statusMsg, errMsg ->
        LocalServiceBundle(sharing, a11y, captureErr, statusMsg, errMsg)
    }

    val uiState: StateFlow<ScreenControlUiState> = combine(
        settingsRepository.settingsFlow,
        RemoteConnectionManager.state,
        RemoteConnectionManager.screenState,
        localBundleFlow
    ) { settings: OverlaySettings, live: RemoteLiveState, screen: RemoteScreenLiveState, local: LocalServiceBundle ->
        ScreenControlUiState(
            role = settings.remoteRole,
            liveConnection = live,
            screenState = screen,
            isLocalSharing = local.isSharing,
            isLocalAccessibilityEnabled = local.isA11yEnabled,
            statusMessage = local.statusMsg,
            errorMessage = local.errorMsg ?: local.captureError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ScreenControlUiState(
            isLocalSharing = ScreenCaptureService.isSharing.value,
            isLocalAccessibilityEnabled = RemoteControlAccessibilityService.isServiceActive()
        )
    )

    fun refreshLocalStatus() {
        val metrics = appContext.resources.displayMetrics
        if (uiState.value.role == RemoteRole.RECEIVER && RemoteConnectionManager.state.value.isConnected) {
            val (volPct, muted) = ScreenCaptureService.readCurrentVolumeState(appContext)
            RemoteConnectionManager.notifyReceiverScreenStatus(
                sharing = ScreenCaptureService.isSharing.value,
                touchReady = RemoteControlAccessibilityService.isServiceActive(),
                width = metrics.widthPixels.coerceAtLeast(320),
                height = metrics.heightPixels.coerceAtLeast(320),
                locked = ScreenCaptureService.isDeviceLocked(appContext),
                volumePercent = volPct,
                isMuted = muted
            )
        }
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            errorMessageFlow.value = "Screen share permission was canceled."
            return
        }
        val started = ScreenCaptureService.startCapture(appContext, resultCode, data)
        if (started) {
            statusMessageFlow.value = "HD screen sharing started! Stays active across rotation & lock screen."
        } else {
            errorMessageFlow.value = "Could not start screen sharing. Please try again."
        }
    }

    fun stopLocalScreenShare() {
        ScreenCaptureService.stopCapture(appContext)
        statusMessageFlow.value = "Screen sharing stopped."
    }

    fun openAccessibilitySettings() {
        val opened = RemoteControlAccessibilityService.openAccessibilitySettings(appContext)
        if (opened) {
            statusMessageFlow.value = "Find 'Calculator' under Installed Apps / Services and turn it ON."
        } else {
            errorMessageFlow.value = "Could not open Accessibility Settings automatically."
        }
    }

    fun setQualityPreset(preset: ScreenQualityPreset) {
        viewModelScope.launch {
            RemoteConnectionManager.sendScreenQuality(preset)
            statusMessageFlow.value = "Stream quality set to ${preset.label}."
        }
    }

    fun volumeUp() {
        sendVolumeAction(RemoteTouchAction.VOLUME_UP)
    }

    fun volumeDown() {
        sendVolumeAction(RemoteTouchAction.VOLUME_DOWN)
    }

    fun toggleMute() {
        sendVolumeAction(RemoteTouchAction.VOLUME_MUTE)
    }

    fun setVolumePercent(percent: Int) {
        sendVolumeAction(RemoteTouchAction.VOLUME_SET, percent.coerceIn(0, 100))
    }

    private fun sendVolumeAction(action: RemoteTouchAction, percent: Int = -1) {
        if (!RemoteConnectionManager.state.value.isConnected) {
            errorMessageFlow.value = "Receiver phone is not connected."
            return
        }
        viewModelScope.launch {
            RemoteConnectionManager.sendVolumeCommand(action, percent).onFailure { err ->
                errorMessageFlow.value = err.localizedMessage ?: "Could not adjust Receiver volume."
            }
        }
    }

    fun sendTap(normX: Float, normY: Float) {
        sendGestureCommand(
            RemoteTouchCommand(
                action = RemoteTouchAction.TAP,
                x1 = normX.coerceIn(0f, 1f),
                y1 = normY.coerceIn(0f, 1f),
                durationMs = 95L
            )
        )
    }

    fun sendLongPress(normX: Float, normY: Float, holdDurationMs: Long = 650L) {
        sendGestureCommand(
            RemoteTouchCommand(
                action = RemoteTouchAction.LONG_PRESS,
                x1 = normX.coerceIn(0f, 1f),
                y1 = normY.coerceIn(0f, 1f),
                durationMs = holdDurationMs.coerceIn(320L, 2_400L)
            )
        )
    }

    fun sendSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        sendGestureCommand(
            RemoteTouchCommand(
                action = RemoteTouchAction.SWIPE,
                x1 = x1.coerceIn(0f, 1f),
                y1 = y1.coerceIn(0f, 1f),
                x2 = x2.coerceIn(0f, 1f),
                y2 = y2.coerceIn(0f, 1f),
                durationMs = durationMs.coerceIn(100L, 1_100L)
            )
        )
    }

    fun sendNavigationAction(action: RemoteTouchAction) {
        sendGestureCommand(RemoteTouchCommand(action = action))
    }

    private fun sendGestureCommand(command: RemoteTouchCommand) {
        val state = uiState.value
        if (!state.liveConnection.isConnected) {
            errorMessageFlow.value = "Receiver phone is not connected."
            return
        }
        if (!state.screenState.isReceiverTouchReady) {
            errorMessageFlow.value = "Turn ON 'Touch Control' (Accessibility) on Receiver phone to tap & control."
            return
        }
        viewModelScope.launch {
            RemoteConnectionManager.sendTouchCommand(command).onFailure { err ->
                errorMessageFlow.value = err.localizedMessage ?: "Failed to send remote control command."
            }
        }
    }

    fun requestReceiverScreen(start: Boolean) {
        if (!RemoteConnectionManager.state.value.isConnected) {
            errorMessageFlow.value = "Connect the Receiver phone in the Remote tab first."
            return
        }
        viewModelScope.launch {
            RemoteConnectionManager.sendScreenRequest(start)
                .onSuccess {
                    statusMessageFlow.value = if (start) {
                        "Sent screen share request to Receiver. Tap 'Start Screen Share' on Receiver."
                    } else {
                        "Stopped Receiver screen stream."
                    }
                }
                .onFailure { err ->
                    errorMessageFlow.value = err.localizedMessage ?: "Failed to reach Receiver."
                }
        }
    }

    fun clearMessages() {
        statusMessageFlow.value = null
        errorMessageFlow.value = null
    }
}
