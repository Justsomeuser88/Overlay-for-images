package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppThemeMode
import com.example.data.LocalImageStorage
import com.example.data.OverlayPosition
import com.example.data.OverlayRuntimeState
import com.example.data.OverlaySettings
import com.example.data.PermissionStatus
import com.example.data.SettingsRepository
import com.example.data.SocialApp
import com.example.remote.RemoteRole
import com.example.remote.safeCurrentFirebaseUser
import com.example.service.OverlayForegroundService
import com.example.service.OverlayRuntimeHolder
import com.example.service.PermissionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class PermissionPromptType {
    OVERLAY_REQUIRED,
    USAGE_ACCESS_RECOMMENDED
}

data class MainUiState(
    val settings: OverlaySettings = OverlaySettings(),
    val runtime: OverlayRuntimeState = OverlayRuntimeState(),
    val permissions: PermissionStatus = PermissionStatus(),
    val isImportingImage: Boolean = false,
    val snackbarMessage: String? = null,
    val activePrompt: PermissionPromptType? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val imageStorage = LocalImageStorage(appContext)

    private val permissionsFlow = MutableStateFlow(PermissionHelper.getStatus(appContext))
    private val isImportingFlow = MutableStateFlow(false)
    private val snackbarFlow = MutableStateFlow<String?>(null)
    private val promptFlow = MutableStateFlow<PermissionPromptType?>(null)

    val uiState: StateFlow<MainUiState> = combine(
        settingsRepository.settingsFlow,
        OverlayRuntimeHolder.state,
        permissionsFlow,
        isImportingFlow,
        snackbarFlow,
        promptFlow
    ) { values ->
        val settings = values[0] as OverlaySettings
        val runtime = values[1] as OverlayRuntimeState
        val permissions = values[2] as PermissionStatus
        val importing = values[3] as Boolean
        val snackbar = values[4] as String?
        val prompt = values[5] as PermissionPromptType?
        MainUiState(
            settings = settings,
            runtime = runtime,
            permissions = permissions,
            isImportingImage = importing,
            snackbarMessage = snackbar,
            activePrompt = prompt
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(permissions = PermissionHelper.getStatus(appContext))
    )

    fun refreshPermissions() {
        val status = PermissionHelper.getStatus(appContext)
        permissionsFlow.value = status
    }

    fun onAppForegrounded() {
        refreshPermissions()
        viewModelScope.launch {
            val current = settingsRepository.getCurrentSettings()
            val canDraw = PermissionHelper.canDrawOverlays(appContext)
            if (current.masterEnabled &&
                current.hasUploadedImage &&
                canDraw &&
                !OverlayRuntimeHolder.state.value.isServiceRunning
            ) {
                OverlayForegroundService.startService(appContext)
            } else if (current.remoteRole == RemoteRole.RECEIVER &&
                current.remoteRoomCode.isNotBlank() &&
                safeCurrentFirebaseUser(appContext) != null &&
                canDraw
            ) {
                OverlayForegroundService.startRemoteReceiver(appContext)
            }
        }
    }

    fun onAppBackgrounded() {
        val current = uiState.value.settings
        if (current.masterEnabled && !current.backgroundRunningEnabled) {
            OverlayForegroundService.pauseWhenMinimized(appContext)
        }
    }

    fun onImageSelected(uri: Uri) {
        viewModelScope.launch {
            isImportingFlow.value = true
            val result = imageStorage.importImageFromUri(uri)
            result.onSuccess { (path, timestamp) ->
                settingsRepository.setImageFile(path, timestamp)
                snackbarFlow.value = "Image saved locally. Ready to display."
            }.onFailure { err ->
                snackbarFlow.value = err.message ?: "Could not load selected image."
            }
            isImportingFlow.value = false
        }
    }

    fun removeUploadedImage() {
        viewModelScope.launch {
            OverlayForegroundService.stopService(appContext)
            imageStorage.deleteStoredImage()
            settingsRepository.setImageFile(null, 0L)
            snackbarFlow.value = "Image removed and overlays stopped."
        }
    }

    fun toggleMaster(targetEnabled: Boolean) {
        viewModelScope.launch {
            refreshPermissions()
            val settings = settingsRepository.getCurrentSettings()
            val perms = permissionsFlow.value

            if (!targetEnabled) {
                settingsRepository.setMasterEnabled(false)
                OverlayForegroundService.stopService(appContext)
                snackbarFlow.value = "All overlays and scheduled pop-ups stopped."
                return@launch
            }

            // Must not start displaying anything until user uploads an image
            if (!settings.hasUploadedImage) {
                snackbarFlow.value = "Upload an image first before turning Overlay ON."
                return@launch
            }

            if (!perms.canDrawOverlays) {
                promptFlow.value = PermissionPromptType.OVERLAY_REQUIRED
                return@launch
            }

            val started = OverlayForegroundService.startService(appContext)
            if (!started) {
                settingsRepository.setMasterEnabled(false)
                snackbarFlow.value = "Could not start background overlay service. Please allow notifications & overlay permission and try again."
                return@launch
            }
            settingsRepository.setMasterEnabled(true)

            if (settings.anySocialAppEnabled && !perms.hasUsageAccess) {
                snackbarFlow.value = "Scheduled pop-ups started. Grant Usage Access to enable Instagram, YouTube & Facebook overlays."
            } else {
                snackbarFlow.value = "Overlay is active."
            }
        }
    }

    fun triggerLivePreview() {
        viewModelScope.launch {
            refreshPermissions()
            val settings = settingsRepository.getCurrentSettings()
            val perms = permissionsFlow.value
            when {
                !settings.hasUploadedImage -> {
                    snackbarFlow.value = "Upload an image first to preview the overlay."
                }
                !perms.canDrawOverlays -> {
                    promptFlow.value = PermissionPromptType.OVERLAY_REQUIRED
                }
                else -> {
                    val started = OverlayForegroundService.triggerPreview(appContext)
                    snackbarFlow.value = if (started) {
                        "Displaying 5-second live overlay preview."
                    } else {
                        "Could not launch preview overlay right now. Please try again."
                    }
                }
            }
        }
    }

    fun setBackgroundRunningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBackgroundRunningEnabled(enabled)
            if (!enabled) {
                settingsRepository.setResumeOnBoot(false)
            }
        }
    }

    fun setResumeOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                settingsRepository.setBackgroundRunningEnabled(true)
            }
            settingsRepository.setResumeOnBoot(enabled)
        }
    }

    fun setScheduledPopupEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setScheduledPopupEnabled(enabled) }
    }

    fun setIntervalMinutes(minutes: Int) {
        viewModelScope.launch { settingsRepository.setIntervalMinutes(minutes) }
    }

    fun setDurationSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepository.setDurationSeconds(seconds) }
    }

    fun setImageSizeFraction(fraction: Float) {
        viewModelScope.launch { settingsRepository.setImageSizeFraction(fraction) }
    }

    fun setImageOpacity(opacity: Float) {
        viewModelScope.launch { settingsRepository.setImageOpacity(opacity) }
    }

    fun setImagePosition(position: OverlayPosition) {
        viewModelScope.launch { settingsRepository.setImagePosition(position) }
    }

    fun setVerticalOffsetFraction(offset: Float) {
        viewModelScope.launch { settingsRepository.setVerticalOffsetFraction(offset) }
    }

    fun setCornerRadiusDp(radiusDp: Int) {
        viewModelScope.launch { settingsRepository.setCornerRadiusDp(radiusDp) }
    }

    fun setShowCountdownBadge(show: Boolean) {
        viewModelScope.launch { settingsRepository.setShowCountdownBadge(show) }
    }

    fun setSocialAppEnabled(app: SocialApp, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSocialAppEnabled(app, enabled)
            refreshPermissions()
            if (enabled && !permissionsFlow.value.hasUsageAccess) {
                promptFlow.value = PermissionPromptType.USAGE_ACCESS_RECOMMENDED
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun cycleThemeMode() {
        val current = uiState.value.settings.themeMode
        val next = when (current) {
            AppThemeMode.SYSTEM -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun resetSettings(clearImage: Boolean) {
        viewModelScope.launch {
            OverlayForegroundService.stopService(appContext)
            if (clearImage) {
                imageStorage.deleteStoredImage()
            }
            settingsRepository.resetSettings(clearImage = clearImage)
            snackbarFlow.value = if (clearImage) {
                "All settings and uploaded image reset to defaults."
            } else {
                "Settings reset to defaults (10 min interval, 10 sec duration)."
            }
        }
    }

    fun showMessage(message: String) {
        snackbarFlow.value = message
    }

    fun clearSnackbar() {
        snackbarFlow.value = null
    }

    fun dismissPrompt() {
        promptFlow.value = null
    }

    fun openOverlayPermissionSettings() {
        promptFlow.value = null
        PermissionHelper.openOverlayPermissionSettings(appContext)
    }

    fun openUsageAccessSettings() {
        promptFlow.value = null
        PermissionHelper.openUsageAccessSettings(appContext)
    }

    fun openNotificationSettings() {
        PermissionHelper.openNotificationSettings(appContext)
    }

    fun openBatteryOptimizationSettings() {
        PermissionHelper.openBatteryOptimizationSettings(appContext)
    }
}
