package com.acoustibench.app.spatial

import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.AnchorUpdateSubscriber
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import java.util.UUID

/**
 * Real PICO Spatial SDK 6.2.8 environment bridge subscribing to [MeshTrackingManager] updates
 * and loading spatial mesh anchors into [PicoSpatialSceneBridge] via `MeshResource.loadFromMeshAnchor`.
 *
 * Video Seethrough (VST) passthrough has no standalone toggle API in SDK 6.2.8 and is enabled
 * automatically when entering Full Space with `StageStyle.Mixed`.
 */
class PicoSpatialEnvironmentBridge(
    private val sceneBridge: PicoSpatialSceneBridge,
) : SpatialEnvironmentBridge {
    private var anchorSubscription: Cancellable? = null
    private val trackedAnchorIds = LinkedHashSet<UUID>()

    private var status =
        EnvironmentStatus(
            mode = EnvironmentOverlayMode.ROOM_PRESET_BOX,
            liveSpatialMeshAvailable = false,
            implementationNote = NOTE_PRESET_BOX,
        )

    override fun currentStatus(): EnvironmentStatus = status

    override fun setMode(mode: EnvironmentOverlayMode): EnvironmentStatus =
        when (mode) {
            EnvironmentOverlayMode.ROOM_PRESET_BOX -> {
                stopMeshTracking()
                sceneBridge.setEnvironmentPresentation(
                    roomShellVisible = true,
                    meshOverlayVisible = false,
                )
                status =
                    EnvironmentStatus(
                        mode = EnvironmentOverlayMode.ROOM_PRESET_BOX,
                        liveSpatialMeshAvailable = trackedAnchorIds.isNotEmpty(),
                        implementationNote = NOTE_PRESET_BOX,
                    )
                status
            }
            EnvironmentOverlayMode.SIMULATED_VST_AND_MESH -> {
                val (running, detail) = startMeshTracking()
                sceneBridge.setEnvironmentPresentation(
                    roomShellVisible = false,
                    meshOverlayVisible = true,
                )
                status =
                    EnvironmentStatus(
                        mode = EnvironmentOverlayMode.SIMULATED_VST_AND_MESH,
                        liveSpatialMeshAvailable = running || trackedAnchorIds.isNotEmpty(),
                        implementationNote = detail,
                    )
                status
            }
        }

    fun release() {
        stopMeshTracking()
    }

    private fun startMeshTracking(): Pair<Boolean, String> {
        return try {
            MeshTrackingManager.start()
            if (anchorSubscription == null) {
                anchorSubscription =
                    MeshTrackingManager.subscribeAnchorUpdate(
                        object : AnchorUpdateSubscriber<MeshAnchor> {
                            override fun onUpdate(update: AnchorUpdate<MeshAnchor>) {
                                val anchor = update.anchor
                                val uuid = anchor.anchorUUID
                                val eventName = update.event.toString()
                                if (eventName.contains("REMOV", ignoreCase = true)) {
                                    trackedAnchorIds.remove(uuid)
                                    sceneBridge.removeMeshAnchor(uuid)
                                } else {
                                    trackedAnchorIds.add(uuid)
                                    val tf = anchor.transform
                                    sceneBridge.upsertMeshAnchor(uuid, tf.position, tf.quaternion, tf.scale)
                                    status = status.copy(liveSpatialMeshAvailable = true)
                                }
                            }
                        },
                    )
            }
            val currentState = MeshTrackingManager.state
            val running = currentState == TrackingState.RUNNING
            running to
                "PicoSpatialEnvironmentBridge: MeshTrackingManager (${currentState.name}, " +
                "${trackedAnchorIds.size} anchors) + VST via StageStyle.Mixed"
        } catch (t: Throwable) {
            false to
                "PicoSpatialEnvironmentBridge: VST via StageStyle.Mixed active; MeshTrackingManager " +
                "unavailable on this runtime (${t.message ?: t::class.simpleName})"
        }
    }

    private fun stopMeshTracking() {
        try {
            anchorSubscription?.cancel()
        } catch (_: Throwable) {
        }
        anchorSubscription = null
        try {
            MeshTrackingManager.stop()
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val NOTE_PRESET_BOX =
            "PicoSpatialEnvironmentBridge: Shoebox room shell active (VST uses StageStyle.Mixed in Full Space)"
    }
}
