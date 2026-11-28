package com.example.service

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import com.example.data.SocialApp

class ForegroundAppMonitor(private val context: Context) {

    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val keyguardManager: KeyguardManager? =
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var lastDetectedPackage: String? = null
    private var lastEventTimestamp: Long = 0L

    companion object {
        private val SAFETY_BLOCKED_PREFIXES = listOf(
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.emergency",
            "com.android.incallui",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.android.server.telecom",
            "com.android.systemui",
            "com.android.settings"
        )
    }

    fun isSafeToDisplayOverlay(foregroundPackage: String?): Boolean {
        val interactive = runCatching { powerManager?.isInteractive != false }.getOrDefault(true)
        if (!interactive) return false

        val locked = runCatching { keyguardManager?.isKeyguardLocked == true }.getOrDefault(false)
        if (locked) return false

        val audioMode = runCatching { audioManager?.mode ?: AudioManager.MODE_NORMAL }
            .getOrDefault(AudioManager.MODE_NORMAL)
        if (audioMode == AudioManager.MODE_IN_CALL ||
            audioMode == AudioManager.MODE_RINGTONE ||
            audioMode == AudioManager.MODE_IN_COMMUNICATION
        ) {
            return false
        }

        if (!foregroundPackage.isNullOrBlank()) {
            val lower = foregroundPackage.lowercase()
            if (SAFETY_BLOCKED_PREFIXES.any { lower.startsWith(it) } ||
                lower.contains("emergency") ||
                lower.contains("incallui") ||
                lower.contains("permissioncontroller")
            ) {
                return false
            }
        }

        return true
    }

    fun detectCurrentForegroundPackage(): String? {
        if (!PermissionHelper.hasUsageAccess(context)) {
            lastDetectedPackage = null
            return null
        }
        val usm = usageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val queryStart = if (lastEventTimestamp > 0L) {
            (lastEventTimestamp - 1_500L).coerceAtLeast(now - 60_000L)
        } else {
            now - 120_000L
        }

        val events = runCatching { usm.queryEvents(queryStart, now) }.getOrNull()
        val event = UsageEvents.Event()
        var latestResumedPkg: String? = null
        var latestResumedTs = lastEventTimestamp

        if (events != null) {
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForegroundEvent && !event.packageName.isNullOrBlank()) {
                    if (event.timeStamp >= latestResumedTs) {
                        latestResumedTs = event.timeStamp
                        latestResumedPkg = event.packageName
                    }
                }
            }
        }

        if (latestResumedPkg != null) {
            lastDetectedPackage = latestResumedPkg
            lastEventTimestamp = latestResumedTs
            return lastDetectedPackage
        }

        // Warm-start fallback if no fresh resume event occurred in the query window
        if (lastDetectedPackage == null) {
            val stats = runCatching {
                usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 600_000L, now)
            }.getOrNull()
            val recent = stats?.maxByOrNull { it.lastTimeUsed }
            if (recent != null && now - recent.lastTimeUsed < 300_000L) {
                lastDetectedPackage = recent.packageName
                lastEventTimestamp = recent.lastTimeUsed
            }
        }

        return lastDetectedPackage
    }

    fun detectSocialApp(foregroundPackage: String?): SocialApp? =
        SocialApp.fromPackageName(foregroundPackage)

    fun reset() {
        lastDetectedPackage = null
        lastEventTimestamp = 0L
    }
}
