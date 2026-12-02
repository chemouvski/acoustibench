package com.acoustibench.core.acoustics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

class ReflectionSolverTest {
    private fun symmetricBoxRoom(baffles: List<AcousticBaffle> = emptyList()): RoomScene =
        RoomScene(
            id = "box_4x3x4",
            name = "Symmetric 4x3x4 Room",
            dimensions = RoomDimensions(width = 4.0, height = 3.0, length = 4.0),
            wallMaterialIds = WallFace.entries.associateWith { "bare_concrete" },
            sources =
                listOf(
                    SoundSource(
                        id = "s1",
                        name = "S1",
                        position = Vec3(1.0, 1.5, 2.0),
                    ),
                ),
            listener = Listener(position = Vec3(3.0, 1.5, 2.0)),
            baffles = baffles,
        )

    @Test
    fun `hand-computed direct first-order and second-order image-source paths match geometry and law of reflection`() {
        val room = symmetricBoxRoom()
        val paths = ReflectionSolver.solve(room)

        // Direct path: S=(1,1.5,2) -> L=(3,1.5,2), distance = 2.0 m
        val direct = paths.single { it.order == 0 }
        assertEquals(2.0, direct.totalDistanceMeters, 1e-9)
        assertEquals(2.0 / 343.0, direct.arrivalDelaySeconds, 1e-12)
        assertEquals(0.25, direct.energyByBand.getValue(FrequencyBand.MID_1000), 1e-9)

        // 1st-order NORTH reflection (z=0):
        //   S1 = (1, 1.5, -2); segment S1->L=(3,1.5,2) crosses z=0 at u = 2/4 = 0.5 -> R1 = (2.0, 1.5, 0.0)
        //   d = |(2-1, 0, 0-2)| + |(3-2, 0, 2-0)| = sqrt(5) + sqrt(5) = 2*sqrt(5) = sqrt(20) = 4.47213596 m
        val north = paths.single { it.order == 1 && it.walls == listOf(WallFace.NORTH) }
        val hitNorth = north.points[1]
        assertEquals(Vec3(2.0, 1.5, 0.0), hitNorth)
        assertEquals(sqrt(20.0), north.totalDistanceMeters, 1e-9)
        // bare_concrete alpha(1kHz) = 0.02 -> survival = 0.98; energy = 0.98 / 20.0 = 0.049
        assertEquals(0.049, north.energyByBand.getValue(FrequencyBand.MID_1000), 1e-9)

        // Law of reflection: incoming and outgoing directions make equal angles with wall normal
        val dirIn = (hitNorth - north.points[0]).normalized()
        val dirOut = (north.points[2] - hitNorth).normalized()
        val n = WallFace.NORTH.inwardNormal
        assertTrue(abs((-dirIn).dot(n) - dirOut.dot(n)) < 1e-9)

        // 1st-order WEST (x=0): S1=(-1, 1.5, 2) -> R1=(0, 1.5, 2), d = 1.0 + 3.0 = 4.0 m
        // 1st-order EAST (x=4): S1=(7, 1.5, 2) -> R1=(4, 1.5, 2), d = 3.0 + 1.0 = 4.0 m
        val west = paths.single { it.order == 1 && it.walls == listOf(WallFace.WEST) }
        val east = paths.single { it.order == 1 && it.walls == listOf(WallFace.EAST) }
        assertEquals(4.0, west.totalDistanceMeters, 1e-9)
        assertEquals(4.0, east.totalDistanceMeters, 1e-9)

        // 2nd-order (NORTH z=0, SOUTH z=4):
        //   S1 = (1, 1.5, -2); S12 = mirror(S1 across z=4) = (1, 1.5, 10)
        //   Segment S12->L=(3,1.5,2) crosses z=4 at u2 = (4-10)/(2-10) = 6/8 = 0.75 -> R2 = (2.5, 1.5, 4.0)
        //   Segment S1->R2 crosses z=0 at u1 = (0-(-2))/(4-(-2)) = 2/6 = 1/3 -> R1 = (1.5, 1.5, 0.0)
        //   d = |S-R1| + |R1-R2| + |R2-L| = sqrt(0.5^2+2^2) + sqrt(1^2+4^2) + sqrt(0.5^2+2^2)
        //     = 0.5*sqrt(17) + sqrt(17) + 0.5*sqrt(17) = 2*sqrt(17) = sqrt(68) = 8.24621125 m
        val northSouth = paths.firstOrNull { it.order == 2 && it.walls == listOf(WallFace.NORTH, WallFace.SOUTH) }
        assertNotNull(northSouth)
        assertEquals(1.5, northSouth!!.points[1].x, 1e-6)
        assertEquals(0.0, northSouth.points[1].z, 1e-6)
        assertEquals(2.5, northSouth.points[2].x, 1e-6)
        assertEquals(4.0, northSouth.points[2].z, 1e-6)
        assertEquals(sqrt(68.0), northSouth.totalDistanceMeters, 1e-6)
    }

    @Test
    fun `wall-mounted baffle intercepts 1st-order reflection and reduces path energy`() {
        val northPanel =
            AcousticBaffle(
                id = "foam_north",
                center = Vec3(2.0, 1.5, 0.04),
                width = 1.0,
                height = 1.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_Z,
                materialId = "acoustic_foam_50mm",
                mountedWall = WallFace.NORTH,
            )
        val treatedRoom = symmetricBoxRoom(listOf(northPanel))
        val north = ReflectionSolver.solve(treatedRoom).single { it.order == 1 && it.walls == listOf(WallFace.NORTH) }

        // acoustic_foam_50mm alpha(1kHz) = 0.85 -> survival = 0.15; energy = 0.15 / 20.0 = 0.0075
        assertEquals(listOf("foam_north"), north.interceptedBaffleIds)
        assertEquals(0.0075, north.energyByBand.getValue(FrequencyBand.MID_1000), 1e-9)
    }

    @Test
    fun `freestanding baffle between source and listener occludes direct path via Maekawa diffraction`() {
        val divider =
            AcousticBaffle(
                id = "gobos_center",
                center = Vec3(2.0, 1.5, 2.0),
                width = 1.2,
                height = 1.5,
                thickness = 0.10,
                orientation = BaffleOrientation.FACING_X,
                materialId = "mineral_wool_100mm",
                mountedWall = null,
            )
        val room = symmetricBoxRoom(listOf(divider))
        val occlusion = ReflectionSolver.computeDirectOcclusion(room, room.sources.single())

        assertTrue(occlusion.isOccluded)
        assertEquals(listOf("gobos_center"), occlusion.blockingBaffleIds)
        // Maekawa (1968) / ISO 9613-2 finite-edge diffraction around nearest free edges (z = 1.40, 2.60):
        //   delta = 2 * sqrt(1.0^2 + 0.6^2) - 2.0 = 0.3323807579 m
        //   N_1kHz = 2 * 1000 * delta / 343.0 = 1.9380802212
        //   attenuation = -10 * log10(3 + 20 * N_1kHz) = -16.2077718 dB
        val expectedDelta = 2.0 * sqrt(1.0 * 1.0 + 0.6 * 0.6) - 2.0
        val expectedFresnel = 2.0 * 1000.0 * expectedDelta / 343.0
        val expectedAttenDb = -10.0 * log10(3.0 + 20.0 * expectedFresnel)
        assertEquals(expectedAttenDb, occlusion.estimatedAttenuationDb1kHz, 1e-4)

        val direct = ReflectionSolver.solve(room).single { it.order == 0 }
        val e250 = direct.energyByBand.getValue(FrequencyBand.LOW_250)
        val e1k = direct.energyByBand.getValue(FrequencyBand.MID_1000)
        val e4k = direct.energyByBand.getValue(FrequencyBand.HIGH_4000)
        assertTrue(e4k < e1k && e1k < e250)
    }

    @Test
    fun `floor-and-wall-flush partition diffracts only over its free top edge`() {
        val floorWallPartition =
            AcousticBaffle(
                id = "floor_wall_partition",
                center = Vec3(2.0, 0.9, 2.0),
                width = 4.0, // spans z = 0..4 (flush with NORTH and SOUTH)
                height = 1.8, // spans y = 0..1.8 (flush with FLOOR; top edge free at y = 1.8)
                thickness = 0.10,
                orientation = BaffleOrientation.FACING_X,
                materialId = "mineral_wool_100mm",
                mountedWall = null,
            )
        val room = symmetricBoxRoom(listOf(floorWallPartition))
        val occlusion = ReflectionSolver.computeDirectOcclusion(room, room.sources.single())

        assertTrue(occlusion.isOccluded)
        // Only top edge at y = 1.8 is free; S=(1,1.5,2) -> (2,1.8,2) -> L=(3,1.5,2)
        // delta = 2 * sqrt(1.0^2 + 0.3^2) - 2.0 = 0.0880613018 m
        val expectedDelta = 2.0 * sqrt(1.0 * 1.0 + 0.3 * 0.3) - 2.0
        val expectedFresnel = 2.0 * 1000.0 * expectedDelta / 343.0
        val expectedAttenDb = -10.0 * log10(3.0 + 20.0 * expectedFresnel)
        assertEquals(expectedAttenDb, occlusion.estimatedAttenuationDb1kHz, 1e-4)
    }
}
