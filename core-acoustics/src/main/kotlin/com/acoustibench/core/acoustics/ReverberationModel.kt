package com.acoustibench.core.acoustics

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Per-band statistical reverberation and clarity estimates for a [RoomScene].
 *
 * All values are diffuse-field formula estimates, never physical measurements.
 */
data class BandAcousticEstimate(
    val band: FrequencyBand,
    val totalAbsorptionSabinsSqM: Double,
    val meanAbsorptionCoefficient: Double,
    val sabineRt60SecondsEstimate: Double,
    val eyringRt60SecondsEstimate: Double,
    val diffuseClarityC50DbEstimate: Double,
    val diffuseClarityC80DbEstimate: Double,
    val diffuseFieldAssumptionStrained: Boolean,
    val fitzroyRt60SecondsEstimate: Double = eyringRt60SecondsEstimate,
    val criticalDistanceMetersEstimate: Double = 0.0,
)

/**
 * Aggregated reverberation summary across all modeled frequency bands.
 */
data class ReverberationSummary(
    val volumeCubicMeters: Double,
    val totalEffectiveSurfaceAreaSqM: Double,
    val treatedAreaSqM: Double,
    val wallEffectiveAbsorption1kHz: Map<WallFace, Double>,
    val bandMetrics: Map<FrequencyBand, BandAcousticEstimate>,
    val schroederFrequencyHzEstimate: Double,
    val wallEffectiveSpecularSurvival1kHz: Map<WallFace, Double> = emptyMap(),
)

/**
 * Classical diffuse-field reverberation and clarity estimator.
 *
 * ### Formulas and physical limits
 * 1. **Sabine (1922; ISO 3382-2):**
 *    `T60_Sabine = 0.161 * V / A`, where `V` is room volume (m^3), `A = sum(S_i * alpha_i)` is
 *    equivalent absorption area (m^2 Sabins), and `0.161 = 24 * ln(10) / 343` (dry air at ~20 C).
 *    *Limit:* Assumes a uniform diffuse sound field and low average absorption (`alpha_bar <= 0.25`).
 *    Tends toward infinite decay as `A -> 0` and remains non-zero (`0.161 * V / S`) even at `alpha_bar = 1.0`.
 *
 * 2. **Norris-Eyring (1930; Kuttruff, *Room Acoustics*):**
 *    `T60_Eyring = 0.161 * V / (-S_total * ln(1 - alpha_bar))`, where `alpha_bar = A / S_total`.
 *    *Limit:* More accurate than Sabine in heavily damped rooms (`alpha_bar > 0.25`) and converges
 *    toward 0 as `alpha_bar -> 1`, though it still assumes homogeneous absorption distribution and
 *    ignores modal standing waves below the Schroeder frequency.
 *
 * 3. **Fitzroy (1959, *JASA* 31(7), 893–897):**
 *    `T60_Fitzroy = (0.161 * V / S_total^2) * sum_{k in X,Y,Z} (S_k / -ln(1 - alpha_bar_k))`,
 *    where `S_k` and `alpha_bar_k` are the surface area and mean absorption along axis pair `k`.
 *    Reduces identically to Norris-Eyring when absorption is uniform and captures prolonged
 *    axial decay when opposing surface pairs differ strongly (e.g., absorptive ceiling/floor with
 *    reflective vertical walls).
 *
 * 4. **Critical Distance (Kuttruff, *Room Acoustics*, Eq. 5.18):**
 *    For an omnidirectional source (`gamma = 1`): `R = S * alpha_bar / (1 - alpha_bar)` (room constant),
 *    `r_c = sqrt(R / (16 * pi))` where direct energy density equals diffuse reverberant energy density.
 *
 * 5. **Diffuse-field statistical Clarity (C50 / C80; ISO 3382-1):**
 *    Assuming ideal exponential decay `E(t) = E0 * exp(-6 * ln(10) * t / T60)`:
 *    `C_t = 10 * log10(10^(6 * t / T60) - 1)` for `t = 0.050 s` (speech C50, numerator `0.30`) and
 *    `t = 0.080 s` (music C80, numerator `0.48`).
 *    *Limit:* Statistical diffuse-field estimate only; does not account for directional early
 *    reflections or source-to-listener direct-to-reverberant ratio.
 *
 * 6. **Schroeder Crossover Frequency (Schroeder, 1996, *JASA* 99(5)):**
 *    `f_s ≈ 2000 * sqrt(T60_1kHz / V)` (Hz). Below `f_s`, isolated room modes dominate and
 *    geometric ray/diffuse formulas break down.
 */
object ReverberationModel {
    const val SPEED_OF_SOUND_M_PER_S = 343.0
    const val SABINE_CONSTANT_SECONDS_PER_METER = 0.161
    const val MAX_ESTIMATED_RT60_SECONDS = 30.0
    const val MAX_EYRING_ALPHA = 0.9999
    const val MIN_ABSORPTION_EPSILON = 1e-6

    fun evaluate(scene: RoomScene): ReverberationSummary {
        val dims = scene.dimensions
        val volume = dims.volume()

        val wallEffectiveAreaByFace = HashMap<WallFace, Double>(WallFace.entries.size)
        val treatedWallAreaByFace = HashMap<WallFace, Double>(WallFace.entries.size)
        val mountedBafflesByWall = scene.baffles.filter { it.mountedWall != null }.groupBy { it.mountedWall!! }
        val freestandingBaffles = scene.baffles.filter { it.mountedWall == null }

        var totalArea = 0.0
        var treatedArea = 0.0

        for (face in WallFace.entries) {
            val wallArea = dims.wallArea(face)
            wallEffectiveAreaByFace[face] = wallArea
            totalArea += wallArea

            val mounted = mountedBafflesByWall[face].orEmpty()
            val rawMountedArea = mounted.sumOf { it.faceAreaSqM() }
            val clampedMountedArea = min(rawMountedArea, wallArea)
            treatedWallAreaByFace[face] = clampedMountedArea
            treatedArea += clampedMountedArea
        }

        for (baffle in freestandingBaffles) {
            val area = baffle.effectiveAreaSqM()
            totalArea += area
            treatedArea += area
        }

        val wallEffectiveAlpha1kHz = linkedMapOf<WallFace, Double>()
        val wallEffectiveSpecular1kHz = linkedMapOf<WallFace, Double>()
        val bandMetrics = linkedMapOf<FrequencyBand, BandAcousticEstimate>()

        for (band in FrequencyBand.entries) {
            var totalAbsorption = 0.0
            val wallBandAlphas = mutableListOf<Double>()
            val axisArea = Axis.entries.associateWith { 0.0 }.toMutableMap()
            val axisAbsorption = Axis.entries.associateWith { 0.0 }.toMutableMap()

            for (face in WallFace.entries) {
                val wallArea = wallEffectiveAreaByFace.getValue(face)
                val wallMat = scene.wallMaterial(face)
                val mounted = mountedBafflesByWall[face].orEmpty()
                val rawMountedArea = mounted.sumOf { it.faceAreaSqM() }
                val clampedMountedArea = treatedWallAreaByFace.getValue(face)
                val areaScale = if (rawMountedArea > wallArea && rawMountedArea > 0.0) {
                    wallArea / rawMountedArea
                } else {
                    1.0
                }
                val uncoveredWallArea = max(0.0, wallArea - clampedMountedArea)
                val mountedAbsorption = mounted.sumOf {
                    (it.faceAreaSqM() * areaScale) * it.material().absorption.at(band)
                }
                val faceAbsorption = uncoveredWallArea * wallMat.absorption.at(band) + mountedAbsorption
                totalAbsorption += faceAbsorption
                axisArea[face.axis] = axisArea.getValue(face.axis) + wallArea
                axisAbsorption[face.axis] = axisAbsorption.getValue(face.axis) + faceAbsorption

                val effectiveWallAlpha = (faceAbsorption / wallArea).coerceIn(0.0, 1.0)
                wallBandAlphas += effectiveWallAlpha
                if (band == FrequencyBand.MID_1000) {
                    wallEffectiveAlpha1kHz[face] = effectiveWallAlpha
                    val wallSpecSurvival = (1.0 - wallMat.absorption.at1000Hz) * (1.0 - wallMat.scatteringEstimate)
                    val mountedSpecSurvival =
                        mounted.sumOf {
                            val mat = it.material()
                            (it.faceAreaSqM() * areaScale) *
                                (1.0 - mat.absorption.at1000Hz) *
                                (1.0 - mat.scatteringEstimate)
                        }
                    val faceSpecSurvival =
                        ((uncoveredWallArea * wallSpecSurvival + mountedSpecSurvival) / wallArea).coerceIn(0.0, 1.0)
                    wallEffectiveSpecular1kHz[face] = faceSpecSurvival
                }
            }

            for (baffle in freestandingBaffles) {
                val area = baffle.effectiveAreaSqM()
                val absSqM = area * baffle.material().absorption.at(band)
                totalAbsorption += absSqM
                val axis = baffle.orientation.normalAxis
                axisArea[axis] = axisArea.getValue(axis) + area
                axisAbsorption[axis] = axisAbsorption.getValue(axis) + absSqM
            }

            val fitzroyRt60 =
                computeFitzroyRt60(
                    volumeCubicMeters = volume,
                    totalAreaSqM = totalArea,
                    axisArea = axisArea,
                    axisAbsorption = axisAbsorption,
                )

            val maxWallAlpha = wallBandAlphas.maxOrNull() ?: 0.0
            val minWallAlpha = wallBandAlphas.minOrNull() ?: 0.0

            bandMetrics[band] =
                computeBandEstimate(
                    band = band,
                    volumeCubicMeters = volume,
                    totalAreaSqM = totalArea,
                    totalAbsorptionSabinsSqM = totalAbsorption,
                    maxWallAlpha = maxWallAlpha,
                    minWallAlpha = minWallAlpha,
                    fitzroyRt60Override = fitzroyRt60,
                )
        }

        val rt60At1k = bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
        val schroederHz = 2000.0 * sqrt(rt60At1k / volume)

        return ReverberationSummary(
            volumeCubicMeters = volume,
            totalEffectiveSurfaceAreaSqM = totalArea,
            treatedAreaSqM = treatedArea,
            wallEffectiveAbsorption1kHz = wallEffectiveAlpha1kHz,
            bandMetrics = bandMetrics,
            schroederFrequencyHzEstimate = schroederHz,
            wallEffectiveSpecularSurvival1kHz = wallEffectiveSpecular1kHz,
        )
    }

    internal fun computeBandEstimate(
        band: FrequencyBand,
        volumeCubicMeters: Double,
        totalAreaSqM: Double,
        totalAbsorptionSabinsSqM: Double,
        maxWallAlpha: Double,
        minWallAlpha: Double,
        fitzroyRt60Override: Double? = null,
    ): BandAcousticEstimate {
        val meanAlpha = (totalAbsorptionSabinsSqM / totalAreaSqM).coerceIn(0.0, 1.0)

        val sabineRt60 =
            if (totalAbsorptionSabinsSqM <= MIN_ABSORPTION_EPSILON) {
                MAX_ESTIMATED_RT60_SECONDS
            } else {
                min(
                    MAX_ESTIMATED_RT60_SECONDS,
                    SABINE_CONSTANT_SECONDS_PER_METER * volumeCubicMeters / totalAbsorptionSabinsSqM,
                )
            }

        val clampedEyringAlpha = min(meanAlpha, MAX_EYRING_ALPHA)
        val eyringRt60 =
            if (clampedEyringAlpha <= MIN_ABSORPTION_EPSILON) {
                MAX_ESTIMATED_RT60_SECONDS
            } else {
                val effectiveEyringAbsorption = -totalAreaSqM * ln(1.0 - clampedEyringAlpha)
                if (effectiveEyringAbsorption <= MIN_ABSORPTION_EPSILON) {
                    MAX_ESTIMATED_RT60_SECONDS
                } else {
                    min(
                        MAX_ESTIMATED_RT60_SECONDS,
                        SABINE_CONSTANT_SECONDS_PER_METER * volumeCubicMeters / effectiveEyringAbsorption,
                    )
                }
            }

        val criticalDistance =
            if (clampedEyringAlpha <= MIN_ABSORPTION_EPSILON) {
                0.0
            } else {
                val roomConstant = (totalAreaSqM * clampedEyringAlpha) / (1.0 - clampedEyringAlpha)
                sqrt(roomConstant / (16.0 * PI))
            }

        val c50 = diffuseClarityDb(eyringRt60, windowSeconds = 0.050)
        val c80 = diffuseClarityDb(eyringRt60, windowSeconds = 0.080)
        val strained =
            meanAlpha > 0.25 ||
                meanAlpha < 0.01 ||
                (maxWallAlpha - minWallAlpha) > 0.50

        return BandAcousticEstimate(
            band = band,
            totalAbsorptionSabinsSqM = totalAbsorptionSabinsSqM,
            meanAbsorptionCoefficient = meanAlpha,
            sabineRt60SecondsEstimate = sabineRt60,
            eyringRt60SecondsEstimate = eyringRt60,
            diffuseClarityC50DbEstimate = c50,
            diffuseClarityC80DbEstimate = c80,
            diffuseFieldAssumptionStrained = strained,
            fitzroyRt60SecondsEstimate = fitzroyRt60Override ?: eyringRt60,
            criticalDistanceMetersEstimate = criticalDistance,
        )
    }

    private fun computeFitzroyRt60(
        volumeCubicMeters: Double,
        totalAreaSqM: Double,
        axisArea: Map<Axis, Double>,
        axisAbsorption: Map<Axis, Double>,
    ): Double {
        if (totalAreaSqM <= MIN_ABSORPTION_EPSILON) {
            return MAX_ESTIMATED_RT60_SECONDS
        }
        var sumTerm = 0.0
        for (axis in Axis.entries) {
            val sK = axisArea.getValue(axis)
            val aK = axisAbsorption.getValue(axis)
            if (sK <= MIN_ABSORPTION_EPSILON) {
                continue
            }
            val alphaK = min((aK / sK).coerceIn(0.0, 1.0), MAX_EYRING_ALPHA)
            if (alphaK <= MIN_ABSORPTION_EPSILON) {
                return MAX_ESTIMATED_RT60_SECONDS
            }
            val denom = -ln(1.0 - alphaK)
            if (denom <= MIN_ABSORPTION_EPSILON) {
                return MAX_ESTIMATED_RT60_SECONDS
            }
            sumTerm += sK / denom
        }
        val fitzroy =
            SABINE_CONSTANT_SECONDS_PER_METER * volumeCubicMeters / (totalAreaSqM * totalAreaSqM) * sumTerm
        return min(MAX_ESTIMATED_RT60_SECONDS, fitzroy)
    }

    private fun diffuseClarityDb(
        rt60Seconds: Double,
        windowSeconds: Double,
    ): Double {
        val ratioMinusOne = 10.0.pow((6.0 * windowSeconds) / max(rt60Seconds, 1e-4)) - 1.0
        val raw = if (ratioMinusOne <= 1e-12) -30.0 else 10.0 * log10(ratioMinusOne)
        return raw.coerceIn(-30.0, 40.0)
    }
}
