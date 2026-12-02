package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.RoomPresets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LiveFrontierCoachAdapterTest {
    private val room = RoomPresets.bedroomDeskStudio()
    private val request =
        CoachRequest(
            scene = room,
            analysis = AcousticSolver.analyze(room),
            userGoal = "Fix early reflections with 2 panels",
            maxPanelsToAdd = 4,
            maxTotalPanels = 16,
        )

    private fun validInnerPlanJson(yCenter: Double = 1.30): String =
        """
        {
          "planId": "gemini_plan_1",
          "summary": "Place broadband absorber on NORTH wall.",
          "actions": [
            {
              "type": "addBaffle",
              "baffleId": "ai_north_1",
              "center": {"x": 1.80, "y": $yCenter, "z": 0.04},
              "width": 1.0,
              "height": 1.0,
              "thickness": 0.08,
              "orientation": "FACING_Z",
              "materialId": "mineral_wool_100mm",
              "mountedWall": "NORTH",
              "rationale": "Absorb front-wall 1st-order bounce"
            }
          ]
        }
        """.trimIndent()

    @Test
    fun `gemini adapter sends x-goog-api-key header, strips markdown fences, and validates plan`() {
        var capturedUrl = ""
        var capturedHeaders: Map<String, String> = emptyMap()
        val innerJson = "```json\n${validInnerPlanJson()}\n```"
        val escapedInner =
            kotlinx.serialization.json.Json.encodeToString(
                kotlinx.serialization.json.JsonPrimitive.serializer(),
                kotlinx.serialization.json.JsonPrimitive(innerJson),
            )
        val transport =
            FrontierLlmTransport { url, headers, _, _ ->
                capturedUrl = url
                capturedHeaders = headers
                LlmHttpResponse(
                    statusCode = 200,
                    body = """{"candidates":[{"content":{"parts":[{"text":$escapedInner}]}}]}""",
                )
            }

        val adapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "test-key-123"),
                transport = transport,
            )
        val result = adapter.proposePlan(request)

        assertTrue(result is CoachAdapterResult.Success)
        assertTrue(capturedUrl.contains("generateContent"))
        assertEquals("test-key-123", capturedHeaders["x-goog-api-key"])
        val success = result as CoachAdapterResult.Success
        assertEquals(CoachMode.LIVE_FRONTIER, success.plan.mode)
        assertEquals(1, success.validatedScene.baffles.size)
    }

    @Test
    fun `openai-compatible adapter sends Bearer auth and parses valid plan`() {
        var capturedAuth = ""
        val escapedInner =
            kotlinx.serialization.json.Json.encodeToString(
                kotlinx.serialization.json.JsonPrimitive.serializer(),
                kotlinx.serialization.json.JsonPrimitive(validInnerPlanJson()),
            )
        val transport =
            FrontierLlmTransport { _, headers, _, _ ->
                capturedAuth = headers["Authorization"] ?: ""
                LlmHttpResponse(
                    statusCode = 200,
                    body = """{"choices":[{"message":{"content":$escapedInner}}]}""",
                )
            }

        val adapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.openAiCompatible(apiKey = "oa-secret", model = "gpt-5-mini"),
                transport = transport,
            )
        val result = adapter.proposePlan(request)

        assertEquals("Bearer oa-secret", capturedAuth)
        assertTrue(result is CoachAdapterResult.Success)
    }

    @Test
    fun `repair loop feeds OUT_OF_BOUNDS validation errors back to model and succeeds on retry`() {
        val prompts = mutableListOf<String>()
        var callCount = 0
        val transport =
            FrontierLlmTransport { _, _, body, _ ->
                prompts += body
                callCount++
                val payload = if (callCount == 1) validInnerPlanJson(yCenter = 9.99) else validInnerPlanJson(yCenter = 1.30)
                val escaped =
                    kotlinx.serialization.json.Json.encodeToString(
                        kotlinx.serialization.json.JsonPrimitive.serializer(),
                        kotlinx.serialization.json.JsonPrimitive(payload),
                    )
                LlmHttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":$escaped}]}}]}""")
            }

        val adapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "k", maxRepairAttempts = 1),
                transport = transport,
            )
        val result = adapter.proposePlan(request)

        assertEquals(2, callCount)
        assertTrue(prompts[1].contains("PREVIOUS_OUTPUT_REJECTED"))
        assertTrue(prompts[1].contains("OUT_OF_BOUNDS"))
        assertTrue(result is CoachAdapterResult.Success)
    }

    @Test
    fun `blank api key, HTTP errors, and exceptions fail cleanly and resilient adapter falls back offline`() {
        var called = false
        val blankAdapter =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "   "),
                transport = FrontierLlmTransport { _, _, _, _ ->
                    called = true
                    LlmHttpResponse(200, "{}")
                },
            )
        assertTrue(blankAdapter.proposePlan(request) is CoachAdapterResult.Failure)
        assertFalse(called)

        val failingTransport =
            FrontierLlmTransport { _, _, _, _ ->
                LlmHttpResponse(429, """{"error":"rate limit"}""")
            }
        val liveFail =
            LiveFrontierCoachAdapter(
                config = FrontierModelConfig.gemini(apiKey = "k"),
                transport = failingTransport,
            )
        val resilient = ResilientAcousticCoachAdapter(liveAdapter = liveFail)
        val report = resilient.proposePlanWithReport(request)

        assertEquals(CoachMode.LIVE_FRONTIER, report.requestedMode)
        assertEquals(CoachMode.OFFLINE_DEMO, report.actualMode)
        assertTrue(report.usedFallback)
        assertTrue(report.fallbackReason?.contains("429") == true)
        assertTrue(report.result is CoachAdapterResult.Success)
    }

    @Test
    fun `prompt serializer includes coordinates, listener, sources, comb filter, and jsonSchema`() {
        val prompt = CoachPromptSerializer.serialize(request)
        assertTrue(prompt.contains("coordinateSystem:"))
        assertTrue(prompt.contains("listener:"))
        assertTrue(prompt.contains("sources:"))
        assertTrue(prompt.contains("combFilterRisks:"))
        assertTrue(prompt.contains("wallMountRule:"))
        assertTrue(prompt.contains("jsonSchema:"))
    }

    @Test
    fun `offline demo coach honors material preference in user goal`() {
        val diffuserReq = request.copy(userGoal = "Add 2 wood diffuser panels for early reflections")
        val res = OfflineDemoCoach().proposePlan(diffuserReq) as CoachAdapterResult.Success
        val addedMaterials = res.plan.actions.filterIsInstance<CoachAction.AddBaffle>().map { it.materialId }
        assertTrue(addedMaterials.isNotEmpty())
        assertTrue(addedMaterials.all { it == "slatted_wood_diffuser" })
    }
}
