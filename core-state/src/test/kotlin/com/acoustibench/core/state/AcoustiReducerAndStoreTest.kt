package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.ai.CoachMode
import com.acoustibench.core.ai.CoachRequest
import com.acoustibench.core.ai.OfflineDemoCoach
import com.acoustibench.core.ai.CoachAdapterResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AcoustiReducerAndStoreTest {
    @Test
    fun `stage, apply, undo, redo, and AB comparison preserve history and compute deltas`() {
        val store = AcoustiStore(initialScene = RoomPresets.concreteLoft(), maxHistorySize = 3)
        val initial = store.state
        val request =
            CoachRequest(
                scene = initial.currentScene,
                analysis = initial.currentAnalysis,
                userGoal = "Fix flutter echo with 4 panels",
            )
        val coachSuccess = OfflineDemoCoach().proposePlan(request) as CoachAdapterResult.Success

        store.dispatch(AcoustiAction.StageCoachPlan(coachSuccess.plan))
        assertNotNull(store.state.pendingPlan)

        store.dispatch(AcoustiAction.ApplyPendingPlan)
        assertNull(store.state.pendingPlan)
        assertTrue(store.state.canUndo)
        assertFalse(store.state.canRedo)

        val comparison = store.state.comparison
        assertTrue(comparison.panelCountDelta > 0)
        assertTrue(comparison.treatedAreaDeltaSqM > 0.0)
        assertTrue(comparison.bandDeltas.getValue(FrequencyBand.MID_1000).eyringRt60DeltaSeconds < 0.0)
        assertTrue(comparison.bandDeltas.getValue(FrequencyBand.MID_1000).fitzroyRt60DeltaSeconds < 0.0)
        assertTrue(comparison.bandDeltas.getValue(FrequencyBand.MID_1000).criticalDistanceDeltaMeters > 0.0)

        store.dispatch(AcoustiAction.ToggleComparisonMode)
        assertEquals(ComparisonMode.BEFORE_BASELINE, store.state.comparisonMode)
        assertEquals(0, store.state.displayedScene.baffles.size)

        store.dispatch(AcoustiAction.Undo)
        assertEquals(0, store.state.currentScene.baffles.size)
        assertTrue(store.state.canRedo)

        store.dispatch(AcoustiAction.Redo)
        assertEquals(comparison.panelCountDelta, store.state.currentScene.baffles.size)
    }

    @Test
    fun `baffle material update, source gain, coach outcome, and wall-flush move guard work cleanly`() {
        val store = AcoustiStore(initialScene = RoomPresets.bedroomDeskStudio())
        val panel =
            AcousticBaffle(
                id = "p_west",
                center = Vec3(0.04, 1.30, 1.50),
                width = 1.0,
                height = 1.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_X,
                materialId = "acoustic_foam_50mm",
                mountedWall = WallFace.WEST,
            )
        store.dispatch(AcoustiAction.AddBaffle(panel))
        assertNull(store.state.lastError)

        // Updating material succeeds for treatment materials and rejects surface materials
        store.dispatch(AcoustiAction.UpdateBaffleMaterial("p_west", "mineral_wool_100mm"))
        assertEquals("mineral_wool_100mm", store.state.currentScene.baffles.single().materialId)

        store.dispatch(AcoustiAction.UpdateBaffleMaterial("p_west", "bare_concrete"))
        assertNotNull(store.state.lastError)
        store.dispatch(AcoustiAction.ClearError)
        assertNull(store.state.lastError)

        // Detaching a WEST-mounted panel into mid-room without clearing mountedWall fails
        store.dispatch(AcoustiAction.MoveBaffle("p_west", Vec3(1.50, 1.30, 1.50)))
        assertNotNull(store.state.lastError)
        store.dispatch(AcoustiAction.ClearError)

        // Source gain & coach provenance summary
        val srcId = store.state.currentScene.sources.first().id
        store.dispatch(AcoustiAction.SetSourceGain(srcId, -6.0))
        assertEquals(-6.0, store.state.currentScene.sources.first().gainDb, 1e-9)

        val summary =
            CoachSessionSummary(
                requestedMode = CoachMode.LIVE_FRONTIER,
                actualMode = CoachMode.OFFLINE_DEMO,
                usedFallback = true,
                summary = "Fallback used cleanly",
                fallbackReason = "Offline mode",
            )
        store.dispatch(AcoustiAction.RecordCoachOutcome(summary))
        assertEquals(summary, store.state.lastCoachSummary)
    }
}
