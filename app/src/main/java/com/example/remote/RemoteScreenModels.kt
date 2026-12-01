package com.example.remote

enum class RemoteTouchAction(val wireKey: String) {
    TAP("TAP"),
    LONG_PRESS("LONG_PRESS"),
    SWIPE("SWIPE"),
    GLOBAL_BACK("BACK"),
    GLOBAL_HOME("HOME"),
    GLOBAL_RECENTS("RECENTS"),
    GLOBAL_NOTIFICATIONS("NOTIFICATIONS"),
    GLOBAL_LOCK("LOCK");

    companion object {
        fun fromWireKey(key: String?): RemoteTouchAction? {
            return entries.firstOrNull { it.wireKey.equals(key, ignoreCase = true) }
        }
    }
}

data class RemoteTouchCommand(
    val action: RemoteTouchAction,
    val x1: Float = 0.5f,
    val y1: Float = 0.5f,
    val x2: Float = 0.5f,
    val y2: Float = 0.5f,
    val durationMs: Long = 180L
)

data class RemoteScreenFrame(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val frameNumber: Long,
    val timestampMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteScreenFrame) return false
        return frameNumber == other.frameNumber &&
            timestampMs == other.timestampMs &&
            width == other.width &&
            height == other.height
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + frameNumber.hashCode()
        result = 31 * result + timestampMs.hashCode()
        return result
    }
}

data class RemoteScreenLiveState(
    val isReceiverSharing: Boolean = false,
    val isReceiverTouchReady: Boolean = false,
    val remoteScreenWidth: Int = 1080,
    val remoteScreenHeight: Int = 2400,
    val latestFrame: RemoteScreenFrame? = null,
    val estimatedFps: Float = 0f,
    val adminRequestedShareAtMs: Long = 0L,
    val statusNote: String? = null
)
