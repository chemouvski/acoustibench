package com.acoustibench.app

import com.acoustibench.app.spatial.AudioLoopTrack
import com.acoustibench.app.spatial.ProceduralAudioLoopSynthesizer
import com.acoustibench.core.acoustics.Listener
import com.acoustibench.core.acoustics.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.math.abs

class ProceduralAudioLoopSynthesizerTest {
    @Test
    fun `generatePcm16Mono synthesizes non-silent 2 second 48kHz waveform for all tracks`() {
        val expectedSamples =
            ProceduralAudioLoopSynthesizer.SAMPLE_RATE_HZ * ProceduralAudioLoopSynthesizer.LOOP_SECONDS

        for (track in AudioLoopTrack.entries) {
            val pcm = ProceduralAudioLoopSynthesizer.generatePcm16Mono(track)
            assertEquals(expectedSamples, pcm.size)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue(peak > 1000, "Track $track should produce audible peak amplitude, got $peak")
        }
    }

    @Test
    fun `encodeWavBytes writes valid RIFF WAVE header and byte size`() {
        val pcm = ProceduralAudioLoopSynthesizer.generatePcm16Mono(AudioLoopTrack.DRY_VOICE)
        val wav = ProceduralAudioLoopSynthesizer.encodeWavBytes(pcm)

        assertEquals(44 + pcm.size * 2, wav.size)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wav.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("fmt ", String(wav.copyOfRange(12, 16), Charsets.US_ASCII))
        assertEquals("data", String(wav.copyOfRange(36, 40), Charsets.US_ASCII))
    }

    @Test
    fun `ensureTrackWavFile caches playable wav file to disk`() {
        val tempDir = Files.createTempDirectory("acoustibench-audio-test").toFile()
        try {
            val file = ProceduralAudioLoopSynthesizer.ensureTrackWavFile(tempDir, AudioLoopTrack.SYNTH_PAD)
            assertTrue(file.exists())
            assertTrue(file.length() > 44L)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `dbToLinearGain decreases as attenuation rises and clamps cleanly`() {
        val clear = ProceduralAudioLoopSynthesizer.dbToLinearGain(attenuationDb = 0.0)
        val damped = ProceduralAudioLoopSynthesizer.dbToLinearGain(attenuationDb = 12.0)
        val floor = ProceduralAudioLoopSynthesizer.dbToLinearGain(attenuationDb = 80.0)

        assertEquals(1.0f, clear, 1e-4f)
        assertTrue(damped in 0.20f..0.30f)
        assertTrue(floor >= 0.01f && floor < damped)
    }

    @Test
    fun `computeStereoPan resolves left, center, and right relative to listener gaze`() {
        val listener = Listener(position = Vec3(2.0, 1.2, 2.5), forward = Vec3(0.0, 0.0, -1.0))

        val aheadPan = ProceduralAudioLoopSynthesizer.computeStereoPan(listener, Vec3(2.0, 1.2, 1.0))
        val rightPan = ProceduralAudioLoopSynthesizer.computeStereoPan(listener, Vec3(3.5, 1.2, 2.5))
        val leftPan = ProceduralAudioLoopSynthesizer.computeStereoPan(listener, Vec3(0.5, 1.2, 2.5))

        assertEquals(0f, aheadPan, 1e-3f)
        assertEquals(1f, rightPan, 1e-3f)
        assertEquals(-1f, leftPan, 1e-3f)
    }
}
