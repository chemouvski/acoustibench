package com.acoustibench.core.acoustics

/**
 * Single cell in the horizontal floor energy estimate grid.
 */
data class HeatmapCell(
    val col: Int,
    val row: Int,
    val centerX: Double,
    val centerZ: Double,
    val estimatedRelativeEnergyDb: Double,
    val normalizedHeat: Double,
)

/**
 * Low-resolution grid of estimated relative acoustic energy across the room floor plan.
 */
data class FloorHeatmapGrid(
    val colsX: Int,
    val rowsZ: Int,
    val evaluationHeightMeters: Double,
    val cells: List<HeatmapCell>,
)

/**
 * Full deterministic acoustic analysis output for a [RoomScene].
 *
 * Every field represents a geometric-acoustics or statistical-field estimate, never a physical
 * measurement.
 */
data class AcousticAnalysisResult(
    val disclaimer: String,
    val roomVolumeCubicMeters: Double,
    val totalSurfaceAreaSqM: Double,
    val treatedAreaSqM: Double,
    val panelCount: Int,
    val bandMetrics: Map<FrequencyBand, BandAcousticEstimate>,
    val schroederFrequencyHzEstimate: Double,
    val reflectionPaths: List<ReflectionPath>,
    val sourceOcclusions: Map<String, OcclusionResult>,
    val flutterEchoRisks: List<FlutterEchoRisk>,
    val floorHeatmap: FloorHeatmapGrid,
    val axialRoomModes: List<AxialRoomMode> = emptyList(),
    val combFilterRisks: List<CombFilterRisk> = emptyList(),
)

/**
 * Top-level entry point for pure-JVM room acoustics estimation.
 */
object AcousticSolver {
    const val ESTIMATE_DISCLAIMER =
        "Estimates only (Sabine/Eyring/Fitzroy RT60, Maekawa barrier diffraction, and 0th/1st/2nd-order specular image-source model), not physical acoustic measurements."

    fun analyze(
        scene: RoomScene,
        heatmapCols: Int = 8,
        heatmapRows: Int = 8,
    ): AcousticAnalysisResult {
        require(heatmapCols in 1..32) { "heatmapCols must be in 1..32, got $heatmapCols" }
        require(heatmapRows in 1..32) { "heatmapRows must be in 1..32, got $heatmapRows" }

        val reverb = ReverberationModel.evaluate(scene)
        val reflections = ReflectionSolver.solve(scene)
        val occlusions =
            scene.sources.associate { source ->
                source.id to ReflectionSolver.computeDirectOcclusion(scene, source)
            }
        val flutterRisks = FlutterEchoDetector.detectRisks(scene, reverb)
        val heatmap = ReflectionSolver.computeFloorHeatmap(scene, heatmapCols, heatmapRows, reverb)
        val axialModes = RoomDiagnostics.computeAxialModes(scene.dimensions, reverb.schroederFrequencyHzEstimate)
        val combRisks = RoomDiagnostics.detectCombFiltering(reflections)

        return AcousticAnalysisResult(
            disclaimer = ESTIMATE_DISCLAIMER,
            roomVolumeCubicMeters = reverb.volumeCubicMeters,
            totalSurfaceAreaSqM = reverb.totalEffectiveSurfaceAreaSqM,
            treatedAreaSqM = reverb.treatedAreaSqM,
            panelCount = scene.baffles.size,
            bandMetrics = reverb.bandMetrics,
            schroederFrequencyHzEstimate = reverb.schroederFrequencyHzEstimate,
            reflectionPaths = reflections,
            sourceOcclusions = occlusions,
            flutterEchoRisks = flutterRisks,
            floorHeatmap = heatmap,
            axialRoomModes = axialModes,
            combFilterRisks = combRisks,
        )
    }
}
