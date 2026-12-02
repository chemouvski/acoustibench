package com.acoustibench.app.spatial

import com.pico.spatial.core.ecs.Entity

/**
 * Real PICO Spatial SDK 6.2.8 gesture input bridge mapping 3D tap, drag, and two-handed pinch scale
 * events from `detectSpatialTapGesture`, `detectSpatialDragGesture`, and `detectSpatialScaleGesture`
 * onto AcoustiBench controller actions (`SpatialInputEvent`).
 */
class PicoSpatialInputBridge(
    private val sceneBridge: PicoSpatialSceneBridge,
) : SpatialInputBridge {
    private var listener: ((SpatialInputEvent) -> Unit)? = null
    private var lastEventSummary: String = "awaiting 3D tap / drag / scale gesture"

    override fun setListener(listener: ((SpatialInputEvent) -> Unit)?) {
        this.listener = listener
    }

    override fun emitSimulatedEvent(event: SpatialInputEvent) {
        lastEventSummary = summarizeEvent(event)
        listener?.invoke(event)
    }

    fun handleTapEntity(entity: Entity?): Boolean {
        val target = sceneBridge.resolveTarget(entity) ?: return false
        val event =
            when (target) {
                is SceneEntityTarget.Baffle -> SpatialInputEvent.TapBaffle(target.baffleId)
                is SceneEntityTarget.Source -> SpatialInputEvent.TapSource(target.sourceId)
            }
        emitSimulatedEvent(event)
        return true
    }

    fun handleDragEntity(
        entity: Entity?,
        deltaContainerMeters: Vec3f,
    ): Boolean {
        val target = sceneBridge.resolveTarget(entity) ?: return false
        val snapshot = sceneBridge.currentSnapshot() ?: return false
        val scale = sceneBridge.currentEffectiveScale()

        val event =
            when (target) {
                is SceneEntityTarget.Baffle -> {
                    val baffle =
                        snapshot.scene.baffles.firstOrNull { it.id == target.baffleId }
                            ?: return false
                    val newCenter =
                        SpatialSceneMath.applyDragDeltaToBaffle(
                            baffle = baffle,
                            dims = snapshot.scene.dimensions,
                            deltaContainerMeters = deltaContainerMeters,
                            rootScale = scale,
                        )
                    SpatialInputEvent.DragBaffle(target.baffleId, newCenter)
                }
                is SceneEntityTarget.Source -> {
                    val source =
                        snapshot.scene.sources.firstOrNull { it.id == target.sourceId }
                            ?: return false
                    val newPos =
                        SpatialSceneMath.applyDragDeltaToSource(
                            source = source,
                            dims = snapshot.scene.dimensions,
                            deltaContainerMeters = deltaContainerMeters,
                            rootScale = scale,
                        )
                    SpatialInputEvent.DragSource(target.sourceId, newPos)
                }
            }
        emitSimulatedEvent(event)
        return true
    }

    fun handleScaleGesture(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        val clamped = scaleFactor.coerceIn(0.35f, 2.2f)
        sceneBridge.updateUserScale(clamped)
        emitSimulatedEvent(SpatialInputEvent.ScaleVolume(clamped))
    }

    override fun statusNote(): String =
        "PicoSpatialInputBridge: detectSpatialTap/Drag/ScaleGesture wired ($lastEventSummary)"

    private fun summarizeEvent(event: SpatialInputEvent): String =
        when (event) {
            is SpatialInputEvent.TapBaffle -> "tapped baffle ${event.baffleId}"
            is SpatialInputEvent.TapSource -> "tapped source ${event.sourceId}"
            is SpatialInputEvent.DragBaffle -> "moved baffle ${event.baffleId}"
            is SpatialInputEvent.DragSource -> "moved source ${event.sourceId}"
            is SpatialInputEvent.ScaleVolume -> "scaled volume ${"%.2f".format(event.scaleFactor)}x"
        }
}
