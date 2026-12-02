package com.acoustibench.core.acoustics

/**
 * The six boundary planes of an axis-aligned rectangular room.
 */
enum class WallFace(
    val axis: Axis,
    val inwardNormal: Vec3,
) {
    WEST(Axis.X, Vec3(1.0, 0.0, 0.0)),
    EAST(Axis.X, Vec3(-1.0, 0.0, 0.0)),
    FLOOR(Axis.Y, Vec3(0.0, 1.0, 0.0)),
    CEILING(Axis.Y, Vec3(0.0, -1.0, 0.0)),
    NORTH(Axis.Z, Vec3(0.0, 0.0, 1.0)),
    SOUTH(Axis.Z, Vec3(0.0, 0.0, -1.0));

    fun opposite(): WallFace =
        when (this) {
            WEST -> EAST
            EAST -> WEST
            FLOOR -> CEILING
            CEILING -> FLOOR
            NORTH -> SOUTH
            SOUTH -> NORTH
        }
}

/**
 * Semantic category for a sound source inside the room.
 */
enum class SourceKind {
    VOICE_MIC,
    STUDIO_MONITOR,
    AMBIENT_SYNTH,
}

/**
 * Orientation of an [AcousticBaffle] expressed by the axis perpendicular to its primary face.
 */
enum class BaffleOrientation(
    val normalAxis: Axis,
) {
    FACING_X(Axis.X),
    FACING_Y(Axis.Y),
    FACING_Z(Axis.Z),
}

/**
 * Rectangular room dimensions in meters.
 * Coordinate bounds are `x in [0, width]`, `y in [0, height]`, `z in [0, length]`.
 */
data class RoomDimensions(
    val width: Double,
    val height: Double,
    val length: Double,
) {
    init {
        require(width.isFinite() && width in MIN_HORIZONTAL_METERS..MAX_HORIZONTAL_METERS) {
            "Room width must be in [$MIN_HORIZONTAL_METERS, $MAX_HORIZONTAL_METERS] m, got $width"
        }
        require(height.isFinite() && height in MIN_HEIGHT_METERS..MAX_HEIGHT_METERS) {
            "Room height must be in [$MIN_HEIGHT_METERS, $MAX_HEIGHT_METERS] m, got $height"
        }
        require(length.isFinite() && length in MIN_HORIZONTAL_METERS..MAX_HORIZONTAL_METERS) {
            "Room length must be in [$MIN_HORIZONTAL_METERS, $MAX_HORIZONTAL_METERS] m, got $length"
        }
    }

    fun volume(): Double = width * height * length

    fun wallArea(face: WallFace): Double =
        when (face) {
            WallFace.WEST, WallFace.EAST -> height * length
            WallFace.FLOOR, WallFace.CEILING -> width * length
            WallFace.NORTH, WallFace.SOUTH -> width * height
        }

    fun totalSurfaceArea(): Double = 2.0 * (width * length + width * height + height * length)

    fun spanAlong(axis: Axis): Double =
        when (axis) {
            Axis.X -> width
            Axis.Y -> height
            Axis.Z -> length
        }

    fun wallPlane(face: WallFace): Plane =
        when (face) {
            WallFace.WEST -> Plane(Vec3(0.0, 0.0, 0.0), face.inwardNormal)
            WallFace.EAST -> Plane(Vec3(width, 0.0, 0.0), face.inwardNormal)
            WallFace.FLOOR -> Plane(Vec3(0.0, 0.0, 0.0), face.inwardNormal)
            WallFace.CEILING -> Plane(Vec3(0.0, height, 0.0), face.inwardNormal)
            WallFace.NORTH -> Plane(Vec3(0.0, 0.0, 0.0), face.inwardNormal)
            WallFace.SOUTH -> Plane(Vec3(0.0, 0.0, length), face.inwardNormal)
        }

    fun boundsAabb(): Aabb = Aabb(Vec3.ZERO, Vec3(width, height, length))

    fun containsPointWithMargin(
        p: Vec3,
        margin: Double,
    ): Boolean {
        require(margin >= 0.0 && margin.isFinite()) { "Margin must be finite and >= 0, got $margin" }
        return p.x >= margin &&
            p.x <= width - margin &&
            p.y >= margin &&
            p.y <= height - margin &&
            p.z >= margin &&
            p.z <= length - margin
    }

    companion object {
        const val MIN_HORIZONTAL_METERS = 1.0
        const val MAX_HORIZONTAL_METERS = 50.0
        const val MIN_HEIGHT_METERS = 1.5
        const val MAX_HEIGHT_METERS = 20.0
    }
}

/**
 * Omnidirectional point sound source inside the room.
 */
data class SoundSource(
    val id: String,
    val name: String,
    val position: Vec3,
    val kind: SourceKind = SourceKind.STUDIO_MONITOR,
    val gainDb: Double = 0.0,
) {
    init {
        require(id.isNotBlank()) { "SoundSource id must not be blank" }
        require(name.isNotBlank()) { "SoundSource name must not be blank" }
        require(gainDb.isFinite() && gainDb in MIN_GAIN_DB..MAX_GAIN_DB) {
            "SoundSource gainDb must be in [$MIN_GAIN_DB, $MAX_GAIN_DB], got $gainDb"
        }
    }

    companion object {
        const val MIN_GAIN_DB = -60.0
        const val MAX_GAIN_DB = 24.0
    }
}

/**
 * Active listener position and forward gaze vector.
 */
data class Listener(
    val position: Vec3,
    val forward: Vec3 = Vec3(0.0, 0.0, -1.0),
) {
    init {
        require(forward.length() > Vec3.EPSILON) {
            "Listener forward vector must be non-zero, got $forward"
        }
    }

    val unitForward: Vec3 = forward.normalized()
}

/**
 * Rectangular acoustic panel/baffle placed either flush against a [mountedWall] or freestanding.
 *
 * Dimension conventions by [orientation]:
 * - [BaffleOrientation.FACING_X]: `x = thickness`, `y = height`, `z = width`
 * - [BaffleOrientation.FACING_Y]: `x = width`, `y = thickness`, `z = height`
 * - [BaffleOrientation.FACING_Z]: `x = width`, `y = height`, `z = thickness`
 */
data class AcousticBaffle(
    val id: String,
    val center: Vec3,
    val width: Double,
    val height: Double,
    val thickness: Double = 0.08,
    val orientation: BaffleOrientation,
    val materialId: String,
    val mountedWall: WallFace? = null,
) {
    init {
        require(id.isNotBlank()) { "AcousticBaffle id must not be blank" }
        require(width.isFinite() && width in MIN_SPAN_METERS..MAX_SPAN_METERS) {
            "Baffle width must be in [$MIN_SPAN_METERS, $MAX_SPAN_METERS] m, got $width"
        }
        require(height.isFinite() && height in MIN_SPAN_METERS..MAX_SPAN_METERS) {
            "Baffle height must be in [$MIN_SPAN_METERS, $MAX_SPAN_METERS] m, got $height"
        }
        require(thickness.isFinite() && thickness in MIN_THICKNESS_METERS..MAX_THICKNESS_METERS) {
            "Baffle thickness must be in [$MIN_THICKNESS_METERS, $MAX_THICKNESS_METERS] m, got $thickness"
        }
        MaterialCatalog.requireById(materialId)
        if (mountedWall != null) {
            require(orientation.normalAxis == mountedWall.axis) {
                "Mounted baffle orientation $orientation must align with wall $mountedWall (${mountedWall.axis})"
            }
        }
    }

    fun material(): AcousticMaterial = MaterialCatalog.requireById(materialId)

    fun aabb(): Aabb {
        val (hx, hy, hz) =
            when (orientation) {
                BaffleOrientation.FACING_X -> Triple(thickness * 0.5, height * 0.5, width * 0.5)
                BaffleOrientation.FACING_Y -> Triple(width * 0.5, thickness * 0.5, height * 0.5)
                BaffleOrientation.FACING_Z -> Triple(width * 0.5, height * 0.5, thickness * 0.5)
            }
        return Aabb(
            min = Vec3(center.x - hx, center.y - hy, center.z - hz),
            max = Vec3(center.x + hx, center.y + hy, center.z + hz),
        )
    }

    fun faceAreaSqM(): Double = width * height

    /**
     * Effective absorbing area in square meters.
     *
     * Modeling approximation: wall-mounted baffles expose one face (`width * height`), while
     * freestanding baffles expose both faces (`2 * width * height`). Thin perimeter edge areas
     * (`2 * (width + height) * thickness`) are omitted.
     */
    fun effectiveAreaSqM(): Double = if (mountedWall != null) faceAreaSqM() else 2.0 * faceAreaSqM()

    /**
     * Returns true if this baffle is mounted on [wall] and its in-plane rectangle covers [point]
     * (projected onto [wall]).
     */
    fun coversWallPoint(
        point: Vec3,
        wall: WallFace,
        planeTolerance: Double = 0.06,
    ): Boolean {
        if (mountedWall != wall) {
            return false
        }
        val box = aabb()
        val normalClearance = thickness + planeTolerance
        return when (wall) {
            WallFace.WEST, WallFace.EAST ->
                kotlin.math.abs(point.x - center.x) <= normalClearance &&
                    point.y in box.min.y..box.max.y &&
                    point.z in box.min.z..box.max.z
            WallFace.FLOOR, WallFace.CEILING ->
                kotlin.math.abs(point.y - center.y) <= normalClearance &&
                    point.x in box.min.x..box.max.x &&
                    point.z in box.min.z..box.max.z
            WallFace.NORTH, WallFace.SOUTH ->
                kotlin.math.abs(point.z - center.z) <= normalClearance &&
                    point.x in box.min.x..box.max.x &&
                    point.y in box.min.y..box.max.y
        }
    }

    companion object {
        const val MIN_SPAN_METERS = 0.2
        const val MAX_SPAN_METERS = 6.0
        const val MIN_THICKNESS_METERS = 0.02
        const val MAX_THICKNESS_METERS = 0.60
    }
}

/**
 * Validated rectangular room scene containing boundary materials, sound sources, listener, and baffles.
 */
data class RoomScene(
    val id: String,
    val name: String,
    val dimensions: RoomDimensions,
    val wallMaterialIds: Map<WallFace, String>,
    val sources: List<SoundSource>,
    val listener: Listener,
    val baffles: List<AcousticBaffle>,
) {
    init {
        require(id.isNotBlank()) { "RoomScene id must not be blank" }
        require(name.isNotBlank()) { "RoomScene name must not be blank" }

        for (face in WallFace.entries) {
            val matId = wallMaterialIds[face]
                ?: throw IllegalArgumentException("Missing wall material for $face")
            MaterialCatalog.requireById(matId)
        }

        require(sources.isNotEmpty()) { "RoomScene must contain at least one SoundSource" }
        val sourceIds = HashSet<String>(sources.size)
        for (source in sources) {
            require(sourceIds.add(source.id)) { "Duplicate SoundSource id: '${source.id}'" }
            require(dimensions.containsPointWithMargin(source.position, ENTITY_WALL_MARGIN_METERS)) {
                "SoundSource '${source.id}' at ${source.position} must be at least $ENTITY_WALL_MARGIN_METERS m inside room $dimensions"
            }
        }

        require(dimensions.containsPointWithMargin(listener.position, ENTITY_WALL_MARGIN_METERS)) {
            "Listener at ${listener.position} must be at least $ENTITY_WALL_MARGIN_METERS m inside room $dimensions"
        }

        val roomBounds = dimensions.boundsAabb()
        val baffleIds = HashSet<String>(baffles.size)
        for (baffle in baffles) {
            require(baffleIds.add(baffle.id)) { "Duplicate AcousticBaffle id: '${baffle.id}'" }
            require(roomBounds.containsAabb(baffle.aabb(), tolerance = 1e-5)) {
                "AcousticBaffle '${baffle.id}' AABB ${baffle.aabb()} exceeds room bounds $roomBounds"
            }
        }
    }

    fun wallMaterial(face: WallFace): AcousticMaterial =
        MaterialCatalog.requireById(wallMaterialIds.getValue(face))

    fun hasOverlappingBaffles(minClearance: Double = 0.0): Boolean =
        findOverlappingBafflePairs(minClearance).isNotEmpty()

    fun findOverlappingBafflePairs(minClearance: Double = 0.0): List<Pair<String, String>> {
        require(minClearance >= 0.0 && minClearance.isFinite()) {
            "minClearance must be finite and >= 0, got $minClearance"
        }
        val pairs = mutableListOf<Pair<String, String>>()
        for (i in baffles.indices) {
            val a = baffles[i]
            val boxA = a.aabb()
            for (j in i + 1 until baffles.size) {
                val b = baffles[j]
                val boxB = b.aabb()
                val conflict =
                    if (minClearance == 0.0) {
                        boxA.overlaps(boxB)
                    } else {
                        boxA.withinClearance(boxB, minClearance)
                    }
                if (conflict) {
                    pairs += a.id to b.id
                }
            }
        }
        return pairs
    }

    companion object {
        const val ENTITY_WALL_MARGIN_METERS = 0.05
    }
}
