package com.acoustibench.core.acoustics

/**
 * Qualitative severity classification for parallel-wall flutter echo risk.
 */
enum class FlutterSeverity {
    NONE,
    MODERATE,
    HIGH,
}

/**
 * Estimated flutter-echo risk between two opposing parallel walls along [axis].
 */
data class FlutterEchoRisk(
    val wallA: WallFace,
    val wallB: WallFace,
    val axis: Axis,
    val separationMeters: Double,
    val echoSpacingMsEstimate: Double,
    val flutterFrequencyHzEstimate: Double,
    val wallAEffectiveAlpha1kHz: Double,
    val wallBEffectiveAlpha1kHz: Double,
    val roundTripRetentionEstimate: Double,
    val severity: FlutterSeverity,
    val wallAEffectiveSpecularSurvival1kHz: Double = 1.0 - wallAEffectiveAlpha1kHz,
    val wallBEffectiveSpecularSurvival1kHz: Double = 1.0 - wallBEffectiveAlpha1kHz,
)

/**
 * Heuristic detector for parallel-wall flutter echo.
 *
 * ### Formula and limits
 * For opposing parallel surfaces separated by `D` meters:
 * - Round-trip echo period: `Delta_t = 2 * D / c` (`c = 343 m/s`).
 * - Repetition rate: `f_flutter = c / (2 * D)`.
 * - Specular survival per wall at 1 kHz (Vorländer, *Auralization*, 2008; Cox & D'Antonio,
 *   *Acoustic Absorbers and Diffusers*, 2017): `S_spec = (1 - alpha_eff) * (1 - s_eff)`.
 * - Round-trip specular reflection retention: `R_rt = S_spec_A * S_spec_B`.
 *
 * **Heuristic threshold:** A wall pair is flagged when `D >= 1.5 m` and `R_rt >= 0.55`
 * (`HIGH` when `R_rt >= 0.75`, `MODERATE` when `0.55 <= R_rt < 0.75`). Incorporating surface
 * scattering captures why diffusers (`slatted_wood_diffuser`, `s = 0.65`) suppress specular
 * flutter even with moderate absorption.
 * *Limit:* Uses area-averaged effective wall absorption and scattering rather than localized beam
 * tracing perpendicular to the walls, so small treatments away from a reflective corridor can
 * still miss localized flutter paths.
 */
object FlutterEchoDetector {
    const val MIN_SEPARATION_METERS = 1.5
    const val MODERATE_ALPHA_THRESHOLD = 0.20
    const val HIGH_ALPHA_THRESHOLD = 0.10
    const val MODERATE_RETENTION_THRESHOLD = 0.55
    const val HIGH_RETENTION_THRESHOLD = 0.75

    private val opposingPairs =
        listOf(
            Triple(WallFace.WEST, WallFace.EAST, Axis.X),
            Triple(WallFace.FLOOR, WallFace.CEILING, Axis.Y),
            Triple(WallFace.NORTH, WallFace.SOUTH, Axis.Z),
        )

    fun detectRisks(
        scene: RoomScene,
        reverbSummary: ReverberationSummary = ReverberationModel.evaluate(scene),
    ): List<FlutterEchoRisk> = evaluateAllAxes(scene, reverbSummary).filter { it.severity != FlutterSeverity.NONE }

    fun evaluateAllAxes(
        scene: RoomScene,
        reverbSummary: ReverberationSummary = ReverberationModel.evaluate(scene),
    ): List<FlutterEchoRisk> {
        val dims = scene.dimensions
        return opposingPairs.map { (wallA, wallB, axis) ->
            val separation = dims.spanAlong(axis)
            val echoSpacingMs = (2.0 * separation / ReverberationModel.SPEED_OF_SOUND_M_PER_S) * 1000.0
            val flutterHz = ReverberationModel.SPEED_OF_SOUND_M_PER_S / (2.0 * separation)
            val alphaA = reverbSummary.wallEffectiveAbsorption1kHz.getValue(wallA)
            val alphaB = reverbSummary.wallEffectiveAbsorption1kHz.getValue(wallB)
            val specA = reverbSummary.wallEffectiveSpecularSurvival1kHz[wallA] ?: (1.0 - alphaA)
            val specB = reverbSummary.wallEffectiveSpecularSurvival1kHz[wallB] ?: (1.0 - alphaB)
            val retention = specA * specB

            val severity =
                when {
                    separation < MIN_SEPARATION_METERS -> FlutterSeverity.NONE
                    retention >= HIGH_RETENTION_THRESHOLD -> FlutterSeverity.HIGH
                    retention >= MODERATE_RETENTION_THRESHOLD -> FlutterSeverity.MODERATE
                    else -> FlutterSeverity.NONE
                }

            FlutterEchoRisk(
                wallA = wallA,
                wallB = wallB,
                axis = axis,
                separationMeters = separation,
                echoSpacingMsEstimate = echoSpacingMs,
                flutterFrequencyHzEstimate = flutterHz,
                wallAEffectiveAlpha1kHz = alphaA,
                wallBEffectiveAlpha1kHz = alphaB,
                roundTripRetentionEstimate = retention,
                severity = severity,
                wallAEffectiveSpecularSurvival1kHz = specA,
                wallBEffectiveSpecularSurvival1kHz = specB,
            )
        }
    }
}
