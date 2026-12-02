package com.acoustibench.app

import com.acoustibench.app.ui.AcoustiControlController
import com.acoustibench.app.ui.CoachRuntimeDefaults
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.ai.CoachMode
import com.acoustibench.core.ai.FrontierLlmTransport
import com.acoustibench.core.ai.FrontierProvider
import com.acoustibench.core.ai.LlmHttpResponse
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoachSelectionAndFallbackTest {
    private fun validPlanJson(yCenter: Double = 1.30): String =
        """
        {
          "planId": "live_app_plan",
          "summary": "Live coach placed a Mineral Wool panel on NORTH wall.",
          "actions": [
            {
              "type": "addBaffle",
              "baffleId": "live_north_1",
              "center": {"x": 1.80, "y": $yCenter, "z": 0.04},
              "width": 1.0,
              "height": 1.0,
              "thickness": 0.08,
              "orientation": "FACING_Z",
              "materialId": "mineral_wool_100mm",
              "mountedWall": "NORTH",
              "rationale": "Tame desk front-wall reflection"
            }
          ]
        }
        """.trimIndent()

    private fun jsonStringLiteral(raw: String): String =
        buildString(raw.length + 16) {
            append('"')
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }

    private fun geminiBody(planJson: String): String =
        """{"candidates":[{"content":{"parts":[{"text":${jsonStringLiteral(planJson)}}]}}]}"""

    private fun openAiBody(planJson: String): String =
        """{"choices":[{"message":{"content":${jsonStringLiteral(planJson)}}}]}"""

    @Test
    fun `defaults to offline mode when no API key is configured and blocks live selection until key is entered`() {
        val controller =
            AcoustiControlController(
                coachDefaults = CoachRuntimeDefaults.fromValues("", "", "", ""),
            )

        assertEquals(CoachMode.OFFLINE_DEMO, controller.selectedCoachMode)
        assertFalse(controller.canUseLiveCoach)

        controller.selectCoachMode(CoachMode.LIVE_FRONTIER)
        assertEquals(CoachMode.OFFLINE_DEMO, controller.selectedCoachMode)
        assertTrue(controller.coachStatusMessage?.contains("API key", ignoreCase = true) == true)

        controller.updateCoachApiKey("memory-only-key")
        assertTrue(controller.canUseLiveCoach)
        controller.selectCoachMode(CoachMode.LIVE_FRONTIER)
        assertEquals(CoachMode.LIVE_FRONTIER, controller.selectedCoachMode)

        controller.selectCoachProvider(FrontierProvider.OPENAI_COMPATIBLE)
        assertEquals(CoachRuntimeDefaults.DEFAULT_OPENAI_MODEL, controller.coachModelInput)

        controller.clearCoachApiKey()
        assertFalse(controller.canUseLiveCoach)
        assertEquals(CoachMode.OFFLINE_DEMO, controller.selectedCoachMode)
    }

    @Test
    fun `launchCoach runs live gemini adapter off main thread, stages plan, and builds decision transcript`() =
        runBlocking {
            var capturedHeaderKey = ""
            val transport =
                FrontierLlmTransport { _, headers, _, _ ->
                    capturedHeaderKey = headers["x-goog-api-key"] ?: ""
                    LlmHttpResponse(200, geminiBody(validPlanJson()))
                }
            val controller =
                AcoustiControlController(
                    coachDefaults = CoachRuntimeDefaults(provider = FrontierProvider.GEMINI, apiKey = "gemini-test-key"),
                    frontierTransport = transport,
                    ioDispatcher = Dispatchers.IO,
                )
            controller.selectPreset(RoomPresets.bedroomDeskStudio())
            controller.selectCoachMode(CoachMode.LIVE_FRONTIER)

            val job = controller.launchCoach(this, "Place 1 panel on NORTH wall")
            assertNotNull(job)
            job!!.join()

            assertFalse(controller.isCoachRunning)
            assertEquals("gemini-test-key", capturedHeaderKey)
            assertNull(controller.coachFallbackNote)
            assertNull(controller.coachErrorMessage)
            assertEquals(CoachMode.LIVE_FRONTIER, controller.acoustiState.pendingPlan?.plan?.mode)
            assertEquals(CoachMode.LIVE_FRONTIER, controller.acoustiState.lastCoachSummary?.actualMode)
            assertFalse(controller.acoustiState.lastCoachSummary?.usedFallback == true)

            val transcript = controller.lastCoachTranscript
            assertNotNull(transcript)
            assertEquals(CoachMode.LIVE_FRONTIER, transcript!!.actualMode)
            assertTrue(transcript.steps.any { it.stage == "Validated Plan" })
        }

    @Test
    fun `launchCoach supports openai-compatible repair loop and records repair step in transcript`() =
        runBlocking {
            var calls = 0
            var capturedUrl = ""
            val transport =
                FrontierLlmTransport { url, _, _, _ ->
                    capturedUrl = url
                    calls++
                    val payload = if (calls == 1) validPlanJson(yCenter = 9.99) else validPlanJson(yCenter = 1.30)
                    LlmHttpResponse(200, openAiBody(payload))
                }
            val controller =
                AcoustiControlController(
                    coachDefaults =
                        CoachRuntimeDefaults.fromValues(
                            providerRaw = "openai_compatible",
                            modelRaw = "gpt-5-mini",
                            endpointRaw = "https://example.invalid/v1/chat/completions",
                            apiKeyRaw = "oa-key",
                        ),
                    frontierTransport = transport,
                    ioDispatcher = Dispatchers.IO,
                )
            controller.selectCoachMode(CoachMode.LIVE_FRONTIER)

            val job = controller.launchCoach(this, "Fix desk reflections")
            job!!.join()

            assertEquals("https://example.invalid/v1/chat/completions", capturedUrl)
            assertEquals(2, calls)
            assertEquals(CoachMode.LIVE_FRONTIER, controller.acoustiState.pendingPlan?.plan?.mode)
            assertTrue(controller.lastCoachTranscript?.steps?.any { it.stage == "Repair #1" } == true)
        }

    @Test
    fun `launchCoach falls back to offline demo coach on live transport failure and redacts api key`() =
        runBlocking {
            val secret = "secret-token-abc-123"
            val failingTransport =
                FrontierLlmTransport { _, _, _, _ ->
                    throw IOException("Connection refused with token $secret")
                }
            val controller =
                AcoustiControlController(
                    coachDefaults = CoachRuntimeDefaults(provider = FrontierProvider.GEMINI, apiKey = secret),
                    frontierTransport = failingTransport,
                    ioDispatcher = Dispatchers.IO,
                )
            controller.selectPreset(RoomPresets.concreteLoft())
            controller.selectCoachMode(CoachMode.LIVE_FRONTIER)

            val job = controller.launchCoach(this, "Reduce flutter echo with 3 panels")
            job!!.join()

            assertFalse(controller.isCoachRunning)
            assertNotNull(controller.coachFallbackNote)
            assertTrue(controller.coachFallbackNote!!.contains("fell back to Offline Demo Coach"))
            assertFalse(controller.coachFallbackNote!!.contains(secret))
            assertEquals(CoachMode.OFFLINE_DEMO, controller.acoustiState.pendingPlan?.plan?.mode)
            assertTrue(controller.acoustiState.lastCoachSummary?.usedFallback == true)
            assertEquals(CoachMode.OFFLINE_DEMO, controller.acoustiState.lastCoachSummary?.actualMode)
            assertTrue(controller.lastCoachTranscript?.usedFallback == true)
            assertFalse(controller.lastCoachTranscript!!.headline.contains(secret))
            assertTrue(
                controller.lastCoachTranscript!!.steps.none {
                    it.title.contains(secret) || it.detail.contains(secret)
                },
            )

            controller.applyPendingPlan()
            assertTrue(controller.acoustiState.currentScene.baffles.isNotEmpty())
        }
}
