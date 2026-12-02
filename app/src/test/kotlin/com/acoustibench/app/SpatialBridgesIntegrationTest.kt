package com.acoustibench.app

import com.acoustibench.app.spatial.PicoSpatialInputBridge
import com.acoustibench.app.spatial.PicoSpatialSceneBridge
import com.acoustibench.app.spatial.SpatialBridges
import com.acoustibench.app.spatial.SpatialInputEvent
import com.acoustibench.app.spatial.StubSpatialAudioBridge
import com.acoustibench.app.spatial.StubSpatialContainerBridge
import com.acoustibench.app.spatial.StubSpatialEnvironmentBridge
import com.acoustibench.app.ui.AcoustiControlController
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpatialBridgesIntegrationTest {
    @Test
    fun `PicoSpatialSceneBridge buffers snapshot and computes counts safely without SpatialView`() {
        val sceneBridge = PicoSpatialSceneBridge()
        val inputBridge = PicoSpatialInputBridge(sceneBridge)
        val controller =
            AcoustiControlController(
                bridges =
                    SpatialBridges(
                        containers = StubSpatialContainerBridge(),
                        scene = sceneBridge,
                        audio = StubSpatialAudioBridge(),
                        input = inputBridge,
                        environment = StubSpatialEnvironmentBridge(),
                    ),
            )

        assertNotNull(sceneBridge.currentSnapshot())
        assertTrue(controller.sceneDiagnostics.syncedEntityCount > 10)
        assertTrue(controller.sceneDiagnostics.raySegmentCount > 0)
        assertTrue(controller.sceneDiagnostics.implementationNote.contains("PicoSpatialSceneBridge"))

        val beforeScale = sceneBridge.currentEffectiveScale()
        inputBridge.handleScaleGesture(1.5f)
        assertEquals(1.5f, controller.volumeScaleFactor, 1e-4f)
        assertEquals(beforeScale * 1.5f, sceneBridge.currentEffectiveScale(), 1e-3f)

        sceneBridge.clear()
        assertNull(sceneBridge.currentSnapshot())
    }

    @Test
    fun `PicoSpatialInputBridge forwards baffle and source edits to controller`() {
        val sceneBridge = PicoSpatialSceneBridge()
        val inputBridge = PicoSpatialInputBridge(sceneBridge)
        val controller =
            AcoustiControlController(
                bridges =
                    SpatialBridges(
                        containers = StubSpatialContainerBridge(),
                        scene = sceneBridge,
                        audio = StubSpatialAudioBridge(),
                        input = inputBridge,
                        environment = StubSpatialEnvironmentBridge(),
                    ),
            )
        controller.selectPreset(RoomPresets.podcastBooth())

        val source = controller.acoustiState.currentScene.sources.first()
        val targetPos = Vec3(source.position.x + 0.15, source.position.y, source.position.z)
        inputBridge.emitSimulatedEvent(SpatialInputEvent.DragSource(source.id, targetPos))

        val movedSource = controller.acoustiState.currentScene.sources.first { it.id == source.id }
        assertEquals(targetPos.x, movedSource.position.x, 1e-4)
        assertTrue(inputBridge.statusNote().contains("PicoSpatialInputBridge"))
    }
}
