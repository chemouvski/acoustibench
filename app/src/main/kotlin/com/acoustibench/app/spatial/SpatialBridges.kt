package com.acoustibench.app.spatial

import android.content.Context

/**
 * Bundle of all PICO Spatial SDK integration boundaries for `:app`.
 */
data class SpatialBridges(
    val containers: SpatialContainerBridge,
    val scene: SpatialSceneBridge,
    val audio: SpatialAudioBridge,
    val input: SpatialInputBridge,
    val environment: SpatialEnvironmentBridge,
) {
    companion object {
        /**
         * Pure-Kotlin stub bridges for headless JVM unit tests and fallback testing.
         */
        fun stubs(): SpatialBridges =
            SpatialBridges(
                containers = StubSpatialContainerBridge(),
                scene = StubSpatialSceneBridge(),
                audio = StubSpatialAudioBridge(),
                input = StubSpatialInputBridge(),
                environment = StubSpatialEnvironmentBridge(),
            )

        /**
         * Real PICO Spatial SDK 6.2.8 bridges wired together for `:app` runtime execution.
         */
        fun pico(context: Context): SpatialBridges {
            val appContext = context.applicationContext ?: context
            val containers = PicoSpatialContainerBridge(appContext)
            val scene = PicoSpatialSceneBridge()
            val audio = PicoSpatialAudioBridge(appContext)
            scene.setOnSourceEntitiesUpdated { sourceEntities ->
                audio.bindSourceEntities(sourceEntities)
            }
            val input = PicoSpatialInputBridge(scene)
            val environment = PicoSpatialEnvironmentBridge(scene)
            return SpatialBridges(
                containers = containers,
                scene = scene,
                audio = audio,
                input = input,
                environment = environment,
            )
        }
    }
}
