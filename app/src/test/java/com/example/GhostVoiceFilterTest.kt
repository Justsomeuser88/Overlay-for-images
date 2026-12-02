package com.example

import com.example.remote.GhostVoiceAudioHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class GhostVoiceFilterTest {

    @Test
    fun ghostFilter_producesValidWavWithPitchDownAndEchoTail() {
        val sampleRate = GhostVoiceAudioHelper.CAPTURE_SAMPLE_RATE
        // 2 seconds of 440 Hz vocal-like sine wave
        val inputSamples = ShortArray(sampleRate * 2) { i ->
            val v = sin(2.0 * PI * 440.0 * i / sampleRate) * 14000.0
            v.toInt().toShort()
        }

        val (wavBytes, durationMs) = GhostVoiceAudioHelper.applyGhostFilterToWavBytes(inputSamples)

        // Check standard 44-byte RIFF/WAVE header
        assertTrue("WAV output should include header + PCM samples", wavBytes.size > 44)
        assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wavBytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wavBytes, 36, 4, Charsets.US_ASCII))

        val header = ByteBuffer.wrap(wavBytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        val riffChunkSize = header.getInt(4)
        val audioFormat = header.getShort(20).toInt()
        val channels = header.getShort(22).toInt()
        val outSampleRate = header.getInt(24)
        val bitsPerSample = header.getShort(34).toInt()
        val dataChunkSize = header.getInt(40)

        assertEquals(wavBytes.size - 8, riffChunkSize)
        assertEquals(1, audioFormat)
        assertEquals(1, channels)
        assertEquals(GhostVoiceAudioHelper.OUTPUT_SAMPLE_RATE, outSampleRate)
        assertEquals(16, bitsPerSample)
        assertEquals(wavBytes.size - 44, dataChunkSize)

        // 2s pitched down at 0.78x (~2.56s) + 1.15s ghost echo tail -> ~3.7s
        assertTrue("Expected duration > 3400ms, got $durationMs", durationMs in 3400L..4200L)

        // Verify audio has strong signal (non-silent) and ends smoothly near zero (no click)
        var maxSample = 0
        val pcmBuf = ByteBuffer.wrap(wavBytes, 44, dataChunkSize).order(ByteOrder.LITTLE_ENDIAN)
        val totalSamples = dataChunkSize / 2
        for (i in 0 until totalSamples) {
            val s = abs(pcmBuf.getShort(i * 2).toInt())
            if (s > maxSample) maxSample = s
        }
        assertTrue("Ghost voice output should be clearly audible (peak > 15000), got $maxSample", maxSample > 15000)

        val lastSample = abs(pcmBuf.getShort((totalSamples - 1) * 2).toInt())
        assertTrue("Fade-out tail should prevent end click, lastSample=$lastSample", lastSample < 500)
    }

    @Test
    fun ghostFilter_remainsStableOnLong15SecondInput() {
        val sampleRate = GhostVoiceAudioHelper.CAPTURE_SAMPLE_RATE
        // 15 seconds continuous speech-like waveform to verify zero feedback blow-up
        val inputSamples = ShortArray(sampleRate * 15) { i ->
            val v = (sin(2.0 * PI * 220.0 * i / sampleRate) * 0.6 +
                sin(2.0 * PI * 510.0 * i / sampleRate) * 0.4) * 18000.0
            v.toInt().toShort()
        }

        val (wavBytes, durationMs) = GhostVoiceAudioHelper.applyGhostFilterToWavBytes(inputSamples)
        assertTrue(wavBytes.size > 44)
        assertTrue("Expected > 19s duration for 15s pitched-down input, got $durationMs", durationMs > 19_000L)

        // Verify final fade-out region decays properly and doesn't saturate
        val dataSize = wavBytes.size - 44
        val pcmBuf = ByteBuffer.wrap(wavBytes, 44, dataSize).order(ByteOrder.LITTLE_ENDIAN)
        val totalSamples = dataSize / 2
        val endSample = abs(pcmBuf.getShort((totalSamples - 1) * 2).toInt())
        assertTrue("Long clip should cleanly fade out at end, endSample=$endSample", endSample < 500)
    }

    @Test
    fun ghostFilter_handlesEmptyInputSafely() {
        val (wavBytes, durationMs) = GhostVoiceAudioHelper.applyGhostFilterToWavBytes(ShortArray(0))
        assertEquals(44, wavBytes.size)
        assertEquals(0L, durationMs)
        assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
    }

    @Test
    fun normalVoice_producesCleanValid16kHzWav() {
        val sampleRate = GhostVoiceAudioHelper.CAPTURE_SAMPLE_RATE
        val inputSamples = ShortArray(sampleRate * 2) { i ->
            (sin(2.0 * PI * 380.0 * i / sampleRate) * 12000.0).toInt().toShort()
        }
        val (wavBytes, durationMs) = GhostVoiceAudioHelper.applyNormalVoiceToWavBytes(inputSamples)
        assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes, 8, 4, Charsets.US_ASCII))
        val header = ByteBuffer.wrap(wavBytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(sampleRate, header.getInt(24))
        assertTrue("Expected ~2000ms duration, got $durationMs", durationMs in 1950L..2050L)
        assertEquals(44 + inputSamples.size * 2, wavBytes.size)
    }

    @Test
    fun remoteTouchActions_roundTripWireKeys() {
        for (action in com.example.remote.RemoteTouchAction.entries) {
            assertEquals(action, com.example.remote.RemoteTouchAction.fromWireKey(action.wireKey))
        }
    }

    @Test
    fun screenQualityPreset_roundTripsWireKeys() {
        for (preset in com.example.remote.ScreenQualityPreset.entries) {
            assertEquals(preset, com.example.remote.ScreenQualityPreset.fromWireKey(preset.wireKey))
        }
        assertEquals(
            com.example.remote.ScreenQualityPreset.HD,
            com.example.remote.ScreenQualityPreset.fromWireKey("unknown")
        )
    }

    @Test
    fun youTubeUrlParser_extractsValidVideoIdsAndTimestamps() {
        assertEquals(
            "dQw4w9WgXcQ",
            com.example.remote.YouTubeUrlParser.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            com.example.remote.YouTubeUrlParser.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=45")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            com.example.remote.YouTubeUrlParser.extractVideoId("https://youtube.com/shorts/dQw4w9WgXcQ?feature=share")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            com.example.remote.YouTubeUrlParser.extractVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            com.example.remote.YouTubeUrlParser.extractVideoId("dQw4w9WgXcQ")
        )
        // Reject invalid / malicious URLs
        assertEquals(
            null,
            com.example.remote.YouTubeUrlParser.extractVideoId("https://evil.example.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            null,
            com.example.remote.YouTubeUrlParser.extractVideoId("javascript:alert(1)")
        )
        // Timestamp parsing
        assertEquals(
            90,
            com.example.remote.YouTubeUrlParser.extractStartSecondsFromUrl("https://youtu.be/dQw4w9WgXcQ?t=1m30s")
        )
        assertEquals(45, com.example.remote.YouTubeUrlParser.parseTimeToSeconds("45"))
        assertEquals(95, com.example.remote.YouTubeUrlParser.parseTimeToSeconds("01:35"))
        assertEquals(3665, com.example.remote.YouTubeUrlParser.parseTimeToSeconds("1:01:05"))
        assertEquals("01:35", com.example.remote.YouTubeUrlParser.formatSeconds(95))
    }
}
