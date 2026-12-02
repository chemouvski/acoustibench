package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.Listener
import com.acoustibench.core.acoustics.Vec3
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 48 kHz mono PCM/WAV synthesizer generating seamless loopable test signals for
 * [AudioLoopTrack] without external binary audio assets.
 */
object ProceduralAudioLoopSynthesizer {
    const val SAMPLE_RATE_HZ = 48_000
    const val LOOP_SECONDS = 2

    /**
     * Synthesizes a seamless 2-second mono 16-bit PCM waveform (`SAMPLE_RATE_HZ * LOOP_SECONDS` samples).
     * Frequencies are integer multiples of `1 / LOOP_SECONDS` (0.5 Hz) so loop boundaries are phase-continuous.
     */
    fun generatePcm16Mono(
        track: AudioLoopTrack,
        sampleRateHz: Int = SAMPLE_RATE_HZ,
        durationSeconds: Int = LOOP_SECONDS,
    ): ShortArray {
        val totalSamples = sampleRateHz * durationSeconds
        val pcm = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRateHz.toDouble()
            val sample =
                when (track) {
                    AudioLoopTrack.DRY_VOICE -> synthesizeDryVoiceFrame(t)
                    AudioLoopTrack.ACOUSTIC_GUITAR -> synthesizeAcousticGuitarFrame(t)
                    AudioLoopTrack.SYNTH_PAD -> synthesizeAmbientPadFrame(t)
                }
            val clamped = (sample * 0.65).coerceIn(-1.0, 1.0)
            pcm[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        return pcm
    }

    /**
     * Encodes mono 16-bit PCM samples into a standard RIFF WAVE byte array.
     */
    fun encodeWavBytes(
        pcm: ShortArray,
        sampleRateHz: Int = SAMPLE_RATE_HZ,
    ): ByteArray {
        val dataBytes = pcm.size * 2
        val byteRate = sampleRateHz * 2
        val out = ByteArrayOutputStream(44 + dataBytes)
        fun writeAscii(s: String) {
            for (ch in s) out.write(ch.code)
        }
        fun writeIntLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeShortLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }

        writeAscii("RIFF")
        writeIntLe(36 + dataBytes)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeIntLe(16) // PCM chunk size
        writeShortLe(1) // AudioFormat = 1 (PCM)
        writeShortLe(1) // NumChannels = 1 (Mono)
        writeIntLe(sampleRateHz)
        writeIntLe(byteRate)
        writeShortLe(2) // BlockAlign
        writeShortLe(16) // BitsPerSample
        writeAscii("data")
        writeIntLe(dataBytes)
        for (sample in pcm) {
            val s = sample.toInt()
            out.write(s and 0xFF)
            out.write((s ushr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    /**
     * Writes the synthesized WAV loop to [cacheDir] and returns the resulting file.
     */
    fun ensureTrackWavFile(
        cacheDir: File,
        track: AudioLoopTrack,
    ): File {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val target = File(cacheDir, "acoustibench_${track.name.lowercase()}.wav")
        if (!target.exists() || target.length() < 44L) {
            val wav = encodeWavBytes(generatePcm16Mono(track))
            target.writeBytes(wav)
        }
        return target
    }

    /**
     * Converts occlusion attenuation in dB (0 dB = unattenuated, >0 dB = quieter) + source gain dB
     * to a clamped linear amplitude scalar in `[0.04f, 1.0f]`.
     */
    fun dbToLinearGain(
        attenuationDb: Double,
        sourceGainDb: Double = 0.0,
    ): Float {
        val netDb = (sourceGainDb - attenuationDb).coerceIn(-36.0, 0.0)
        return 10.0.pow(netDb / 20.0).toFloat().coerceIn(0.02f, 1.0f)
    }

    /**
     * Computes stereo pan (`-1f` hard left .. `+1f` hard right) from [listener] to [sourcePos]
     * using right-handed room coordinates (`up = +Y`).
     */
    fun computeStereoPan(
        listener: Listener,
        sourcePos: Vec3,
    ): Float {
        val toSource =
            Vec3(
                sourcePos.x - listener.position.x,
                0.0,
                sourcePos.z - listener.position.z,
            )
        val dist = sqrt(toSource.x * toSource.x + toSource.z * toSource.z)
        if (dist < 1e-4) return 0f

        val fwd = listener.unitForward
        // right = normalize(forward x (0, 1, 0)) = (-fwd.z, 0, fwd.x)
        val rx = -fwd.z
        val rz = fwd.x
        val rLen = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-6)
        val dot = ((toSource.x / dist) * (rx / rLen)) + ((toSource.z / dist) * (rz / rLen))
        return dot.toFloat().coerceIn(-1f, 1f)
    }

    private fun synthesizeDryVoiceFrame(t: Double): Double {
        // Rhythmic vowel-formant pulse at 130 Hz fundamental (speech cadence: 2 syllables/sec)
        val beatPhase = (t * 2.0) % 1.0
        val envelope =
            if (beatPhase < 0.72) {
                sin(PI * (beatPhase / 0.72)).pow(0.8)
            } else {
                0.04
            }
        val f0 = 130.0 // 260 cycles per 2s loop -> exact integer cycle
        val fundamental = sin(2.0 * PI * f0 * t)
        val f1 = 0.55 * sin(2.0 * PI * 4.0 * f0 * t)
        val f2 = 0.25 * sin(2.0 * PI * 9.0 * f0 * t)
        return envelope * (0.60 * fundamental + 0.30 * f1 + 0.10 * f2)
    }

    private fun synthesizeAcousticGuitarFrame(t: Double): Double {
        // Pluck pattern: 4 strums across 2 seconds (integer-aligned harmonics on 110 Hz / 165 Hz / 220 Hz)
        val noteIndex = (t * 2.0).toInt().coerceIn(0, 3)
        val localT = (t * 2.0) - noteIndex
        val env = exp(-localT * 4.2) * (1.0 - exp(-localT * 120.0))
        val baseFreq =
            when (noteIndex) {
                0 -> 110.0 // A2
                1 -> 165.0 // E3
                2 -> 196.0 // G3
                else -> 220.0 // A3
            }
        val h1 = sin(2.0 * PI * baseFreq * t)
        val h2 = 0.48 * sin(2.0 * PI * baseFreq * 2.0 * t) * exp(-localT * 2.0)
        val h3 = 0.25 * sin(2.0 * PI * baseFreq * 3.0 * t) * exp(-localT * 4.0)
        return env * (0.60 * h1 + 0.30 * h2 + 0.15 * h3)
    }

    private fun synthesizeAmbientPadFrame(t: Double): Double {
        // Lush slow chord pad (C4=262Hz, E4=330Hz, G4=392Hz — even integers per 2s)
        val swell = 0.72 + 0.28 * sin(2.0 * PI * 0.5 * t)
        val s1 = sin(2.0 * PI * 262.0 * t)
        val s2 = 0.75 * sin(2.0 * PI * 330.0 * t)
        val s3 = 0.60 * sin(2.0 * PI * 392.0 * t)
        val sub = 0.35 * sin(2.0 * PI * 131.0 * t)
        return swell * max(-1.0, (s1 + s2 + s3 + sub) * 0.32)
    }
}
