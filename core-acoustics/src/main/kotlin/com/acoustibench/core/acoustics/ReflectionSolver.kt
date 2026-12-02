package com.acoustibench.core.acoustics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * A single direct or specular reflection path from a [SoundSource] to the [Listener].
 *
 * @property order `0` for direct line-of-sight, `1` for 1st-order bounce, `2` for 2nd-order bounce.
 * @property points Ordered polyline `[source, (hit1, ...), listener]`.
 */
data class ReflectionPath(
    val sourceId: String,
    val order: Int,
    val walls: List<WallFace>,
    val points: List<Vec3>,
    val totalDistanceMeters: Double,
    val arrivalDelaySeconds: Double,
    val energyByBand: Map<FrequencyBand, Double>,
    val relativeToUnobstructedDirectDb1kHz: Double,
    val interceptedBaffleIds: List<String>,
    val occludedByFreestandingIds: List<String>,
)

/**
 * Direct line-of-sight occlusion result between a [SoundSource] and the [Listener].
 */
data class OcclusionResult(
    val sourceId: String,
    val isOccluded: Boolean,
    val blockingBaffleIds: List<String>,
    val estimatedAttenuationDb1kHz: Double,
)

/**
 * Geometric specular reflection solver using the image-source method (Allen & Berkley, 1979)
 * for axis-aligned rectangular rooms, up to 2nd order.
 *
 * ### Formulas and physical limits
 * - **Image-source validity:** For each wall reflection, the source is mirrored across the wall
 *   plane `p' = p - 2 * ((p - p0) · n) * n`. A path is valid only when every reflection point
 *   lies within the room boundary box and strictly between segment endpoints.
 * - **Specular reflection survival:** At each wall or wall-mounted baffle bounce, surviving
 *   specular energy is `(1 - alpha_hit)`.
 * - **Barrier occlusion (Maekawa 1968; ISO 9613-2:1996):** When a baffle intercepts a segment,
 *   attenuation is computed from the shortest path-length difference `delta` around the baffle's
 *   free (non-wall-flush) edges, Fresnel number `N = 2 * f * delta / c`, and
 *   `DeltaL = min(24.0, 10 * log10(3 + 20 * N))` dB.
 * - **Floor heatmap late diffuse tail (Kuttruff, *Room Acoustics*, Eq. 5.15):**
 *   Adds `16 * pi * (1 - alpha_bar)^2 / (S * alpha_bar)` to direct + 1st-order specular energy.
 * - **Limits:** Assumes purely specular reflections on flat shoebox boundaries; does not model
 *   diffuse scattering lobes, air absorption, or wave interference/phase.
 */
object ReflectionSolver {
    const val MAX_SINGLE_BARRIER_ATTENUATION_DB = 24.0
    const val MAX_COMBINED_OCCLUSION_DB = 36.0
    private const val MIN_DISTANCE_SQUARED = 0.01
    private const val MIN_ENDPOINT_PARAM = 1e-6
    private const val MAX_ENDPOINT_PARAM = 1.0 - 1e-6
    private const val ROOM_BOUNDS_TOLERANCE = 1e-4
    private const val WALL_EDGE_TOLERANCE = 1e-3

    fun solve(scene: RoomScene): List<ReflectionPath> {
        val dims = scene.dimensions
        val roomBounds = dims.boundsAabb()
        val planes = WallFace.entries.associateWith { dims.wallPlane(it) }
        val baffleBoxes = scene.baffles.map { it to it.aabb() }
        val freestandingBoxes = baffleBoxes.filter { it.first.mountedWall == null }
        val mountedBafflesByWall = scene.baffles.filter { it.mountedWall != null }.groupBy { it.mountedWall!! }
        val listenerPos = scene.listener.position

        val paths = mutableListOf<ReflectionPath>()

        for (source in scene.sources) {
            val sourceGain = 10.0.pow(source.gainDb / 10.0)
            val directDist = source.position.distanceTo(listenerPos)
            val unobstructedDirect1k = sourceGain / max(directDist * directDist, MIN_DISTANCE_SQUARED)

            // Order 0: direct path (checked against all baffles)
            val directBlockers = findSegmentOccludingBaffles(source.position, listenerPos, baffleBoxes)
            paths += buildPath(
                sourceId = source.id,
                order = 0,
                walls = emptyList(),
                points = listOf(source.position, listenerPos),
                totalDistance = directDist,
                sourceGain = sourceGain,
                unobstructedDirect1k = unobstructedDirect1k,
                hitPoints = emptyList(),
                segmentBlockers = listOf(Triple(source.position, listenerPos, directBlockers)),
                scene = scene,
                mountedBafflesByWall = mountedBafflesByWall,
            )

            // Order 1: 6 single-wall specular paths
            for (wall1 in WallFace.entries) {
                val plane1 = planes.getValue(wall1)
                val s1 = plane1.reflectPoint(source.position)
                val u1 = intersectSegmentPlane(s1, listenerPos, plane1) ?: continue
                val r1 = s1 + (listenerPos - s1) * u1
                if (!roomBounds.contains(r1, ROOM_BOUNDS_TOLERANCE)) {
                    continue
                }
                if (r1.distanceTo(source.position) <= 1e-4 || r1.distanceTo(listenerPos) <= 1e-4) {
                    continue
                }
                val d1 = source.position.distanceTo(r1) + r1.distanceTo(listenerPos)
                val seg1Blockers = findSegmentOccludingBaffles(source.position, r1, freestandingBoxes)
                val seg2Blockers = findSegmentOccludingBaffles(r1, listenerPos, freestandingBoxes)

                paths += buildPath(
                    sourceId = source.id,
                    order = 1,
                    walls = listOf(wall1),
                    points = listOf(source.position, r1, listenerPos),
                    totalDistance = d1,
                    sourceGain = sourceGain,
                    unobstructedDirect1k = unobstructedDirect1k,
                    hitPoints = listOf(wall1 to r1),
                    segmentBlockers =
                        listOf(
                            Triple(source.position, r1, seg1Blockers),
                            Triple(r1, listenerPos, seg2Blockers),
                        ),
                    scene = scene,
                    mountedBafflesByWall = mountedBafflesByWall,
                )
            }

            // Order 2: 30 ordered wall-pair specular paths (w1 != w2)
            for (wall1 in WallFace.entries) {
                val plane1 = planes.getValue(wall1)
                val s1 = plane1.reflectPoint(source.position)

                for (wall2 in WallFace.entries) {
                    if (wall1 == wall2) {
                        continue
                    }
                    val plane2 = planes.getValue(wall2)
                    val s12 = plane2.reflectPoint(s1)
                    val u2 = intersectSegmentPlane(s12, listenerPos, plane2) ?: continue
                    val r2 = s12 + (listenerPos - s12) * u2
                    if (!roomBounds.contains(r2, ROOM_BOUNDS_TOLERANCE)) {
                        continue
                    }

                    val u1 = intersectSegmentPlane(s1, r2, plane1) ?: continue
                    val r1 = s1 + (r2 - s1) * u1
                    if (!roomBounds.contains(r1, ROOM_BOUNDS_TOLERANCE)) {
                        continue
                    }
                    if (
                        r1.distanceTo(source.position) <= 1e-4 ||
                        r1.distanceTo(r2) <= 1e-4 ||
                        r2.distanceTo(listenerPos) <= 1e-4
                    ) {
                        continue
                    }

                    val totalDist =
                        source.position.distanceTo(r1) +
                            r1.distanceTo(r2) +
                            r2.distanceTo(listenerPos)

                    val seg1Blockers = findSegmentOccludingBaffles(source.position, r1, freestandingBoxes)
                    val seg2Blockers = findSegmentOccludingBaffles(r1, r2, freestandingBoxes)
                    val seg3Blockers = findSegmentOccludingBaffles(r2, listenerPos, freestandingBoxes)

                    paths += buildPath(
                        sourceId = source.id,
                        order = 2,
                        walls = listOf(wall1, wall2),
                        points = listOf(source.position, r1, r2, listenerPos),
                        totalDistance = totalDist,
                        sourceGain = sourceGain,
                        unobstructedDirect1k = unobstructedDirect1k,
                        hitPoints = listOf(wall1 to r1, wall2 to r2),
                        segmentBlockers =
                            listOf(
                                Triple(source.position, r1, seg1Blockers),
                                Triple(r1, r2, seg2Blockers),
                                Triple(r2, listenerPos, seg3Blockers),
                            ),
                        scene = scene,
                        mountedBafflesByWall = mountedBafflesByWall,
                    )
                }
            }
        }

        return paths.sortedWith(
            compareBy<ReflectionPath>(
                { it.order },
                { it.sourceId },
                { it.walls.joinToString(",") { wall -> wall.name } },
                { it.totalDistanceMeters },
            ),
        )
    }

    fun computeDirectOcclusion(
        scene: RoomScene,
        source: SoundSource,
    ): OcclusionResult {
        val baffleBoxes = scene.baffles.map { it to it.aabb() }
        val blockers = findSegmentOccludingBaffles(source.position, scene.listener.position, baffleBoxes)
        if (blockers.isEmpty()) {
            return OcclusionResult(
                sourceId = source.id,
                isOccluded = false,
                blockingBaffleIds = emptyList(),
                estimatedAttenuationDb1kHz = 0.0,
            )
        }
        val lossDb =
            segmentOcclusionAttenuationDb(
                start = source.position,
                end = scene.listener.position,
                blockers = blockers,
                dims = scene.dimensions,
                frequencyHz = FrequencyBand.MID_1000.centerHz.toDouble(),
            )
        return OcclusionResult(
            sourceId = source.id,
            isOccluded = true,
            blockingBaffleIds = blockers.map { it.id }.sorted(),
            estimatedAttenuationDb1kHz = -lossDb,
        )
    }

    /**
     * Evaluates a uniform horizontal grid at the listener's height using direct + 1st-order
     * reflection energy estimates plus a Kuttruff diffuse reverberant tail (1 kHz) across all
     * active sources.
     */
    fun computeFloorHeatmap(
        scene: RoomScene,
        colsX: Int = 8,
        rowsZ: Int = 8,
        reverbSummary: ReverberationSummary = ReverberationModel.evaluate(scene),
    ): FloorHeatmapGrid {
        require(colsX in 1..32) { "colsX must be in 1..32, got $colsX" }
        require(rowsZ in 1..32) { "rowsZ must be in 1..32, got $rowsZ" }

        val dims = scene.dimensions
        val roomBounds = dims.boundsAabb()
        val planes = WallFace.entries.associateWith { dims.wallPlane(it) }
        val baffleBoxes = scene.baffles.map { it to it.aabb() }
        val freestandingBoxes = baffleBoxes.filter { it.first.mountedWall == null }
        val mountedBafflesByWall = scene.baffles.filter { it.mountedWall != null }.groupBy { it.mountedWall!! }
        val evalY = scene.listener.position.y

        val meanAlpha1k =
            reverbSummary.bandMetrics
                .getValue(FrequencyBand.MID_1000)
                .meanAbsorptionCoefficient
                .coerceIn(1e-4, ReverberationModel.MAX_EYRING_ALPHA)
        val lateReverbFactor =
            (16.0 * PI * (1.0 - meanAlpha1k) * (1.0 - meanAlpha1k)) /
                (reverbSummary.totalEffectiveSurfaceAreaSqM * meanAlpha1k)

        val rawEnergies = DoubleArray(colsX * rowsZ)
        val cellCoords = ArrayList<Pair<Double, Double>>(colsX * rowsZ)

        for (row in 0 until rowsZ) {
            val z = (row + 0.5) * (dims.length / rowsZ)
            for (col in 0 until colsX) {
                val x = (col + 0.5) * (dims.width / colsX)
                val probe = Vec3(x, evalY, z)
                cellCoords += x to z

                var energySum = 0.0
                for (source in scene.sources) {
                    val sourceGain = 10.0.pow(source.gainDb / 10.0)

                    // Direct energy at probe with Maekawa diffraction occlusion
                    val d0 = source.position.distanceTo(probe)
                    val directBlockers = findSegmentOccludingBaffles(source.position, probe, baffleBoxes)
                    val directLossDb =
                        segmentOcclusionAttenuationDb(
                            start = source.position,
                            end = probe,
                            blockers = directBlockers,
                            dims = dims,
                            frequencyHz = FrequencyBand.MID_1000.centerHz.toDouble(),
                        )
                    val directFactor = 10.0.pow(-directLossDb / 10.0)
                    energySum += (sourceGain / max(d0 * d0, MIN_DISTANCE_SQUARED)) * directFactor

                    // 1st-order reflections at probe
                    for (wall in WallFace.entries) {
                        val plane = planes.getValue(wall)
                        val s1 = plane.reflectPoint(source.position)
                        val u = intersectSegmentPlane(s1, probe, plane) ?: continue
                        val hit = s1 + (probe - s1) * u
                        if (!roomBounds.contains(hit, ROOM_BOUNDS_TOLERANCE)) {
                            continue
                        }
                        val d1 = source.position.distanceTo(hit) + hit.distanceTo(probe)
                        val covering =
                            mountedBafflesByWall[wall].orEmpty()
                                .sortedBy { it.id }
                                .firstOrNull { it.coversWallPoint(hit, wall) }
                        val wallAlpha = (covering?.material() ?: scene.wallMaterial(wall))
                            .absorption
                            .at(FrequencyBand.MID_1000)
                        val occ1 = findSegmentOccludingBaffles(source.position, hit, freestandingBoxes)
                        val occ2 = findSegmentOccludingBaffles(hit, probe, freestandingBoxes)
                        val lossDb =
                            min(
                                MAX_COMBINED_OCCLUSION_DB,
                                segmentOcclusionAttenuationDb(source.position, hit, occ1, dims, 1000.0) +
                                    segmentOcclusionAttenuationDb(hit, probe, occ2, dims, 1000.0),
                            )
                        val occFactor = 10.0.pow(-lossDb / 10.0)
                        energySum += (sourceGain / max(d1 * d1, MIN_DISTANCE_SQUARED)) * (1.0 - wallAlpha) * occFactor
                    }

                    // Diffuse reverberant tail (>= 2nd-order field)
                    energySum += sourceGain * lateReverbFactor
                }

                rawEnergies[row * colsX + col] = energySum
            }
        }

        val dbValues = DoubleArray(rawEnergies.size) { idx ->
            val e = max(rawEnergies[idx], 1e-12)
            10.0 * log10(e)
        }
        val minDb = dbValues.minOrNull() ?: -120.0
        val maxDb = dbValues.maxOrNull() ?: -120.0
        val spanDb = maxDb - minDb

        val cells = ArrayList<HeatmapCell>(rawEnergies.size)
        for (row in 0 until rowsZ) {
            for (col in 0 until colsX) {
                val idx = row * colsX + col
                val (cx, cz) = cellCoords[idx]
                val db = dbValues[idx]
                val normalized = if (spanDb <= 1e-6) 0.5 else ((db - minDb) / spanDb).coerceIn(0.0, 1.0)
                cells += HeatmapCell(
                    col = col,
                    row = row,
                    centerX = cx,
                    centerZ = cz,
                    estimatedRelativeEnergyDb = db,
                    normalizedHeat = normalized,
                )
            }
        }

        return FloorHeatmapGrid(
            colsX = colsX,
            rowsZ = rowsZ,
            evaluationHeightMeters = evalY,
            cells = cells,
        )
    }

    /**
     * Computes Maekawa (1968) / ISO 9613-2 finite-barrier edge diffraction attenuation in dB (>= 0)
     * across the free (non-wall-flush) edges of [baffle].
     */
    internal fun computeBaffleDiffractionAttenuationDb(
        start: Vec3,
        end: Vec3,
        baffle: AcousticBaffle,
        roomDimensions: RoomDimensions,
        frequencyHz: Double,
    ): Double {
        val box = baffle.aabb()
        val edges = mutableListOf<Pair<Vec3, Vec3>>()

        when (baffle.orientation) {
            BaffleOrientation.FACING_X -> {
                val x = baffle.center.x
                if (box.min.y > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(x, box.min.y, box.min.z) to Vec3(x, box.min.y, box.max.z)
                }
                if (box.max.y < roomDimensions.height - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(x, box.max.y, box.min.z) to Vec3(x, box.max.y, box.max.z)
                }
                if (box.min.z > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(x, box.min.y, box.min.z) to Vec3(x, box.max.y, box.min.z)
                }
                if (box.max.z < roomDimensions.length - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(x, box.min.y, box.max.z) to Vec3(x, box.max.y, box.max.z)
                }
            }
            BaffleOrientation.FACING_Y -> {
                val y = baffle.center.y
                if (box.min.x > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, y, box.min.z) to Vec3(box.min.x, y, box.max.z)
                }
                if (box.max.x < roomDimensions.width - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.max.x, y, box.min.z) to Vec3(box.max.x, y, box.max.z)
                }
                if (box.min.z > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, y, box.min.z) to Vec3(box.max.x, y, box.min.z)
                }
                if (box.max.z < roomDimensions.length - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, y, box.max.z) to Vec3(box.max.x, y, box.max.z)
                }
            }
            BaffleOrientation.FACING_Z -> {
                val z = baffle.center.z
                if (box.min.x > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, box.min.y, z) to Vec3(box.min.x, box.max.y, z)
                }
                if (box.max.x < roomDimensions.width - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.max.x, box.min.y, z) to Vec3(box.max.x, box.max.y, z)
                }
                if (box.min.y > WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, box.min.y, z) to Vec3(box.max.x, box.min.y, z)
                }
                if (box.max.y < roomDimensions.height - WALL_EDGE_TOLERANCE) {
                    edges += Vec3(box.min.x, box.max.y, z) to Vec3(box.max.x, box.max.y, z)
                }
            }
        }

        if (edges.isEmpty()) {
            return MAX_SINGLE_BARRIER_ATTENUATION_DB
        }

        val directDist = start.distanceTo(end)
        var minDelta = Double.POSITIVE_INFINITY
        for ((a, b) in edges) {
            val edgeVec = b - a
            val edgeLen = edgeVec.length()
            if (edgeLen <= Vec3.EPSILON) {
                continue
            }
            val eHat = edgeVec / edgeLen
            val sStart = (start - a).dot(eHat)
            val sEnd = (end - a).dot(eHat)
            val hStart = ((start - a) - eHat * sStart).length()
            val hEnd = ((end - a) - eHat * sEnd).length()
            val sStar =
                if (hStart + hEnd > Vec3.EPSILON) {
                    (hEnd * sStart + hStart * sEnd) / (hStart + hEnd)
                } else {
                    0.5 * (sStart + sEnd)
                }
            val closest = a + eHat * sStar.coerceIn(0.0, edgeLen)
            val delta = max(0.0, start.distanceTo(closest) + closest.distanceTo(end) - directDist)
            if (delta < minDelta) {
                minDelta = delta
            }
        }

        val effectiveDelta = if (minDelta.isFinite()) minDelta else 0.0
        val fresnelN = (2.0 * frequencyHz * effectiveDelta) / ReverberationModel.SPEED_OF_SOUND_M_PER_S
        return min(MAX_SINGLE_BARRIER_ATTENUATION_DB, 10.0 * log10(3.0 + 20.0 * fresnelN))
    }

    private fun segmentOcclusionAttenuationDb(
        start: Vec3,
        end: Vec3,
        blockers: List<AcousticBaffle>,
        dims: RoomDimensions,
        frequencyHz: Double,
    ): Double {
        if (blockers.isEmpty()) {
            return 0.0
        }
        var totalLossDb = 0.0
        for (blocker in blockers) {
            totalLossDb += computeBaffleDiffractionAttenuationDb(start, end, blocker, dims, frequencyHz)
        }
        return min(MAX_COMBINED_OCCLUSION_DB, totalLossDb)
    }

    private fun buildPath(
        sourceId: String,
        order: Int,
        walls: List<WallFace>,
        points: List<Vec3>,
        totalDistance: Double,
        sourceGain: Double,
        unobstructedDirect1k: Double,
        hitPoints: List<Pair<WallFace, Vec3>>,
        segmentBlockers: List<Triple<Vec3, Vec3, List<AcousticBaffle>>>,
        scene: RoomScene,
        mountedBafflesByWall: Map<WallFace, List<AcousticBaffle>>,
    ): ReflectionPath {
        val interceptedIds = mutableListOf<String>()
        val surfaceMaterials = mutableListOf<AcousticMaterial>()

        for ((wall, hitPoint) in hitPoints) {
            val coveringBaffle =
                mountedBafflesByWall[wall].orEmpty()
                    .sortedBy { it.id }
                    .firstOrNull { it.coversWallPoint(hitPoint, wall) }
            if (coveringBaffle != null) {
                interceptedIds += coveringBaffle.id
                surfaceMaterials += coveringBaffle.material()
            } else {
                surfaceMaterials += scene.wallMaterial(wall)
            }
        }

        val distanceFactor = sourceGain / max(totalDistance * totalDistance, MIN_DISTANCE_SQUARED)
        val energyByBand = linkedMapOf<FrequencyBand, Double>()
        for (band in FrequencyBand.entries) {
            var survival = 1.0
            for (mat in surfaceMaterials) {
                survival *= (1.0 - mat.absorption.at(band))
            }
            var totalLossDb = 0.0
            for ((segStart, segEnd, blockers) in segmentBlockers) {
                totalLossDb +=
                    segmentOcclusionAttenuationDb(
                        start = segStart,
                        end = segEnd,
                        blockers = blockers,
                        dims = scene.dimensions,
                        frequencyHz = band.centerHz.toDouble(),
                    )
            }
            val cappedLossDb = min(MAX_COMBINED_OCCLUSION_DB, totalLossDb)
            survival *= 10.0.pow(-cappedLossDb / 10.0)
            energyByBand[band] = distanceFactor * survival
        }

        val allOccludingIds =
            segmentBlockers
                .flatMap { it.third }
                .map { it.id }
                .distinct()
                .sorted()

        val energy1k = energyByBand.getValue(FrequencyBand.MID_1000)
        val relDb =
            if (energy1k <= 1e-12 || unobstructedDirect1k <= 1e-12) {
                -120.0
            } else {
                (10.0 * log10(energy1k / unobstructedDirect1k)).coerceAtLeast(-120.0)
            }

        return ReflectionPath(
            sourceId = sourceId,
            order = order,
            walls = walls,
            points = points,
            totalDistanceMeters = totalDistance,
            arrivalDelaySeconds = totalDistance / ReverberationModel.SPEED_OF_SOUND_M_PER_S,
            energyByBand = energyByBand,
            relativeToUnobstructedDirectDb1kHz = relDb,
            interceptedBaffleIds = interceptedIds.distinct().sorted(),
            occludedByFreestandingIds = allOccludingIds,
        )
    }

    private fun intersectSegmentPlane(
        start: Vec3,
        end: Vec3,
        plane: Plane,
    ): Double? {
        val delta = end - start
        val denom = delta.dot(plane.unitNormal)
        if (abs(denom) < Vec3.EPSILON) {
            return null
        }
        val u = (plane.point - start).dot(plane.unitNormal) / denom
        return if (u in MIN_ENDPOINT_PARAM..MAX_ENDPOINT_PARAM) u else null
    }

    private fun findSegmentOccludingBaffles(
        start: Vec3,
        end: Vec3,
        baffleBoxes: List<Pair<AcousticBaffle, Aabb>>,
    ): List<AcousticBaffle> {
        val hits = mutableListOf<AcousticBaffle>()
        for ((baffle, box) in baffleBoxes) {
            if (Intersections.intersectSegmentAabb(start, end, box) != null) {
                hits += baffle
            }
        }
        return hits
    }
}
