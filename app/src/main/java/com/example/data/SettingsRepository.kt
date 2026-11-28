package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File

private val Context.overlayPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "veilcast_overlay_prefs"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val MASTER_ENABLED = booleanPreferencesKey("master_enabled")
        val BACKGROUND_RUNNING = booleanPreferencesKey("background_running_enabled")
        val RESUME_ON_BOOT = booleanPreferencesKey("resume_on_boot")
        val SCHEDULED_POPUP_ENABLED = booleanPreferencesKey("scheduled_popup_enabled")
        val INTERVAL_MINUTES = intPreferencesKey("interval_minutes")
        val DURATION_SECONDS = intPreferencesKey("duration_seconds")
        val IMAGE_SIZE_FRACTION = floatPreferencesKey("image_size_fraction")
        val IMAGE_OPACITY = floatPreferencesKey("image_opacity")
        val IMAGE_POSITION = stringPreferencesKey("image_position")
        val VERTICAL_OFFSET = floatPreferencesKey("vertical_offset_fraction")
        val CORNER_RADIUS_DP = intPreferencesKey("corner_radius_dp")
        val SHOW_COUNTDOWN_BADGE = booleanPreferencesKey("show_countdown_badge")
        val INSTAGRAM_ENABLED = booleanPreferencesKey("instagram_enabled")
        val YOUTUBE_ENABLED = booleanPreferencesKey("youtube_enabled")
        val FACEBOOK_ENABLED = booleanPreferencesKey("facebook_enabled")
        val IMAGE_FILE_PATH = stringPreferencesKey("image_file_path")
        val IMAGE_UPDATED_AT = longPreferencesKey("image_updated_at")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val REMOTE_ROLE = stringPreferencesKey("remote_role")
        val REMOTE_TRANSPORT = stringPreferencesKey("remote_transport")
        val REMOTE_ROOM_CODE = stringPreferencesKey("remote_room_code")
        val REMOTE_TARGET_HOST = stringPreferencesKey("remote_target_host")
        val REMOTE_TARGET_PORT = intPreferencesKey("remote_target_port")
        val REMOTE_TARGET_BT_ADDRESS = stringPreferencesKey("remote_target_bt_address")
        val REMOTE_TARGET_BT_NAME = stringPreferencesKey("remote_target_bt_name")
        val REMOTE_ADMIN_IMAGE_PATH = stringPreferencesKey("remote_admin_image_path")
        val REMOTE_ADMIN_IMAGE_UPDATED_AT = longPreferencesKey("remote_admin_image_updated_at")
    }

    val settingsFlow: Flow<OverlaySettings> = context.overlayPreferencesDataStore.data.map { prefs ->
        val rawPath = prefs[Keys.IMAGE_FILE_PATH]
        val validPath = if (!rawPath.isNullOrBlank() && File(rawPath).exists()) rawPath else null
        val rawRemoteAdminPath = prefs[Keys.REMOTE_ADMIN_IMAGE_PATH]
        val validRemoteAdminPath = if (!rawRemoteAdminPath.isNullOrBlank() && File(rawRemoteAdminPath).exists()) {
            rawRemoteAdminPath
        } else {
            null
        }
        OverlaySettings(
            masterEnabled = prefs[Keys.MASTER_ENABLED] ?: false,
            backgroundRunningEnabled = prefs[Keys.BACKGROUND_RUNNING] ?: true,
            resumeOnBoot = prefs[Keys.RESUME_ON_BOOT] ?: false,
            scheduledPopupEnabled = prefs[Keys.SCHEDULED_POPUP_ENABLED] ?: true,
            intervalMinutes = (prefs[Keys.INTERVAL_MINUTES] ?: 10).coerceIn(1, 60),
            durationSeconds = (prefs[Keys.DURATION_SECONDS] ?: 10).coerceIn(3, 60),
            imageSizeFraction = (prefs[Keys.IMAGE_SIZE_FRACTION] ?: 0.72f).coerceIn(0.25f, 0.95f),
            imageOpacity = (prefs[Keys.IMAGE_OPACITY] ?: 0.92f).coerceIn(0.15f, 1.0f),
            imagePosition = OverlayPosition.fromName(prefs[Keys.IMAGE_POSITION]),
            verticalOffsetFraction = (prefs[Keys.VERTICAL_OFFSET] ?: 0f).coerceIn(-0.35f, 0.35f),
            cornerRadiusDp = (prefs[Keys.CORNER_RADIUS_DP] ?: 20).coerceIn(0, 32),
            showCountdownBadge = prefs[Keys.SHOW_COUNTDOWN_BADGE] ?: true,
            instagramEnabled = prefs[Keys.INSTAGRAM_ENABLED] ?: true,
            youtubeEnabled = prefs[Keys.YOUTUBE_ENABLED] ?: true,
            facebookEnabled = prefs[Keys.FACEBOOK_ENABLED] ?: true,
            imageFilePath = validPath,
            imageUpdatedAt = prefs[Keys.IMAGE_UPDATED_AT] ?: 0L,
            themeMode = AppThemeMode.fromName(prefs[Keys.THEME_MODE]),
            remoteRole = com.example.remote.RemoteRole.fromName(prefs[Keys.REMOTE_ROLE]),
            remoteTransport = com.example.remote.RemoteTransport.fromName(prefs[Keys.REMOTE_TRANSPORT]),
            remoteRoomCode = prefs[Keys.REMOTE_ROOM_CODE] ?: "",
            remoteTargetHost = prefs[Keys.REMOTE_TARGET_HOST] ?: "",
            remoteTargetPort = prefs[Keys.REMOTE_TARGET_PORT] ?: com.example.remote.RemoteProtocol.DEFAULT_TCP_PORT,
            remoteTargetBtAddress = prefs[Keys.REMOTE_TARGET_BT_ADDRESS] ?: "",
            remoteTargetBtName = prefs[Keys.REMOTE_TARGET_BT_NAME] ?: "",
            remoteAdminImagePath = validRemoteAdminPath,
            remoteAdminImageUpdatedAt = prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT] ?: 0L
        )
    }

    suspend fun getCurrentSettings(): OverlaySettings = settingsFlow.first()

    suspend fun setMasterEnabled(enabled: Boolean) {
        context.overlayPreferencesDataStore.edit { it[Keys.MASTER_ENABLED] = enabled }
    }

    suspend fun setBackgroundRunningEnabled(enabled: Boolean) {
        context.overlayPreferencesDataStore.edit { it[Keys.BACKGROUND_RUNNING] = enabled }
    }

    suspend fun setResumeOnBoot(enabled: Boolean) {
        context.overlayPreferencesDataStore.edit { it[Keys.RESUME_ON_BOOT] = enabled }
    }

    suspend fun setScheduledPopupEnabled(enabled: Boolean) {
        context.overlayPreferencesDataStore.edit { it[Keys.SCHEDULED_POPUP_ENABLED] = enabled }
    }

    suspend fun setIntervalMinutes(minutes: Int) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.INTERVAL_MINUTES] = minutes.coerceIn(1, 60)
        }
    }

    suspend fun setDurationSeconds(seconds: Int) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.DURATION_SECONDS] = seconds.coerceIn(3, 60)
        }
    }

    suspend fun setImageSizeFraction(fraction: Float) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.IMAGE_SIZE_FRACTION] = fraction.coerceIn(0.25f, 0.95f)
        }
    }

    suspend fun setImageOpacity(opacity: Float) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.IMAGE_OPACITY] = opacity.coerceIn(0.15f, 1.0f)
        }
    }

    suspend fun setImagePosition(position: OverlayPosition) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.IMAGE_POSITION] = position.name
        }
    }

    suspend fun setVerticalOffsetFraction(offset: Float) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.VERTICAL_OFFSET] = offset.coerceIn(-0.35f, 0.35f)
        }
    }

    suspend fun setCornerRadiusDp(radiusDp: Int) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.CORNER_RADIUS_DP] = radiusDp.coerceIn(0, 32)
        }
    }

    suspend fun setShowCountdownBadge(show: Boolean) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.SHOW_COUNTDOWN_BADGE] = show
        }
    }

    suspend fun setSocialAppEnabled(app: SocialApp, enabled: Boolean) {
        context.overlayPreferencesDataStore.edit { prefs ->
            when (app) {
                SocialApp.INSTAGRAM -> prefs[Keys.INSTAGRAM_ENABLED] = enabled
                SocialApp.YOUTUBE -> prefs[Keys.YOUTUBE_ENABLED] = enabled
                SocialApp.FACEBOOK -> prefs[Keys.FACEBOOK_ENABLED] = enabled
            }
        }
    }

    suspend fun setImageFile(path: String?, updatedAt: Long) {
        context.overlayPreferencesDataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(Keys.IMAGE_FILE_PATH)
                prefs[Keys.IMAGE_UPDATED_AT] = 0L
                prefs[Keys.MASTER_ENABLED] = false
            } else {
                prefs[Keys.IMAGE_FILE_PATH] = path
                prefs[Keys.IMAGE_UPDATED_AT] = updatedAt
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.overlayPreferencesDataStore.edit {
            it[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setRemoteAdminSession(
        transport: com.example.remote.RemoteTransport,
        pinCode: String
    ) {
        context.overlayPreferencesDataStore.edit { prefs ->
            prefs[Keys.REMOTE_ROLE] = com.example.remote.RemoteRole.ADMIN.name
            prefs[Keys.REMOTE_TRANSPORT] = transport.name
            prefs[Keys.REMOTE_ROOM_CODE] = pinCode
            prefs[Keys.REMOTE_TARGET_HOST] = ""
            prefs[Keys.REMOTE_TARGET_PORT] = com.example.remote.RemoteProtocol.DEFAULT_TCP_PORT
            prefs[Keys.REMOTE_TARGET_BT_ADDRESS] = ""
            prefs[Keys.REMOTE_TARGET_BT_NAME] = ""
        }
    }

    suspend fun setRemoteReceiverWifiSession(
        host: String,
        port: Int,
        pinCode: String
    ) {
        context.overlayPreferencesDataStore.edit { prefs ->
            prefs[Keys.REMOTE_ROLE] = com.example.remote.RemoteRole.RECEIVER.name
            prefs[Keys.REMOTE_TRANSPORT] = com.example.remote.RemoteTransport.WIFI_HOTSPOT.name
            prefs[Keys.REMOTE_ROOM_CODE] = pinCode
            prefs[Keys.REMOTE_TARGET_HOST] = host.trim()
            prefs[Keys.REMOTE_TARGET_PORT] = port
            prefs[Keys.REMOTE_TARGET_BT_ADDRESS] = ""
            prefs[Keys.REMOTE_TARGET_BT_NAME] = ""
        }
    }

    suspend fun setRemoteReceiverBluetoothSession(
        btAddress: String,
        btName: String,
        pinCode: String
    ) {
        context.overlayPreferencesDataStore.edit { prefs ->
            prefs[Keys.REMOTE_ROLE] = com.example.remote.RemoteRole.RECEIVER.name
            prefs[Keys.REMOTE_TRANSPORT] = com.example.remote.RemoteTransport.BLUETOOTH.name
            prefs[Keys.REMOTE_ROOM_CODE] = pinCode
            prefs[Keys.REMOTE_TARGET_HOST] = ""
            prefs[Keys.REMOTE_TARGET_PORT] = com.example.remote.RemoteProtocol.DEFAULT_TCP_PORT
            prefs[Keys.REMOTE_TARGET_BT_ADDRESS] = btAddress.trim()
            prefs[Keys.REMOTE_TARGET_BT_NAME] = btName.trim()
        }
    }

    suspend fun setRemoteAdminImage(path: String?, updatedAt: Long) {
        context.overlayPreferencesDataStore.edit { prefs ->
            if (path.isNullOrBlank()) {
                prefs.remove(Keys.REMOTE_ADMIN_IMAGE_PATH)
                prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT] = 0L
            } else {
                prefs[Keys.REMOTE_ADMIN_IMAGE_PATH] = path
                prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT] = updatedAt
            }
        }
    }

    suspend fun clearRemoteSession() {
        context.overlayPreferencesDataStore.edit { prefs ->
            prefs[Keys.REMOTE_ROLE] = com.example.remote.RemoteRole.NONE.name
            prefs[Keys.REMOTE_ROOM_CODE] = ""
            prefs[Keys.REMOTE_TARGET_HOST] = ""
            prefs[Keys.REMOTE_TARGET_PORT] = com.example.remote.RemoteProtocol.DEFAULT_TCP_PORT
            prefs[Keys.REMOTE_TARGET_BT_ADDRESS] = ""
            prefs[Keys.REMOTE_TARGET_BT_NAME] = ""
            prefs.remove(Keys.REMOTE_ADMIN_IMAGE_PATH)
            prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT] = 0L
        }
    }

    suspend fun resetSettings(clearImage: Boolean) {
        context.overlayPreferencesDataStore.edit { prefs ->
            val preservedPath = prefs[Keys.IMAGE_FILE_PATH]
            val preservedUpdated = prefs[Keys.IMAGE_UPDATED_AT]
            val preservedRemoteRole = prefs[Keys.REMOTE_ROLE]
            val preservedRemoteTransport = prefs[Keys.REMOTE_TRANSPORT]
            val preservedRemoteCode = prefs[Keys.REMOTE_ROOM_CODE]
            val preservedRemoteHost = prefs[Keys.REMOTE_TARGET_HOST]
            val preservedRemotePort = prefs[Keys.REMOTE_TARGET_PORT]
            val preservedRemoteBtAddr = prefs[Keys.REMOTE_TARGET_BT_ADDRESS]
            val preservedRemoteBtName = prefs[Keys.REMOTE_TARGET_BT_NAME]
            val preservedRemoteImg = prefs[Keys.REMOTE_ADMIN_IMAGE_PATH]
            val preservedRemoteImgTs = prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT]
            prefs.clear()
            if (!clearImage && !preservedPath.isNullOrBlank()) {
                prefs[Keys.IMAGE_FILE_PATH] = preservedPath
                prefs[Keys.IMAGE_UPDATED_AT] = preservedUpdated ?: System.currentTimeMillis()
            }
            if (!preservedRemoteRole.isNullOrBlank() && !preservedRemoteCode.isNullOrBlank()) {
                prefs[Keys.REMOTE_ROLE] = preservedRemoteRole
                if (!preservedRemoteTransport.isNullOrBlank()) prefs[Keys.REMOTE_TRANSPORT] = preservedRemoteTransport
                prefs[Keys.REMOTE_ROOM_CODE] = preservedRemoteCode
                if (!preservedRemoteHost.isNullOrBlank()) prefs[Keys.REMOTE_TARGET_HOST] = preservedRemoteHost
                if (preservedRemotePort != null) prefs[Keys.REMOTE_TARGET_PORT] = preservedRemotePort
                if (!preservedRemoteBtAddr.isNullOrBlank()) prefs[Keys.REMOTE_TARGET_BT_ADDRESS] = preservedRemoteBtAddr
                if (!preservedRemoteBtName.isNullOrBlank()) prefs[Keys.REMOTE_TARGET_BT_NAME] = preservedRemoteBtName
                if (!preservedRemoteImg.isNullOrBlank()) {
                    prefs[Keys.REMOTE_ADMIN_IMAGE_PATH] = preservedRemoteImg
                    prefs[Keys.REMOTE_ADMIN_IMAGE_UPDATED_AT] = preservedRemoteImgTs ?: 0L
                }
            }
        }
    }
}
