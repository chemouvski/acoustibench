package com.acoustibench.app

import com.acoustibench.app.spatial.SpatialSceneMath
import com.acoustibench.app.spatial.Vec3f
import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.AcousticSolver
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.ai.CoachAction
import com.acoustibench.core.ai.CoachRequest
import com.acoustibench.core.ai.OfflineDemoCoach
import com.acoustibench.core.state.AcoustiAction
import com.acoustibench.core.state.AcoustiStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SpatialSceneMathTest {
    @Test
    fun `roomToCenteredLocal centers room origin at zero`() {
        val dims = RoomDimensions(width = 4.0, height = 2.8, length = 6.0)
        val center = SpatialSceneMath.roomToCenteredLocal(Vec3(2.0, 1.4, 3.0), dims)
        assertEquals(0f, center.x, 1e-5f)
        assertEquals(0f, center.y, 1e-5f)
        assertEquals(0f, center.z, 1e-5f)

        val origin = SpatialSceneMath.roomToCenteredLocal(Vec3.ZERO, dims)
        assertEquals(-2.0f, origin.x, 1e-5f)
        assertEquals(-1.4f, origin.y, 1e-5f)
        assertEquals(-3.0f, origin.z, 1e-5f)
    }

    @Test
    fun `computeTabletopFitScale scales large rooms into container bounds`() {
        val dims = RoomDimensions(width = 10.0, height = 4.0, length = 12.0)
        val scale = SpatialSceneMath.computeTabletopFitScale(dims, 1.0f, 0.85f, 1.0f)
        assertTrue(scale in 0.04f..1.0f)
        assertEquals(0.065f, scale, 0.002f)
    }

    @Test
    fun `computeFullSpaceStagePlacement places all presets comfortably in front of user`() {
        for (preset in RoomPresets.all) {
            val dims = preset.dimensions
            val (pos, scale) = SpatialSceneMath.computeFullSpaceStagePlacement(dims)
            assertTrue(scale in 0.08f..1.0f, "Scale out of range for ${preset.name}: $scale")
            assertTrue(dims.width.toFloat() * scale <= 0.55f, "Width too wide for ${preset.name}")
            assertTrue(dims.length.toFloat() * scale <= 0.55f, "Length too deep for ${preset.name}")
            assertTrue(dims.height.toFloat() * scale <= 0.43f, "Height too tall for ${preset.name}")
            assertEquals(1.20f, pos.x, 1e-5f)
            val halfW = dims.width.toFloat() * scale * 0.5f
            val halfH = dims.height.toFloat() * scale * 0.5f
            val halfL = dims.length.toFloat() * scale * 0.5f
            val floorY = pos.y - halfH
            val ceilingY = pos.y + halfH
            assertEquals(1.20f, floorY, 1e-4f)
            assertTrue(ceilingY <= 1.63f, "Ceiling too high for ${preset.name}: $ceilingY")
            val frontFaceZ = pos.z + halfL
            val backFaceZ = pos.z - halfL
            assertEquals(-2.20f, frontFaceZ, 1e-4f)

            val xLeft = pos.x - halfW
            val xRight = pos.x + halfW
            assertTrue(
                xLeft / abs(backFaceZ) >= 0.34f,
                "Back-left corner overlaps centered deck for ${preset.name}: ${xLeft / abs(backFaceZ)}",
            )
            assertTrue(
                xRight / abs(frontFaceZ) <= 0.68f,
                "Front-right corner clips outside FOV for ${preset.name}: ${xRight / abs(frontFaceZ)}",
            )

            val (scaledPos, scaledFactor) =
                SpatialSceneMath.computeFullSpaceStagePlacement(
                    dims = dims,
                    userScaleMultiplier = 1.4f,
                )
            assertTrue(scaledFactor > scale, "Expected larger scale for ${preset.name}")
            assertEquals(1.20f, scaledPos.y - dims.height.toFloat() * scaledFactor * 0.5f, 1e-4f)
            assertEquals(-2.20f, scaledPos.z + dims.length.toFloat() * scaledFactor * 0.5f, 1e-4f)
        }
    }

    @Test
    fun `alignUpToDirection produces normalized quaternions rotating plus Y onto direction`() {
        val id = SpatialSceneMath.alignUpToDirection(Vec3f(0f, 2f, 0f))
        assertEquals(1f, id.w, 1e-4f)

        val flip = SpatialSceneMath.alignUpToDirection(Vec3f(0f, -1f, 0f))
        assertEquals(0f, flip.w, 1e-4f)
        assertEquals(1f, abs(flip.x), 1e-4f)

        val diag = SpatialSceneMath.alignUpToDirection(Vec3f(1.5f, 0.7f, -2.1f))
        val norm = sqrt(diag.x * diag.x + diag.y * diag.y + diag.z * diag.z + diag.w * diag.w)
        assertEquals(1f, norm, 1e-4f)
    }

    @Test
    fun `buildRaySegmentTransforms prioritizes untreated 1st-order reflections and respects budget`() {
        val scene = RoomPresets.concreteLoft()
        val analysis = AcousticSolver.analyze(scene)
        val rays = SpatialSceneMath.buildRaySegmentTransforms(analysis, scene.dimensions, maxSegments = 12)

        assertTrue(rays.isNotEmpty())
        assertTrue(rays.size <= 12)
        val firstRay = rays.first()
        assertEquals(1, firstRay.order)
        assertEquals(false, firstRay.controlled)
        assertTrue(firstRay.length > 0.02f)
    }

    @Test
    fun `diffGhostBaffles finds AI coach proposed panels`() {
        val base = RoomPresets.concreteLoft()
        val store = AcoustiStore(initialScene = base)
        val plan =
            OfflineDemoCoach().proposePlan(
                CoachRequest(
                    scene = base,
                    analysis = AcousticSolver.analyze(base),
                    userGoal = "Reduce flutter echo with acoustic panels",
                ),
            )
        assertTrue(plan is com.acoustibench.core.ai.CoachAdapterResult.Success)
        val proposal = (plan as com.acoustibench.core.ai.CoachAdapterResult.Success).plan
        store.dispatch(AcoustiAction.StageCoachPlan(proposal))

        val ghosts = SpatialSceneMath.diffGhostBaffles(base.baffles, store.state.pendingPlan)
        assertTrue(ghosts.isNotEmpty())
        val addActionCount = proposal.actions.filterIsInstance<CoachAction.AddBaffle>().size
        assertEquals(addActionCount, ghosts.size)
    }

    @Test
    fun `applyDragDeltaToBaffle locks wall mount axis and clamps inside room bounds`() {
        val dims = RoomDimensions(width = 4.0, height = 2.6, length = 5.0)
        val wallBaffle =
            AcousticBaffle(
                id = "b_north",
                center = Vec3(2.0, 1.3, 0.04),
                width = 1.0,
                height = 1.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_Z,
                materialId = "acoustic_foam_50mm",
                mountedWall = WallFace.NORTH,
            )

        val moved =
            SpatialSceneMath.applyDragDeltaToBaffle(
                baffle = wallBaffle,
                dims = dims,
                deltaContainerMeters = Vec3f(10.0f, -10.0f, 5.0f),
                rootScale = 0.2f,
            )
        // Normal axis (Z for NORTH wall) remains flush at thickness/2 = 0.04
        assertEquals(0.04, moved.z, 1e-5)
        // Lateral and vertical axes clamp within half-span inside room bounds
        assertTrue(moved.x in 0.50..3.50)
        assertTrue(moved.y in 0.50..2.10)
    }

    @Test
    fun `applyDragDeltaToSource obeys ENTITY_WALL_MARGIN_METERS`() {
        val scene = RoomPresets.bedroomDeskStudio()
        val source = scene.sources.first()
        val extreme =
            SpatialSceneMath.applyDragDeltaToSource(
                source = source,
                dims = scene.dimensions,
                deltaContainerMeters = Vec3f(-50f, -50f, -50f),
                rootScale = 0.25f,
            )
        assertTrue(
            scene.dimensions.containsPointWithMargin(
                extreme,
                RoomScene.ENTITY_WALL_MARGIN_METERS - 1e-6,
            ),
        )
    }
}
