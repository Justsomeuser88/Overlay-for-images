package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.SettingsRepository
import com.example.remote.RemoteRole
import com.example.remote.safeCurrentFirebaseUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = SettingsRepository(appContext)
                val settings = repo.getCurrentSettings()
                val canDraw = PermissionHelper.canDrawOverlays(appContext)
                val shouldResumeLocal = settings.masterEnabled &&
                    settings.backgroundRunningEnabled &&
                    settings.resumeOnBoot &&
                    settings.hasUploadedImage &&
                    canDraw

                val shouldResumeRemote = settings.remoteRole == RemoteRole.RECEIVER &&
                    settings.remoteRoomCode.isNotBlank() &&
                    safeCurrentFirebaseUser(appContext) != null &&
                    canDraw

                if (shouldResumeLocal || shouldResumeRemote) {
                    // Android 15-17 may restrict foreground services started from BOOT_COMPLETED;
                    // startService() catches ForegroundServiceStartNotAllowedException cleanly.
                    OverlayForegroundService.startService(appContext)
                }
            } catch (_: Throwable) {
                // Never crash on boot across any Android version
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }
}
