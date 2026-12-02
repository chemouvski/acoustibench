package com.acoustibench.app.spatial

/**
 * Spatial execution mode for AcoustiBench.
 *
 * Maps to PICO OS 6 `SpaceState` (`SHARED_SPACE` / `FULL_SPACE`), whose exact container-transition
 * signatures are awaiting post-install SDK verification in `docs/sdk-notes.md`.
 */
enum class AppSpaceMode {
    SHARED_SPACE,
    FULL_SPACE,
}

data class ContainerStatus(
    val spaceMode: AppSpaceMode,
    val volumetricStageOpen: Boolean,
    val implementationNote: String,
    val fullSpaceDeckOpen: Boolean = false,
)

/**
 * Abstraction over PICO Spatial SDK window containers and space-state transitions
 * (`DefaultWindowContainer`, `WindowContainer`, `Stage`, `SpatialContainerStateManager`).
 */
interface SpatialContainerBridge {
    fun currentStatus(): ContainerStatus

    fun requestSpaceMode(target: AppSpaceMode): ContainerStatus

    fun setVolumetricStageOpen(open: Boolean): ContainerStatus
}

/**
 * In-memory stub used until PICO Spatial SDK container DSL and state-manager signatures are verified.
 */
class StubSpatialContainerBridge(
    initialMode: AppSpaceMode = AppSpaceMode.SHARED_SPACE,
    initialVolumetricStageOpen: Boolean = false,
) : SpatialContainerBridge {
    private var status =
        ContainerStatus(
            spaceMode = initialMode,
            volumetricStageOpen = initialVolumetricStageOpen,
            implementationNote = STUB_NOTE,
        )

    override fun currentStatus(): ContainerStatus = status

    override fun requestSpaceMode(target: AppSpaceMode): ContainerStatus {
        status =
            status.copy(
                spaceMode = target,
                volumetricStageOpen =
                    if (target == AppSpaceMode.FULL_SPACE) {
                        true
                    } else {
                        status.volumetricStageOpen
                    },
            )
        return status
    }

    override fun setVolumetricStageOpen(open: Boolean): ContainerStatus {
        status = status.copy(volumetricStageOpen = open)
        return status
    }

    companion object {
        const val STUB_NOTE =
            "StubSpatialContainerBridge: Planar DefaultWindowContainer active; volumetric WindowContainer/Stage/Full Space deferred to phase 2"
    }
}
