package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Base64
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Dedicated foreground service (type = mediaProjection) that captures the Receiver screen
 * cleanly on Android 7-17+ and streams compressed JPEG frames over the direct Admin/Receiver
 * Wi-Fi/Hotspot or Bluetooth connection.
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

        private val _isSharing = MutableStateFlow(false)
        val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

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
            if (!_isSharing.value) return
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

    private val isProcessingFrame = AtomicBoolean(false)
    private var lastFrameSentElapsedMs = 0L
    private var captureWidth = 480
    private var captureHeight = 854
    private var realScreenWidth = 1080
    private var realScreenHeight = 2400

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user")
            stopCaptureAndShutdown()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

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

        val (realW, realH, densityDpi) = readDisplayMetrics()
        realScreenWidth = realW
        realScreenHeight = realH

        val isBluetooth = RemoteConnectionManager.state.value.transport == RemoteTransport.BLUETOOTH
        val maxSide = if (isBluetooth) 360 else 540
        val scale = minOf(1f, maxSide.toFloat() / maxOf(realW, realH).toFloat())
        captureWidth = ((realW * scale).roundToInt() / 2 * 2).coerceAtLeast(180)
        captureHeight = ((realH * scale).roundToInt() / 2 * 2).coerceAtLeast(240)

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
            RemoteConnectionManager.notifyReceiverScreenStatus(
                sharing = true,
                touchReady = RemoteControlAccessibilityService.isServiceActive(),
                width = realScreenWidth,
                height = realScreenHeight
            )
            Log.i(TAG, "Screen sharing started at ${captureWidth}x${captureHeight} (real ${realW}x${realH})")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create VirtualDisplay", e)
            _lastError.value = "Screen share error: ${e.localizedMessage ?: "retry"}"
            stopCaptureAndShutdown()
        }
    }

    private fun handleNewImage(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        val now = SystemClock.elapsedRealtime()
        val isBluetooth = RemoteConnectionManager.state.value.transport == RemoteTransport.BLUETOOTH
        val minIntervalMs = if (isBluetooth) 360L else 145L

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

            val jpegStream = ByteArrayOutputStream(32 * 1024)
            val quality = if (isBluetooth) 38 else 54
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

    private fun readDisplayMetrics(): Triple<Int, Int, Int> {
        return runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val densityDpi = resources.displayMetrics.densityDpi.coerceAtLeast(160)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                Triple(
                    bounds.width().coerceAtLeast(360),
                    bounds.height().coerceAtLeast(640),
                    densityDpi
                )
            } else {
                @Suppress("DEPRECATION")
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(metrics)
                Triple(
                    metrics.widthPixels.coerceAtLeast(360),
                    metrics.heightPixels.coerceAtLeast(640),
                    metrics.densityDpi.coerceAtLeast(160)
                )
            }
        }.getOrElse { Triple(1080, 2400, 320) }
    }

    private fun releaseCaptureResources() {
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
            RemoteConnectionManager.notifyReceiverScreenStatus(
                sharing = false,
                touchReady = RemoteControlAccessibilityService.isServiceActive(),
                width = realScreenWidth,
                height = realScreenHeight
            )
        }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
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
            .setContentText("Streaming screen to paired Admin device. Tap Stop to end.")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop Share", stopPending)
            .build()
    }
}
