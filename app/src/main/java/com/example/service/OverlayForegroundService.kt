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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.LocalImageStorage
import com.example.data.OverlaySettings
import com.example.data.SettingsRepository
import com.example.data.SocialApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class OverlayForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.example.service.ACTION_START"
        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val ACTION_PREVIEW = "com.example.service.ACTION_PREVIEW"
        const val ACTION_PAUSE_MINIMIZED = "com.example.service.ACTION_PAUSE_MINIMIZED"

        private const val CHANNEL_ID = "veilcast_overlay_service_channel"
        private const val NOTIFICATION_ID = 4102
        private const val PREVIEW_DURATION_SEC = 5

        fun startService(context: Context) {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopService(context: Context) {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun triggerPreview(context: Context) {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_PREVIEW
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseWhenMinimized(context: Context) {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = ACTION_PAUSE_MINIMIZED
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var imageStorage: LocalImageStorage
    private lateinit var overlayWindowManager: OverlayWindowManager
    private lateinit var foregroundAppMonitor: ForegroundAppMonitor

    private var currentSettings: OverlaySettings = OverlaySettings()
    private var settingsObserverJob: Job? = null
    private var engineLoopJob: Job? = null
    private var previewJob: Job? = null

    private var nextPopupAtElapsedMs: Long = 0L
    private var popupEndAtElapsedMs: Long = 0L
    private var scheduledPopupShowing: Boolean = false
    private var activeSocialApp: SocialApp? = null
    private var isPreviewRunning: Boolean = false
    private var lastNotificationUpdateMs: Long = 0L
    private var lastNotificationText: String = ""

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        imageStorage = LocalImageStorage(applicationContext)
        overlayWindowManager = OverlayWindowManager(applicationContext, imageStorage)
        foregroundAppMonitor = ForegroundAppMonitor(applicationContext)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    settingsRepository.setMasterEnabled(false)
                    shutdownCompletely()
                }
                return START_NOT_STICKY
            }

            ACTION_PAUSE_MINIMIZED -> {
                shutdownCompletely(clearMasterFlag = false)
                return START_NOT_STICKY
            }

            ACTION_PREVIEW -> {
                promoteToForeground("Showing 5-second overlay preview")
                startPreviewOverlay()
                return START_NOT_STICKY
            }

            else -> {
                promoteToForeground("Overlay controller active")
                ensureEngineStarted()
                return START_STICKY
            }
        }
    }

    private fun ensureEngineStarted() {
        if (settingsObserverJob?.isActive != true) {
            settingsObserverJob = serviceScope.launch {
                settingsRepository.settingsFlow.collectLatest { updated ->
                    val previousInterval = currentSettings.intervalMinutes
                    val previousScheduledEnabled = currentSettings.scheduledPopupEnabled
                    currentSettings = updated

                    if (!updated.masterEnabled || !updated.hasUploadedImage) {
                        if (!isPreviewRunning) {
                            shutdownCompletely(clearMasterFlag = false)
                        }
                        return@collectLatest
                    }

                    // Adjust deadline gracefully without restarting timer unnecessarily
                    val now = SystemClock.elapsedRealtime()
                    if (!updated.scheduledPopupEnabled) {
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

                    // Re-render immediately if an overlay is currently visible
                    refreshOverlayRendering(forceNotificationUpdate = true)
                }
            }
        }

        if (engineLoopJob?.isActive != true) {
            engineLoopJob = serviceScope.launch {
                val initialSettings = settingsRepository.getCurrentSettings()
                currentSettings = initialSettings
                if (!initialSettings.masterEnabled || !initialSettings.hasUploadedImage) {
                    if (!isPreviewRunning) {
                        shutdownCompletely(clearMasterFlag = false)
                    }
                    return@launch
                }

                if (initialSettings.scheduledPopupEnabled && nextPopupAtElapsedMs == 0L) {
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

    private fun tickEngine() {
        val settings = currentSettings
        if (!settings.masterEnabled || !settings.hasUploadedImage) {
            if (!isPreviewRunning) {
                shutdownCompletely(clearMasterFlag = false)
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

        // 1. Update scheduled pop-up state machine
        if (settings.scheduledPopupEnabled) {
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

        // 2. Update social media foreground detection
        val detectedSocial = if (safeToDraw && settings.anySocialAppEnabled) {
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

        when {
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
                if (!latest.masterEnabled) {
                    shutdownCompletely(clearMasterFlag = false)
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
            if (!afterSettings.masterEnabled) {
                shutdownCompletely(clearMasterFlag = false)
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
        val nextRemaining = if (currentSettings.scheduledPopupEnabled && !scheduledPopupShowing && nextPopupAtElapsedMs > now) {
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
                statusNote = if (!safeToDraw) "Paused for phone call, lockscreen, or system dialog" else null
            )
        }

        updateNotificationIfNeeded(force = forceNotification)
    }

    private fun updateNotificationIfNeeded(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val state = OverlayRuntimeHolder.state.value
        val text = when {
            isPreviewRunning -> "Showing 5-second overlay preview"
            state.isPausedForSafety -> "Paused safely during call or system dialog"
            state.isScheduledPopupActive -> "Displaying scheduled pop-up (${state.scheduledPopupRemainingSec}s left)"
            state.activeSocialApp != null -> "Overlay active over ${state.activeSocialApp.displayName}"
            currentSettings.scheduledPopupEnabled -> {
                val mins = state.nextPopupRemainingSec / 60
                val secs = state.nextPopupRemainingSec % 60
                val formatted = String.format("%d:%02d", mins, secs)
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
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun shutdownCompletely(clearMasterFlag: Boolean = false) {
        previewJob?.cancel()
        engineLoopJob?.cancel()
        settingsObserverJob?.cancel()
        isPreviewRunning = false
        scheduledPopupShowing = false
        activeSocialApp = null
        nextPopupAtElapsedMs = 0L
        popupEndAtElapsedMs = 0L
        foregroundAppMonitor.reset()
        overlayWindowManager.hide()
        OverlayRuntimeHolder.reset()
        if (clearMasterFlag) {
            serviceScope.launch { settingsRepository.setMasterEnabled(false) }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        overlayWindowManager.release()
        OverlayRuntimeHolder.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(statusText: String) {
        val notification = buildNotification(statusText)
        lastNotificationText = statusText
        lastNotificationUpdateMs = SystemClock.elapsedRealtime()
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
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
