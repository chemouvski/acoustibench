package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomScene

/**
 * Selects which snapshot is presented in the A/B comparison view without altering state history.
 */
enum class ComparisonMode {
    AFTER_CURRENT,
    BEFORE_BASELINE,
}

/**
 * Per-band acoustic metric difference computed as `after - before`.
 *
 * Negative RT60 deltas indicate reduced reverberation time; positive clarity deltas indicate
 * higher early-to-late energy ratio.
 */
data class BandMetricDelta(
    val band: FrequencyBand,
    val sabineRt60DeltaSeconds: Double,
    val eyringRt60DeltaSeconds: Double,
    val clarityC50DeltaDb: Double,
    val clarityC80DeltaDb: Double,
    val fitzroyRt60DeltaSeconds: Double = 0.0,
    val criticalDistanceDeltaMeters: Double = 0.0,
)

/**
 * Structured Before/After comparison between the captured baseline snapshot and the current scene.
 */
data class AcoustiComparison(
    val baselineScene: RoomScene,
    val currentScene: RoomScene,
    val baselineAnalysis: AcousticAnalysisResult,
    val currentAnalysis: AcousticAnalysisResult,
    val bandDeltas: Map<FrequencyBand, BandMetricDelta>,
    val panelCountDelta: Int,
    val treatedAreaDeltaSqM: Double,
    val flutterRiskCountDelta: Int,
    val combFilterRiskCountDelta: Int = 0,
    val treatedFirstOrderReflectionDelta: Int = 0,
) {
    companion object {
        fun compute(
            baselineScene: RoomScene,
            baselineAnalysis: AcousticAnalysisResult,
            currentScene: RoomScene,
            currentAnalysis: AcousticAnalysisResult,
        ): AcoustiComparison {
            val deltas = linkedMapOf<FrequencyBand, BandMetricDelta>()
            for (band in FrequencyBand.entries) {
                val before = baselineAnalysis.bandMetrics.getValue(band)
                val after = currentAnalysis.bandMetrics.getValue(band)
                deltas[band] =
                    BandMetricDelta(
                        band = band,
                        sabineRt60DeltaSeconds = after.sabineRt60SecondsEstimate - before.sabineRt60SecondsEstimate,
                        eyringRt60DeltaSeconds = after.eyringRt60SecondsEstimate - before.eyringRt60SecondsEstimate,
                        clarityC50DeltaDb = after.diffuseClarityC50DbEstimate - before.diffuseClarityC50DbEstimate,
                        clarityC80DeltaDb = after.diffuseClarityC80DbEstimate - before.diffuseClarityC80DbEstimate,
                        fitzroyRt60DeltaSeconds = after.fitzroyRt60SecondsEstimate - before.fitzroyRt60SecondsEstimate,
                        criticalDistanceDeltaMeters =
                            after.criticalDistanceMetersEstimate - before.criticalDistanceMetersEstimate,
                    )
            }
            val beforeTreatedFirstOrder =
                baselineAnalysis.reflectionPaths.count {
                    it.order == 1 && (it.interceptedBaffleIds.isNotEmpty() || it.occludedByFreestandingIds.isNotEmpty())
                }
            val afterTreatedFirstOrder =
                currentAnalysis.reflectionPaths.count {
                    it.order == 1 && (it.interceptedBaffleIds.isNotEmpty() || it.occludedByFreestandingIds.isNotEmpty())
                }
            return AcoustiComparison(
                baselineScene = baselineScene,
                currentScene = currentScene,
                baselineAnalysis = baselineAnalysis,
                currentAnalysis = currentAnalysis,
                bandDeltas = deltas,
                panelCountDelta = currentAnalysis.panelCount - baselineAnalysis.panelCount,
                treatedAreaDeltaSqM = currentAnalysis.treatedAreaSqM - baselineAnalysis.treatedAreaSqM,
                flutterRiskCountDelta = currentAnalysis.flutterEchoRisks.size - baselineAnalysis.flutterEchoRisks.size,
                combFilterRiskCountDelta = currentAnalysis.combFilterRisks.size - baselineAnalysis.combFilterRisks.size,
                treatedFirstOrderReflectionDelta = afterTreatedFirstOrder - beforeTreatedFirstOrder,
            )
        }
    }
}
