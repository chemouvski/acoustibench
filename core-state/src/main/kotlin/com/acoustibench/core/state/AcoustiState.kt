package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.ai.CoachMode
import com.acoustibench.core.ai.CoachPlan

/**
 * Execution provenance for the most recent AI Coach invocation.
 */
data class CoachSessionSummary(
    val requestedMode: CoachMode,
    val actualMode: CoachMode,
    val usedFallback: Boolean,
    val summary: String,
    val fallbackReason: String? = null,
)

/**
 * Validated AI coach proposal staged for user inspection prior to Apply or Reject.
 */
data class PendingCoachPlan(
    val plan: CoachPlan,
    val previewScene: RoomScene,
    val previewAnalysis: AcousticAnalysisResult,
)

/**
 * Immutable MVI application state for AcoustiBench.
 */
data class AcoustiState(
    val currentScene: RoomScene,
    val currentAnalysis: AcousticAnalysisResult,
    val baselineScene: RoomScene,
    val baselineAnalysis: AcousticAnalysisResult,
    val comparisonMode: ComparisonMode = ComparisonMode.AFTER_CURRENT,
    val pendingPlan: PendingCoachPlan? = null,
    val undoStack: List<RoomScene> = emptyList(),
    val redoStack: List<RoomScene> = emptyList(),
    val maxHistorySize: Int = DEFAULT_MAX_HISTORY_SIZE,
    val lastError: String? = null,
    val lastCoachSummary: CoachSessionSummary? = null,
) {
    init {
        require(maxHistorySize >= 1) { "maxHistorySize must be >= 1, got $maxHistorySize" }
    }

    val displayedScene: RoomScene
        get() =
            when (comparisonMode) {
                ComparisonMode.AFTER_CURRENT -> currentScene
                ComparisonMode.BEFORE_BASELINE -> baselineScene
            }

    val displayedAnalysis: AcousticAnalysisResult
        get() =
            when (comparisonMode) {
                ComparisonMode.AFTER_CURRENT -> currentAnalysis
                ComparisonMode.BEFORE_BASELINE -> baselineAnalysis
            }

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val comparison: AcoustiComparison
        get() =
            AcoustiComparison.compute(
                baselineScene = baselineScene,
                baselineAnalysis = baselineAnalysis,
                currentScene = currentScene,
                currentAnalysis = currentAnalysis,
            )

    companion object {
        const val DEFAULT_MAX_HISTORY_SIZE = 50

        fun initial(
            scene: RoomScene,
            maxHistorySize: Int = DEFAULT_MAX_HISTORY_SIZE,
        ): AcoustiState {
            val analysis = AcousticSolver.analyze(scene)
            return AcoustiState(
                currentScene = scene,
                currentAnalysis = analysis,
                baselineScene = scene,
                baselineAnalysis = analysis,
                maxHistorySize = maxHistorySize,
            )
        }
    }
}
