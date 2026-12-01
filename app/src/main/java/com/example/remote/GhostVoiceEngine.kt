package com.example.remote

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

enum class VoiceRecordingStatus {
    IDLE,
    RECORDING,
    PAUSED,
    PROCESSING
}

data class ProcessedGhostClip(
    val wavFilePath: String,
    val audioBase64: String,
    val durationMs: Long,
    val createdAtMs: Long
)

object GhostVoiceAudioHelper {
    const val CAPTURE_SAMPLE_RATE = 16_000
    const val OUTPUT_SAMPLE_RATE = 12_000
    const val MAX_RECORDING_SECONDS = 45

    fun hasRecordAudioPermission(context: Context): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    /**
     * Transforms raw 16-bit mono PCM (at CAPTURE_SAMPLE_RATE) into a haunting,
     * atmospheric Ghost Voice WAV (at OUTPUT_SAMPLE_RATE) with:
     *  - Sub-bass rumble cleanup (high-pass)
     *  - Deep eerie pitch-down shift (~0.78x)
     *  - Subtle floating phantom tremolo shimmer (5.2 Hz)
     *  - Multi-tap cavernous ghost echo / reverb with 1.15s fading tail
     *  - Auto-normalization + soft limiter for loud, crisp phone playback
     */
    fun applyGhostFilterToWavBytes(
        rawPcm16: ShortArray,
        inputSampleRate: Int = CAPTURE_SAMPLE_RATE,
        outputSampleRate: Int = OUTPUT_SAMPLE_RATE
    ): Pair<ByteArray, Long> {
        if (rawPcm16.isEmpty()) {
            return wrapPcmAsWav(ShortArray(0), outputSampleRate) to 0L
        }

        // 1. Convert to normalized float [-1, 1] and apply gentle high-pass (~90 Hz) to remove mic rumble
        val hp = FloatArray(rawPcm16.size)
        val rc = 1.0f / (2.0f * PI.toFloat() * 90f)
        val dt = 1.0f / inputSampleRate.toFloat()
        val alpha = rc / (rc + dt)
        var prevIn = 0f
        var prevOut = 0f
        for (i in rawPcm16.indices) {
            val x = rawPcm16[i] / 32768f
            val y = alpha * (prevOut + x - prevIn)
            hp[i] = y
            prevIn = x
            prevOut = y
        }

        // 2. Pitch-down + resample from inputSampleRate to outputSampleRate
        //    step < (inputSampleRate / outputSampleRate) lowers pitch & slightly slows for eerie phantom cadence
        val pitchFactor = 0.78f
        val step = (inputSampleRate.toFloat() / outputSampleRate.toFloat()) * pitchFactor
        val pitchedLength = max(1, ((hp.size - 1) / step).toInt())
        val pitched = FloatArray(pitchedLength)
        for (i in 0 until pitchedLength) {
            val srcPos = i * step
            val idx = srcPos.toInt().coerceIn(0, hp.size - 1)
            val nextIdx = (idx + 1).coerceAtMost(hp.size - 1)
            val frac = srcPos - idx
            val sample = hp[idx] * (1f - frac) + hp[nextIdx] * frac

            // 3. Subtle phantom vocal shimmer / eerie tremolo (5.2 Hz)
            val t = i.toFloat() / outputSampleRate.toFloat()
            val shimmer = 0.85f + 0.15f * sin(2.0 * PI * 5.2 * t).toFloat()
            // Subtle haunting undertone harmonic
            val subTone = 0.08f * sin(2.0 * PI * 68.0 * t).toFloat() * abs(sample)
            pitched[i] = sample * shimmer + subTone
        }

        // 4. Multi-tap cavernous ghost echo + reverb tail (1.15s decay tail)
        val tailSamples = (outputSampleRate * 1.15f).toInt()
        val wet = FloatArray(pitchedLength + tailSamples)
        for (i in pitched.indices) {
            wet[i] = pitched[i]
        }

        // Feed-forward multi-tap eerie reflections + mathematically stable (0.42 < 1.0) darkened cavernous feedback
        val tapDelaysMs = intArrayOf(95, 185, 315, 470)
        val tapGains = floatArrayOf(0.42f, 0.30f, 0.21f, 0.14f)
        val tapDelaysSamples = IntArray(tapDelaysMs.size) { k ->
            (outputSampleRate * tapDelaysMs[k] / 1000f).toInt().coerceAtLeast(1)
        }
        val fbDelaySamples = (outputSampleRate * 0.235f).toInt().coerceAtLeast(1)
        val fbBuffer = FloatArray(wet.size)
        val echoed = FloatArray(wet.size)
        var fbLp = 0f
        for (i in wet.indices) {
            var reflectionSum = 0f
            for (k in tapDelaysSamples.indices) {
                val delayIdx = i - tapDelaysSamples[k]
                if (delayIdx >= 0) {
                    reflectionSum += wet[delayIdx] * tapGains[k]
                }
            }
            val fbSrc = if (i >= fbDelaySamples) fbBuffer[i - fbDelaySamples] else 0f
            fbLp = fbLp * 0.42f + fbSrc * 0.58f
            val fbOut = (wet[i] * 0.55f + fbLp * 0.42f).coerceIn(-3f, 3f)
            fbBuffer[i] = fbOut
            echoed[i] = wet[i] * 0.85f + reflectionSum * 0.65f + fbLp * 0.36f
        }

        // 5. Smooth fade-out on final 140ms so playback never clicks
        val fadeSamples = min(echoed.size, (outputSampleRate * 0.14f).toInt())
        for (i in 0 until fadeSamples) {
            val pos = echoed.size - fadeSamples + i
            val env = 1f - (i.toFloat() / fadeSamples.toFloat())
            echoed[pos] *= env
        }

        // 6. Auto-normalize peak + soft tanh limiter so Ghost Voice is loud and clear without harsh clipping
        var peak = 0.001f
        for (v in echoed) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val targetGain = (1.15f / peak).coerceAtMost(7.5f)
        val finalPcm = ShortArray(echoed.size)
        for (i in echoed.indices) {
            val limited = tanh((echoed[i] * targetGain).toDouble()).toFloat()
            finalPcm[i] = (limited * 31_000f).roundToInt().coerceIn(-32767, 32767).toShort()
        }

        val wavBytes = wrapPcmAsWav(finalPcm, outputSampleRate)
        val durationMs = (finalPcm.size * 1000L) / outputSampleRate
        return wavBytes to durationMs
    }

    /**
     * Cleans and normalizes raw 16-bit mono PCM into a crisp, clear Normal Voice WAV
     * with rumble cleanup, gentle edge fades, and loud auto-leveling for clear phone playback.
     */
    fun applyNormalVoiceToWavBytes(
        rawPcm16: ShortArray,
        sampleRate: Int = CAPTURE_SAMPLE_RATE
    ): Pair<ByteArray, Long> {
        if (rawPcm16.isEmpty()) {
            return wrapPcmAsWav(ShortArray(0), sampleRate) to 0L
        }

        // 1. Gentle 75 Hz high-pass to clear mic handling rumble
        val hp = FloatArray(rawPcm16.size)
        val rc = 1.0f / (2.0f * PI.toFloat() * 75f)
        val dt = 1.0f / sampleRate.toFloat()
        val alpha = rc / (rc + dt)
        var prevIn = 0f
        var prevOut = 0f
        var peak = 0.001f
        for (i in rawPcm16.indices) {
            val x = rawPcm16[i] / 32768f
            val y = alpha * (prevOut + x - prevIn)
            hp[i] = y
            prevIn = x
            prevOut = y
            val a = abs(y)
            if (a > peak) peak = a
        }

        // 2. Gentle 20ms fade-in & 40ms fade-out so playback never clicks
        val fadeIn = min(hp.size / 4, (sampleRate * 0.02f).toInt())
        for (i in 0 until fadeIn) {
            hp[i] *= (i.toFloat() / fadeIn.toFloat())
        }
        val fadeOut = min(hp.size / 3, (sampleRate * 0.04f).toInt())
        for (i in 0 until fadeOut) {
            val pos = hp.size - fadeOut + i
            hp[pos] *= (1f - i.toFloat() / fadeOut.toFloat())
        }

        // 3. Auto-level with soft limiter for clear playback
        val gain = (0.95f / peak).coerceAtMost(6.0f)
        val finalPcm = ShortArray(hp.size)
        for (i in hp.indices) {
            val limited = tanh((hp[i] * gain).toDouble()).toFloat()
            finalPcm[i] = (limited * 31_000f).roundToInt().coerceIn(-32767, 32767).toShort()
        }

        val wavBytes = wrapPcmAsWav(finalPcm, sampleRate)
        val durationMs = (finalPcm.size * 1000L) / sampleRate
        return wavBytes to durationMs
    }

    private fun wrapPcmAsWav(pcm16: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = pcm16.size * 2
        val totalSize = 36 + dataSize
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // AudioFormat = 1 (PCM)
        header.putShort(1) // NumChannels = 1 (Mono)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // ByteRate = SampleRate * NumChannels * BitsPerSample/8
        header.putShort(2) // BlockAlign = NumChannels * BitsPerSample/8
        header.putShort(16) // BitsPerSample = 16
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        val out = ByteArray(44 + dataSize)
        System.arraycopy(header.array(), 0, out, 0, 44)
        var offset = 44
        for (sample in pcm16) {
            val s = sample.toInt()
            out[offset++] = (s and 0xFF).toByte()
            out[offset++] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }
}

class GhostVoiceRecorder(private val context: Context) {

    companion object {
        private const val TAG = "GhostVoiceRecorder"
        private const val VOICE_DIR = "ghost_voice_clips"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bufferLock = Any()

    private val _status = MutableStateFlow(VoiceRecordingStatus.IDLE)
    val status: StateFlow<VoiceRecordingStatus> = _status.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private var pcmStream = ByteArrayOutputStream()
    private var captureJob: Job? = null

    @Volatile
    private var activeAudioRecord: AudioRecord? = null

    fun hasRecordedSamples(): Boolean = synchronized(bufferLock) { pcmStream.size() > 0 }

    @SuppressLint("MissingPermission")
    fun startNewRecording(onMaxDurationReached: () -> Unit = {}): Result<Unit> {
        if (!GhostVoiceAudioHelper.hasRecordAudioPermission(context)) {
            return Result.failure(SecurityException("Microphone permission is required to record voice."))
        }
        stopCaptureHardware()
        synchronized(bufferLock) {
            pcmStream = ByteArrayOutputStream()
        }
        _elapsedMs.value = 0L
        _amplitude.value = 0f
        return startCaptureInternal(onMaxDurationReached)
    }

    @SuppressLint("MissingPermission")
    fun resumeRecording(onMaxDurationReached: () -> Unit = {}): Result<Unit> {
        if (_status.value != VoiceRecordingStatus.PAUSED) {
            return Result.success(Unit)
        }
        if (!GhostVoiceAudioHelper.hasRecordAudioPermission(context)) {
            return Result.failure(SecurityException("Microphone permission is required to resume recording."))
        }
        return startCaptureInternal(onMaxDurationReached)
    }

    fun pauseRecording() {
        if (_status.value != VoiceRecordingStatus.RECORDING) return
        stopCaptureHardware()
        _amplitude.value = 0f
        _status.value = if (hasRecordedSamples()) VoiceRecordingStatus.PAUSED else VoiceRecordingStatus.IDLE
    }

    fun deleteRecording() {
        stopCaptureHardware()
        synchronized(bufferLock) {
            pcmStream = ByteArrayOutputStream()
        }
        _elapsedMs.value = 0L
        _amplitude.value = 0f
        _status.value = VoiceRecordingStatus.IDLE
    }

    suspend fun finishAndProcessGhostVoice(): Result<ProcessedGhostClip> = withContext(Dispatchers.IO) {
        stopCaptureHardware()
        _amplitude.value = 0f

        val rawBytes = synchronized(bufferLock) {
            val bytes = pcmStream.toByteArray()
            pcmStream = ByteArrayOutputStream()
            bytes
        }

        if (rawBytes.size < 1600) { // < 50ms of audio
            _status.value = VoiceRecordingStatus.IDLE
            _elapsedMs.value = 0L
            return@withContext Result.failure(
                IllegalStateException("Recording is too short. Hold or speak for at least 1 second.")
            )
        }

        _status.value = VoiceRecordingStatus.PROCESSING
        try {
            val sampleCount = rawBytes.size / 2
            val pcmShorts = ShortArray(sampleCount)
            var idx = 0
            for (i in 0 until sampleCount) {
                val lo = rawBytes[idx++].toInt() and 0xFF
                val hi = rawBytes[idx++].toInt()
                pcmShorts[i] = ((hi shl 8) or lo).toShort()
            }

            val (wavBytes, durationMs) = GhostVoiceAudioHelper.applyGhostFilterToWavBytes(pcmShorts)
            val dir = File(context.filesDir, VOICE_DIR).apply { if (!exists()) mkdirs() }
            val timestamp = System.currentTimeMillis()
            val outFile = File(dir, "admin_ghost_${timestamp}.wav")
            FileOutputStream(outFile).use { fos ->
                fos.write(wavBytes)
                fos.flush()
            }
            // Clean older admin recordings
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("admin_ghost_") && file.name != outFile.name) {
                    file.delete()
                }
            }

            val base64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            _elapsedMs.value = 0L
            _status.value = VoiceRecordingStatus.IDLE
            Result.success(
                ProcessedGhostClip(
                    wavFilePath = outFile.absolutePath,
                    audioBase64 = base64,
                    durationMs = durationMs,
                    createdAtMs = timestamp
                )
            )
        } catch (e: CancellationException) {
            _status.value = VoiceRecordingStatus.IDLE
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process ghost voice", e)
            _status.value = VoiceRecordingStatus.IDLE
            Result.failure(e)
        }
    }

    /**
     * Finishes the current recording and encodes WAV bytes in either Normal Voice or Ghost Filter mode
     * for saving as a named voice clip.
     */
    suspend fun finishToWavBytes(applyGhostFilter: Boolean): Result<Pair<ByteArray, Long>> = withContext(Dispatchers.IO) {
        stopCaptureHardware()
        _amplitude.value = 0f

        val rawBytes = synchronized(bufferLock) {
            val bytes = pcmStream.toByteArray()
            pcmStream = ByteArrayOutputStream()
            bytes
        }

        if (rawBytes.size < 1600) {
            _status.value = VoiceRecordingStatus.IDLE
            _elapsedMs.value = 0L
            return@withContext Result.failure(
                IllegalStateException("Recording is too short. Speak for at least 1 second.")
            )
        }

        _status.value = VoiceRecordingStatus.PROCESSING
        try {
            val sampleCount = rawBytes.size / 2
            val pcmShorts = ShortArray(sampleCount)
            var idx = 0
            for (i in 0 until sampleCount) {
                val lo = rawBytes[idx++].toInt() and 0xFF
                val hi = rawBytes[idx++].toInt()
                pcmShorts[i] = ((hi shl 8) or lo).toShort()
            }

            val encoded = if (applyGhostFilter) {
                GhostVoiceAudioHelper.applyGhostFilterToWavBytes(pcmShorts)
            } else {
                GhostVoiceAudioHelper.applyNormalVoiceToWavBytes(pcmShorts)
            }
            _elapsedMs.value = 0L
            _status.value = VoiceRecordingStatus.IDLE
            Result.success(encoded)
        } catch (e: CancellationException) {
            _status.value = VoiceRecordingStatus.IDLE
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encode voice clip", e)
            _status.value = VoiceRecordingStatus.IDLE
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureInternal(onMaxDurationReached: () -> Unit): Result<Unit> {
        val sampleRate = GhostVoiceAudioHelper.CAPTURE_SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val bufferSize = max(minBuf * 2, 8192)

        val recorder = createAudioRecordSafely(sampleRate, bufferSize)
            ?: return Result.failure(IllegalStateException("Could not initialize microphone on this device."))

        return try {
            recorder.startRecording()
            activeAudioRecord = recorder
            _status.value = VoiceRecordingStatus.RECORDING

            val maxBytes = sampleRate * 2 * GhostVoiceAudioHelper.MAX_RECORDING_SECONDS
            captureJob = scope.launch {
                val chunk = ShortArray(1024)
                val byteChunk = ByteArray(chunk.size * 2)
                try {
                    while (isActive && activeAudioRecord === recorder) {
                        val readCount = recorder.read(chunk, 0, chunk.size)
                        if (readCount > 0) {
                            var sumSq = 0.0
                            var bIdx = 0
                            for (i in 0 until readCount) {
                                val sample = chunk[i].toInt()
                                sumSq += (sample * sample).toDouble()
                                byteChunk[bIdx++] = (sample and 0xFF).toByte()
                                byteChunk[bIdx++] = ((sample ushr 8) and 0xFF).toByte()
                            }
                            val rms = sqrt(sumSq / readCount).toFloat() / 16_000f
                            _amplitude.value = rms.coerceIn(0f, 1f)

                            val totalBytes: Int
                            synchronized(bufferLock) {
                                pcmStream.write(byteChunk, 0, readCount * 2)
                                totalBytes = pcmStream.size()
                            }
                            _elapsedMs.value = (totalBytes.toLong() * 1000L) / (sampleRate * 2L)

                            if (totalBytes >= maxBytes) {
                                pauseRecording()
                                onMaxDurationReached()
                                break
                            }
                        } else if (readCount < 0) {
                            break
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Audio capture loop ended: ${e.message}")
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching { recorder.release() }
            activeAudioRecord = null
            _status.value = if (hasRecordedSamples()) VoiceRecordingStatus.PAUSED else VoiceRecordingStatus.IDLE
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordSafely(sampleRate: Int, bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.DEFAULT
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    private fun stopCaptureHardware() {
        val rec = activeAudioRecord
        activeAudioRecord = null
        captureJob?.cancel()
        captureJob = null
        if (rec != null) {
            runCatching {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
            runCatching { rec.release() }
        }
    }

    fun release() {
        deleteRecording()
    }
}

/**
 * Plays Ghost Voice WAV files reliably on Android 7-17+ (foreground or background service),
 * with MediaPlayer primary + AudioTrack fallback.
 */
object GhostVoicePlayer {
    private const val TAG = "GhostVoicePlayer"
    private const val VOICE_DIR = "ghost_voice_clips"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playerLock = Any()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _lastReceivedVoicePath = MutableStateFlow<String?>(null)
    val lastReceivedVoicePath: StateFlow<String?> = _lastReceivedVoicePath.asStateFlow()

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var fallbackTrackJob: Job? = null

    fun saveReceivedBase64ToWavFile(context: Context, base64: String, version: Long): File? {
        if (base64.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (bytes.size <= 44) return@runCatching null
            val dir = File(context.applicationContext.filesDir, VOICE_DIR).apply {
                if (!exists()) mkdirs()
            }
            val file = File(dir, "receiver_ghost_${version}.wav")
            FileOutputStream(file).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("receiver_ghost_") && f.name != file.name) {
                    f.delete()
                }
            }
            _lastReceivedVoicePath.value = file.absolutePath
            file
        }.getOrNull()
    }

    fun playWavFile(filePath: String, onFinished: () -> Unit = {}) {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 44L) {
            onFinished()
            return
        }
        stop()

        val startedMediaPlayer = runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setVolume(1.0f, 1.0f)
                setOnCompletionListener { finished ->
                    runCatching { finished.release() }
                    synchronized(playerLock) {
                        if (mediaPlayer === finished) mediaPlayer = null
                    }
                    _isPlaying.value = false
                    onFinished()
                }
                setOnErrorListener { failed, _, _ ->
                    runCatching { failed.release() }
                    synchronized(playerLock) {
                        if (mediaPlayer === failed) mediaPlayer = null
                    }
                    _isPlaying.value = false
                    onFinished()
                    true
                }
                prepare()
                start()
            }
            synchronized(playerLock) {
                mediaPlayer = mp
            }
            _isPlaying.value = true
            true
        }.getOrElse { err ->
            Log.w(TAG, "MediaPlayer failed, trying AudioTrack fallback: ${err.message}")
            false
        }

        if (!startedMediaPlayer) {
            playWavWithAudioTrackFallback(file, onFinished)
        }
    }

    private fun playWavWithAudioTrackFallback(file: File, onFinished: () -> Unit) {
        fallbackTrackJob = scope.launch {
            var track: AudioTrack? = null
            try {
                val wavBytes = file.readBytes()
                if (wavBytes.size <= 44) return@launch
                val sampleRate = ByteBuffer.wrap(wavBytes, 24, 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .int
                    .coerceIn(8_000, 48_000)
                val pcmDataSize = wavBytes.size - 44
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, 8192))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                _isPlaying.value = true
                track.play()
                var offset = 44
                val chunk = 4096
                while (isActive && offset < wavBytes.size) {
                    val toWrite = min(chunk, wavBytes.size - offset)
                    val written = track.write(wavBytes, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                }
                runCatching { track.stop() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AudioTrack fallback playback failed", e)
            } finally {
                runCatching { track?.release() }
                _isPlaying.value = false
                onFinished()
            }
        }
    }

    fun stop() {
        fallbackTrackJob?.cancel()
        fallbackTrackJob = null
        synchronized(playerLock) {
            mediaPlayer?.let { mp ->
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
            }
            mediaPlayer = null
        }
        _isPlaying.value = false
    }

    fun clearCachedReceiverClips(context: Context) {
        stop()
        _lastReceivedVoicePath.value = null
        runCatching {
            val dir = File(context.applicationContext.filesDir, VOICE_DIR)
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("receiver_ghost_")) f.delete()
            }
        }
    }
}
