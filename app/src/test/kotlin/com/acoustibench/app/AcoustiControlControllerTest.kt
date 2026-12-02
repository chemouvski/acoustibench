package com.acoustibench.app

import android.app.Application
import com.acoustibench.app.platform.LaunchActivity
import com.acoustibench.app.platform.SpatialApplication
import com.acoustibench.app.spatial.AppSpaceMode
import com.acoustibench.app.spatial.AudioLoopTrack
import com.acoustibench.app.spatial.EnvironmentOverlayMode
import com.acoustibench.app.spatial.SpatialInputEvent
import com.acoustibench.app.ui.AcoustiControlController
import com.acoustibench.app.ui.ControlDeckTab
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.state.ComparisonMode
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AcoustiControlControllerTest {
    @Test
    fun `spawning and removing baffle updates core state and scene diagnostics`() {
        val controller = AcoustiControlController()
        val initialCount = controller.acoustiState.currentScene.baffles.size

        controller.selectWall(WallFace.NORTH)
        controller.spawnBaffleOnSelectedWall()

        assertEquals(initialCount + 1, controller.acoustiState.currentScene.baffles.size)
        assertNotNull(controller.selectedBaffleId)
        assertNull(controller.acoustiState.lastError)
        assertTrue(controller.sceneDiagnostics.syncedEntityCount >= 3)

        controller.removeSelectedBaffle()
        assertEquals(initialCount, controller.acoustiState.currentScene.baffles.size)
    }

    @Test
    fun `offline coach stages preview plan, applies cleanly, and supports undo and AB toggle`() {
        val controller = AcoustiControlController()
        controller.selectPreset(RoomPresets.concreteLoft())
        val baselineRt1k =
            controller.acoustiState.baselineAnalysis.bandMetrics
                .getValue(FrequencyBand.MID_1000)
                .eyringRt60SecondsEstimate

        controller.runCoach("Reduce flutter echo and early reflections with 4 panels")
        assertNotNull(controller.acoustiState.pendingPlan)

        controller.applyPendingPlan()
        assertNull(controller.acoustiState.pendingPlan)
        assertTrue(controller.acoustiState.currentScene.baffles.isNotEmpty())
        val treatedRt1k =
            controller.acoustiState.currentAnalysis.bandMetrics
                .getValue(FrequencyBand.MID_1000)
                .eyringRt60SecondsEstimate
        assertTrue(treatedRt1k < baselineRt1k)

        controller.toggleBeforeAfter()
        assertEquals(ComparisonMode.BEFORE_BASELINE, controller.acoustiState.comparisonMode)
        assertEquals(0, controller.acoustiState.displayedScene.baffles.size)

        controller.toggleBeforeAfter()
        assertEquals(ComparisonMode.AFTER_CURRENT, controller.acoustiState.comparisonMode)

        controller.undo()
        assertEquals(0, controller.acoustiState.currentScene.baffles.size)
    }

    @Test
    fun `preset json export and import round trips current room`() {
        val controller = AcoustiControlController()
        controller.selectPreset(RoomPresets.podcastBooth())
        controller.exportPresetJson()
        val exported = controller.presetJsonText
        assertTrue(exported.contains("\"schemaVersion\": 1"))

        controller.selectPreset(RoomPresets.bedroomDeskStudio())
        controller.updatePresetJsonText(exported)
        controller.importPresetJson()

        assertEquals("podcast_booth", controller.acoustiState.currentScene.id)
        assertNull(controller.acoustiState.lastError)
    }

    @Test
    fun `spatial bridge stubs toggle cleanly and forward simulated tap events`() {
        val controller = AcoustiControlController()
        controller.selectPreset(RoomPresets.podcastBooth())
        val existingBaffleId = controller.acoustiState.currentScene.baffles.first().id

        controller.selectBaffle(null)
        controller.bridges.input.emitSimulatedEvent(SpatialInputEvent.TapBaffle(existingBaffleId))
        assertEquals(existingBaffleId, controller.selectedBaffleId)

        controller.toggleSpaceMode()
        assertEquals(AppSpaceMode.FULL_SPACE, controller.containerStatus.spaceMode)

        controller.toggleEnvironmentMode()
        assertEquals(EnvironmentOverlayMode.SIMULATED_VST_AND_MESH, controller.environmentStatus.mode)

        controller.toggleAudioPlayback()
        controller.selectAudioTrack(AudioLoopTrack.ACOUSTIC_GUITAR)
        assertTrue(controller.audioState.isPlaying)
        assertEquals(AudioLoopTrack.ACOUSTIC_GUITAR, controller.audioState.activeTrack)

        controller.toggleAudioPlayback()
        assertFalse(controller.audioState.isPlaying)
    }

    @Test
    fun `spatial sdk entry points and control deck navigation are wired cleanly`() {
        assertTrue(Application::class.java.isAssignableFrom(SpatialApplication::class.java))
        assertTrue(SpatialLaunchActivity::class.java.isAssignableFrom(LaunchActivity::class.java))
        val entry: (SpatialAppScope) -> Unit = ::mainApp
        assertNotNull(entry)

        val controller = AcoustiControlController()
        assertEquals(ControlDeckTab.ROOM_AND_PANELS, controller.activeTab)
        controller.selectTab(ControlDeckTab.AI_COACH)
        assertEquals(ControlDeckTab.AI_COACH, controller.activeTab)
        controller.selectTab(ControlDeckTab.AUDIO_AND_PRESETS)
        assertEquals(ControlDeckTab.AUDIO_AND_PRESETS, controller.activeTab)
        controller.selectTab(ControlDeckTab.ROOM_AND_PANELS)
        assertEquals(ControlDeckTab.ROOM_AND_PANELS, controller.activeTab)

        assertTrue(controller.showQuickStart)
        controller.setQuickStartVisible(false)
        assertFalse(controller.showQuickStart)

        assertFalse(controller.containerStatus.volumetricStageOpen)
        controller.toggleVolumetricStage()
        assertTrue(controller.containerStatus.volumetricStageOpen)
    }
}
