package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.state.PendingCoachPlan

data class SpatialSceneSyncSnapshot(
    val scene: RoomScene,
    val analysis: AcousticAnalysisResult,
    val pendingPlan: PendingCoachPlan?,
    val selectedBaffleId: String?,
    val selectedSourceId: String?,
)

data class SceneBridgeDiagnostics(
    val syncedEntityCount: Int,
    val raySegmentCount: Int,
    val implementationNote: String,
)

/**
 * Abstraction over PICO Spatial SDK 3D rendering (`SpatialView`, ECS `Entity`, `MeshResource`,
 * and `UnlitMaterial` / `PhysicallyBasedMaterial`).
 */
interface SpatialSceneBridge {
    fun syncScene(snapshot: SpatialSceneSyncSnapshot): SceneBridgeDiagnostics

    fun clear()
}

/**
 * Diagnostic stub tracking scene entity and reflection-segment counts without calling unverified
 * PICO ECS APIs. The 2D `RoomFloorplanCanvas` visualizes the live scene meanwhile.
 */
class StubSpatialSceneBridge : SpatialSceneBridge {
    var lastSnapshot: SpatialSceneSyncSnapshot? = null
        private set

    override fun syncScene(snapshot: SpatialSceneSyncSnapshot): SceneBridgeDiagnostics {
        lastSnapshot = snapshot
        val ghostBaffleCount = snapshot.pendingPlan?.previewScene?.baffles?.size ?: 0
        // Room shell (1) + listener (1) + sources + baffles + ghost baffles
        val entityCount = 2 + snapshot.scene.sources.size + snapshot.scene.baffles.size + ghostBaffleCount
        val raySegments =
            snapshot.analysis.reflectionPaths.sumOf { path ->
                (path.points.size - 1).coerceAtLeast(0)
            }
        return SceneBridgeDiagnostics(
            syncedEntityCount = entityCount,
            raySegmentCount = raySegments,
            implementationNote = STUB_NOTE,
        )
    }

    override fun clear() {
        lastSnapshot = null
    }

    companion object {
        const val STUB_NOTE =
            "StubSpatialSceneBridge: 3D SpatialView/Entity/MeshResource/UnlitMaterial deferred to phase 2 (2D floorplan active)"
    }
}
