package com.acoustibench.core.acoustics

import kotlin.math.abs
import kotlin.math.max

/**
 * Single axial standing-wave resonance along a room dimension (`f_n = n * c / (2 * L)`).
 *
 * Reference: Kuttruff, *Room Acoustics* (6th ed.), Eq. (3.12).
 */
data class AxialRoomMode(
    val axis: Axis,
    val harmonic: Int,
    val frequencyHz: Double,
    val isCoincident: Boolean,
)

enum class CombFilterSeverity {
    MODERATE,
    HIGH,
}

/**
 * Early specular reflection risk producing periodic comb-filtering notches at the listener.
 *
 * Reference: Everest & Pohlmann, *Master Handbook of Acoustics* (6th ed.):
 * first notch `f_notch,1 = 1 / (2 * delta_t)`, periodic notch spacing `delta_f = 1 / delta_t`.
 */
data class CombFilterRisk(
    val sourceId: String,
    val wall: WallFace,
    val excessDelayMs: Double,
    val firstNotchHz: Double,
    val notchSpacingHz: Double,
    val relativeToDirectDb1kHz: Double,
    val severity: CombFilterSeverity,
)

/**
 * Deterministic modal and early-reflection comb-filtering diagnostics for shoebox rooms.
 */
object RoomDiagnostics {
    const val MIN_COMB_EXCESS_DELAY_SECONDS = 0.0005
    const val MAX_COMB_EXCESS_DELAY_SECONDS = 0.030
    const val MODERATE_COMB_LEVEL_DB = -10.0
    const val HIGH_COMB_LEVEL_DB = -6.0

    fun computeAxialModes(
        dimensions: RoomDimensions,
        maxFrequencyHz: Double,
        maxCount: Int = 12,
        coincidenceToleranceHz: Double = 5.0,
    ): List<AxialRoomMode> {
        require(maxCount >= 1) { "maxCount must be >= 1, got $maxCount" }
        require(coincidenceToleranceHz >= 0.0 && coincidenceToleranceHz.isFinite()) {
            "coincidenceToleranceHz must be finite and >= 0, got $coincidenceToleranceHz"
        }

        val upperHz = max(maxFrequencyHz, 250.0)
        val rawModes = mutableListOf<Triple<Axis, Int, Double>>()
        for (axis in Axis.entries) {
            val span = dimensions.spanAlong(axis)
            for (n in 1..20) {
                val freq = n * ReverberationModel.SPEED_OF_SOUND_M_PER_S / (2.0 * span)
                if (freq > upperHz) {
                    break
                }
                rawModes += Triple(axis, n, freq)
            }
        }

        val sorted =
            rawModes
                .sortedWith(compareBy<Triple<Axis, Int, Double>>({ it.third }, { it.first.ordinal }, { it.second }))
                .take(maxCount)

        return sorted.mapIndexed { idx, (axis, harmonic, freq) ->
            val coincident =
                sorted.indices.any { otherIdx ->
                    otherIdx != idx &&
                        sorted[otherIdx].first != axis &&
                        abs(sorted[otherIdx].third - freq) <= coincidenceToleranceHz
                }
            AxialRoomMode(
                axis = axis,
                harmonic = harmonic,
                frequencyHz = freq,
                isCoincident = coincident,
            )
        }
    }

    fun detectCombFiltering(reflectionPaths: List<ReflectionPath>): List<CombFilterRisk> {
        val directDelayBySource =
            reflectionPaths
                .filter { it.order == 0 }
                .associate { it.sourceId to it.arrivalDelaySeconds }

        val risks = mutableListOf<CombFilterRisk>()
        for (path in reflectionPaths) {
            if (path.order != 1 || path.walls.isEmpty()) {
                continue
            }
            val directDelay = directDelayBySource[path.sourceId] ?: continue
            val excessDelaySec = path.arrivalDelaySeconds - directDelay
            if (
                excessDelaySec > MIN_COMB_EXCESS_DELAY_SECONDS &&
                excessDelaySec <= MAX_COMB_EXCESS_DELAY_SECONDS &&
                path.relativeToUnobstructedDirectDb1kHz >= MODERATE_COMB_LEVEL_DB
            ) {
                val firstNotchHz = 1.0 / (2.0 * excessDelaySec)
                val notchSpacingHz = 1.0 / excessDelaySec
                val severity =
                    if (path.relativeToUnobstructedDirectDb1kHz >= HIGH_COMB_LEVEL_DB) {
                        CombFilterSeverity.HIGH
                    } else {
                        CombFilterSeverity.MODERATE
                    }
                risks +=
                    CombFilterRisk(
                        sourceId = path.sourceId,
                        wall = path.walls.first(),
                        excessDelayMs = excessDelaySec * 1000.0,
                        firstNotchHz = firstNotchHz,
                        notchSpacingHz = notchSpacingHz,
                        relativeToDirectDb1kHz = path.relativeToUnobstructedDirectDb1kHz,
                        severity = severity,
                    )
            }
        }
        return risks.sortedByDescending { it.relativeToDirectDb1kHz }
    }
}
