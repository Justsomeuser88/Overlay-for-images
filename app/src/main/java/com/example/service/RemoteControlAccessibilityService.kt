package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.example.remote.RemoteConnectionManager
import com.example.remote.RemoteTouchAction
import com.example.remote.RemoteTouchCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max

/**
 * Android AccessibilityService enabling the paired Admin phone to send accurate taps,
 * game-friendly button holds/long-presses, smooth swipes, and system navigation
 * in BOTH Portrait and Landscape game orientations across Android 7-17+.
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "RemoteTouchA11y"

        @Volatile
        private var activeInstance: RemoteControlAccessibilityService? = null

        private val _isEnabled = MutableStateFlow(false)
        val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

        private val mainHandler = Handler(Looper.getMainLooper())

        fun isServiceActive(): Boolean = activeInstance != null

        fun openAccessibilitySettings(context: Context): Boolean {
            return runCatching {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }

        fun executeRemoteCommand(command: RemoteTouchCommand): Boolean {
            val service = activeInstance ?: return false
            mainHandler.post {
                service.handleCommandOnMainThread(command)
            }
            return true
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        _isEnabled.value = true
        notifyAdminStatus()
        Log.i(TAG, "RemoteControlAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not observing window content; only dispatching user-authorized remote gestures
    }

    override fun onInterrupt() {
        Log.w(TAG, "RemoteControlAccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (activeInstance === this) {
            activeInstance = null
        }
        _isEnabled.value = false
        notifyAdminStatus()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        _isEnabled.value = false
        notifyAdminStatus()
        super.onDestroy()
    }

    private fun notifyAdminStatus() {
        val (w, h) = getRealDisplaySize()
        val (volPct, muted) = ScreenCaptureService.readCurrentVolumeState(this)
        RemoteConnectionManager.notifyReceiverScreenStatus(
            sharing = ScreenCaptureService.isSharing.value,
            touchReady = activeInstance != null,
            width = w,
            height = h,
            locked = ScreenCaptureService.isDeviceLocked(this),
            volumePercent = volPct,
            isMuted = muted
        )
    }

    private fun handleCommandOnMainThread(command: RemoteTouchCommand) {
        when (command.action) {
            RemoteTouchAction.TAP -> performTap(
                command.x1,
                command.y1,
                command.durationMs.coerceIn(85L, 220L)
            )
            RemoteTouchAction.LONG_PRESS -> performLongPress(
                command.x1,
                command.y1,
                command.durationMs.coerceIn(320L, 2_500L)
            )
            RemoteTouchAction.SWIPE -> performSwipe(
                command.x1,
                command.y1,
                command.x2,
                command.y2,
                command.durationMs.coerceIn(90L, 1_400L)
            )
            RemoteTouchAction.GLOBAL_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteTouchAction.GLOBAL_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteTouchAction.GLOBAL_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            RemoteTouchAction.GLOBAL_NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            RemoteTouchAction.GLOBAL_LOCK -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
            RemoteTouchAction.VOLUME_UP,
            RemoteTouchAction.VOLUME_DOWN,
            RemoteTouchAction.VOLUME_MUTE,
            RemoteTouchAction.VOLUME_SET -> {
                // Volume commands are executed directly via AudioManager in OverlayForegroundService
            }
        }
    }

    /**
     * Stationary exact-coordinate press (~95ms) so both Android UI and 30/60fps game engines
     * (Unity / Free Fire fire buttons, scope, reload) always catch the touch reliably.
     */
    private fun performTap(normX: Float, normY: Float, durationMs: Long) {
        val (w, h) = getRealDisplaySize()
        val px = (normX.coerceIn(0f, 1f) * w).coerceIn(2f, max(2f, w - 2f))
        val py = (normY.coerceIn(0f, 1f) * h).coerceIn(2f, max(2f, h - 2f))
        val path = Path().apply {
            moveTo(px, py)
        }
        dispatchPathGesture(path, durationMs = durationMs)
    }

    /**
     * Exact stationary hold (up to 2.5s) for continuous shooting/fire hold or long-press menus.
     */
    private fun performLongPress(normX: Float, normY: Float, durationMs: Long) {
        val (w, h) = getRealDisplaySize()
        val px = (normX.coerceIn(0f, 1f) * w).coerceIn(2f, max(2f, w - 2f))
        val py = (normY.coerceIn(0f, 1f) * h).coerceIn(2f, max(2f, h - 2f))
        val path = Path().apply {
            moveTo(px, py)
        }
        dispatchPathGesture(path, durationMs = durationMs)
    }

    private fun performSwipe(
        normX1: Float,
        normY1: Float,
        normX2: Float,
        normY2: Float,
        durationMs: Long
    ) {
        val (w, h) = getRealDisplaySize()
        val sx = (normX1.coerceIn(0f, 1f) * w).coerceIn(2f, max(2f, w - 2f))
        val sy = (normY1.coerceIn(0f, 1f) * h).coerceIn(2f, max(2f, h - 2f))
        val ex = (normX2.coerceIn(0f, 1f) * w).coerceIn(2f, max(2f, w - 2f))
        val ey = (normY2.coerceIn(0f, 1f) * h).coerceIn(2f, max(2f, h - 2f))
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        dispatchPathGesture(path, durationMs = durationMs)
    }

    private fun dispatchPathGesture(path: Path, durationMs: Long) {
        runCatching {
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(40L))
            val gesture = GestureDescription.Builder()
                .addStroke(stroke)
                .build()
            dispatchGesture(gesture, null, null)
        }.onFailure { err ->
            Log.w(TAG, "dispatchGesture failed: ${err.message}")
        }
    }

    private fun getRealDisplaySize(): Pair<Int, Int> {
        return runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                bounds.width().coerceAtLeast(320) to bounds.height().coerceAtLeast(320)
            } else {
                @Suppress("DEPRECATION")
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(metrics)
                metrics.widthPixels.coerceAtLeast(320) to metrics.heightPixels.coerceAtLeast(320)
            }
        }.getOrElse { 1080 to 2400 }
    }
}
