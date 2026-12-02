package com.acoustibench.core.ai

import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoachPlanValidatorTest {
    private val baseRoom = RoomPresets.bedroomDeskStudio()

    @Test
    fun `valid plan applies cleanly and returns updated RoomScene`() {
        val plan =
            CoachPlan(
                planId = "valid_1",
                summary = "Add two side absorbers",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle(
                            baffleId = "west_1",
                            center = Vec3(0.04, 1.30, 1.40),
                            width = 1.0,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.WEST,
                            rationale = "Treat left wall",
                        ),
                        CoachAction.AddBaffle(
                            baffleId = "east_1",
                            center = Vec3(3.56, 1.30, 1.40),
                            width = 1.0,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.EAST,
                            rationale = "Treat right wall",
                        ),
                    ),
            )

        val result = CoachPlanValidator.validate(baseRoom, plan)
        assertTrue(result is PlanValidationResult.Valid)
        val valid = result as PlanValidationResult.Valid
        assertEquals(2, valid.resultingScene.baffles.size)
    }

    @Test
    fun `rejects out of bounds floating wall mount and orientation mismatch`() {
        val oobPlan =
            CoachPlan(
                planId = "oob",
                summary = "Out of bounds panel",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle(
                            baffleId = "p_oob",
                            center = Vec3(0.04, 2.50, 2.0),
                            width = 1.0,
                            height = 1.2, // top at 3.1 > 2.6 height
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.WEST,
                            rationale = "Too tall",
                        ),
                    ),
            )
        val oobRes = CoachPlanValidator.validate(baseRoom, oobPlan)
        assertTrue(oobRes is PlanValidationResult.Invalid)
        assertTrue((oobRes as PlanValidationResult.Invalid).errors.any { it.code == ValidationErrorCode.OUT_OF_BOUNDS })

        val unalignedPlan =
            CoachPlan(
                planId = "floating_mount",
                summary = "Claimed mounted on WEST but placed at x=1.5",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle(
                            baffleId = "p_float",
                            center = Vec3(1.5, 1.3, 2.0),
                            width = 1.0,
                            height = 1.0,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "acoustic_foam_50mm",
                            mountedWall = WallFace.WEST,
                            rationale = "Bad mount distance",
                        ),
                    ),
            )
        val unalignedRes = CoachPlanValidator.validate(baseRoom, unalignedPlan)
        assertTrue(unalignedRes is PlanValidationResult.Invalid)
        assertTrue((unalignedRes as PlanValidationResult.Invalid).errors.any { it.code == ValidationErrorCode.WALL_ALIGNMENT_MISMATCH })
    }

    @Test
    fun `rejects overlapping baffles in the same plan and source collision`() {
        val overlappingPlan =
            CoachPlan(
                planId = "overlap",
                summary = "Two overlapping panels on NORTH",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle(
                            baffleId = "n1",
                            center = Vec3(1.5, 1.3, 0.04),
                            width = 1.2,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.NORTH,
                            rationale = "First panel",
                        ),
                        CoachAction.AddBaffle(
                            baffleId = "n2",
                            center = Vec3(1.8, 1.3, 0.04),
                            width = 1.2,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.NORTH,
                            rationale = "Overlapping second panel",
                        ),
                    ),
            )
        val overlapRes = CoachPlanValidator.validate(baseRoom, overlappingPlan)
        assertTrue(overlapRes is PlanValidationResult.Invalid)
        assertTrue((overlapRes as PlanValidationResult.Invalid).errors.any { it.code == ValidationErrorCode.BAFFLE_OVERLAP })

        // Listener in bedroomDeskStudio is at (1.80, 1.20, 1.85)
        val collideListenerPlan =
            CoachPlan(
                planId = "hit_listener",
                summary = "Freestanding baffle right on listener",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle(
                            baffleId = "gobo_hit",
                            center = Vec3(1.80, 1.20, 1.85),
                            width = 1.0,
                            height = 1.2,
                            thickness = 0.10,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "mineral_wool_100mm",
                            mountedWall = null,
                            rationale = "Blocks listener head",
                        ),
                    ),
            )
        val listenerRes = CoachPlanValidator.validate(baseRoom, collideListenerPlan)
        assertTrue(listenerRes is PlanValidationResult.Invalid)
        assertTrue((listenerRes as PlanValidationResult.Invalid).errors.any { it.code == ValidationErrorCode.SOURCE_OR_LISTENER_COLLISION })
    }

    @Test
    fun `rejects panel count overflow wrong material category duplicate id and missing target`() {
        val config = PlanValidationConfig(maxTotalPanels = 2, maxNewPanelsPerPlan = 2)
        val threePanels =
            CoachPlan(
                planId = "too_many",
                summary = "Three panels exceeds limit of 2",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle("a1", Vec3(0.04, 1.3, 1.0), 0.8, 0.8, 0.08, BaffleOrientation.FACING_X, "acoustic_foam_50mm", WallFace.WEST, "1"),
                        CoachAction.AddBaffle("a2", Vec3(0.04, 1.3, 2.2), 0.8, 0.8, 0.08, BaffleOrientation.FACING_X, "acoustic_foam_50mm", WallFace.WEST, "2"),
                        CoachAction.AddBaffle("a3", Vec3(0.04, 1.3, 3.4), 0.8, 0.8, 0.08, BaffleOrientation.FACING_X, "acoustic_foam_50mm", WallFace.WEST, "3"),
                    ),
            )
        val countRes = CoachPlanValidator.validate(baseRoom, threePanels, config)
        assertTrue(countRes is PlanValidationResult.Invalid)
        assertTrue((countRes as PlanValidationResult.Invalid).errors.any { it.code == ValidationErrorCode.PANEL_COUNT_EXCEEDED })

        val badMaterialPlan =
            CoachPlan(
                planId = "bad_mat",
                summary = "Surface material used on baffle",
                mode = CoachMode.LIVE_FRONTIER,
                actions =
                    listOf(
                        CoachAction.AddBaffle("b1", Vec3(0.04, 1.3, 1.5), 0.8, 0.8, 0.08, BaffleOrientation.FACING_X, "bare_concrete", WallFace.WEST, "Wrong category"),
                        CoachAction.RemoveBaffle("does_not_exist", "Missing target"),
                    ),
            )
        val badMatRes = CoachPlanValidator.validate(baseRoom, badMaterialPlan)
        assertTrue(badMatRes is PlanValidationResult.Invalid)
        val errCodes = (badMatRes as PlanValidationResult.Invalid).errors.map { it.code }
        assertTrue(ValidationErrorCode.INVALID_MATERIAL_CATEGORY in errCodes)
        assertTrue(ValidationErrorCode.TARGET_NOT_FOUND in errCodes)
    }
}
