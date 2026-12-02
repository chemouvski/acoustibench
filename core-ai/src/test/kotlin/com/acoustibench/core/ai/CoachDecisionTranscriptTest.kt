package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.RoomPresets
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoachDecisionTranscriptTest {
    private val room = RoomPresets.bedroomDeskStudio()
    private val request =
        CoachRequest(
            scene = room,
            analysis = AcousticSolver.analyze(room),
            userGoal = "Reduce early reflections with 2 panels",
            maxPanelsToAdd = 4,
            maxTotalPanels = 16,
        )

    private fun geminiPayload(planJson: String): String {
        val escaped = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(planJson))
        return """{"candidates":[{"content":{"parts":[{"text":$escaped}]}}]}"""
    }

    private fun validPlanJson(
        yCenter: Double = 1.30,
        materialId: String = "mineral_wool_100mm",
    ): String =
        """
        {
          "planId": "transcript_test_plan",
          "summary": "Place broadband panel on NORTH wall.",
          "actions": [
            {
              "type": "addBaffle",
              "baffleId": "ai_north_1",
              "center": {"x": 1.80, "y": $yCenter, "z": 0.04},
              "width": 1.0,
              "height": 1.0,
              "thickness": 0.08,
              "orientation": "FACING_Z",
              "materialId": "$materialId",
              "mountedWall": "NORTH",
              "rationale": "Absorb front-wall 1st-order bounce"
            }
          ]
        }
        """.trimIndent()

    @Test
    fun `live direct success builds prompt, model JSON, validator, and validated plan steps with material names`() {
        val transport =
            FrontierLlmTransport { _, _, _, _ ->
                LlmHttpResponse(200, geminiPayload(validPlanJson(materialId = "slatted_wood_diffuser")))
            }
        val adapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "secret-live-key"),
                transport = transport,
            )

        val result = adapter.proposePlan(request)
        assertTrue(result is CoachAdapterResult.Success)
        val transcript = CoachDecisionTranscriptBuilder.build(request, result, secretToRedact = "secret-live-key")

        assertEquals(CoachMode.LIVE_FRONTIER, transcript.actualMode)
        assertFalse(transcript.usedFallback)
        assertEquals(listOf("Prompt", "Model JSON", "Validator", "Validated Plan"), transcript.steps.map { it.stage })
        val finalStep = transcript.steps.last()
        assertEquals(TranscriptStepStatus.PASS, finalStep.status)
        assertTrue(finalStep.title.contains("1 total panel(s) (+1)"))
        assertTrue(finalStep.detail.contains("Slatted Wood Diffuser"))
    }

    @Test
    fun `live repair retry captures validation error, repair round, and final accepted plan`() {
        var calls = 0
        val transport =
            FrontierLlmTransport { _, _, _, _ ->
                calls++
                val json = if (calls == 1) validPlanJson(yCenter = 9.99) else validPlanJson(yCenter = 1.30)
                LlmHttpResponse(200, geminiPayload(json))
            }
        val adapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "repair-key", maxRepairAttempts = 1),
                transport = transport,
            )

        val result = adapter.proposePlan(request) as CoachAdapterResult.Success
        assertEquals(1, result.trace?.repairRounds)
        assertEquals(2, result.trace?.attempts?.size)
        assertEquals(CoachAttemptOutcome.VALIDATION_FAILED, result.trace?.attempts?.get(0)?.outcome)
        assertEquals(CoachAttemptOutcome.ACCEPTED, result.trace?.attempts?.get(1)?.outcome)

        val transcript = CoachDecisionTranscriptBuilder.build(request, result)
        val stages = transcript.steps.map { it.stage }
        assertTrue(stages.contains("Prompt"))
        assertTrue(stages.contains("Validator"))
        assertTrue(stages.contains("Repair #1"))
        assertTrue(stages.contains("Validated Plan"))
        assertTrue(transcript.steps.any { it.detail.contains("OUT_OF_BOUNDS") })
        assertTrue(transcript.headline.contains("1 repair(s)"))
    }

    @Test
    fun `resilient fallback to offline records fallback reason, offline diagnostics, and redacts secret`() {
        val secret = "super-secret-api-key-999"
        val transport =
            FrontierLlmTransport { _, _, _, _ ->
                throw IOException("Network failure using key=$secret")
            }
        val live =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = secret),
                transport = transport,
            )
        val report = ResilientAcousticCoachAdapter(liveAdapter = live).proposePlanWithReport(request)

        assertTrue(report.usedFallback)
        assertEquals(CoachMode.OFFLINE_DEMO, report.actualMode)
        assertFalse(report.fallbackReason.orEmpty().contains(secret))

        val transcript = CoachDecisionTranscriptBuilder.build(request, report, secretToRedact = secret)
        assertTrue(transcript.usedFallback)
        assertTrue(transcript.steps.any { it.stage == "Fallback" })
        assertTrue(transcript.steps.any { it.stage == "Offline Rules" })
        assertTrue(transcript.steps.any { it.stage == "Validated Plan" })
        assertFalse(transcript.headline.contains(secret))
        assertTrue(transcript.steps.none { it.title.contains(secret) || it.detail.contains(secret) })
    }

    @Test
    fun `offline demo coach produces deterministic trace and transcript with panel and material summary`() {
        val result = OfflineDemoCoach().proposePlan(request) as CoachAdapterResult.Success
        val trace = result.trace!!
        assertEquals(CoachMode.OFFLINE_DEMO, trace.mode)
        assertTrue(trace.candidateProbesEvaluated >= 2)

        val transcript = CoachDecisionTranscriptBuilder.build(request, result)
        assertEquals(CoachMode.OFFLINE_DEMO, transcript.actualMode)
        assertEquals(listOf("Prompt", "Offline Rules", "Validator", "Validated Plan"), transcript.steps.map { it.stage })
        assertTrue(transcript.steps.last().detail.contains("Mineral Wool"))
    }
}
