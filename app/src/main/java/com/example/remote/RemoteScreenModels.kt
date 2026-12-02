package com.example.remote

enum class RemoteTouchAction(val wireKey: String) {
    TAP("TAP"),
    LONG_PRESS("LONG_PRESS"),
    SWIPE("SWIPE"),
    GLOBAL_BACK("BACK"),
    GLOBAL_HOME("HOME"),
    GLOBAL_RECENTS("RECENTS"),
    GLOBAL_NOTIFICATIONS("NOTIFICATIONS"),
    GLOBAL_LOCK("LOCK"),
    VOLUME_UP("VOLUME_UP"),
    VOLUME_DOWN("VOLUME_DOWN"),
    VOLUME_MUTE("VOLUME_MUTE"),
    VOLUME_SET("VOLUME_SET");

    companion object {
        fun fromWireKey(key: String?): RemoteTouchAction? {
            return entries.firstOrNull { it.wireKey.equals(key, ignoreCase = true) }
        }
    }
}

enum class ScreenQualityPreset(
    val wireKey: String,
    val label: String,
    val wifiMaxLongSide: Int,
    val wifiJpegQuality: Int,
    val wifiMinIntervalMs: Long,
    val btMaxLongSide: Int,
    val btJpegQuality: Int,
    val btMinIntervalMs: Long
) {
    HD(
        wireKey = "HD",
        label = "HD Game",
        wifiMaxLongSide = 960,
        wifiJpegQuality = 76,
        wifiMinIntervalMs = 95L,
        btMaxLongSide = 480,
        btJpegQuality = 48,
        btMinIntervalMs = 260L
    ),
    BALANCED(
        wireKey = "BALANCED",
        label = "Balanced",
        wifiMaxLongSide = 720,
        wifiJpegQuality = 65,
        wifiMinIntervalMs = 125L,
        btMaxLongSide = 400,
        btJpegQuality = 42,
        btMinIntervalMs = 310L
    ),
    FAST(
        wireKey = "FAST",
        label = "Fast",
        wifiMaxLongSide = 540,
        wifiJpegQuality = 54,
        wifiMinIntervalMs = 140L,
        btMaxLongSide = 320,
        btJpegQuality = 36,
        btMinIntervalMs = 360L
    );

    companion object {
        fun fromWireKey(key: String?): ScreenQualityPreset {
            return entries.firstOrNull { it.wireKey.equals(key, ignoreCase = true) } ?: HD
        }
    }
}

data class RemoteTouchCommand(
    val action: RemoteTouchAction,
    val x1: Float = 0.5f,
    val y1: Float = 0.5f,
    val x2: Float = 0.5f,
    val y2: Float = 0.5f,
    val durationMs: Long = 180L,
    val volumePercent: Int = -1
)

data class RemoteScreenFrame(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val frameNumber: Long,
    val timestampMs: Long
) {
    val isLandscape: Boolean get() = width > height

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
    val isReceiverLocked: Boolean = false,
    val remoteScreenWidth: Int = 1080,
    val remoteScreenHeight: Int = 2400,
    val volumePercent: Int = 50,
    val isMuted: Boolean = false,
    val qualityPreset: ScreenQualityPreset = ScreenQualityPreset.HD,
    val latestFrame: RemoteScreenFrame? = null,
    val estimatedFps: Float = 0f,
    val adminRequestedShareAtMs: Long = 0L,
    val statusNote: String? = null
) {
    val isLandscape: Boolean
        get() = (latestFrame?.width ?: remoteScreenWidth) > (latestFrame?.height ?: remoteScreenHeight)
}

enum class RemoteAudioAction(val wireKey: String) {
    PLAY("PLAY"),
    PAUSE("PAUSE"),
    STOP("STOP");

    companion object {
        fun fromWireKey(key: String?): RemoteAudioAction? {
            return entries.firstOrNull { it.wireKey.equals(key, ignoreCase = true) }
        }
    }
}

data class RemoteAudioCommand(
    val action: RemoteAudioAction,
    val videoId: String = "",
    val label: String = "",
    val startSeconds: Int = 0,
    val endSeconds: Int = 0, // 0 means play until end of video
    val loopSegment: Boolean = false,
    val commandId: Long = System.currentTimeMillis()
)

data class SavedYouTubeAudioPart(
    val id: String,
    val title: String,
    val videoId: String,
    val sourceUrl: String,
    val startSeconds: Int,
    val endSeconds: Int, // 0 = end of video
    val loopSegment: Boolean,
    val createdAtMs: Long
)

object YouTubeUrlParser {
    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val WATCH_PARAM_REGEX = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    private val SHORT_PATH_REGEX = Regex(
        "(?:youtu\\.be/|youtube\\.com/(?:embed|shorts|live|v)/|youtube-nocookie\\.com/embed/)([A-Za-z0-9_-]{11})",
        RegexOption.IGNORE_CASE
    )
    private val TIME_PARAM_REGEX = Regex("[?&](?:t|start)=([0-9hmsHMS]+)")

    private val ALLOWED_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )

    fun extractVideoId(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (VIDEO_ID_REGEX.matches(trimmed)) return trimmed

        val normalized = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else if (
            trimmed.startsWith("youtube.com", ignoreCase = true) ||
            trimmed.startsWith("www.youtube.com", ignoreCase = true) ||
            trimmed.startsWith("m.youtube.com", ignoreCase = true) ||
            trimmed.startsWith("music.youtube.com", ignoreCase = true) ||
            trimmed.startsWith("youtu.be", ignoreCase = true)
        ) {
            "https://$trimmed"
        } else {
            return null
        }

        val uri = runCatching { java.net.URI(normalized) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in ALLOWED_HOSTS) return null

        WATCH_PARAM_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.let { id ->
            if (VIDEO_ID_REGEX.matches(id)) return id
        }
        SHORT_PATH_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.let { id ->
            if (VIDEO_ID_REGEX.matches(id)) return id
        }
        return null
    }

    /**
     * Extracts optional start time from a YouTube link (e.g., ?t=90 or ?t=1m30s).
     */
    fun extractStartSecondsFromUrl(rawInput: String): Int? {
        val token = TIME_PARAM_REGEX.find(rawInput)?.groupValues?.getOrNull(1) ?: return null
        token.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        var total = 0
        Regex("(\\d+)h", RegexOption.IGNORE_CASE).find(token)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it * 3600 }
        Regex("(\\d+)m", RegexOption.IGNORE_CASE).find(token)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it * 60 }
        Regex("(\\d+)s", RegexOption.IGNORE_CASE).find(token)?.groupValues?.get(1)?.toIntOrNull()?.let { total += it }
        return total.takeIf { it > 0 }
    }

    /**
     * Parses time input in either "MM:SS", "HH:MM:SS", or plain seconds ("95").
     */
    fun parseTimeToSeconds(raw: String): Int? {
        val clean = raw.trim()
        if (clean.isEmpty()) return 0
        if (clean.all { it.isDigit() }) {
            return clean.toIntOrNull()?.coerceAtLeast(0)
        }
        val parts = clean.split(":")
        return when (parts.size) {
            2 -> {
                val mins = parts[0].toIntOrNull() ?: return null
                val secs = parts[1].toIntOrNull() ?: return null
                if (mins < 0 || secs < 0 || secs >= 60) return null
                mins * 60 + secs
            }
            3 -> {
                val hrs = parts[0].toIntOrNull() ?: return null
                val mins = parts[1].toIntOrNull() ?: return null
                val secs = parts[2].toIntOrNull() ?: return null
                if (hrs < 0 || mins < 0 || mins >= 60 || secs < 0 || secs >= 60) return null
                hrs * 3600 + mins * 60 + secs
            }
            else -> null
        }
    }

    fun formatSeconds(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val hrs = safe / 3600
        val mins = (safe % 3600) / 60
        val secs = safe % 60
        return if (hrs > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
