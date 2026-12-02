package com.acoustibench.app.spatial

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomScene
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AmbisonicsType
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.AudioResourceConfig
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import java.io.File

/**
 * Real PICO Spatial SDK 6.2.8 audio bridge driving per-source 3D object audio via
 * [ObjectAudioComponent], [AudioResource], [Entity.playAudio], and [AudioPlayerController].
 *
 * When the Volumetric Stage is closed (no live source [Entity]s) or if native PICO object audio
 * throws on the host/emulator, playback falls back seamlessly to a stereo-panned Android
 * [AudioTrack] synthesizer driven by `:core-acoustics` occlusion gains (`estimatedAttenuationDb1kHz`).
 */
class PicoSpatialAudioBridge(
    private val context: Context,
) : SpatialAudioBridge {
    private var current =
        SpatialAudioState(
            implementationNote = NOTE_STANDBY,
        )

    private var lastScene: RoomScene? = null
    private var lastAnalysis: AcousticAnalysisResult? = null
    private var boundSourceEntities: Map<String, Entity> = emptyMap()

    // PICO ECS native handles
    private val loadedAudioResources = HashMap<AudioLoopTrack, AudioResource>()
    private val activePicoPlayers = HashMap<String, AudioPlayerController>()

    // Android AudioTrack fallback handles
    private var fallbackAudioTrack: AudioTrack? = null
    private var fallbackThread: Thread? = null

    @Volatile
    private var fallbackRunning: Boolean = false

    fun bindSourceEntities(entitiesBySourceId: Map<String, Entity>) {
        boundSourceEntities = entitiesBySourceId
        if (current.isPlaying) {
            restartOrUpdatePlayback()
        } else {
            refreshStatusNote(usingPicoObjectAudio = false)
        }
    }

    override fun state(): SpatialAudioState = current

    override fun setPlaying(playing: Boolean): SpatialAudioState {
        current = current.copy(isPlaying = playing)
        if (playing) {
            restartOrUpdatePlayback()
        } else {
            stopAllBackends()
            refreshStatusNote(usingPicoObjectAudio = false)
        }
        return current
    }

    override fun selectTrack(track: AudioLoopTrack): SpatialAudioState {
        if (current.activeTrack == track) return current
        current = current.copy(activeTrack = track)
        if (current.isPlaying) {
            restartOrUpdatePlayback()
        }
        return current
    }

    override fun setSoloSource(sourceId: String?): SpatialAudioState {
        current = current.copy(soloSourceId = sourceId)
        if (current.isPlaying) {
            updateActiveVolumes()
        }
        return current
    }

    override fun syncAcoustics(
        scene: RoomScene,
        analysis: AcousticAnalysisResult,
    ): SpatialAudioState {
        lastScene = scene
        lastAnalysis = analysis
        val validSolo = current.soloSourceId?.takeIf { id -> scene.sources.any { it.id == id } }
        val attenuations =
            analysis.sourceOcclusions.mapValues { (_, occlusion) ->
                occlusion.estimatedAttenuationDb1kHz
            }
        current =
            current.copy(
                soloSourceId = validSolo,
                sourceAttenuationDb = attenuations,
            )
        if (current.isPlaying) {
            updateActiveVolumes()
        }
        return current
    }

    override fun release() {
        current = current.copy(isPlaying = false)
        stopAllBackends()
        for ((_, resource) in loadedAudioResources) {
            try {
                resource.close()
            } catch (_: Throwable) {
            }
        }
        loadedAudioResources.clear()
        refreshStatusNote(usingPicoObjectAudio = false)
    }

    private fun restartOrUpdatePlayback() {
        stopAllBackends()
        val entities = boundSourceEntities
        val scene = lastScene
        if (scene != null && entities.isNotEmpty() && startPicoObjectAudio(scene, entities)) {
            refreshStatusNote(usingPicoObjectAudio = true)
            return
        }
        startAndroidAudioFallback(
            fallbackReason =
                if (entities.isEmpty()) {
                    "3D Stage closed (stereo-panned Android AudioTrack active)"
                } else {
                    "PICO object audio unavailable on runtime; Android AudioTrack active"
                },
        )
    }

    private fun startPicoObjectAudio(
        scene: RoomScene,
        entities: Map<String, Entity>,
    ): Boolean {
        val resource = ensureLoadedPicoResource(current.activeTrack) ?: return false
        var startedAny = false
        val reverbMix =
            computeReverbVolume(
                lastAnalysis?.bandMetrics?.get(FrequencyBand.MID_1000)?.eyringRt60SecondsEstimate ?: 0.45,
            )

        for (source in scene.sources) {
            val entity = entities[source.id] ?: continue
            try {
                val gain = effectiveGainForSource(source.id, source.gainDb)
                val objAudio =
                    ObjectAudioComponent().apply {
                        volume = gain
                        reverbVolume = reverbMix
                        directivity = Directivity(0f, 1f)
                        distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
                    }
                entity.components.set(objAudio)
                val controller = entity.playAudio(resource)
                val loopSet = controller.setLoop(true)
                val volumeSet = controller.setVolume(gain)
                if (loopSet || volumeSet) {
                    activePicoPlayers[source.id] = controller
                    startedAny = true
                } else {
                    controller.close()
                }
            } catch (_: Throwable) {
                // Fall through and check whether any source succeeded, otherwise use AudioTrack fallback
            }
        }

        if (!startedAny) {
            stopPicoPlayersOnly()
        }
        return startedAny
    }

    private fun ensureLoadedPicoResource(track: AudioLoopTrack): AudioResource? {
        loadedAudioResources[track]?.let { return it }
        return try {
            val wavFile: File =
                ProceduralAudioLoopSynthesizer.ensureTrackWavFile(
                    cacheDir = File(context.cacheDir, "audio_loops"),
                    track = track,
                )
            val resource =
                AudioResource.load(
                    track.name.lowercase(),
                    wavFile.absolutePath,
                    LoadType.FROM_STORAGE,
                    AudioResourceConfig("", AmbisonicsType.NONE, false, true),
                )
            loadedAudioResources[track] = resource
            resource
        } catch (_: Throwable) {
            null
        }
    }

    private fun updateActiveVolumes() {
        val scene = lastScene ?: return
        val reverbMix =
            computeReverbVolume(
                lastAnalysis?.bandMetrics?.get(FrequencyBand.MID_1000)?.eyringRt60SecondsEstimate ?: 0.45,
            )
        if (activePicoPlayers.isNotEmpty()) {
            for (source in scene.sources) {
                val controller = activePicoPlayers[source.id] ?: continue
                val gain = effectiveGainForSource(source.id, source.gainDb)
                try {
                    controller.setVolume(gain)
                    boundSourceEntities[source.id]?.let { entity ->
                        entity.components.set(
                            ObjectAudioComponent().apply {
                                volume = gain
                                reverbVolume = reverbMix
                                directivity = Directivity(0f, 1f)
                                distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
                            },
                        )
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun startAndroidAudioFallback(fallbackReason: String) {
        stopFallbackThreadOnly()
        val monoPcm = ProceduralAudioLoopSynthesizer.generatePcm16Mono(current.activeTrack)
        val minBuf =
            AudioTrack.getMinBufferSize(
                ProceduralAudioLoopSynthesizer.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4096)

        val track =
            try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(ProceduralAudioLoopSynthesizer.SAMPLE_RATE_HZ)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (t: Throwable) {
                current =
                    current.copy(
                        implementationNote = "AudioTrack unavailable (${t.message}); dB attenuation active only",
                    )
                return
            }

        fallbackAudioTrack = track
        fallbackRunning = true
        track.play()

        val chunkFrames = 1024
        val worker =
            Thread(
                {
                    val stereoChunk = ShortArray(chunkFrames * 2)
                    var cursor = 0
                    while (fallbackRunning) {
                        val (leftGain, rightGain) = computeFallbackStereoMixGains()
                        for (f in 0 until chunkFrames) {
                            val s = monoPcm[cursor].toFloat()
                            cursor = (cursor + 1) % monoPcm.size
                            stereoChunk[f * 2] = (s * leftGain).toInt().coerceIn(-32767, 32767).toShort()
                            stereoChunk[f * 2 + 1] = (s * rightGain).toInt().coerceIn(-32767, 32767).toShort()
                        }
                        try {
                            track.write(stereoChunk, 0, stereoChunk.size)
                        } catch (_: Throwable) {
                            break
                        }
                    }
                },
                "AcoustiAudioFallback",
            )
        fallbackThread = worker
        worker.start()

        current =
            current.copy(
                implementationNote =
                    "PicoSpatialAudioBridge fallback: $fallbackReason (ObjectAudioComponent lacks low-pass EQ; broadband dB gain applied)",
            )
    }

    private fun computeFallbackStereoMixGains(): Pair<Float, Float> {
        val scene = lastScene ?: return 0.7f to 0.7f
        val target =
            current.soloSourceId?.let { id -> scene.sources.firstOrNull { it.id == id } }
                ?: scene.sources.firstOrNull()
                ?: return 0.7f to 0.7f
        val gain = effectiveGainForSource(target.id, target.gainDb)
        val pan = ProceduralAudioLoopSynthesizer.computeStereoPan(scene.listener, target.position)
        val left = gain * ((1f - pan) * 0.5f + 0.25f).coerceIn(0.1f, 1.0f)
        val right = gain * ((1f + pan) * 0.5f + 0.25f).coerceIn(0.1f, 1.0f)
        return left to right
    }

    private fun effectiveGainForSource(
        sourceId: String,
        sourceGainDb: Double,
    ): Float {
        val solo = current.soloSourceId
        if (solo != null && solo != sourceId) return 0f
        val attenDb = current.sourceAttenuationDb[sourceId] ?: 0.0
        return ProceduralAudioLoopSynthesizer.dbToLinearGain(
            attenuationDb = attenDb,
            sourceGainDb = sourceGainDb,
        )
    }

    private fun computeReverbVolume(rt60Sec: Double): Float =
        ((rt60Sec - 0.15) / 1.5).toFloat().coerceIn(0.05f, 0.75f)

    private fun stopAllBackends() {
        stopPicoPlayersOnly()
        stopFallbackThreadOnly()
    }

    private fun stopPicoPlayersOnly() {
        for ((_, controller) in activePicoPlayers) {
            try {
                controller.stop()
                controller.close()
            } catch (_: Throwable) {
            }
        }
        activePicoPlayers.clear()
        for ((_, entity) in boundSourceEntities) {
            try {
                entity.stopAllAudio()
            } catch (_: Throwable) {
            }
        }
    }

    private fun stopFallbackThreadOnly() {
        fallbackRunning = false
        fallbackThread?.interrupt()
        fallbackThread = null
        fallbackAudioTrack?.let { track ->
            try {
                track.pause()
                track.flush()
                track.release()
            } catch (_: Throwable) {
            }
        }
        fallbackAudioTrack = null
    }

    private fun refreshStatusNote(usingPicoObjectAudio: Boolean) {
        val note =
            when {
                !current.isPlaying && boundSourceEntities.isNotEmpty() ->
                    "PicoSpatialAudioBridge: PICO ObjectAudioComponent armed (${boundSourceEntities.size} sources, stopped)"
                !current.isPlaying -> NOTE_STANDBY
                usingPicoObjectAudio ->
                    "PicoSpatialAudioBridge: live PICO ObjectAudioComponent on ${activePicoPlayers.size} sources " +
                        "(distance + broadband occlusion gain; ObjectAudioComponent has no low-pass filter API)"
                else -> current.implementationNote
            }
        current = current.copy(implementationNote = note)
    }

    companion object {
        const val NOTE_STANDBY =
            "PicoSpatialAudioBridge: ready (ObjectAudioComponent in 3D Stage + stereo AudioTrack fallback)"
    }
}
