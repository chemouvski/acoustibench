package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.Listener
import com.acoustibench.core.acoustics.MaterialCatalog
import com.acoustibench.core.acoustics.MaterialCategory
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.ai.CoachPlan
import com.acoustibench.core.ai.CoachPlanValidator
import com.acoustibench.core.ai.PlanValidationConfig
import com.acoustibench.core.ai.PlanValidationResult
import kotlin.math.abs

/**
 * Unidirectional MVI actions handled by [AcoustiReducer].
 */
sealed interface AcoustiAction {
    data class LoadScene(
        val scene: RoomScene,
        val resetBaseline: Boolean = true,
    ) : AcoustiAction

    data class StageCoachPlan(
        val plan: CoachPlan,
        val validationConfig: PlanValidationConfig = PlanValidationConfig(),
    ) : AcoustiAction

    data object ApplyPendingPlan : AcoustiAction

    data object RejectPendingPlan : AcoustiAction

    data object Undo : AcoustiAction

    data object Redo : AcoustiAction

    data object CaptureBaseline : AcoustiAction

    data class SetComparisonMode(
        val mode: ComparisonMode,
    ) : AcoustiAction

    data object ToggleComparisonMode : AcoustiAction

    data class AddBaffle(
        val baffle: AcousticBaffle,
    ) : AcoustiAction

    data class MoveBaffle(
        val baffleId: String,
        val newCenter: Vec3,
        val newOrientation: BaffleOrientation? = null,
        val newMountedWall: WallFace? = null,
    ) : AcoustiAction

    data class RemoveBaffle(
        val baffleId: String,
    ) : AcoustiAction

    data class SetWallMaterial(
        val wall: WallFace,
        val materialId: String,
    ) : AcoustiAction

    data class MoveSource(
        val sourceId: String,
        val newPosition: Vec3,
    ) : AcoustiAction

    data class MoveListener(
        val newPosition: Vec3,
        val newForward: Vec3? = null,
    ) : AcoustiAction

    data class UpdateBaffleMaterial(
        val baffleId: String,
        val materialId: String,
    ) : AcoustiAction

    data class SetSourceGain(
        val sourceId: String,
        val gainDb: Double,
    ) : AcoustiAction

    data class RecordCoachOutcome(
        val summary: CoachSessionSummary,
    ) : AcoustiAction

    data object ClearError : AcoustiAction
}

/**
 * Pure, deterministic state transition reducer for [AcoustiState].
 */
object AcoustiReducer {
    fun reduce(
        state: AcoustiState,
        action: AcoustiAction,
    ): AcoustiState =
        when (action) {
            is AcoustiAction.LoadScene -> {
                if (action.scene.hasOverlappingBaffles()) {
                    state.copy(lastError = "Cannot load scene with overlapping baffles")
                } else {
                    val analysis = AcousticSolver.analyze(action.scene)
                    state.copy(
                        currentScene = action.scene,
                        currentAnalysis = analysis,
                        baselineScene = if (action.resetBaseline) action.scene else state.baselineScene,
                        baselineAnalysis = if (action.resetBaseline) analysis else state.baselineAnalysis,
                        comparisonMode = ComparisonMode.AFTER_CURRENT,
                        pendingPlan = null,
                        undoStack = emptyList(),
                        redoStack = emptyList(),
                        lastError = null,
                    )
                }
            }

            is AcoustiAction.StageCoachPlan -> {
                when (val result = CoachPlanValidator.validate(state.currentScene, action.plan, action.validationConfig)) {
                    is PlanValidationResult.Valid -> {
                        val previewAnalysis = AcousticSolver.analyze(result.resultingScene)
                        state.copy(
                            pendingPlan =
                                PendingCoachPlan(
                                    plan = result.plan,
                                    previewScene = result.resultingScene,
                                    previewAnalysis = previewAnalysis,
                                ),
                            lastError = null,
                        )
                    }
                    is PlanValidationResult.Invalid -> {
                        state.copy(
                            pendingPlan = null,
                            lastError = result.errors.joinToString("; ") { it.message },
                        )
                    }
                }
            }

            AcoustiAction.ApplyPendingPlan -> {
                val pending = state.pendingPlan
                if (pending == null) {
                    state.copy(lastError = "No pending coach plan to apply")
                } else {
                    state.copy(
                        currentScene = pending.previewScene,
                        currentAnalysis = pending.previewAnalysis,
                        comparisonMode = ComparisonMode.AFTER_CURRENT,
                        pendingPlan = null,
                        undoStack = pushBounded(state.undoStack, state.currentScene, state.maxHistorySize),
                        redoStack = emptyList(),
                        lastError = null,
                    )
                }
            }

            AcoustiAction.RejectPendingPlan ->
                state.copy(
                    pendingPlan = null,
                    lastError = null,
                )

            AcoustiAction.Undo -> {
                if (state.undoStack.isEmpty()) {
                    state
                } else {
                    val previousScene = state.undoStack.last()
                    val previousAnalysis = AcousticSolver.analyze(previousScene)
                    state.copy(
                        currentScene = previousScene,
                        currentAnalysis = previousAnalysis,
                        comparisonMode = ComparisonMode.AFTER_CURRENT,
                        pendingPlan = null,
                        undoStack = state.undoStack.dropLast(1),
                        redoStack = pushBounded(state.redoStack, state.currentScene, state.maxHistorySize),
                        lastError = null,
                    )
                }
            }

            AcoustiAction.Redo -> {
                if (state.redoStack.isEmpty()) {
                    state
                } else {
                    val nextScene = state.redoStack.last()
                    val nextAnalysis = AcousticSolver.analyze(nextScene)
                    state.copy(
                        currentScene = nextScene,
                        currentAnalysis = nextAnalysis,
                        comparisonMode = ComparisonMode.AFTER_CURRENT,
                        pendingPlan = null,
                        undoStack = pushBounded(state.undoStack, state.currentScene, state.maxHistorySize),
                        redoStack = state.redoStack.dropLast(1),
                        lastError = null,
                    )
                }
            }

            AcoustiAction.CaptureBaseline ->
                state.copy(
                    baselineScene = state.currentScene,
                    baselineAnalysis = state.currentAnalysis,
                    comparisonMode = ComparisonMode.AFTER_CURRENT,
                    lastError = null,
                )

            is AcoustiAction.SetComparisonMode ->
                state.copy(
                    comparisonMode = action.mode,
                    lastError = null,
                )

            AcoustiAction.ToggleComparisonMode -> {
                val nextMode =
                    when (state.comparisonMode) {
                        ComparisonMode.AFTER_CURRENT -> ComparisonMode.BEFORE_BASELINE
                        ComparisonMode.BEFORE_BASELINE -> ComparisonMode.AFTER_CURRENT
                    }
                state.copy(comparisonMode = nextMode, lastError = null)
            }

            is AcoustiAction.AddBaffle ->
                trySceneMutation(state) { scene ->
                    scene.copy(baffles = scene.baffles + action.baffle)
                }

            is AcoustiAction.MoveBaffle ->
                trySceneMutation(state) { scene ->
                    val idx = scene.baffles.indexOfFirst { it.id == action.baffleId }
                    require(idx >= 0) { "Unknown baffleId '${action.baffleId}'" }
                    val current = scene.baffles[idx]
                    val nextOrientation = action.newOrientation ?: current.orientation
                    val nextMountedWall = action.newMountedWall ?: current.mountedWall
                    if (nextMountedWall != null) {
                        val expectedNormalCenter =
                            when (nextMountedWall) {
                                WallFace.WEST -> current.thickness * 0.5
                                WallFace.EAST -> scene.dimensions.width - current.thickness * 0.5
                                WallFace.FLOOR -> current.thickness * 0.5
                                WallFace.CEILING -> scene.dimensions.height - current.thickness * 0.5
                                WallFace.NORTH -> current.thickness * 0.5
                                WallFace.SOUTH -> scene.dimensions.length - current.thickness * 0.5
                            }
                        val actualNormalCenter = action.newCenter.component(nextMountedWall.axis)
                        require(abs(actualNormalCenter - expectedNormalCenter) <= 0.05) {
                            "Mounted baffle center along ${nextMountedWall.axis} must stay flush with $nextMountedWall (~$expectedNormalCenter m)"
                        }
                    }
                    val updated =
                        current.copy(
                            center = action.newCenter,
                            orientation = nextOrientation,
                            mountedWall = nextMountedWall,
                        )
                    scene.copy(
                        baffles = scene.baffles.mapIndexed { i, b -> if (i == idx) updated else b },
                    )
                }

            is AcoustiAction.RemoveBaffle ->
                trySceneMutation(state) { scene ->
                    require(scene.baffles.any { it.id == action.baffleId }) {
                        "Unknown baffleId '${action.baffleId}'"
                    }
                    scene.copy(baffles = scene.baffles.filterNot { it.id == action.baffleId })
                }

            is AcoustiAction.UpdateBaffleMaterial ->
                trySceneMutation(state) { scene ->
                    val idx = scene.baffles.indexOfFirst { it.id == action.baffleId }
                    require(idx >= 0) { "Unknown baffleId '${action.baffleId}'" }
                    val mat = MaterialCatalog.requireById(action.materialId)
                    require(mat.category == MaterialCategory.TREATMENT) {
                        "Baffle material '${action.materialId}' must have category TREATMENT"
                    }
                    scene.copy(
                        baffles =
                            scene.baffles.mapIndexed { i, b ->
                                if (i == idx) b.copy(materialId = action.materialId) else b
                            },
                    )
                }

            is AcoustiAction.SetWallMaterial ->
                trySceneMutation(state) { scene ->
                    val updatedWalls = scene.wallMaterialIds.toMutableMap()
                    updatedWalls[action.wall] = action.materialId
                    scene.copy(wallMaterialIds = updatedWalls)
                }

            is AcoustiAction.MoveSource ->
                trySceneMutation(state) { scene ->
                    require(scene.sources.any { it.id == action.sourceId }) {
                        "Unknown sourceId '${action.sourceId}'"
                    }
                    scene.copy(
                        sources =
                            scene.sources.map { s ->
                                if (s.id == action.sourceId) s.copy(position = action.newPosition) else s
                            },
                    )
                }

            is AcoustiAction.SetSourceGain ->
                trySceneMutation(state) { scene ->
                    require(scene.sources.any { it.id == action.sourceId }) {
                        "Unknown sourceId '${action.sourceId}'"
                    }
                    scene.copy(
                        sources =
                            scene.sources.map { s ->
                                if (s.id == action.sourceId) s.copy(gainDb = action.gainDb) else s
                            },
                    )
                }

            is AcoustiAction.MoveListener ->
                trySceneMutation(state) { scene ->
                    scene.copy(
                        listener =
                            Listener(
                                position = action.newPosition,
                                forward = action.newForward ?: scene.listener.forward,
                            ),
                    )
                }

            is AcoustiAction.RecordCoachOutcome ->
                state.copy(lastCoachSummary = action.summary)

            AcoustiAction.ClearError -> state.copy(lastError = null)
        }

    private inline fun trySceneMutation(
        state: AcoustiState,
        mutate: (RoomScene) -> RoomScene,
    ): AcoustiState {
        val nextScene =
            try {
                mutate(state.currentScene)
            } catch (ex: IllegalArgumentException) {
                return state.copy(lastError = ex.message ?: "Invalid scene modification")
            }

        if (nextScene.hasOverlappingBaffles()) {
            val pairs = nextScene.findOverlappingBafflePairs().joinToString(", ") { "${it.first}<->${it.second}" }
            return state.copy(lastError = "Baffles cannot overlap: $pairs")
        }

        val nextAnalysis = AcousticSolver.analyze(nextScene)
        return state.copy(
            currentScene = nextScene,
            currentAnalysis = nextAnalysis,
            comparisonMode = ComparisonMode.AFTER_CURRENT,
            pendingPlan = null,
            undoStack = pushBounded(state.undoStack, state.currentScene, state.maxHistorySize),
            redoStack = emptyList(),
            lastError = null,
        )
    }

    private fun pushBounded(
        stack: List<RoomScene>,
        item: RoomScene,
        maxSize: Int,
    ): List<RoomScene> {
        val appended = stack + item
        return if (appended.size > maxSize) appended.drop(appended.size - maxSize) else appended
    }
}
