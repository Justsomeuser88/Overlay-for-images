package com.example.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RemoteRole(val label: String) {
    NONE("Not Connected"),
    ADMIN("Admin (Controller)"),
    RECEIVER("Receiver (Target)");

    companion object {
        fun fromName(raw: String?): RemoteRole =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

@Keep
@IgnoreExtraProperties
data class RemoteRoom(
    @DocumentId val id: String = "",
    val adminUid: String = "",
    val adminDeviceName: String = "",
    val receiverUid: String = "",
    val receiverDeviceName: String = "",
    val status: String = STATUS_WAITING,
    val overlayActive: Boolean = false,
    val imageBase64: String = "",
    val imageVersion: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val STATUS_WAITING = "waiting"
        const val STATUS_CONNECTED = "connected"
        const val STATUS_DISCONNECTED = "disconnected"
    }

    val isWaiting: Boolean
        get() = status == STATUS_WAITING

    val isConnected: Boolean
        get() = status == STATUS_CONNECTED

    val isDisconnected: Boolean
        get() = status == STATUS_DISCONNECTED

    val hasRemoteImage: Boolean
        get() = imageBase64.isNotBlank() && imageVersion > 0L
}

sealed interface RemoteRoomState {
    data object Idle : RemoteRoomState
    data object Loading : RemoteRoomState
    data class Active(val room: RemoteRoom) : RemoteRoomState
    data class Error(val message: String) : RemoteRoomState
}
