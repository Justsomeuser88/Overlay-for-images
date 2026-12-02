package com.example.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Local persistent storage for saved YouTube audio links and their specific Start/End parts.
 */
class YouTubeAudioRepository(context: Context) {

    private val indexFile = File(context.applicationContext.filesDir, "youtube_audio_parts.json")

    private val _savedParts = MutableStateFlow<List<SavedYouTubeAudioPart>>(emptyList())
    val savedParts: StateFlow<List<SavedYouTubeAudioPart>> = _savedParts.asStateFlow()

    suspend fun reload(): List<SavedYouTubeAudioPart> = withContext(Dispatchers.IO) {
        val list = readFromDisk()
        _savedParts.value = list
        list
    }

    suspend fun savePart(
        title: String,
        videoId: String,
        sourceUrl: String,
        startSeconds: Int,
        endSeconds: Int,
        loopSegment: Boolean
    ): Result<SavedYouTubeAudioPart> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = title.trim().take(54).ifBlank { "YouTube Audio (${videoId.take(6)})" }
            val item = SavedYouTubeAudioPart(
                id = UUID.randomUUID().toString(),
                title = cleanTitle,
                videoId = videoId,
                sourceUrl = sourceUrl.trim().ifBlank { "https://youtu.be/$videoId" },
                startSeconds = startSeconds.coerceAtLeast(0),
                endSeconds = if (endSeconds > startSeconds) endSeconds else 0,
                loopSegment = loopSegment,
                createdAtMs = System.currentTimeMillis()
            )
            val updated = listOf(item) + readFromDisk()
            writeToDisk(updated)
            _savedParts.value = updated
            item
        }
    }

    suspend fun deletePart(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val updated = readFromDisk().filter { it.id != id }
            writeToDisk(updated)
            _savedParts.value = updated
        }
    }

    private fun readFromDisk(): List<SavedYouTubeAudioPart> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val videoId = o.optString("videoId")
                    if (id.isNotBlank() && YouTubeUrlParser.extractVideoId(videoId) != null) {
                        add(
                            SavedYouTubeAudioPart(
                                id = id,
                                title = o.optString("title", "YouTube Audio"),
                                videoId = videoId,
                                sourceUrl = o.optString("sourceUrl", "https://youtu.be/$videoId"),
                                startSeconds = o.optInt("startSeconds", 0).coerceAtLeast(0),
                                endSeconds = o.optInt("endSeconds", 0).coerceAtLeast(0),
                                loopSegment = o.optBoolean("loopSegment", false),
                                createdAtMs = o.optLong("createdAtMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeToDisk(items: List<SavedYouTubeAudioPart>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("videoId", item.videoId)
                    put("sourceUrl", item.sourceUrl)
                    put("startSeconds", item.startSeconds)
                    put("endSeconds", item.endSeconds)
                    put("loopSegment", item.loopSegment)
                    put("createdAtMs", item.createdAtMs)
                }
            )
        }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }
}
