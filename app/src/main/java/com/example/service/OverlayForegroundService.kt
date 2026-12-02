package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import android.media.AudioManager
import com.example.MainActivity
import com.example.R
import com.example.data.LocalImageStorage
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.data.SocialApp
import com.example.remote.GhostVoicePlayer
import com.example.remote.RemoteAudioCommand
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteReceiverCallbacks
import com.example.remote.RemoteRole
import com.example.remote.RemoteTouchAction
import com.example.remote.RemoteTouchCommand
import com.example.remote.ScreenQualityPreset
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class OverlayForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.example.service.ACTION_START"
        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val ACTION_PREVIEW = "com.example.service.ACTION_PREVIEW"
        const val ACTION_PAUSE_MINIMIZED = "com.example.service.ACTION_PAUSE_MINIMIZED"
        const val ACTION_SYNC_REMOTE = "com.example.service.ACTION_SYNC_REMOTE"
        const val ACTION_STOP_REMOTE = "com.example.service.ACTION_STOP_REMOTE"

        private const val TAG = "OverlayService"
        private const val CHANNEL_ID = "veilcast_overlay_service_channel"
        private const val NOTIFICATION_ID = 4102
        private const val PREVIEW_DURATION_SEC = 5

        fun startService(context: Context): Boolean {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_START
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { error ->
                Log.w(TAG, "Unable to start foreground service: ${error.message}")
                false
            }
        }

        fun stopService(context: Context) {
            if (!OverlayRuntimeHolder.state.value.isServiceRunning) return
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }.onFailure {
                runCatching { context.stopService(Intent(context, OverlayForegroundService::class.java)) }
            }
        }

        fun triggerPreview(context: Context): Boolean {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_PREVIEW
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { error ->
                Log.w(TAG, "Unable to start preview overlay service: ${error.message}")
                false
            }
        }

        fun pauseWhenMinimized(context: Context) {
            if (!OverlayRuntimeHolder.state.value.isServiceRunning) return
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_PAUSE_MINIMIZED
            }
            runCatching { context.startService(intent) }.onFailure {
                runCatching { context.stopService(Intent(context, OverlayForegroundService::class.java)) }
            }
        }

        fun startRemoteSession(context: Context): Boolean {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_SYNC_REMOTE
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { error ->
                Log.w(TAG, "Unable to start remote control service: ${error.message}")
                false
            }
        }

        fun stopRemoteSession(context: Context) {
            if (!OverlayRuntimeHolder.state.value.isServiceRunning) return
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_STOP_REMOTE
            }
            runCatching { context.startService(intent) }.onFailure {
                runCatching { context.stopService(Intent(context, OverlayForegroundService::class.java)) }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var imageStorage: LocalImageStorage
    private lateinit var overlayWindowManager: OverlayWindowManager
    private lateinit var foregroundAppMonitor: ForegroundAppMonitor

    private var currentSettings: OverlaySettings = OverlaySettings()
    private var isForegroundPromoted: Boolean = false
    private var settingsObserverJob: Job? = null
    private var engineLoopJob: Job? = null
    private var previewJob: Job? = null

    private var nextPopupAtElapsedMs: Long = 0L
    private var popupEndAtElapsedMs: Long = 0L
    private var scheduledPopupShowing: Boolean = false
    private var activeSocialApp: SocialApp? = null
    private var isPreviewRunning: Boolean = false

    // Remote Receiver live state
    private var remoteRoomActive: Boolean = false
    private var remoteOverlayCommanded: Boolean = false
    private var remotePeerName: String? = null
    private var remoteDecodedImagePath: String? = null
    private var remoteDecodedImageVersion: Long = 0L

    private var lastNotificationUpdateMs: Long = 0L
    private var lastNotificationText: String = ""

    private val receiverCallbacks = object : RemoteReceiverCallbacks {
        override suspend fun onRemoteImageReceived(
            base64: String,
            version: Long,
            showImmediately: Boolean
        ) {
            val savedPath = imageStorage.saveRemoteBase64ToLocalFile(base64, version)
            serviceScope.launch {
                if (savedPath != null) {
                    remoteDecodedImagePath = savedPath
                    remoteDecodedImageVersion = version
                }
                remoteOverlayCommanded = showImmediately && remoteDecodedImagePath != null
                refreshOverlayRendering(forceNotificationUpdate = true)
            }
        }

        override suspend fun onRemoteOverlayCommand(active: Boolean) {
            serviceScope.launch {
                remoteOverlayCommanded = active && remoteDecodedImagePath != null
                refreshOverlayRendering(forceNotificationUpdate = true)
            }
        }

        override suspend fun onRemoteVoiceReceived(
            base64: String,
            version: Long,
            durationMs: Long
        ) {
            val savedFile = GhostVoicePlayer.saveReceivedBase64ToWavFile(
                context = applicationContext,
                base64 = base64,
                version = version
            )
            if (savedFile != null) {
                GhostVoicePlayer.playWavFile(savedFile.absolutePath)
            }
        }

        override suspend fun onRemoteVoiceStop() {
            GhostVoicePlayer.stop()
        }

        override suspend fun onRemoteTouchCommand(command: RemoteTouchCommand) {
            RemoteControlAccessibilityService.executeRemoteCommand(command)
        }

        override suspend fun onRemoteVolumeCommand(action: RemoteTouchAction, volumePercent: Int) {
            runCatching {
                val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@runCatching
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                when (action) {
                    RemoteTouchAction.VOLUME_UP -> {
                        am.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_RAISE,
                            AudioManager.FLAG_SHOW_UI
                        )
                    }
                    RemoteTouchAction.VOLUME_DOWN -> {
                        am.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            AudioManager.ADJUST_LOWER,
                            AudioManager.FLAG_SHOW_UI
                        )
                    }
                    RemoteTouchAction.VOLUME_MUTE -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            am.adjustStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                AudioManager.ADJUST_TOGGLE_MUTE,
                                AudioManager.FLAG_SHOW_UI
                            )
                        } else {
                            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                            am.setStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                if (current > 0) 0 else (maxVol / 2).coerceAtLeast(1),
                                AudioManager.FLAG_SHOW_UI
                            )
                        }
                    }
                    RemoteTouchAction.VOLUME_SET -> {
                        if (volumePercent in 0..100) {
                            val target = ((volumePercent / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                        }
                    }
                    else -> Unit
                }
                val (volPct, muted) = ScreenCaptureService.readCurrentVolumeState(applicationContext)
                val metrics = resources.displayMetrics
                RemoteConnectionManager.notifyReceiverScreenStatus(
                    sharing = ScreenCaptureService.isSharing.value,
                    touchReady = RemoteControlAccessibilityService.isServiceActive(),
                    width = metrics.widthPixels.coerceAtLeast(320),
                    height = metrics.heightPixels.coerceAtLeast(320),
                    locked = ScreenCaptureService.isDeviceLocked(applicationContext),
                    volumePercent = volPct,
                    isMuted = muted
                )
            }
        }

        override suspend fun onRemoteQualityChanged(preset: ScreenQualityPreset) {
            ScreenCaptureService.setQualityPreset(preset)
        }

        override suspend fun onRemoteScreenRequest(start: Boolean) {
            if (!start) {
                ScreenCaptureService.stopCapture(applicationContext)
            }
        }

        override suspend fun onRemoteAudioCommand(command: RemoteAudioCommand) {
            // Delivered cleanly via RemoteConnectionManager.remoteAudioCommand StateFlow to AudioPlayerScreen
        }

        override suspend fun onRemotePeerLoggedOut() {
            serviceScope.launch {
                GhostVoicePlayer.clearCachedReceiverClips(applicationContext)
                ScreenCaptureService.stopCapture(applicationContext)
                remoteRoomActive = false
                remoteOverlayCommanded = false
                remotePeerName = null
                remoteDecodedImagePath = null
                remoteDecodedImageVersion = 0L
                overlayWindowManager.hide()
                settingsRepository.clearRemoteSession()
                imageStorage.clearRemoteCachedImages()
                if (!shouldRunLocalEngine(currentSettings) && !isPreviewRunning) {
                    shutdownCompletely()
                } else {
                    refreshOverlayRendering(forceNotificationUpdate = true)
                }
            }
        }

        override suspend fun onRemoteConnectionChanged(connected: Boolean, peerName: String?) {
            serviceScope.launch {
                remoteRoomActive = connected
                if (!peerName.isNullOrBlank()) {
                    remotePeerName = peerName
                }
                if (connected) {
                    val metrics = resources.displayMetrics
                    val (volPct, muted) = ScreenCaptureService.readCurrentVolumeState(applicationContext)
                    RemoteConnectionManager.notifyReceiverScreenStatus(
                        sharing = ScreenCaptureService.isSharing.value,
                        touchReady = RemoteControlAccessibilityService.isServiceActive(),
                        width = metrics.widthPixels.coerceAtLeast(320),
                        height = metrics.heightPixels.coerceAtLeast(320),
                        locked = ScreenCaptureService.isDeviceLocked(applicationContext),
                        volumePercent = volPct,
                        isMuted = muted
                    )
                } else {
                    remoteOverlayCommanded = false
                }
                refreshOverlayRendering(forceNotificationUpdate = true)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        imageStorage = LocalImageStorage(applicationContext)
        // Pass Service context (not raw applicationContext) so WindowContext works cleanly on Android 7-17
        overlayWindowManager = OverlayWindowManager(this, imageStorage)
        foregroundAppMonitor = ForegroundAppMonitor(applicationContext)
        RemoteConnectionManager.setReceiverCallbacks(receiverCallbacks)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    settingsRepository.setMasterEnabled(false)
                    val latest = settingsRepository.getCurrentSettings()
                    currentSettings = latest
                    if (!shouldRunRemoteSession(latest)) {
                        shutdownCompletely()
                    } else {
                        scheduledPopupShowing = false
                        activeSocialApp = null
                        nextPopupAtElapsedMs = 0L
                        refreshOverlayRendering(forceNotificationUpdate = true)
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_STOP_REMOTE -> {
                stopRemoteObservation()
                serviceScope.launch {
                    val latest = settingsRepository.getCurrentSettings()
                    currentSettings = latest
                    if (!shouldRunLocalEngine(latest) && !isPreviewRunning) {
                        shutdownCompletely()
                    } else {
                        refreshOverlayRendering(forceNotificationUpdate = true)
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_PAUSE_MINIMIZED -> {
                serviceScope.launch {
                    val latest = settingsRepository.getCurrentSettings()
                    currentSettings = latest
                    if (!shouldRunRemoteSession(latest)) {
                        shutdownCompletely()
                    } else {
                        scheduledPopupShowing = false
                        activeSocialApp = null
                        refreshOverlayRendering(forceNotificationUpdate = true)
                    }
                }
                return START_NOT_STICKY
            }

            ACTION_PREVIEW -> {
                if (!promoteToForeground("Showing 5-second overlay preview")) {
                    shutdownCompletely()
                    return START_NOT_STICKY
                }
                startPreviewOverlay()
                return START_NOT_STICKY
            }

            ACTION_SYNC_REMOTE -> {
                if (!promoteToForeground("Remote overlay receiver active")) {
                    shutdownCompletely()
                    return START_NOT_STICKY
                }
                ensureEngineStarted()
                return START_STICKY
            }

            else -> {
                if (!promoteToForeground("Overlay controller active")) {
                    shutdownCompletely()
                    return START_NOT_STICKY
                }
                ensureEngineStarted()
                return START_STICKY
            }
        }
    }

    private fun shouldRunLocalEngine(settings: OverlaySettings): Boolean =
        settings.masterEnabled && settings.hasUploadedImage

    private fun shouldRunRemoteSession(settings: OverlaySettings): Boolean =
        settings.isRemotePaired

    private fun ensureEngineStarted() {
        if (settingsObserverJob?.isActive != true) {
            settingsObserverJob = serviceScope.launch {
                settingsRepository.settingsFlow.collectLatest { updated ->
                    val previousInterval = currentSettings.intervalMinutes
                    val previousScheduledEnabled = currentSettings.scheduledPopupEnabled
                    currentSettings = updated

                    val runLocal = shouldRunLocalEngine(updated)
                    val runRemote = shouldRunRemoteSession(updated)

                    if (runRemote) {
                        ensureRemoteConnection(updated)
                    } else {
                        stopRemoteObservation()
                    }

                    if (!runLocal && !runRemote) {
                        if (!isPreviewRunning) {
                            shutdownCompletely()
                        }
                        return@collectLatest
                    }

                    val now = SystemClock.elapsedRealtime()
                    if (!runLocal || !updated.scheduledPopupEnabled) {
                        scheduledPopupShowing = false
                        nextPopupAtElapsedMs = 0L
                    } else if (!previousScheduledEnabled || nextPopupAtElapsedMs == 0L) {
                        nextPopupAtElapsedMs = now + updated.intervalMinutes * 60_000L
                    } else if (previousInterval != updated.intervalMinutes && !scheduledPopupShowing) {
                        val maxDeadline = now + updated.intervalMinutes * 60_000L
                        if (nextPopupAtElapsedMs > maxDeadline) {
                            nextPopupAtElapsedMs = maxDeadline
                        }
                    }

                    refreshOverlayRendering(forceNotificationUpdate = true)
                }
            }
        }

        if (engineLoopJob?.isActive != true) {
            engineLoopJob = serviceScope.launch {
                val initialSettings = settingsRepository.getCurrentSettings()
                currentSettings = initialSettings
                val runLocal = shouldRunLocalEngine(initialSettings)
                val runRemote = shouldRunRemoteSession(initialSettings)

                if (runRemote) {
                    ensureRemoteConnection(initialSettings)
                }

                if (!runLocal && !runRemote) {
                    if (!isPreviewRunning) {
                        shutdownCompletely()
                    }
                    return@launch
                }

                if (runLocal && initialSettings.scheduledPopupEnabled && nextPopupAtElapsedMs == 0L) {
                    nextPopupAtElapsedMs =
                        SystemClock.elapsedRealtime() + initialSettings.intervalMinutes * 60_000L
                }

                OverlayRuntimeHolder.update { it.copy(isServiceRunning = true) }

                while (isActive) {
                    tickEngine()
                    delay(800L)
                }
            }
        }
    }

    private fun ensureRemoteConnection(settings: OverlaySettings) {
        when (settings.remoteRole) {
            RemoteRole.ADMIN -> {
                if (!settings.remoteAdminImagePath.isNullOrBlank()) {
                    RemoteConnectionManager.preloadAdminImageFromFile(
                        filePath = settings.remoteAdminImagePath,
                        version = settings.remoteAdminImageUpdatedAt
                    )
                }
                RemoteConnectionManager.startAdminHost(
                    context = applicationContext,
                    transport = settings.remoteTransport,
                    pinCode = settings.remoteRoomCode
                )
            }
            RemoteRole.RECEIVER -> {
                RemoteConnectionManager.startReceiverClient(
                    context = applicationContext,
                    transport = settings.remoteTransport,
                    pinCode = settings.remoteRoomCode,
                    targetHost = settings.remoteTargetHost,
                    targetPort = settings.remoteTargetPort,
                    targetBluetoothAddress = settings.remoteTargetBtAddress,
                    targetBluetoothName = settings.remoteTargetBtName
                )
            }
            RemoteRole.NONE -> stopRemoteObservation()
        }
    }

    private fun stopRemoteObservation() {
        remoteRoomActive = false
        remoteOverlayCommanded = false
        remotePeerName = null
        remoteDecodedImagePath = null
        remoteDecodedImageVersion = 0L
        OverlayRuntimeHolder.update {
            it.copy(
                isRemoteReceiverConnected = false,
                isRemoteOverlayActive = false,
                remotePeerName = null,
                remoteDecodedImagePath = null,
                remoteDecodedImageVersion = 0L
            )
        }
    }

    private fun tickEngine() {
        val settings = currentSettings
        val runLocal = shouldRunLocalEngine(settings)
        val runRemote = shouldRunRemoteSession(settings)

        if (!runLocal && !runRemote) {
            if (!isPreviewRunning) {
                shutdownCompletely()
            }
            return
        }

        if (!PermissionHelper.canDrawOverlays(this)) {
            overlayWindowManager.hide()
            OverlayRuntimeHolder.update {
                it.copy(
                    isServiceRunning = true,
                    isScheduledPopupActive = false,
                    activeSocialApp = null,
                    isPausedForSafety = true,
                    statusNote = "Display over other apps permission needed"
                )
            }
            return
        }

        val now = SystemClock.elapsedRealtime()
        val foregroundPkg = foregroundAppMonitor.detectCurrentForegroundPackage()
        val safeToDraw = foregroundAppMonitor.isSafeToDisplayOverlay(foregroundPkg)

        // 1. Local scheduled pop-up state machine
        if (runLocal && settings.scheduledPopupEnabled) {
            if (scheduledPopupShowing) {
                if (now >= popupEndAtElapsedMs) {
                    scheduledPopupShowing = false
                    nextPopupAtElapsedMs = now + settings.intervalMinutes * 60_000L
                }
            } else {
                if (nextPopupAtElapsedMs <= 0L) {
                    nextPopupAtElapsedMs = now + settings.intervalMinutes * 60_000L
                } else if (now >= nextPopupAtElapsedMs && safeToDraw) {
                    scheduledPopupShowing = true
                    popupEndAtElapsedMs = now + settings.durationSeconds * 1_000L
                }
            }
        } else {
            scheduledPopupShowing = false
            nextPopupAtElapsedMs = 0L
        }

        // 2. Local social media foreground detection
        val detectedSocial = if (runLocal && safeToDraw && settings.anySocialAppEnabled) {
            val app = foregroundAppMonitor.detectSocialApp(foregroundPkg)
            if (app != null && settings.isSocialAppEnabled(app)) app else null
        } else {
            null
        }
        val socialChanged = detectedSocial != activeSocialApp
        activeSocialApp = detectedSocial

        // 3. Render or hide overlay based on safety + active triggers
        if (!safeToDraw) {
            if (!isPreviewRunning) {
                overlayWindowManager.hide()
            }
            updateRuntimeAndNotification(
                now = now,
                safeToDraw = false,
                forceNotification = socialChanged
            )
            return
        }

        refreshOverlayRendering(forceNotificationUpdate = socialChanged)
        updateRuntimeAndNotification(
            now = now,
            safeToDraw = true,
            forceNotification = socialChanged
        )
    }

    private fun refreshOverlayRendering(forceNotificationUpdate: Boolean = false) {
        if (isPreviewRunning) return
        val settings = currentSettings
        val now = SystemClock.elapsedRealtime()

        val foregroundPkg = foregroundAppMonitor.detectCurrentForegroundPackage()
        if (!foregroundAppMonitor.isSafeToDisplayOverlay(foregroundPkg)) {
            overlayWindowManager.hide()
            return
        }

        when {
            // Highest priority: Real-time remote command from paired Admin device
            remoteOverlayCommanded && remoteDecodedImagePath != null -> {
                val badge = if (settings.showCountdownBadge) "Remote" else null
                overlayWindowManager.showOrUpdate(
                    settings = settings,
                    badgeText = badge,
                    overrideImagePath = remoteDecodedImagePath,
                    overrideUpdatedAt = remoteDecodedImageVersion
                )
            }

            scheduledPopupShowing -> {
                val remainingSec = ((popupEndAtElapsedMs - now + 999L) / 1_000L)
                    .toInt()
                    .coerceAtLeast(1)
                val badge = if (settings.showCountdownBadge) "${remainingSec}s" else null
                overlayWindowManager.showOrUpdate(settings, badgeText = badge)
            }

            activeSocialApp != null -> {
                val badge = if (settings.showCountdownBadge) activeSocialApp?.displayName else null
                overlayWindowManager.showOrUpdate(settings, badgeText = badge)
            }

            else -> {
                overlayWindowManager.hide()
            }
        }

        if (forceNotificationUpdate) {
            updateNotificationIfNeeded(force = true)
        }
    }

    private fun startPreviewOverlay() {
        previewJob?.cancel()
        previewJob = serviceScope.launch {
            val latest = settingsRepository.getCurrentSettings()
            currentSettings = latest
            if (!latest.hasUploadedImage || !PermissionHelper.canDrawOverlays(this@OverlayForegroundService)) {
                isPreviewRunning = false
                if (!shouldRunLocalEngine(latest) && !shouldRunRemoteSession(latest)) {
                    shutdownCompletely()
                }
                return@launch
            }

            isPreviewRunning = true
            OverlayRuntimeHolder.update { it.copy(isPreviewActive = true) }

            for (sec in PREVIEW_DURATION_SEC downTo 1) {
                val liveSettings = settingsRepository.getCurrentSettings()
                currentSettings = liveSettings
                overlayWindowManager.showOrUpdate(
                    settings = liveSettings,
                    badgeText = "Preview • ${sec}s"
                )
                delay(1_000L)
            }

            isPreviewRunning = false
            OverlayRuntimeHolder.update { it.copy(isPreviewActive = false) }

            val afterSettings = settingsRepository.getCurrentSettings()
            currentSettings = afterSettings
            if (!shouldRunLocalEngine(afterSettings) && !shouldRunRemoteSession(afterSettings)) {
                shutdownCompletely()
            } else {
                ensureEngineStarted()
                refreshOverlayRendering(forceNotificationUpdate = true)
            }
        }
    }

    private fun updateRuntimeAndNotification(
        now: Long,
        safeToDraw: Boolean,
        forceNotification: Boolean
    ) {
        val popupRemaining = if (scheduledPopupShowing) {
            ((popupEndAtElapsedMs - now + 999L) / 1_000L).toInt().coerceAtLeast(0)
        } else {
            0
        }
        val nextRemaining = if (shouldRunLocalEngine(currentSettings) &&
            currentSettings.scheduledPopupEnabled &&
            !scheduledPopupShowing &&
            nextPopupAtElapsedMs > now
        ) {
            ((nextPopupAtElapsedMs - now + 999L) / 1_000L).toInt().coerceAtLeast(0)
        } else {
            0
        }

        OverlayRuntimeHolder.update {
            it.copy(
                isServiceRunning = true,
                isScheduledPopupActive = scheduledPopupShowing && safeToDraw,
                scheduledPopupRemainingSec = popupRemaining,
                nextPopupRemainingSec = nextRemaining,
                activeSocialApp = activeSocialApp,
                isPreviewActive = isPreviewRunning,
                isPausedForSafety = !safeToDraw,
                statusNote = if (!safeToDraw) "Paused for phone call, lockscreen, or system dialog" else null,
                isRemoteReceiverConnected = remoteRoomActive,
                isRemoteOverlayActive = remoteOverlayCommanded && safeToDraw,
                remotePeerName = remotePeerName,
                remoteDecodedImagePath = remoteDecodedImagePath,
                remoteDecodedImageVersion = remoteDecodedImageVersion
            )
        }

        updateNotificationIfNeeded(force = forceNotification)
    }

    private fun updateNotificationIfNeeded(force: Boolean) {
        if (!isForegroundPromoted) return
        val now = SystemClock.elapsedRealtime()
        val state = OverlayRuntimeHolder.state.value
        val text = when {
            isPreviewRunning -> "Showing 5-second overlay preview"
            state.isPausedForSafety -> "Paused safely during call or system dialog"
            state.isRemoteOverlayActive -> "Showing remote overlay from ${state.remotePeerName ?: "Admin"}"
            state.isScheduledPopupActive -> "Displaying scheduled pop-up (${state.scheduledPopupRemainingSec}s left)"
            state.activeSocialApp != null -> "Overlay active over ${state.activeSocialApp.displayName}"
            state.isRemoteReceiverConnected -> {
                val peer = state.remotePeerName ?: "Admin"
                "Connected to $peer • Ready for instant remote overlay"
            }
            currentSettings.remoteRole == RemoteRole.ADMIN -> {
                val remoteLive = RemoteConnectionManager.state.value
                if (remoteLive.isConnected) {
                    "Admin connected to ${remoteLive.peerDeviceName.ifBlank { "Receiver" }}"
                } else {
                    "Admin host active (${currentSettings.remoteTransport.label}) • Waiting for Receiver"
                }
            }
            currentSettings.remoteRole == RemoteRole.RECEIVER -> {
                "Receiver standing by • Reconnecting to Admin…"
            }
            shouldRunLocalEngine(currentSettings) && currentSettings.scheduledPopupEnabled -> {
                val mins = state.nextPopupRemainingSec / 60
                val secs = state.nextPopupRemainingSec % 60
                val formatted = String.format(Locale.US, "%d:%02d", mins, secs)
                val socialCount = currentSettings.enabledSocialApps.size
                if (socialCount > 0) {
                    "Next pop-up in $formatted • Watching $socialCount social apps"
                } else {
                    "Next pop-up in $formatted"
                }
            }
            else -> {
                val apps = currentSettings.enabledSocialApps.joinToString(", ") { it.displayName }
                if (apps.isNotEmpty()) "Watching $apps for overlays" else "Overlay service standing by"
            }
        }

        if (force || (text != lastNotificationText && now - lastNotificationUpdateMs >= 15_000L)) {
            lastNotificationText = text
            lastNotificationUpdateMs = now
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }

    private fun shutdownCompletely() {
        previewJob?.cancel()
        engineLoopJob?.cancel()
        settingsObserverJob?.cancel()
        stopRemoteObservation()
        isPreviewRunning = false
        scheduledPopupShowing = false
        activeSocialApp = null
        nextPopupAtElapsedMs = 0L
        popupEndAtElapsedMs = 0L
        foregroundAppMonitor.reset()
        overlayWindowManager.hide()
        OverlayRuntimeHolder.reset()
        if (isForegroundPromoted) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            isForegroundPromoted = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        RemoteConnectionManager.setReceiverCallbacks(null)
        GhostVoicePlayer.stop()
        runCatching { overlayWindowManager.release() }
        OverlayRuntimeHolder.reset()
        isForegroundPromoted = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(statusText: String): Boolean {
        val notification = buildNotification(statusText)
        lastNotificationText = statusText
        lastNotificationUpdateMs = SystemClock.elapsedRealtime()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundPromoted = true
            true
        }.getOrElse { error ->
            Log.e(TAG, "Failed to promote overlay service to foreground: ${error.message}")
            isForegroundPromoted = false
            false
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, OverlayForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_overlay)
            .setContentTitle(getString(R.string.app_name) + " Active")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(0, getString(R.string.action_turn_off), stopPendingIntent)
            .addAction(0, getString(R.string.action_open_app), openPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notification_channel_desc)
                    setShowBadge(false)
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.createNotificationChannel(channel)
            }
        }
    }
}
