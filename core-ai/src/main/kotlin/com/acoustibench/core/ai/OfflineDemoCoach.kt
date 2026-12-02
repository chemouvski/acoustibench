package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import java.util.Locale
import kotlin.math.min

/**
 * Deterministic, zero-network, zero-API-key rule-based acoustic coach.
 *
 * Diagnoses estimated reverberation, parallel-wall flutter echo, and untreated 1st-order
 * reflection points, then proposes up to the requested panel budget of non-overlapping
 * wall-mounted broadband absorbers validated via [CoachPlanValidator].
 */
class OfflineDemoCoach(
    private val validationConfig: PlanValidationConfig = PlanValidationConfig(),
) : AcousticCoachAdapter {
    override val mode: CoachMode = CoachMode.OFFLINE_DEMO

    private data class CandidatePlacement(
        val wall: WallFace,
        val uFraction: Double,
        val vFraction: Double,
        val materialId: String,
        val rationale: String,
    )

    override fun proposePlan(request: CoachRequest): CoachAdapterResult {
        val scene = request.scene
        val analysis = request.analysis
        val rt1k = analysis.bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
        val rt250 = analysis.bandMetrics.getValue(FrequencyBand.LOW_250).eyringRt60SecondsEstimate

        val actions = mutableListOf<CoachAction>()
        actions += buildDiagnosticExplanation(request, rt250, rt1k)

        val remainingRoomCapacity = (request.maxTotalPanels - scene.baffles.size).coerceAtLeast(0)
        val effectiveMaxTotal = min(request.maxTotalPanels, validationConfig.maxTotalPanels)
        val allowedByConfig = (effectiveMaxTotal - scene.baffles.size).coerceAtLeast(0)
        val parsedGoalBudget = extractRequestedPanelBudget(request.userGoal)
        val panelBudget =
            minOf(
                parsedGoalBudget ?: request.maxPanelsToAdd,
                request.maxPanelsToAdd,
                remainingRoomCapacity,
                allowedByConfig,
                validationConfig.maxNewPanelsPerPlan,
            ).coerceAtLeast(0)

        var workingScene = scene
        var addedCount = 0
        var idCounter = 1
        var probesEvaluated = 0
        var probesRejected = 0
        val existingIds = scene.baffles.mapTo(HashSet()) { it.id }

        if (panelBudget > 0) {
            val candidates = buildCandidatePlacements(request)
            for (candidate in candidates) {
                if (addedCount >= panelBudget) {
                    break
                }
                while ("demo_panel_$idCounter" in existingIds) {
                    idCounter++
                }
                val baffleId = "demo_panel_$idCounter"
                val addAction = materializeAction(baffleId, workingScene.dimensions, candidate)
                val singleStepPlan =
                    CoachPlan(
                        planId = "probe_$baffleId",
                        summary = "Probe placement",
                        mode = CoachMode.OFFLINE_DEMO,
                        actions = listOf(addAction),
                    )
                val probeConfig =
                    validationConfig.copy(
                        maxTotalPanels = effectiveMaxTotal,
                        maxNewPanelsPerPlan = 1,
                    )
                probesEvaluated++
                val validation = CoachPlanValidator.validate(workingScene, singleStepPlan, probeConfig)
                if (validation is PlanValidationResult.Valid) {
                    actions += addAction
                    workingScene = validation.resultingScene
                    existingIds += baffleId
                    idCounter++
                    addedCount++
                } else {
                    probesRejected++
                }
            }
        }

        val summary =
            if (addedCount == 0) {
                String.format(
                    Locale.US,
                    "Offline Demo Coach diagnosis only (estimated 1 kHz Eyring RT60 %.2f s; no additional panels placed within budget/clearance limits).",
                    rt1k,
                )
            } else {
                String.format(
                    Locale.US,
                    "Offline Demo Coach placed %d validated broadband panel(s) targeting early reflections and reverberation (baseline estimated 1 kHz Eyring RT60: %.2f s).",
                    addedCount,
                    rt1k,
                )
            }

        val fullPlan =
            CoachPlan(
                planId = "offline_demo_${scene.id}_p$addedCount",
                summary = summary,
                mode = CoachMode.OFFLINE_DEMO,
                actions = actions,
            )

        val finalConfig =
            validationConfig.copy(
                maxTotalPanels = effectiveMaxTotal,
                maxNewPanelsPerPlan = maxOf(1, request.maxPanelsToAdd),
            )
        return when (val finalCheck = CoachPlanValidator.validate(scene, fullPlan, finalConfig)) {
            is PlanValidationResult.Valid -> {
                val trace =
                    CoachExecutionTrace(
                        mode = CoachMode.OFFLINE_DEMO,
                        providerLabel = "Offline Demo Coach",
                        promptSummary = request.userGoal.trim(),
                        promptCharCount = 0,
                        attempts =
                            listOf(
                                CoachAttemptRecord(
                                    attemptNumber = 1,
                                    isRepairRound = false,
                                    providerLabel = "Offline Demo Coach",
                                    outcome = CoachAttemptOutcome.ACCEPTED,
                                    detail =
                                        "Evaluated $probesEvaluated candidate slot(s), accepted $addedCount panel(s) (+1 diagnostic).",
                                    proposedActionCount = finalCheck.plan.actions.size,
                                ),
                            ),
                        repairRounds = 0,
                        candidateProbesEvaluated = probesEvaluated,
                        candidateProbesRejected = probesRejected,
                    )
                CoachAdapterResult.Success(
                    plan = finalCheck.plan,
                    validatedScene = finalCheck.resultingScene,
                    trace = trace,
                )
            }
            is PlanValidationResult.Invalid -> {
                val trace =
                    CoachExecutionTrace(
                        mode = CoachMode.OFFLINE_DEMO,
                        providerLabel = "Offline Demo Coach",
                        promptSummary = request.userGoal.trim(),
                        promptCharCount = 0,
                        attempts =
                            listOf(
                                CoachAttemptRecord(
                                    attemptNumber = 1,
                                    isRepairRound = false,
                                    providerLabel = "Offline Demo Coach",
                                    outcome = CoachAttemptOutcome.VALIDATION_FAILED,
                                    validationErrors = finalCheck.errors,
                                    detail = finalCheck.errors.joinToString("; ") { it.message },
                                    proposedActionCount = fullPlan.actions.size,
                                ),
                            ),
                        repairRounds = 0,
                        candidateProbesEvaluated = probesEvaluated,
                        candidateProbesRejected = probesRejected,
                    )
                CoachAdapterResult.Failure(
                    reason = "Offline Demo Coach failed internal validation",
                    errors = finalCheck.errors,
                    trace = trace,
                )
            }
        }
    }

    private fun buildDiagnosticExplanation(
        request: CoachRequest,
        rt250: Double,
        rt1k: Double,
    ): CoachAction.ExplainIssue {
        val midMetrics = request.analysis.bandMetrics.getValue(FrequencyBand.MID_1000)
        val flutterText =
            if (request.analysis.flutterEchoRisks.isEmpty()) {
                "no severe parallel-wall flutter axes flagged"
            } else {
                "flutter risk on " +
                    request.analysis.flutterEchoRisks.joinToString(", ") {
                        "${it.wallA.name}/${it.wallB.name}"
                    }
            }
        val combText =
            request.analysis.combFilterRisks.firstOrNull()?.let { topComb ->
                String.format(
                    Locale.US,
                    "; earliest comb-filter notch ~%.0f Hz on %s",
                    topComb.firstNotchHz,
                    topComb.wall.name,
                )
            } ?: ""
        val fitzroyNote =
            if (midMetrics.fitzroyRt60SecondsEstimate > rt1k * 1.15) {
                String.format(
                    Locale.US,
                    " (Fitzroy axial estimate %.2f s indicates uneven axis damping)",
                    midMetrics.fitzroyRt60SecondsEstimate,
                )
            } else {
                ""
            }
        val issueCode =
            when {
                request.analysis.flutterEchoRisks.isNotEmpty() -> "FLUTTER_AND_EARLY_REFLECTIONS"
                rt1k > 0.6 -> "HIGH_ESTIMATED_RT60"
                request.analysis.combFilterRisks.isNotEmpty() -> "EARLY_REFLECTION_COMB_FILTERING"
                else -> "EARLY_REFLECTION_CONTROL"
            }
        return CoachAction.ExplainIssue(
            issueCode = issueCode,
            explanation =
                String.format(
                    Locale.US,
                    "Estimated diffuse-field Eyring RT60 is %.2f s at 1 kHz (%.2f s at 250 Hz)%s; %s%s. Values are geometric-acoustics estimates, not physical measurements.",
                    rt1k,
                    rt250,
                    fitzroyNote,
                    flutterText,
                    combText,
                ),
        )
    }

    private fun buildCandidatePlacements(request: CoachRequest): List<CandidatePlacement> {
        val scene = request.scene
        val dims = scene.dimensions
        val preferredMat = extractPreferredMaterialId(request.userGoal)
        val candidates = mutableListOf<CandidatePlacement>()

        // 1. Strongest untreated non-floor 1st-order reflection points
        val untreatedFirstOrder =
            request.analysis.reflectionPaths
                .filter { it.order == 1 && it.interceptedBaffleIds.isEmpty() && it.walls.first() != WallFace.FLOOR }
                .sortedByDescending { it.relativeToUnobstructedDirectDb1kHz }

        for (path in untreatedFirstOrder) {
            val wall = path.walls.first()
            val hit = path.points[1]
            val (uFrac, vFrac) = pointToWallFractions(dims, wall, hit)
            candidates +=
                CandidatePlacement(
                    wall = wall,
                    uFraction = uFrac,
                    vFraction = vFrac,
                    materialId = preferredMat,
                    rationale =
                        String.format(
                            Locale.US,
                            "Treat 1st-order specular reflection on %s (estimated %.1f dB relative to direct).",
                            wall.name,
                            path.relativeToUnobstructedDirectDb1kHz,
                        ),
                )
        }

        // 2. Parallel-wall flutter-echo risks (prefer one wall per flagged axis, excluding FLOOR)
        for (risk in request.analysis.flutterEchoRisks) {
            val targetWall =
                if (risk.wallA == WallFace.FLOOR) {
                    risk.wallB
                } else {
                    risk.wallA
                }
            candidates +=
                CandidatePlacement(
                    wall = targetWall,
                    uFraction = 0.50,
                    vFraction = 0.52,
                    materialId = preferredMat,
                    rationale = "Damp ${risk.wallA.name}/${risk.wallB.name} parallel-wall flutter echo risk.",
                )
        }

        // 3. Deterministic broadband coverage fallback grid across vertical walls & ceiling
        val fallbackWalls = listOf(WallFace.NORTH, WallFace.WEST, WallFace.EAST, WallFace.SOUTH, WallFace.CEILING)
        val fractions = listOf(0.50, 0.25, 0.75)
        for (u in fractions) {
            for (wall in fallbackWalls) {
                val mat =
                    if (wall == WallFace.CEILING && preferredMat == "mineral_wool_100mm") {
                        "acoustic_foam_50mm"
                    } else {
                        preferredMat
                    }
                candidates +=
                    CandidatePlacement(
                        wall = wall,
                        uFraction = u,
                        vFraction = 0.52,
                        materialId = mat,
                        rationale = "Add broadband absorption on $wall to lower estimated RT60 across 250 Hz - 4 kHz.",
                    )
            }
        }

        return candidates
    }

    private fun materializeAction(
        baffleId: String,
        dims: RoomDimensions,
        candidate: CandidatePlacement,
    ): CoachAction.AddBaffle {
        val thickness = 0.08
        val (uSpan, vSpan) = wallInPlaneSpans(dims, candidate.wall)
        val panelWidth = min(1.20, (uSpan - 0.30).coerceAtLeast(0.40))
        val panelHeight = min(1.20, (vSpan - 0.30).coerceAtLeast(0.40))

        val uMin = panelWidth * 0.5 + 0.05
        val uMax = (uSpan - panelWidth * 0.5 - 0.05).coerceAtLeast(uMin)
        val vMin = panelHeight * 0.5 + 0.05
        val vMax = (vSpan - panelHeight * 0.5 - 0.05).coerceAtLeast(vMin)

        val u = (candidate.uFraction * uSpan).coerceIn(uMin, uMax)
        val v = (candidate.vFraction * vSpan).coerceIn(vMin, vMax)

        val orientation: BaffleOrientation
        val center: Vec3
        when (candidate.wall) {
            WallFace.WEST -> {
                orientation = BaffleOrientation.FACING_X
                center = Vec3(thickness * 0.5, v, u)
            }
            WallFace.EAST -> {
                orientation = BaffleOrientation.FACING_X
                center = Vec3(dims.width - thickness * 0.5, v, u)
            }
            WallFace.FLOOR -> {
                orientation = BaffleOrientation.FACING_Y
                center = Vec3(u, thickness * 0.5, v)
            }
            WallFace.CEILING -> {
                orientation = BaffleOrientation.FACING_Y
                center = Vec3(u, dims.height - thickness * 0.5, v)
            }
            WallFace.NORTH -> {
                orientation = BaffleOrientation.FACING_Z
                center = Vec3(u, v, thickness * 0.5)
            }
            WallFace.SOUTH -> {
                orientation = BaffleOrientation.FACING_Z
                center = Vec3(u, v, dims.length - thickness * 0.5)
            }
        }

        return CoachAction.AddBaffle(
            baffleId = baffleId,
            center = center,
            width = panelWidth,
            height = panelHeight,
            thickness = thickness,
            orientation = orientation,
            materialId = candidate.materialId,
            mountedWall = candidate.wall,
            rationale = candidate.rationale,
        )
    }

    private fun wallInPlaneSpans(
        dims: RoomDimensions,
        wall: WallFace,
    ): Pair<Double, Double> =
        when (wall) {
            WallFace.WEST, WallFace.EAST -> dims.length to dims.height
            WallFace.FLOOR, WallFace.CEILING -> dims.width to dims.length
            WallFace.NORTH, WallFace.SOUTH -> dims.width to dims.height
        }

    private fun pointToWallFractions(
        dims: RoomDimensions,
        wall: WallFace,
        point: Vec3,
    ): Pair<Double, Double> =
        when (wall) {
            WallFace.WEST, WallFace.EAST -> (point.z / dims.length) to (point.y / dims.height)
            WallFace.FLOOR, WallFace.CEILING -> (point.x / dims.width) to (point.z / dims.length)
            WallFace.NORTH, WallFace.SOUTH -> (point.x / dims.width) to (point.y / dims.height)
        }

    internal fun extractRequestedPanelBudget(goal: String): Int? {
        val match = PANEL_BUDGET_REGEX.find(goal) ?: return null
        val count = match.groupValues[1].toIntOrNull() ?: return null
        return count.coerceIn(1, 12)
    }

    internal fun extractPreferredMaterialId(goal: String): String {
        val lower = goal.lowercase(Locale.US)
        return when {
            "diffus" in lower || "wood" in lower || "slat" in lower -> "slatted_wood_diffuser"
            "curtain" in lower || "drape" in lower || "window" in lower -> "heavy_curtain"
            "bass" in lower || "low freq" in lower || "250" in lower || "mode" in lower -> "bass_trap_corner"
            "foam" in lower -> "acoustic_foam_50mm"
            else -> "mineral_wool_100mm"
        }
    }

    companion object {
        private val PANEL_BUDGET_REGEX =
            Regex("""\b(\d{1,2})\s*(?:panel|panels|baffle|baffles)\b""", RegexOption.IGNORE_CASE)
    }
}
