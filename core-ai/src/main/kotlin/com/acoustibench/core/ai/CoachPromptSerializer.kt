package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.MaterialCatalog
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.WallFace
import java.util.Locale

/**
 * Input bundle passed to an [AcousticCoachAdapter].
 */
data class CoachRequest(
    val scene: RoomScene,
    val analysis: AcousticAnalysisResult,
    val userGoal: String,
    val maxPanelsToAdd: Int = 4,
    val maxTotalPanels: Int = 16,
) {
    init {
        require(userGoal.isNotBlank() && userGoal.length <= 500) {
            "userGoal must be non-blank and <= 500 characters"
        }
        require(maxPanelsToAdd in 1..12) {
            "maxPanelsToAdd must be in 1..12, got $maxPanelsToAdd"
        }
        require(maxTotalPanels in 1..32) {
            "maxTotalPanels must be in 1..32, got $maxTotalPanels"
        }
    }
}

/**
 * Serializes a [CoachRequest] into a compact, deterministic prompt describing the room geometry,
 * estimated acoustic KPIs, dominant 1st-order reflections, and strict JSON output schema.
 */
object CoachPromptSerializer {
    fun serialize(request: CoachRequest): String {
        val scene = request.scene
        val analysis = request.analysis
        val dims = scene.dimensions

        val sb = StringBuilder()
        sb.appendLine("ACOUSTIBENCH_COACH_REQUEST")
        sb.appendLine("goal: ${request.userGoal.trim()}")
        sb.appendLine("constraints: maxPanelsToAdd=${request.maxPanelsToAdd}, maxTotalPanels=${request.maxTotalPanels}")
        sb.appendLine(
            "coordinateSystem: X=West(0)..East(width), Y=Floor(0)..Ceiling(height), Z=North(0)..South(length)",
        )
        sb.appendLine(
            String.format(
                Locale.US,
                "room: id=%s, dims=(%.2f, %.2f, %.2f)m, volume=%.2fm3, existingPanels=%d",
                scene.id,
                dims.width,
                dims.height,
                dims.length,
                analysis.roomVolumeCubicMeters,
                scene.baffles.size,
            ),
        )
        sb.appendLine(
            String.format(
                Locale.US,
                "listener: pos=(%.2f, %.2f, %.2f) fwd=(%.2f, %.2f, %.2f)",
                scene.listener.position.x,
                scene.listener.position.y,
                scene.listener.position.z,
                scene.listener.unitForward.x,
                scene.listener.unitForward.y,
                scene.listener.unitForward.z,
            ),
        )
        sb.appendLine("sources:")
        for (source in scene.sources) {
            sb.appendLine(
                String.format(
                    Locale.US,
                    "  - id=%s name=%s kind=%s pos=(%.2f, %.2f, %.2f) gainDb=%.1f",
                    source.id,
                    source.name,
                    source.kind.name,
                    source.position.x,
                    source.position.y,
                    source.position.z,
                    source.gainDb,
                ),
            )
        }
        sb.append("walls:")
        for (face in WallFace.entries) {
            sb.append(" ${face.name}=${scene.wallMaterialIds.getValue(face)}")
        }
        sb.appendLine()

        if (scene.baffles.isEmpty()) {
            sb.appendLine("existingBaffles: NONE")
        } else {
            sb.appendLine("existingBaffles:")
            for (baffle in scene.baffles) {
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  - id=%s wall=%s orientation=%s mat=%s center=(%.2f, %.2f, %.2f) size=(%.2f, %.2f, %.2f)",
                        baffle.id,
                        baffle.mountedWall?.name ?: "FREESTANDING",
                        baffle.orientation.name,
                        baffle.materialId,
                        baffle.center.x,
                        baffle.center.y,
                        baffle.center.z,
                        baffle.width,
                        baffle.height,
                        baffle.thickness,
                    ),
                )
            }
        }

        val m250 = analysis.bandMetrics.getValue(FrequencyBand.LOW_250)
        val m1k = analysis.bandMetrics.getValue(FrequencyBand.MID_1000)
        val m4k = analysis.bandMetrics.getValue(FrequencyBand.HIGH_4000)
        sb.appendLine(
            String.format(
                Locale.US,
                "estimates: eyringRT60=(250Hz:%.2fs, 1kHz:%.2fs, 4kHz:%.2fs), fitzroyRT60_1kHz=%.2fs, diffuseC50_1kHz=%.2fdB, criticalDist_1kHz=%.2fm, schroeder=%.0fHz",
                m250.eyringRt60SecondsEstimate,
                m1k.eyringRt60SecondsEstimate,
                m4k.eyringRt60SecondsEstimate,
                m1k.fitzroyRt60SecondsEstimate,
                m1k.diffuseClarityC50DbEstimate,
                m1k.criticalDistanceMetersEstimate,
                analysis.schroederFrequencyHzEstimate,
            ),
        )

        if (analysis.flutterEchoRisks.isNotEmpty()) {
            val riskSummary =
                analysis.flutterEchoRisks.joinToString("; ") {
                    "${it.wallA.name}<->${it.wallB.name}:${it.severity.name}(${String.format(Locale.US, "%.0f", it.flutterFrequencyHzEstimate)}Hz)"
                }
            sb.appendLine("flutterRisks: $riskSummary")
        } else {
            sb.appendLine("flutterRisks: NONE")
        }

        if (analysis.combFilterRisks.isNotEmpty()) {
            val combSummary =
                analysis.combFilterRisks.take(4).joinToString("; ") {
                    String.format(
                        Locale.US,
                        "%s@%s(delay=%.1fms, firstNotch=%.0fHz, rel=%.1fdB)",
                        it.sourceId,
                        it.wall.name,
                        it.excessDelayMs,
                        it.firstNotchHz,
                        it.relativeToDirectDb1kHz,
                    )
                }
            sb.appendLine("combFilterRisks: $combSummary")
        } else {
            sb.appendLine("combFilterRisks: NONE")
        }

        val coincidentModes = analysis.axialRoomModes.filter { it.isCoincident }
        if (coincidentModes.isNotEmpty()) {
            val modeSummary =
                coincidentModes.take(6).joinToString("; ") {
                    String.format(Locale.US, "%s#%d:%.1fHz", it.axis.name, it.harmonic, it.frequencyHz)
                }
            sb.appendLine("coincidentAxialModes: $modeSummary")
        }

        val topReflections =
            analysis.reflectionPaths
                .filter { it.order == 1 && it.interceptedBaffleIds.isEmpty() }
                .sortedByDescending { it.relativeToUnobstructedDirectDb1kHz }
                .take(6)
        if (topReflections.isNotEmpty()) {
            sb.appendLine("untreatedFirstOrderHits:")
            for (path in topReflections) {
                val hit = path.points[1]
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  - wall=%s hit=(%.2f, %.2f, %.2f) relDb=%.1f",
                        path.walls.first().name,
                        hit.x,
                        hit.y,
                        hit.z,
                        path.relativeToUnobstructedDirectDb1kHz,
                    ),
                )
            }
        }

        sb.appendLine(
            "treatmentMaterials: " + MaterialCatalog.treatmentMaterials.joinToString(", ") { it.id },
        )
        sb.appendLine(
            "treatmentSpecs: " +
                MaterialCatalog.treatmentMaterials.joinToString("; ") {
                    String.format(
                        Locale.US,
                        "%s(a=%.2f/%.2f/%.2f,s=%.2f)",
                        it.id,
                        it.absorption.at250Hz,
                        it.absorption.at1000Hz,
                        it.absorption.at4000Hz,
                        it.scatteringEstimate,
                    )
                },
        )
        sb.appendLine(
            "surfaceMaterials: " + MaterialCatalog.surfaceMaterials.joinToString(", ") { it.id },
        )
        sb.appendLine(
            "wallMountRule: flush center along wall normal (WEST:x=t/2, EAST:x=W-t/2, FLOOR:y=t/2, CEILING:y=H-t/2, NORTH:z=t/2, SOUTH:z=L-t/2); orientation FACING_X for WEST/EAST, FACING_Y for FLOOR/CEILING, FACING_Z for NORTH/SOUTH",
        )
        sb.appendLine(
            "allowedActions: addBaffle, moveBaffle, removeBaffle, updateBaffleMaterial, setWallMaterial, setSourcePosition, explainIssue",
        )
        sb.appendLine("outputFormat: strict JSON object with keys planId, summary, actions[] (no markdown or prose)")
        sb.append(
            "jsonSchema: {\"planId\":string,\"summary\":string,\"actions\":[{\"type\":\"addBaffle\",\"baffleId\":string,\"center\":{\"x\":num,\"y\":num,\"z\":num},\"width\":num,\"height\":num,\"thickness\":num,\"orientation\":\"FACING_X|FACING_Y|FACING_Z\",\"materialId\":string,\"mountedWall\":\"WEST|EAST|FLOOR|CEILING|NORTH|SOUTH|null\",\"rationale\":string} | {\"type\":\"moveBaffle\",\"baffleId\":string,\"newCenter\":{\"x\":num,\"y\":num,\"z\":num},\"newOrientation\":enum|null,\"newMountedWall\":enum|null,\"rationale\":string} | {\"type\":\"removeBaffle\",\"baffleId\":string,\"rationale\":string} | {\"type\":\"updateBaffleMaterial\",\"baffleId\":string,\"materialId\":string,\"rationale\":string} | {\"type\":\"setWallMaterial\",\"wall\":enum,\"materialId\":string,\"rationale\":string} | {\"type\":\"setSourcePosition\",\"sourceId\":string,\"newPosition\":{\"x\":num,\"y\":num,\"z\":num},\"rationale\":string} | {\"type\":\"explainIssue\",\"issueCode\":string,\"explanation\":string}]}",
        )
        return sb.toString()
    }

    fun serializeRepairPrompt(
        originalPrompt: String,
        previousRawResponse: String,
        errors: List<ValidationError>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(originalPrompt)
        sb.appendLine()
        sb.appendLine("PREVIOUS_OUTPUT_REJECTED")
        sb.appendLine("previousJsonSnippet: ${previousRawResponse.trim().take(1200)}")
        sb.appendLine("validationErrors:")
        for (err in errors) {
            val idxLabel = err.actionIndex?.let { "action[$it]" } ?: "root"
            sb.appendLine("  - [$idxLabel] ${err.code.name}: ${err.message}")
        }
        sb.append("Fix every listed error and reply ONLY with one valid strict JSON object matching jsonSchema.")
        return sb.toString()
    }
}
