package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomPresets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OfflineDemoCoachTest {
    private val coach = OfflineDemoCoach()

    @Test
    fun `proposePlan is strictly deterministic`() {
        val loft = RoomPresets.concreteLoft()
        val request =
            CoachRequest(
                scene = loft,
                analysis = AcousticSolver.analyze(loft),
                userGoal = "Reduce flutter echo and early reflections with 4 panels",
                maxPanelsToAdd = 4,
            )

        val first = coach.proposePlan(request)
        val second = coach.proposePlan(request)

        assertTrue(first is CoachAdapterResult.Success)
        assertEquals(first, second)
    }

    @Test
    fun `improves estimated Eyring and Sabine RT60 across all four canonical presets`() {
        for (preset in RoomPresets.all) {
            val beforeAnalysis = AcousticSolver.analyze(preset)
            val request =
                CoachRequest(
                    scene = preset,
                    analysis = beforeAnalysis,
                    userGoal = "Fix early reflections and reduce reverberation",
                    maxPanelsToAdd = 4,
                    maxTotalPanels = 16,
                )

            val result = coach.proposePlan(request)
            assertTrue(result is CoachAdapterResult.Success, "Coach failed for preset ${preset.id}")

            val success = result as CoachAdapterResult.Success
            assertEquals(CoachMode.OFFLINE_DEMO, success.plan.mode)
            assertTrue(success.validatedScene.baffles.size > preset.baffles.size)
            assertTrue(success.validatedScene.baffles.size <= preset.baffles.size + 4)

            val afterAnalysis = AcousticSolver.analyze(success.validatedScene)
            for (band in FrequencyBand.entries) {
                val beforeBand = beforeAnalysis.bandMetrics.getValue(band)
                val afterBand = afterAnalysis.bandMetrics.getValue(band)
                assertTrue(
                    afterBand.eyringRt60SecondsEstimate < beforeBand.eyringRt60SecondsEstimate,
                    "Expected lower Eyring RT60 on ${preset.id} at $band",
                )
                assertTrue(
                    afterBand.sabineRt60SecondsEstimate < beforeBand.sabineRt60SecondsEstimate,
                    "Expected lower Sabine RT60 on ${preset.id} at $band",
                )
            }
        }
    }

    @Test
    fun `respects requested panel budget in goal text and full capacity room`() {
        val studio = RoomPresets.bedroomDeskStudio()
        val request =
            CoachRequest(
                scene = studio,
                analysis = AcousticSolver.analyze(studio),
                userGoal = "Reduce flutter echo at the desk using max 2 panels",
                maxPanelsToAdd = 6,
            )
        val res = coach.proposePlan(request) as CoachAdapterResult.Success
        val addedCount = res.plan.actions.count { it is CoachAction.AddBaffle }
        assertTrue(addedCount in 1..2)

        // Room already at maxTotalPanels = 1 returns explanation-only valid plan
        val onePanelBooth = RoomPresets.podcastBooth()
        val fullRequest =
            CoachRequest(
                scene = onePanelBooth,
                analysis = AcousticSolver.analyze(onePanelBooth),
                userGoal = "Add panels if space allows",
                maxPanelsToAdd = 4,
                maxTotalPanels = 1,
            )
        val fullRes = coach.proposePlan(fullRequest)
        assertTrue(fullRes is CoachAdapterResult.Success)
        val fullSuccess = fullRes as CoachAdapterResult.Success
        assertEquals(1, fullSuccess.validatedScene.baffles.size)
        assertTrue(fullSuccess.plan.actions.any { it is CoachAction.ExplainIssue })
    }
}
