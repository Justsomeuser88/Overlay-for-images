package com.example.remote

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class NamedVoiceClip(
    val id: String,
    val name: String,
    val filePath: String,
    val durationMs: Long,
    val isGhostFiltered: Boolean,
    val createdAtMs: Long
)

/**
 * Persistent on-device library for user-recorded Named Voice Clips that can be renamed,
 * previewed locally, deleted, or played directly on the paired phone anytime.
 */
class VoiceClipRepository(context: Context) {

    private val appContext = context.applicationContext
    private val clipsDir: File = File(appContext.filesDir, "named_voice_clips").apply {
        if (!exists()) mkdirs()
    }
    private val indexFile: File = File(clipsDir, "clips_index.json")

    private val _clips = MutableStateFlow<List<NamedVoiceClip>>(emptyList())
    val clips: StateFlow<List<NamedVoiceClip>> = _clips.asStateFlow()

    suspend fun reloadClips(): List<NamedVoiceClip> = withContext(Dispatchers.IO) {
        val loaded = readIndexFromDisk().filter { File(it.filePath).exists() }
        _clips.value = loaded
        loaded
    }

    suspend fun saveClip(
        name: String,
        wavBytes: ByteArray,
        durationMs: Long,
        isGhostFiltered: Boolean
    ): Result<NamedVoiceClip> = withContext(Dispatchers.IO) {
        runCatching {
            if (!clipsDir.exists()) clipsDir.mkdirs()
            val cleanName = name.trim().take(48).ifBlank {
                "Voice Clip ${_clips.value.size + 1}"
            }
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val outFile = File(clipsDir, "clip_${id}.wav")
            FileOutputStream(outFile).use { fos ->
                fos.write(wavBytes)
                fos.flush()
            }

            val clip = NamedVoiceClip(
                id = id,
                name = cleanName,
                filePath = outFile.absolutePath,
                durationMs = durationMs,
                isGhostFiltered = isGhostFiltered,
                createdAtMs = now
            )

            val updated = listOf(clip) + readIndexFromDisk().filter { File(it.filePath).exists() }
            writeIndexToDisk(updated)
            _clips.value = updated
            clip
        }
    }

    suspend fun renameClip(id: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = newName.trim().take(48)
            if (clean.isBlank()) throw IllegalArgumentException("Clip name cannot be empty.")
            val updated = readIndexFromDisk()
                .filter { File(it.filePath).exists() }
                .map { if (it.id == id) it.copy(name = clean) else it }
            writeIndexToDisk(updated)
            _clips.value = updated
        }
    }

    suspend fun deleteClip(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val current = readIndexFromDisk()
            current.firstOrNull { it.id == id }?.let { clip ->
                runCatching { File(clip.filePath).delete() }
            }
            val updated = current.filter { it.id != id && File(it.filePath).exists() }
            writeIndexToDisk(updated)
            _clips.value = updated
        }
    }

    suspend fun readClipAsBase64(clip: NamedVoiceClip): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(clip.filePath)
            if (!file.exists() || file.length() <= 44L) {
                throw IllegalStateException("Audio file for \"${clip.name}\" is missing.")
            }
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }
    }

    private fun readIndexFromDisk(): List<NamedVoiceClip> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val text = indexFile.readText(Charsets.UTF_8)
            val arr = JSONArray(text)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    val filePath = obj.optString("filePath")
                    if (id.isNotBlank() && filePath.isNotBlank()) {
                        add(
                            NamedVoiceClip(
                                id = id,
                                name = name.ifBlank { "Voice Clip" },
                                filePath = filePath,
                                durationMs = obj.optLong("durationMs", 0L),
                                isGhostFiltered = obj.optBoolean("isGhostFiltered", false),
                                createdAtMs = obj.optLong("createdAtMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndexToDisk(clips: List<NamedVoiceClip>) {
        val arr = JSONArray()
        clips.forEach { clip ->
            arr.put(
                JSONObject().apply {
                    put("id", clip.id)
                    put("name", clip.name)
                    put("filePath", clip.filePath)
                    put("durationMs", clip.durationMs)
                    put("isGhostFiltered", clip.isGhostFiltered)
                    put("createdAtMs", clip.createdAtMs)
                }
            )
        }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }
}
