package com.example.remote

import android.os.Build

enum class RemoteRole {
    NONE,
    ADMIN,
    RECEIVER;

    companion object {
        fun fromName(raw: String?): RemoteRole =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class RemoteTransport(val label: String) {
    WIFI_HOTSPOT("Wi-Fi / Hotspot"),
    BLUETOOTH("Bluetooth");

    companion object {
        fun fromName(raw: String?): RemoteTransport =
            entries.firstOrNull { it.name == raw } ?: WIFI_HOTSPOT
    }
}

data class DiscoveredAdminHost(
    val deviceName: String,
    val hostAddress: String,
    val port: Int,
    val lastSeenMs: Long
)

data class PairedBluetoothDevice(
    val name: String,
    val address: String
)

data class RemoteLiveState(
    val role: RemoteRole = RemoteRole.NONE,
    val transport: RemoteTransport = RemoteTransport.WIFI_HOTSPOT,
    val pinCode: String = "",
    val isServerListening: Boolean = false,
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val peerDeviceName: String = "",
    val localIpAddresses: List<String> = emptyList(),
    val localPort: Int = RemoteProtocol.DEFAULT_TCP_PORT,
    val targetHost: String = "",
    val targetBluetoothAddress: String = "",
    val targetBluetoothName: String = "",
    val overlayActive: Boolean = false,
    val hasImage: Boolean = false,
    val imageVersion: Long = 0L,
    val statusText: String = "",
    val lastError: String? = null
)

object RemoteProtocol {
    const val DEFAULT_TCP_PORT = 45871
    const val DISCOVERY_UDP_PORT = 45872
    const val BLUETOOTH_SERVICE_NAME = "OverlayRemoteControl"
    const val BLUETOOTH_UUID_STRING = "8d9f4b6c-7c4e-4e7e-9c9c-3a1e5b2d4f10"
    const val DISCOVERY_MAGIC = "OVERLAY_ADMIN_V1"

    fun currentDeviceDisplayName(): String {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val combined = when {
            model.isBlank() -> "Android Phone"
            manufacturer.isBlank() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        }
        return combined.take(48).ifBlank { "Android Phone" }
    }
}
