package com.acoustibench.app.spatial

enum class EnvironmentOverlayMode(
    val label: String,
) {
    ROOM_PRESET_BOX("Preset Shoebox"),
    SIMULATED_VST_AND_MESH("Simulated VST + Mesh"),
}

data class EnvironmentStatus(
    val mode: EnvironmentOverlayMode,
    val liveSpatialMeshAvailable: Boolean,
    val implementationNote: String,
)

/**
 * Abstraction over PICO OS 6 Video Seethrough (VST) and Spatial Mesh (`MeshResource.loadFromMeshAnchor`).
 */
interface SpatialEnvironmentBridge {
    fun currentStatus(): EnvironmentStatus

    fun setMode(mode: EnvironmentOverlayMode): EnvironmentStatus
}

/**
 * Stub environment bridge used until PICO Spatial Mesh anchor and passthrough Kotlin APIs are verified.
 */
class StubSpatialEnvironmentBridge(
    initialMode: EnvironmentOverlayMode = EnvironmentOverlayMode.ROOM_PRESET_BOX,
) : SpatialEnvironmentBridge {
    private var status =
        EnvironmentStatus(
            mode = initialMode,
            liveSpatialMeshAvailable = false,
            implementationNote = STUB_NOTE,
        )

    override fun currentStatus(): EnvironmentStatus = status

    override fun setMode(mode: EnvironmentOverlayMode): EnvironmentStatus {
        status = status.copy(mode = mode)
        return status
    }

    companion object {
        const val STUB_NOTE =
            "StubSpatialEnvironmentBridge: VST/Spatial Mesh deferred to phase 2 (shoebox presets active)"
    }
}
