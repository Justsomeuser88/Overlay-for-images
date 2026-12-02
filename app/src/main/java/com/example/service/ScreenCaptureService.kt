package com.example.service

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Base64
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteTransport
import com.example.remote.ScreenQualityPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Dedicated foreground service (type = mediaProjection) that captures the Receiver screen
 * cleanly on Android 7-17+ with:
 * - Dynamic Portrait <-> Landscape resizing (zero letterboxing in games like Free Fire!)
 * - Adaptive HD / Balanced / Fast quality presets
 * - Lock-screen survival (stays alive when phone locks and resumes automatically on unlock)
 */
class ScreenCaptureService : Service() {

    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val CHANNEL_ID = "remote_screen_share_channel"
        private const val NOTIFICATION_ID = 4208

        const val ACTION_START_CAPTURE = "com.example.service.ACTION_START_SCREEN_CAPTURE"
        const val ACTION_STOP_CAPTURE = "com.example.service.ACTION_STOP_SCREEN_CAPTURE"
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_PROJECTION_DATA = "extra_projection_data"

        @Volatile
        private var activeServiceInstance: ScreenCaptureService? = null

        private val _isSharing = MutableStateFlow(false)
        val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

        @Volatile
        private var activeQualityPreset: ScreenQualityPreset = ScreenQualityPreset.HD

        fun getCurrentQualityPreset(): ScreenQualityPreset = activeQualityPreset

        fun setQualityPreset(preset: ScreenQualityPreset) {
            activeQualityPreset = preset
            activeServiceInstance?.requestReconfigureOnCaptureThread()
        }

        fun readCurrentVolumeState(context: Context): Pair<Int, Boolean> {
            return runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
                val muted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.isStreamMute(AudioManager.STREAM_MUSIC) || curVol == 0
                } else {
                    curVol == 0
                }
                val pct = ((curVol * 100f) / maxVol).roundToInt().coerceIn(0, 100)
                pct to muted
            }.getOrElse { 50 to false }
        }

        fun isDeviceLocked(context: Context): Boolean {
            return runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                val screenOff = pm != null && !pm.isInteractive
                val keyguardLocked = km?.isKeyguardLocked == true
                screenOff || keyguardLocked
            }.getOrDefault(false)
        }

        fun startCapture(context: Context, resultCode: Int, projectionData: Intent): Boolean {
            if (resultCode != Activity.RESULT_OK) return false
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START_CAPTURE
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_PROJECTION_DATA, projectionData)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                Log.e(TAG, "Failed to start ScreenCaptureService", err)
                _lastError.value = "Could not start screen sharing: ${err.localizedMessage ?: "retry"}"
                false
            }
        }

        fun stopCapture(context: Context) {
            if (!_isSharing.value && activeServiceInstance == null) return
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }
            runCatching { context.startService(intent) }.onFailure {
                runCatching { context.stopService(Intent(context, ScreenCaptureService::class.java)) }
            }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var displayManager: DisplayManager? = null
    private var screenStateReceiverRegistered: Boolean = false

    private val isProcessingFrame = AtomicBoolean(false)
    private var lastFrameSentElapsedMs = 0L
    private var lastOrientationCheckElapsedMs = 0L

    @Volatile
    private var captureWidth = 480
    @Volatile
    private var captureHeight = 854
    @Volatile
    private var realScreenWidth = 1080
    @Volatile
    private var realScreenHeight = 2400
    @Volatile
    private var realDensityDpi = 320
    @Volatile
    private var lastConfiguredQuality: ScreenQualityPreset = ScreenQualityPreset.HD

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user")
            stopCaptureAndShutdown()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Android 14+ notifies when captured app/display orientation resizes
            requestReconfigureOnCaptureThread()
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            // Keep projection alive even when screen locks or visibility changes
            pushLiveStatus(lockedOverride = if (!isVisible) isDeviceLocked(this@ScreenCaptureService) else false)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && _isSharing.value) {
                requestReconfigureOnCaptureThread()
            }
        }
    }

    private val screenLockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!_isSharing.value) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // Do NOT stop MediaProjection when phone locks — keep service & socket alive!
                    Log.i(TAG, "Screen locked — keeping screen share alive until unlock")
                    pushLiveStatus(lockedOverride = true)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    Log.i(TAG, "Screen awake/unlocked — resuming live screen frames")
                    requestReconfigureOnCaptureThread()
                    pushLiveStatus(lockedOverride = isDeviceLocked(this@ScreenCaptureService))
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (_isSharing.value) {
            requestReconfigureOnCaptureThread()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_CAPTURE -> {
                stopCaptureAndShutdown()
                return START_NOT_STICKY
            }

            ACTION_START_CAPTURE -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData = IntentCompat.getParcelableExtra(
                    intent,
                    EXTRA_PROJECTION_DATA,
                    Intent::class.java
                )
                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    _lastError.value = "Screen capture permission was not granted."
                    stopCaptureAndShutdown()
                    return START_NOT_STICKY
                }

                // CRITICAL on Android 14-17 (API 34-36+): startForeground with MEDIA_PROJECTION
                // MUST execute BEFORE calling mediaProjectionManager.getMediaProjection().
                if (!promoteToMediaProjectionForeground()) {
                    _lastError.value = "Android blocked screen share foreground service. Re-open app and try again."
                    stopSelf()
                    return START_NOT_STICKY
                }

                startProjectionPipeline(resultCode, projectionData)
            }

            else -> {
                stopCaptureAndShutdown()
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToMediaProjectionForeground(): Boolean {
        val notification = buildNotification()
        return runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            true
        }.getOrElse { err ->
            Log.e(TAG, "startForeground(MEDIA_PROJECTION) failed", err)
            false
        }
    }

    private fun startProjectionPipeline(resultCode: Int, projectionData: Intent) {
        releaseCaptureResources()
        _lastError.value = null

        val pm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (pm == null) {
            _lastError.value = "MediaProjection is unavailable on this device."
            stopCaptureAndShutdown()
            return
        }

        val projection = runCatching {
            pm.getMediaProjection(resultCode, projectionData)
        }.getOrNull()

        if (projection == null) {
            _lastError.value = "Unable to obtain screen projection token. Try tapping Start Screen Share again."
            stopCaptureAndShutdown()
            return
        }

        val thread = HandlerThread("ScreenCaptureThread").apply { start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler
        mediaProjection = projection

        // CRITICAL on Android 14+ (API 34+): registerCallback BEFORE createVirtualDisplay!
        runCatching {
            projection.registerCallback(projectionCallback, handler)
        }

        acquireWakeLockSafely()
        registerListeners(handler)

        val (realW, realH, densityDpi) = readDisplayMetrics()
        realScreenWidth = realW
        realScreenHeight = realH
        realDensityDpi = densityDpi

        val preset = activeQualityPreset
        lastConfiguredQuality = preset
        val (capW, capH) = computeCaptureDimensions(realW, realH, preset)
        captureWidth = capW
        captureHeight = capH

        try {
            val reader = ImageReader.newInstance(
                captureWidth,
                captureHeight,
                PixelFormat.RGBA_8888,
                2
            )
            imageReader = reader

            reader.setOnImageAvailableListener({ imgReader ->
                handleNewImage(imgReader)
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "RemoteScreenMirror",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            _isSharing.value = true
            pushLiveStatus(lockedOverride = isDeviceLocked(this))
            Log.i(TAG, "Screen sharing started at ${captureWidth}x${captureHeight} (real ${realW}x${realH}, preset=${preset.wireKey})")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create VirtualDisplay", e)
            _lastError.value = "Screen share error: ${e.localizedMessage ?: "retry"}"
            stopCaptureAndShutdown()
        }
    }

    private fun computeCaptureDimensions(
        realW: Int,
        realH: Int,
        preset: ScreenQualityPreset
    ): Pair<Int, Int> {
        val isBluetooth = RemoteConnectionManager.state.value.transport == RemoteTransport.BLUETOOTH
        val maxLongSide = if (isBluetooth) preset.btMaxLongSide else preset.wifiMaxLongSide
        val longest = maxOf(realW, realH).coerceAtLeast(1)
        val scale = minOf(1f, maxLongSide.toFloat() / longest.toFloat())
        val capW = ((realW * scale).roundToInt() / 2 * 2).coerceAtLeast(200)
        val capH = ((realH * scale).roundToInt() / 2 * 2).coerceAtLeast(200)
        return capW to capH
    }

    private fun requestReconfigureOnCaptureThread() {
        val handler = captureHandler ?: return
        handler.post {
            reconfigureVirtualDisplayIfNeeded()
        }
    }

    /**
     * Dynamically matches VirtualDisplay & ImageReader to the live display orientation
     * (Portrait <-> Landscape for games like Free Fire) and active Quality Preset WITHOUT
     * stopping MediaProjection!
     */
    private fun reconfigureVirtualDisplayIfNeeded() {
        val vd = virtualDisplay ?: return
        val handler = captureHandler ?: return
        if (!_isSharing.value) return

        val (newRealW, newRealH, newDpi) = readDisplayMetrics()
        val preset = activeQualityPreset
        val (newCapW, newCapH) = computeCaptureDimensions(newRealW, newRealH, preset)

        val sizeChanged = newCapW != captureWidth || newCapH != captureHeight
        val realChanged = newRealW != realScreenWidth || newRealH != realScreenHeight
        val qualityChanged = preset != lastConfiguredQuality

        if (!sizeChanged && !realChanged && !qualityChanged) return

        realScreenWidth = newRealW
        realScreenHeight = newRealH
        realDensityDpi = newDpi
        lastConfiguredQuality = preset

        if (sizeChanged) {
            runCatching {
                val oldReader = imageReader
                val newReader = ImageReader.newInstance(
                    newCapW,
                    newCapH,
                    PixelFormat.RGBA_8888,
                    2
                )
                newReader.setOnImageAvailableListener({ imgReader ->
                    handleNewImage(imgReader)
                }, handler)

                vd.resize(newCapW, newCapH, newDpi)
                vd.setSurface(newReader.surface)
                imageReader = newReader
                captureWidth = newCapW
                captureHeight = newCapH

                oldReader?.setOnImageAvailableListener(null, null)
                oldReader?.close()

                Log.i(TAG, "Resized VirtualDisplay cleanly to ${newCapW}x${newCapH} (real ${newRealW}x${newRealH})")
            }.onFailure { err ->
                Log.w(TAG, "VirtualDisplay resize failed: ${err.message}")
            }
        }

        pushLiveStatus(lockedOverride = isDeviceLocked(this))
    }

    private fun handleNewImage(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        val now = SystemClock.elapsedRealtime()

        // Periodically double-check orientation (catches games that force sensorLandscape quickly)
        if (now - lastOrientationCheckElapsedMs >= 450L) {
            lastOrientationCheckElapsedMs = now
            val (liveW, liveH, _) = readDisplayMetrics()
            if (liveW != realScreenWidth || liveH != realScreenHeight || activeQualityPreset != lastConfiguredQuality) {
                runCatching { image.close() }
                reconfigureVirtualDisplayIfNeeded()
                return
            }
        }

        val isBluetooth = RemoteConnectionManager.state.value.transport == RemoteTransport.BLUETOOTH
        val preset = activeQualityPreset
        val minIntervalMs = if (isBluetooth) preset.btMinIntervalMs else preset.wifiMinIntervalMs

        if (!RemoteConnectionManager.state.value.isConnected ||
            (now - lastFrameSentElapsedMs) < minIntervalMs ||
            !isProcessingFrame.compareAndSet(false, true)
        ) {
            runCatching { image.close() }
            return
        }

        var rawBitmap: Bitmap? = null
        var croppedBitmap: Bitmap? = null
        try {
            val planes = image.planes
            if (planes.isEmpty()) return
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val imgW = image.width
            val imgH = image.height
            val rowPadding = rowStride - pixelStride * imgW
            val paddedWidth = imgW + if (pixelStride > 0) rowPadding / pixelStride else 0

            rawBitmap = Bitmap.createBitmap(paddedWidth, imgH, Bitmap.Config.ARGB_8888)
            rawBitmap.copyPixelsFromBuffer(buffer)

            val outputBitmap = if (paddedWidth > imgW) {
                croppedBitmap = Bitmap.createBitmap(rawBitmap, 0, 0, imgW, imgH)
                croppedBitmap
            } else {
                rawBitmap
            }

            val jpegStream = ByteArrayOutputStream(48 * 1024)
            val quality = if (isBluetooth) preset.btJpegQuality else preset.wifiJpegQuality
            outputBitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpegStream)
            val jpegBytes = jpegStream.toByteArray()
            if (jpegBytes.isNotEmpty()) {
                val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                lastFrameSentElapsedMs = SystemClock.elapsedRealtime()
                RemoteConnectionManager.sendScreenFrameAsync(
                    jpegBase64 = base64,
                    width = realScreenWidth,
                    height = realScreenHeight
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Frame capture skipped: ${e.message}")
        } finally {
            runCatching { image.close() }
            if (croppedBitmap != null && !croppedBitmap.isRecycled) {
                runCatching { croppedBitmap.recycle() }
            }
            if (rawBitmap != null && !rawBitmap.isRecycled) {
                runCatching { rawBitmap.recycle() }
            }
            isProcessingFrame.set(false)
        }
    }

    private fun pushLiveStatus(lockedOverride: Boolean? = null) {
        val (volPct, muted) = readCurrentVolumeState(this)
        val locked = lockedOverride ?: isDeviceLocked(this)
        RemoteConnectionManager.notifyReceiverScreenStatus(
            sharing = _isSharing.value,
            touchReady = RemoteControlAccessibilityService.isServiceActive(),
            width = realScreenWidth,
            height = realScreenHeight,
            locked = locked,
            volumePercent = volPct,
            isMuted = muted
        )
    }

    private fun readDisplayMetrics(): Triple<Int, Int, Int> {
        return runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val densityDpi = resources.displayMetrics.densityDpi.coerceAtLeast(160)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                Triple(
                    bounds.width().coerceAtLeast(320),
                    bounds.height().coerceAtLeast(320),
                    densityDpi
                )
            } else {
                @Suppress("DEPRECATION")
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(metrics)
                Triple(
                    metrics.widthPixels.coerceAtLeast(320),
                    metrics.heightPixels.coerceAtLeast(320),
                    metrics.densityDpi.coerceAtLeast(160)
                )
            }
        }.getOrElse { Triple(1080, 2400, 320) }
    }

    private fun acquireWakeLockSafely() {
        releaseWakeLockSafely()
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Calculator::ScreenShareLock").apply {
                setReferenceCounted(false)
                // Safety cap: 4 hours max, always released immediately when user stops sharing
                acquire(4L * 60L * 60L * 1000L)
            }
            wakeLock = wl
        }
    }

    private fun releaseWakeLockSafely() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun registerListeners(handler: Handler) {
        runCatching {
            displayManager?.registerDisplayListener(displayListener, handler)
        }
        if (!screenStateReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                ContextCompat.registerReceiver(
                    this,
                    screenLockReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                screenStateReceiverRegistered = true
            }
        }
    }

    private fun unregisterListeners() {
        runCatching {
            displayManager?.unregisterDisplayListener(displayListener)
        }
        if (screenStateReceiverRegistered) {
            runCatching { unregisterReceiver(screenLockReceiver) }
            screenStateReceiverRegistered = false
        }
    }

    private fun releaseCaptureResources() {
        unregisterListeners()
        releaseWakeLockSafely()

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        }
        imageReader = null

        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        isProcessingFrame.set(false)
    }

    private fun stopCaptureAndShutdown() {
        val wasSharing = _isSharing.value
        _isSharing.value = false
        releaseCaptureResources()
        if (wasSharing) {
            val (volPct, muted) = readCurrentVolumeState(this)
            RemoteConnectionManager.notifyReceiverScreenStatus(
                sharing = false,
                touchReady = RemoteControlAccessibilityService.isServiceActive(),
                width = realScreenWidth,
                height = realScreenHeight,
                locked = isDeviceLocked(this),
                volumePercent = volPct,
                isMuted = muted
            )
        }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        _isSharing.value = false
        releaseCaptureResources()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.screen_share_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.screen_share_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            21,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP_CAPTURE
        }
        val stopPending = PendingIntent.getService(
            this,
            22,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_overlay)
            .setContentTitle("Live Screen Share Active")
            .setContentText("HD screen stream stays active across rotation & lock screen. Tap Stop to end.")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop Share", stopPending)
            .build()
    }
}
