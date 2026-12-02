package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace

/**
 * Execution origin of a [CoachPlan].
 */
enum class CoachMode {
    OFFLINE_DEMO,
    LIVE_FRONTIER,
}

/**
 * Typed structured plan returned by an [AcousticCoachAdapter] and validated before UI preview/apply.
 */
data class CoachPlan(
    val planId: String,
    val summary: String,
    val mode: CoachMode,
    val actions: List<CoachAction>,
)

/**
 * Closed set of validated spatial and explanatory actions an AI coach may propose.
 */
sealed interface CoachAction {
    data class AddBaffle(
        val baffleId: String,
        val center: Vec3,
        val width: Double,
        val height: Double,
        val thickness: Double,
        val orientation: BaffleOrientation,
        val materialId: String,
        val mountedWall: WallFace?,
        val rationale: String,
    ) : CoachAction

    data class MoveBaffle(
        val baffleId: String,
        val newCenter: Vec3,
        val newOrientation: BaffleOrientation? = null,
        val newMountedWall: WallFace? = null,
        val rationale: String,
    ) : CoachAction

    data class RemoveBaffle(
        val baffleId: String,
        val rationale: String,
    ) : CoachAction

    data class UpdateBaffleMaterial(
        val baffleId: String,
        val materialId: String,
        val rationale: String,
    ) : CoachAction

    data class SetWallMaterial(
        val wall: WallFace,
        val materialId: String,
        val rationale: String,
    ) : CoachAction

    data class SetSourcePosition(
        val sourceId: String,
        val newPosition: Vec3,
        val rationale: String,
    ) : CoachAction

    data class ExplainIssue(
        val issueCode: String,
        val explanation: String,
    ) : CoachAction
}

/**
 * Categorized failure codes produced by [CoachPlanJsonParser] and [CoachPlanValidator].
 */
enum class ValidationErrorCode {
    MALFORMED_JSON,
    PAYLOAD_TOO_LARGE,
    UNKNOWN_FIELD,
    UNKNOWN_ACTION,
    INVALID_TYPE,
    MISSING_FIELD,
    INVALID_VALUE,
    OUT_OF_BOUNDS,
    WALL_ALIGNMENT_MISMATCH,
    BAFFLE_OVERLAP,
    SOURCE_OR_LISTENER_COLLISION,
    PANEL_COUNT_EXCEEDED,
    UNKNOWN_MATERIAL,
    INVALID_MATERIAL_CATEGORY,
    DUPLICATE_ID,
    TARGET_NOT_FOUND,
    EMPTY_PLAN,
}

/**
 * Structured error returned when parsing or validating a [CoachPlan] fails.
 */
data class ValidationError(
    val code: ValidationErrorCode,
    val actionIndex: Int?,
    val message: String,
)
