package com.acoustibench.app.spatial

import com.acoustibench.core.acoustics.AcousticAnalysisResult
import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.FrequencyBand
import com.acoustibench.core.acoustics.RoomDimensions
import com.acoustibench.core.acoustics.RoomScene
import com.acoustibench.core.acoustics.SoundSource
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import com.acoustibench.core.state.PendingCoachPlan
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class Vec3f(
    val x: Float,
    val y: Float,
    val z: Float,
) {
    companion object {
        val ZERO = Vec3f(0f, 0f, 0f)
        val ONE = Vec3f(1f, 1f, 1f)
    }
}

data class Quatf(
    val x: Float,
    val y: Float,
    val z: Float,
    val w: Float,
) {
    companion object {
        val IDENTITY = Quatf(0f, 0f, 0f, 1f)
    }
}

data class ColorRgba(
    val r: Float,
    val g: Float,
    val b: Float,
    val a: Float = 1f,
)

data class RaySegmentTransform(
    val midpoint: Vec3f,
    val rotation: Quatf,
    val length: Float,
    val diameter: Float,
    val color: ColorRgba,
    val order: Int,
    val controlled: Boolean,
)

object SpatialSceneMath {
    /**
     * Converts a point in room coordinates (`x in [0, width]`, `y in [0, height]`, `z in [0, length]`)
     * to centered unscaled room-local coordinates around `(0, 0, 0)`.
     */
    fun roomToCenteredLocal(
        point: Vec3,
        dims: RoomDimensions,
    ): Vec3f =
        Vec3f(
            x = (point.x - dims.width * 0.5).toFloat(),
            y = (point.y - dims.height * 0.5).toFloat(),
            z = (point.z - dims.length * 0.5).toFloat(),
        )

    /**
     * Computes uniform tabletop scale factor so the room fits inside a PICO `SpatialView` container
     * of size `(containerWidthMeters, containerHeightMeters, containerDepthMeters)`.
     */
    fun computeTabletopFitScale(
        dims: RoomDimensions,
        containerWidthMeters: Float,
        containerHeightMeters: Float,
        containerDepthMeters: Float,
        fillFraction: Float = 0.78f,
    ): Float {
        val w = dims.width.toFloat().coerceAtLeast(0.5f)
        val h = dims.height.toFloat().coerceAtLeast(0.5f)
        val l = dims.length.toFloat().coerceAtLeast(0.5f)
        val sx = (containerWidthMeters * fillFraction) / w
        val sy = (containerHeightMeters * fillFraction) / h
        val sz = (containerDepthMeters * fillFraction) / l
        return min(sx, min(sy, sz)).coerceIn(0.04f, 1.0f)
    }

    /**
     * Computes root position (meters in Stage world space, Y-up, -Z forward, floor origin Y=0)
     * and uniform scale for Full Space dollhouse presentation so the entire room fits inside both
     * the 16:9 spectator FOV and 1:1 eye render FOV at chest-to-eye height (`~1.20m..1.62m`) with
     * `2.20m` front clearance and clear lateral separation to the right of the centered `0.46m`
     * planar Full Space Control Deck.
     */
    fun computeFullSpaceStagePlacement(
        dims: RoomDimensions,
        targetMaxSpanMeters: Float = 0.54f,
        targetMaxHeightMeters: Float = 0.42f,
        frontClearanceMeters: Float = 2.20f,
        floorClearanceMeters: Float = 1.20f,
        lateralOffsetMeters: Float = 1.20f,
        userScaleMultiplier: Float = 1.0f,
    ): Pair<Vec3f, Float> {
        val w = dims.width.toFloat().coerceAtLeast(0.5f)
        val h = dims.height.toFloat().coerceAtLeast(0.5f)
        val l = dims.length.toFloat().coerceAtLeast(0.5f)
        val maxHorizontal = max(w, l)
        val baseScale =
            min(targetMaxSpanMeters / maxHorizontal, targetMaxHeightMeters / h).coerceIn(0.08f, 1.0f)
        val effectiveScale = (baseScale * userScaleMultiplier).coerceIn(0.05f, 1.5f)
        val centerY = floorClearanceMeters + (h * effectiveScale * 0.5f)
        val centerZ = -(frontClearanceMeters + (l * effectiveScale * 0.5f))
        return Vec3f(lateralOffsetMeters, centerY, centerZ) to effectiveScale
    }

    /**
     * Computes a unit quaternion rotating `+Y` `(0, 1, 0)` onto the normalized direction of [delta].
     * Used to orient `MeshResource.createCylinder` / `createCone` along arbitrary 3D vectors.
     */
    fun alignUpToDirection(delta: Vec3f): Quatf {
        val len = sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
        if (len < 1e-6f) return Quatf.IDENTITY
        val dx = delta.x / len
        val dy = delta.y / len
        val dz = delta.z / len
        if (dy > 0.9999f) return Quatf.IDENTITY
        if (dy < -0.9999f) return Quatf(1f, 0f, 0f, 0f)
        // cross((0, 1, 0), (dx, dy, dz)) = (dz, 0, -dx), w = 1 + dot((0, 1, 0), d) = 1 + dy
        val qx = dz
        val qy = 0f
        val qz = -dx
        val qw = 1f + dy
        val qLen = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        return if (qLen < 1e-6f) {
            Quatf.IDENTITY
        } else {
            Quatf(qx / qLen, qy / qLen, qz / qLen, qw / qLen)
        }
    }

    /**
     * Builds cylinder transforms for 0th/1st/2nd-order reflection segments in centered local room coordinates.
     * Prioritizes untreated 1st-order reflections first so the pooled entity budget highlights problem walls.
     */
    fun buildRaySegmentTransforms(
        analysis: AcousticAnalysisResult,
        dims: RoomDimensions,
        maxSegments: Int = 28,
    ): List<RaySegmentTransform> {
        if (maxSegments <= 0) return emptyList()
        val orderedPaths =
            analysis.reflectionPaths.sortedWith(
                compareBy<com.acoustibench.core.acoustics.ReflectionPath>(
                    { path ->
                        val controlled =
                            path.interceptedBaffleIds.isNotEmpty() ||
                                path.occludedByFreestandingIds.isNotEmpty()
                        when {
                            path.order == 1 && !controlled -> 0
                            path.order == 1 && controlled -> 1
                            path.order == 0 -> 2
                            else -> 3 + path.order
                        }
                    },
                    { -(it.energyByBand[FrequencyBand.MID_1000] ?: 0.0) },
                ),
            )

        val result = ArrayList<RaySegmentTransform>(maxSegments)
        for (path in orderedPaths) {
            if (result.size >= maxSegments) break
            if (path.points.size < 2) continue
            val controlled =
                path.interceptedBaffleIds.isNotEmpty() ||
                    path.occludedByFreestandingIds.isNotEmpty()
            val (color, diameter) =
                when {
                    path.order == 0 -> ColorRgba(0.56f, 0.85f, 0.98f, 0.70f) to 0.012f
                    path.order == 1 && !controlled -> ColorRgba(0.98f, 0.35f, 0.48f, 0.90f) to 0.020f
                    path.order == 1 && controlled -> ColorRgba(0.20f, 0.83f, 0.56f, 0.82f) to 0.015f
                    !controlled -> ColorRgba(0.96f, 0.65f, 0.14f, 0.60f) to 0.011f
                    else -> ColorRgba(0.22f, 0.74f, 0.97f, 0.50f) to 0.010f
                }

            for (i in 0 until path.points.size - 1) {
                if (result.size >= maxSegments) break
                val a = roomToCenteredLocal(path.points[i], dims)
                val b = roomToCenteredLocal(path.points[i + 1], dims)
                val delta = Vec3f(b.x - a.x, b.y - a.y, b.z - a.z)
                val length = sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
                if (length < 0.02f) continue
                val mid = Vec3f((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f, (a.z + b.z) * 0.5f)
                result +=
                    RaySegmentTransform(
                        midpoint = mid,
                        rotation = alignUpToDirection(delta),
                        length = length,
                        diameter = diameter,
                        color = color,
                        order = path.order,
                        controlled = controlled,
                    )
            }
        }
        return result
    }

    /**
     * Returns candidate baffles in [pendingPlan] that are either newly proposed or shifted/edited
     * relative to [currentBaffles], rendered as translucent cyan ghosts in the 3D scene.
     */
    fun diffGhostBaffles(
        currentBaffles: List<AcousticBaffle>,
        pendingPlan: PendingCoachPlan?,
    ): List<AcousticBaffle> {
        val preview = pendingPlan?.previewScene?.baffles ?: return emptyList()
        val currentById = currentBaffles.associateBy { it.id }
        return preview.filter { candidate ->
            val existing = currentById[candidate.id] ?: return@filter true
            abs(existing.center.x - candidate.center.x) > 0.02 ||
                abs(existing.center.y - candidate.center.y) > 0.02 ||
                abs(existing.center.z - candidate.center.z) > 0.02 ||
                existing.materialId != candidate.materialId ||
                existing.mountedWall != candidate.mountedWall
        }
    }

    /**
     * Converts a 3D gesture drag delta (in scaled `SpatialView` container meters) into a clamped
     * updated baffle center in room coordinates. Wall-mounted baffles stay flush to their wall plane.
     */
    fun applyDragDeltaToBaffle(
        baffle: AcousticBaffle,
        dims: RoomDimensions,
        deltaContainerMeters: Vec3f,
        rootScale: Float,
    ): Vec3 {
        val invScale = 1.0 / rootScale.coerceAtLeast(0.02f).toDouble()
        val dx = deltaContainerMeters.x.toDouble() * invScale
        val dy = deltaContainerMeters.y.toDouble() * invScale
        val dz = deltaContainerMeters.z.toDouble() * invScale

        val (halfX, halfY, halfZ) =
            when (baffle.orientation) {
                BaffleOrientation.FACING_X ->
                    Triple(baffle.thickness * 0.5, baffle.height * 0.5, baffle.width * 0.5)
                BaffleOrientation.FACING_Y ->
                    Triple(baffle.width * 0.5, baffle.thickness * 0.5, baffle.height * 0.5)
                BaffleOrientation.FACING_Z ->
                    Triple(baffle.width * 0.5, baffle.height * 0.5, baffle.thickness * 0.5)
            }

        val clampedX =
            when (baffle.mountedWall) {
                WallFace.WEST -> halfX
                WallFace.EAST -> dims.width - halfX
                else -> clampAxis(baffle.center.x + dx, halfX + 0.01, dims.width)
            }
        val clampedY =
            when (baffle.mountedWall) {
                WallFace.FLOOR -> halfY
                WallFace.CEILING -> dims.height - halfY
                else -> clampAxis(baffle.center.y + dy, halfY + 0.01, dims.height)
            }
        val clampedZ =
            when (baffle.mountedWall) {
                WallFace.NORTH -> halfZ
                WallFace.SOUTH -> dims.length - halfZ
                else -> clampAxis(baffle.center.z + dz, halfZ + 0.01, dims.length)
            }
        return Vec3(clampedX, clampedY, clampedZ)
    }

    /**
     * Converts a 3D gesture drag delta (in scaled `SpatialView` container meters) into a clamped
     * updated sound source position obeying [RoomScene.ENTITY_WALL_MARGIN_METERS].
     */
    fun applyDragDeltaToSource(
        source: SoundSource,
        dims: RoomDimensions,
        deltaContainerMeters: Vec3f,
        rootScale: Float,
        wallMargin: Double = RoomScene.ENTITY_WALL_MARGIN_METERS,
    ): Vec3 {
        val invScale = 1.0 / rootScale.coerceAtLeast(0.02f).toDouble()
        val dx = deltaContainerMeters.x.toDouble() * invScale
        val dy = deltaContainerMeters.y.toDouble() * invScale
        val dz = deltaContainerMeters.z.toDouble() * invScale
        return Vec3(
            x = clampAxis(source.position.x + dx, wallMargin, dims.width),
            y = clampAxis(source.position.y + dy, wallMargin, dims.height),
            z = clampAxis(source.position.z + dz, wallMargin, dims.length),
        )
    }

    fun heatmapCellColorRgba(normalizedHeat: Float): ColorRgba {
        val heat = normalizedHeat.coerceIn(0f, 1f)
        return if (heat < 0.5f) {
            val t = heat * 2f
            ColorRgba(
                r = 0.08f + 0.12f * t,
                g = 0.22f + 0.40f * t,
                b = 0.55f - 0.15f * t,
                a = 0.42f,
            )
        } else {
            val t = (heat - 0.5f) * 2f
            ColorRgba(
                r = 0.20f + 0.72f * t,
                g = 0.62f - 0.38f * t,
                b = 0.40f - 0.30f * t,
                a = 0.54f,
            )
        }
    }

    fun baffleMaterialColorRgba(
        materialId: String,
        selected: Boolean,
    ): ColorRgba {
        if (selected) return ColorRgba(0.22f, 0.74f, 0.97f, 0.98f)
        return when (materialId) {
            "acoustic_foam_50mm", "foam_panel" -> ColorRgba(0.13f, 0.77f, 0.37f, 0.92f)
            "mineral_wool_100mm", "mineral_wool" -> ColorRgba(0.18f, 0.65f, 0.55f, 0.94f)
            "heavy_curtain" -> ColorRgba(0.49f, 0.36f, 0.85f, 0.92f)
            "bass_trap_corner", "bass_trap" -> ColorRgba(0.85f, 0.55f, 0.15f, 0.95f)
            "slatted_wood_diffuser" -> ColorRgba(0.76f, 0.56f, 0.32f, 0.94f)
            else -> ColorRgba(0.20f, 0.70f, 0.48f, 0.92f)
        }
    }

    private fun clampAxis(
        value: Double,
        margin: Double,
        span: Double,
    ): Double {
        val safeMargin = max(0.01, min(margin, span * 0.49))
        return value.coerceIn(safeMargin, span - safeMargin)
    }
}
