package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.SettingsRepository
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
                if (settings.masterEnabled &&
                    settings.backgroundRunningEnabled &&
                    settings.resumeOnBoot &&
                    settings.hasUploadedImage &&
                    PermissionHelper.canDrawOverlays(appContext)
                ) {
                    runCatching {
                        OverlayForegroundService.startService(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
