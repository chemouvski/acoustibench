package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.RoomScene

enum class AudioLoopTrack(
    val displayName: String,
) {
    DRY_VOICE("Dry Voice"),
    ACOUSTIC_GUITAR("Acoustic Guitar"),
    SYNTH_PAD("Ambient Synth"),
}

data class SpatialAudioState(
    val isPlaying: Boolean = false,
    val activeTrack: AudioLoopTrack = AudioLoopTrack.DRY_VOICE,
    val soloSourceId: String? = null,
    val sourceAttenuationDb: Map<String, Double> = emptyMap(),
    val implementationNote: String = StubSpatialAudioBridge.STUB_NOTE,
)

/**
 * Abstraction over PICO Spatial Audio (`AudioResource`, `ObjectAudioComponent`, `Entity.playAudio`,
 * `AudioEvents`) or an Android audio fallback.
 */
interface SpatialAudioBridge {
    fun state(): SpatialAudioState

    fun setPlaying(playing: Boolean): SpatialAudioState

    fun selectTrack(track: AudioLoopTrack): SpatialAudioState

    fun setSoloSource(sourceId: String?): SpatialAudioState

    fun syncAcoustics(
        scene: RoomScene,
        analysis: AcousticAnalysisResult,
    ): SpatialAudioState

    fun release()
}

/**
 * Stub audio bridge that tracks playback state and surfaces `:core-acoustics` occlusion estimates
 * until PICO Spatial Audio ECS signatures are verified.
 */
class StubSpatialAudioBridge : SpatialAudioBridge {
    private var current = SpatialAudioState()

    override fun state(): SpatialAudioState = current

    override fun setPlaying(playing: Boolean): SpatialAudioState {
        current = current.copy(isPlaying = playing)
        return current
    }

    override fun selectTrack(track: AudioLoopTrack): SpatialAudioState {
        current = current.copy(activeTrack = track)
        return current
    }

    override fun setSoloSource(sourceId: String?): SpatialAudioState {
        current = current.copy(soloSourceId = sourceId)
        return current
    }

    override fun syncAcoustics(
        scene: RoomScene,
        analysis: AcousticAnalysisResult,
    ): SpatialAudioState {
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
        return current
    }

    override fun release() {
        current = current.copy(isPlaying = false)
    }

    companion object {
        const val STUB_NOTE =
            "StubSpatialAudioBridge: SpatialAudioTrackExtension/ObjectAudioComponent/AudioResource deferred to phase 2 (live dB occlusion active)"
    }
}
