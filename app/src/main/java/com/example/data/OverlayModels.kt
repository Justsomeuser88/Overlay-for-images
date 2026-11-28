package com.example.data

import android.view.Gravity

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class OverlayPosition(
    val label: String,
    val description: String,
    val gravity: Int,
    val defaultVerticalBias: Float
) {
    CENTER(
        label = "Center",
        description = "Centered over Reels, Shorts & pop-ups",
        gravity = Gravity.CENTER,
        defaultVerticalBias = 0f
    ),
    UPPER_VIDEO(
        label = "Upper Video",
        description = "Covers YouTube player & upper thumbnails",
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        defaultVerticalBias = 0.14f
    ),
    TOP(
        label = "Top",
        description = "Pinned near top of content area",
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        defaultVerticalBias = 0.06f
    ),
    BOTTOM(
        label = "Bottom",
        description = "Lower feed & thumbnail coverage",
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        defaultVerticalBias = 0.10f
    ),
    TOP_LEFT(
        label = "Top Left",
        description = "Floating corner badge on left",
        gravity = Gravity.TOP or Gravity.START,
        defaultVerticalBias = 0.08f
    ),
    TOP_RIGHT(
        label = "Top Right",
        description = "Floating corner badge on right",
        gravity = Gravity.TOP or Gravity.END,
        defaultVerticalBias = 0.08f
    );

    companion object {
        fun fromName(name: String?): OverlayPosition =
            entries.firstOrNull { it.name == name } ?: CENTER
    }
}

enum class SocialApp(
    val displayName: String,
    val coverageHint: String,
    val packageNames: Set<String>
) {
    INSTAGRAM(
        displayName = "Instagram",
        coverageHint = "Reels, video posts & feed thumbnails",
        packageNames = setOf("com.instagram.android", "com.instagram.lite")
    ),
    YOUTUBE(
        displayName = "YouTube",
        coverageHint = "Shorts, video player & home thumbnails",
        packageNames = setOf("com.google.android.youtube")
    ),
    FACEBOOK(
        displayName = "Facebook",
        coverageHint = "Reels, Watch videos & feed thumbnails",
        packageNames = setOf("com.facebook.katana", "com.facebook.lite")
    );

    companion object {
        fun fromPackageName(packageName: String?): SocialApp? {
            if (packageName.isNullOrBlank()) return null
            return entries.firstOrNull { packageName in it.packageNames }
        }
    }
}

data class OverlaySettings(
    val masterEnabled: Boolean = false,
    val backgroundRunningEnabled: Boolean = true,
    val resumeOnBoot: Boolean = false,
    val scheduledPopupEnabled: Boolean = true,
    val intervalMinutes: Int = 10,
    val durationSeconds: Int = 10,
    val imageSizeFraction: Float = 0.72f,
    val imageOpacity: Float = 0.92f,
    val imagePosition: OverlayPosition = OverlayPosition.CENTER,
    val verticalOffsetFraction: Float = 0f,
    val cornerRadiusDp: Int = 20,
    val showCountdownBadge: Boolean = true,
    val instagramEnabled: Boolean = true,
    val youtubeEnabled: Boolean = true,
    val facebookEnabled: Boolean = true,
    val imageFilePath: String? = null,
    val imageUpdatedAt: Long = 0L,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val remoteRole: com.example.remote.RemoteRole = com.example.remote.RemoteRole.NONE,
    val remoteTransport: com.example.remote.RemoteTransport = com.example.remote.RemoteTransport.WIFI_HOTSPOT,
    val remoteRoomCode: String = "",
    val remoteTargetHost: String = "",
    val remoteTargetPort: Int = com.example.remote.RemoteProtocol.DEFAULT_TCP_PORT,
    val remoteTargetBtAddress: String = "",
    val remoteTargetBtName: String = "",
    val remoteAdminImagePath: String? = null,
    val remoteAdminImageUpdatedAt: Long = 0L
) {
    val hasUploadedImage: Boolean
        get() = !imageFilePath.isNullOrBlank()

    val isRemotePaired: Boolean
        get() = when (remoteRole) {
            com.example.remote.RemoteRole.NONE -> false
            com.example.remote.RemoteRole.ADMIN -> remoteRoomCode.isNotBlank()
            com.example.remote.RemoteRole.RECEIVER -> when (remoteTransport) {
                com.example.remote.RemoteTransport.WIFI_HOTSPOT -> remoteTargetHost.isNotBlank() && remoteRoomCode.isNotBlank()
                com.example.remote.RemoteTransport.BLUETOOTH -> remoteTargetBtAddress.isNotBlank() && remoteRoomCode.isNotBlank()
            }
        }

    fun isSocialAppEnabled(app: SocialApp): Boolean = when (app) {
        SocialApp.INSTAGRAM -> instagramEnabled
        SocialApp.YOUTUBE -> youtubeEnabled
        SocialApp.FACEBOOK -> facebookEnabled
    }

    val anySocialAppEnabled: Boolean
        get() = instagramEnabled || youtubeEnabled || facebookEnabled

    val enabledSocialApps: List<SocialApp>
        get() = SocialApp.entries.filter { isSocialAppEnabled(it) }
}

data class PermissionStatus(
    val canDrawOverlays: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val isIgnoringBatteryOptimizations: Boolean = false
) {
    val allCorePermissionsGranted: Boolean
        get() = canDrawOverlays && hasUsageAccess && hasNotificationPermission
}

data class OverlayRuntimeState(
    val isServiceRunning: Boolean = false,
    val isScheduledPopupActive: Boolean = false,
    val scheduledPopupRemainingSec: Int = 0,
    val nextPopupRemainingSec: Int = 0,
    val activeSocialApp: SocialApp? = null,
    val isPreviewActive: Boolean = false,
    val isPausedForSafety: Boolean = false,
    val statusNote: String? = null,
    val isRemoteReceiverConnected: Boolean = false,
    val isRemoteOverlayActive: Boolean = false,
    val remotePeerName: String? = null,
    val remoteDecodedImagePath: String? = null,
    val remoteDecodedImageVersion: Long = 0L
)
