package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.Vec3

sealed interface SpatialInputEvent {
    data class TapBaffle(
        val baffleId: String,
    ) : SpatialInputEvent

    data class TapSource(
        val sourceId: String,
    ) : SpatialInputEvent

    data class DragBaffle(
        val baffleId: String,
        val targetCenter: Vec3,
    ) : SpatialInputEvent

    data class DragSource(
        val sourceId: String,
        val targetPosition: Vec3,
    ) : SpatialInputEvent

    data class ScaleVolume(
        val scaleFactor: Float,
    ) : SpatialInputEvent
}

/**
 * Abstraction over PICO Spatial Gestures and tracking providers (`detectSpatialTapGesture`,
 * `detectSpatialDragGesture`, `detectSpatialScaleGesture`, `ControllerTrackingProvider`,
 * `HandTrackingProvider`).
 */
interface SpatialInputBridge {
    fun setListener(listener: ((SpatialInputEvent) -> Unit)?)

    fun emitSimulatedEvent(event: SpatialInputEvent)

    fun statusNote(): String
}

/**
 * Stub input bridge forwarding simulated spatial events into the Compose controller while
 * unverified spatial gesture/tracking signatures remain decoupled.
 */
class StubSpatialInputBridge : SpatialInputBridge {
    private var listener: ((SpatialInputEvent) -> Unit)? = null

    override fun setListener(listener: ((SpatialInputEvent) -> Unit)?) {
        this.listener = listener
    }

    override fun emitSimulatedEvent(event: SpatialInputEvent) {
        listener?.invoke(event)
    }

    override fun statusNote(): String =
        "StubSpatialInputBridge: Spatial gestures & Hand/Controller tracking deferred to phase 2"
}
