package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.MaterialCatalog
import com.acoustibench.core.acoustics.MaterialCategory
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.SoundSource
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import kotlin.math.abs

/**
 * Safety & geometry constraints enforced on every AI-generated or user-staged [CoachPlan].
 */
data class PlanValidationConfig(
    val maxTotalPanels: Int = 16,
    val maxNewPanelsPerPlan: Int = 6,
    val maxActionsPerPlan: Int = 20,
    val minFreestandingWallMargin: Double = 0.05,
    val minBaffleClearance: Double = 0.02,
    val minSourceListenerClearance: Double = 0.15,
    val wallMountSnapTolerance: Double = 0.05,
)

/**
 * Outcome of validating a [CoachPlan] sequentially against a [RoomScene].
 */
sealed interface PlanValidationResult {
    data class Valid(
        val plan: CoachPlan,
        val resultingScene: RoomScene,
    ) : PlanValidationResult

    data class Invalid(
        val errors: List<ValidationError>,
    ) : PlanValidationResult
}

/**
 * Strict deterministic plan validator enforcing room bounds, baffle clearance/non-overlap,
 * wall-mount alignment, material category rules, and panel-count budgets.
 */
object CoachPlanValidator {
    fun validate(
        scene: RoomScene,
        plan: CoachPlan,
        config: PlanValidationConfig = PlanValidationConfig(),
    ): PlanValidationResult {
        val errors = mutableListOf<ValidationError>()

        if (plan.planId.isBlank()) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, null, "planId must not be blank")
        }
        if (plan.summary.isBlank()) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, null, "summary must not be blank")
        }
        if (plan.actions.isEmpty()) {
            errors += ValidationError(ValidationErrorCode.EMPTY_PLAN, null, "Plan contains no actions")
        } else if (plan.actions.size > config.maxActionsPerPlan) {
            errors +=
                ValidationError(
                    ValidationErrorCode.INVALID_VALUE,
                    null,
                    "Plan action count ${plan.actions.size} exceeds maxActionsPerPlan=${config.maxActionsPerPlan}",
                )
        }

        if (errors.isNotEmpty()) {
            return PlanValidationResult.Invalid(errors)
        }

        val workingBaffles = scene.baffles.toMutableList()
        val workingWalls = scene.wallMaterialIds.toMutableMap()
        val workingSources = scene.sources.toMutableList()
        var addedPanelCount = 0

        plan.actions.forEachIndexed { index, action ->
            when (action) {
                is CoachAction.AddBaffle -> {
                    if (action.baffleId.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "baffleId must not be blank")
                        return@forEachIndexed
                    }
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    if (workingBaffles.any { it.id == action.baffleId }) {
                        errors += ValidationError(ValidationErrorCode.DUPLICATE_ID, index, "Duplicate baffleId '${action.baffleId}'")
                        return@forEachIndexed
                    }
                    if (addedPanelCount + 1 > config.maxNewPanelsPerPlan) {
                        errors +=
                            ValidationError(
                                ValidationErrorCode.PANEL_COUNT_EXCEEDED,
                                index,
                                "Adding '${action.baffleId}' exceeds maxNewPanelsPerPlan=${config.maxNewPanelsPerPlan}",
                            )
                        return@forEachIndexed
                    }
                    if (workingBaffles.size + 1 > config.maxTotalPanels) {
                        errors +=
                            ValidationError(
                                ValidationErrorCode.PANEL_COUNT_EXCEEDED,
                                index,
                                "Adding '${action.baffleId}' exceeds maxTotalPanels=${config.maxTotalPanels}",
                            )
                        return@forEachIndexed
                    }
                    if (!validateMaterial(action.materialId, MaterialCategory.TREATMENT, index, errors)) {
                        return@forEachIndexed
                    }
                    if (!validateBaffleDimensions(action.width, action.height, action.thickness, index, errors)) {
                        return@forEachIndexed
                    }
                    if (!validateFiniteVec3(action.center, index, errors)) {
                        return@forEachIndexed
                    }
                    if (!validateWallMount(scene.dimensions, action.center, action.thickness, action.orientation, action.mountedWall, config, index, errors)) {
                        return@forEachIndexed
                    }

                    val candidate =
                        AcousticBaffle(
                            id = action.baffleId,
                            center = action.center,
                            width = action.width,
                            height = action.height,
                            thickness = action.thickness,
                            orientation = action.orientation,
                            materialId = action.materialId,
                            mountedWall = action.mountedWall,
                        )
                    if (validateBafflePlacement(candidate, scene, workingBaffles, workingSources, config, index, errors)) {
                        workingBaffles += candidate
                        addedPanelCount++
                    }
                }

                is CoachAction.MoveBaffle -> {
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    val targetIdx = workingBaffles.indexOfFirst { it.id == action.baffleId }
                    if (targetIdx < 0) {
                        errors += ValidationError(ValidationErrorCode.TARGET_NOT_FOUND, index, "Unknown baffleId '${action.baffleId}'")
                        return@forEachIndexed
                    }
                    if (!validateFiniteVec3(action.newCenter, index, errors)) {
                        return@forEachIndexed
                    }
                    val current = workingBaffles[targetIdx]
                    val nextOrientation = action.newOrientation ?: current.orientation
                    val nextMountedWall = action.newMountedWall ?: current.mountedWall
                    if (!validateWallMount(scene.dimensions, action.newCenter, current.thickness, nextOrientation, nextMountedWall, config, index, errors)) {
                        return@forEachIndexed
                    }
                    val candidate =
                        current.copy(
                            center = action.newCenter,
                            orientation = nextOrientation,
                            mountedWall = nextMountedWall,
                        )
                    val others = workingBaffles.filterIndexed { i, _ -> i != targetIdx }
                    if (validateBafflePlacement(candidate, scene, others, workingSources, config, index, errors)) {
                        workingBaffles[targetIdx] = candidate
                    }
                }

                is CoachAction.RemoveBaffle -> {
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    val targetIdx = workingBaffles.indexOfFirst { it.id == action.baffleId }
                    if (targetIdx < 0) {
                        errors += ValidationError(ValidationErrorCode.TARGET_NOT_FOUND, index, "Unknown baffleId '${action.baffleId}'")
                    } else {
                        workingBaffles.removeAt(targetIdx)
                    }
                }

                is CoachAction.UpdateBaffleMaterial -> {
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    val targetIdx = workingBaffles.indexOfFirst { it.id == action.baffleId }
                    if (targetIdx < 0) {
                        errors += ValidationError(ValidationErrorCode.TARGET_NOT_FOUND, index, "Unknown baffleId '${action.baffleId}'")
                        return@forEachIndexed
                    }
                    if (validateMaterial(action.materialId, MaterialCategory.TREATMENT, index, errors)) {
                        workingBaffles[targetIdx] = workingBaffles[targetIdx].copy(materialId = action.materialId)
                    }
                }

                is CoachAction.SetWallMaterial -> {
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    if (validateMaterial(action.materialId, MaterialCategory.SURFACE, index, errors)) {
                        workingWalls[action.wall] = action.materialId
                    }
                }

                is CoachAction.SetSourcePosition -> {
                    if (action.rationale.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "rationale must not be blank")
                        return@forEachIndexed
                    }
                    val srcIdx = workingSources.indexOfFirst { it.id == action.sourceId }
                    if (srcIdx < 0) {
                        errors += ValidationError(ValidationErrorCode.TARGET_NOT_FOUND, index, "Unknown sourceId '${action.sourceId}'")
                        return@forEachIndexed
                    }
                    if (!validateFiniteVec3(action.newPosition, index, errors)) {
                        return@forEachIndexed
                    }
                    if (!scene.dimensions.containsPointWithMargin(action.newPosition, RoomScene.ENTITY_WALL_MARGIN_METERS)) {
                        errors +=
                            ValidationError(
                                ValidationErrorCode.OUT_OF_BOUNDS,
                                index,
                                "Source '${action.sourceId}' position ${action.newPosition} is outside room bounds",
                            )
                        return@forEachIndexed
                    }
                    if (action.newPosition.distanceTo(scene.listener.position) < config.minSourceListenerClearance) {
                        errors +=
                            ValidationError(
                                ValidationErrorCode.SOURCE_OR_LISTENER_COLLISION,
                                index,
                                "Source '${action.sourceId}' is too close to listener",
                            )
                        return@forEachIndexed
                    }
                    val collidesWithBaffle =
                        workingBaffles.any {
                            it.aabb().distanceToPoint(action.newPosition) < config.minSourceListenerClearance
                        }
                    if (collidesWithBaffle) {
                        errors +=
                            ValidationError(
                                ValidationErrorCode.SOURCE_OR_LISTENER_COLLISION,
                                index,
                                "Source '${action.sourceId}' collides with an acoustic baffle",
                            )
                        return@forEachIndexed
                    }
                    workingSources[srcIdx] = workingSources[srcIdx].copy(position = action.newPosition)
                }

                is CoachAction.ExplainIssue -> {
                    if (action.issueCode.isBlank() || action.explanation.isBlank()) {
                        errors += ValidationError(ValidationErrorCode.INVALID_VALUE, index, "ExplainIssue fields must not be blank")
                    }
                }
            }
        }

        if (errors.isNotEmpty()) {
            return PlanValidationResult.Invalid(errors)
        }

        val resultingScene =
            scene.copy(
                wallMaterialIds = workingWalls.toMap(),
                sources = workingSources.toList(),
                baffles = workingBaffles.toList(),
            )
        return PlanValidationResult.Valid(plan = plan, resultingScene = resultingScene)
    }

    private fun validateMaterial(
        materialId: String,
        expectedCategory: MaterialCategory,
        actionIndex: Int,
        errors: MutableList<ValidationError>,
    ): Boolean {
        val mat = MaterialCatalog.findById(materialId)
        if (mat == null) {
            errors += ValidationError(ValidationErrorCode.UNKNOWN_MATERIAL, actionIndex, "Unknown materialId '$materialId'")
            return false
        }
        if (mat.category != expectedCategory) {
            errors +=
                ValidationError(
                    ValidationErrorCode.INVALID_MATERIAL_CATEGORY,
                    actionIndex,
                    "Material '$materialId' has category ${mat.category}, expected $expectedCategory",
                )
            return false
        }
        return true
    }

    private fun validateBaffleDimensions(
        width: Double,
        height: Double,
        thickness: Double,
        actionIndex: Int,
        errors: MutableList<ValidationError>,
    ): Boolean {
        if (!width.isFinite() || width !in AcousticBaffle.MIN_SPAN_METERS..AcousticBaffle.MAX_SPAN_METERS) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Invalid baffle width $width")
            return false
        }
        if (!height.isFinite() || height !in AcousticBaffle.MIN_SPAN_METERS..AcousticBaffle.MAX_SPAN_METERS) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Invalid baffle height $height")
            return false
        }
        if (!thickness.isFinite() || thickness !in AcousticBaffle.MIN_THICKNESS_METERS..AcousticBaffle.MAX_THICKNESS_METERS) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Invalid baffle thickness $thickness")
            return false
        }
        return true
    }

    private fun validateFiniteVec3(
        v: Vec3,
        actionIndex: Int,
        errors: MutableList<ValidationError>,
    ): Boolean {
        if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite()) {
            errors += ValidationError(ValidationErrorCode.INVALID_VALUE, actionIndex, "Coordinates must be finite")
            return false
        }
        return true
    }

    private fun validateWallMount(
        dims: RoomDimensions,
        center: Vec3,
        thickness: Double,
        orientation: BaffleOrientation,
        mountedWall: WallFace?,
        config: PlanValidationConfig,
        actionIndex: Int,
        errors: MutableList<ValidationError>,
    ): Boolean {
        if (mountedWall == null) {
            return true
        }
        if (orientation.normalAxis != mountedWall.axis) {
            errors +=
                ValidationError(
                    ValidationErrorCode.WALL_ALIGNMENT_MISMATCH,
                    actionIndex,
                    "Orientation $orientation does not match mountedWall $mountedWall",
                )
            return false
        }
        val expectedNormalCenter =
            when (mountedWall) {
                WallFace.WEST -> thickness * 0.5
                WallFace.EAST -> dims.width - thickness * 0.5
                WallFace.FLOOR -> thickness * 0.5
                WallFace.CEILING -> dims.height - thickness * 0.5
                WallFace.NORTH -> thickness * 0.5
                WallFace.SOUTH -> dims.length - thickness * 0.5
            }
        val actualNormalCenter = center.component(mountedWall.axis)
        if (abs(actualNormalCenter - expectedNormalCenter) > config.wallMountSnapTolerance) {
            errors +=
                ValidationError(
                    ValidationErrorCode.WALL_ALIGNMENT_MISMATCH,
                    actionIndex,
                    "Mounted baffle center along ${mountedWall.axis} is $actualNormalCenter, expected ~$expectedNormalCenter flush with $mountedWall",
                )
            return false
        }
        return true
    }

    private fun validateBafflePlacement(
        candidate: AcousticBaffle,
        scene: RoomScene,
        otherBaffles: List<AcousticBaffle>,
        sources: List<SoundSource>,
        config: PlanValidationConfig,
        actionIndex: Int,
        errors: MutableList<ValidationError>,
    ): Boolean {
        val box = candidate.aabb()
        val roomBounds = scene.dimensions.boundsAabb()
        if (!roomBounds.containsAabb(box, tolerance = 1e-5)) {
            errors +=
                ValidationError(
                    ValidationErrorCode.OUT_OF_BOUNDS,
                    actionIndex,
                    "Baffle '${candidate.id}' AABB $box extends outside room $roomBounds",
                )
            return false
        }

        if (candidate.mountedWall == null) {
            val m = config.minFreestandingWallMargin
            val dims = scene.dimensions
            val insideMargin =
                box.min.x >= m - 1e-6 &&
                    box.max.x <= dims.width - m + 1e-6 &&
                    box.min.y >= m - 1e-6 &&
                    box.max.y <= dims.height - m + 1e-6 &&
                    box.min.z >= m - 1e-6 &&
                    box.max.z <= dims.length - m + 1e-6
            if (!insideMargin) {
                errors +=
                    ValidationError(
                        ValidationErrorCode.OUT_OF_BOUNDS,
                        actionIndex,
                        "Freestanding baffle '${candidate.id}' must stay at least $m m from walls",
                    )
                return false
            }
        }

        for (other in otherBaffles) {
            val otherBox = other.aabb()
            if (box.overlaps(otherBox) || (config.minBaffleClearance > 0.0 && box.withinClearance(otherBox, config.minBaffleClearance))) {
                errors +=
                    ValidationError(
                        ValidationErrorCode.BAFFLE_OVERLAP,
                        actionIndex,
                        "Baffle '${candidate.id}' overlaps or violates clearance against '${other.id}'",
                    )
                return false
            }
        }

        for (src in sources) {
            if (box.distanceToPoint(src.position) < config.minSourceListenerClearance) {
                errors +=
                    ValidationError(
                        ValidationErrorCode.SOURCE_OR_LISTENER_COLLISION,
                        actionIndex,
                        "Baffle '${candidate.id}' is too close to source '${src.id}'",
                    )
                return false
            }
        }

        if (box.distanceToPoint(scene.listener.position) < config.minSourceListenerClearance) {
            errors +=
                ValidationError(
                    ValidationErrorCode.SOURCE_OR_LISTENER_COLLISION,
                    actionIndex,
                    "Baffle '${candidate.id}' is too close to listener",
                )
            return false
        }

        return true
    }
}
