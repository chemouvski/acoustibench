package com.acoustibench.core.acoustics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Hand-checked verification against published room-acoustics reference formulas:
 * - Fitzroy (1959), *JASA* 31(7), 893–897
 * - Kuttruff (2017), *Room Acoustics* (6th ed.): Eqs. (3.12), (5.15), (5.18)
 * - Schroeder (1996), *JASA* 99(5), 3240–3241
 * - Vorländer (2008) / Cox & D'Antonio (2017): specular reflection retention (1 - alpha)(1 - s)
 * - Everest & Pohlmann (2015), *Master Handbook of Acoustics*: comb-filter notches
 */
class AcousticsFormulaAuditTest {
    private fun roomWithWalls(
        width: Double,
        height: Double,
        length: Double,
        walls: Map<WallFace, String>,
        baffles: List<AcousticBaffle> = emptyList(),
    ): RoomScene =
        RoomScene(
            id = "audit_room",
            name = "Audit Room",
            dimensions = RoomDimensions(width, height, length),
            wallMaterialIds = walls,
            sources =
                listOf(
                    SoundSource(
                        id = "s1",
                        name = "Source",
                        position = Vec3(1.0, height * 0.5, length * 0.5),
                    ),
                ),
            listener = Listener(position = Vec3(width - 1.0, height * 0.5, length * 0.5)),
            baffles = baffles,
        )

    @Test
    fun `Fitzroy 1959 matches Eyring in uniform room and diverges accurately in anisotropic room`() {
        val uniform =
            roomWithWalls(
                width = 5.0,
                height = 3.0,
                length = 4.0,
                walls = WallFace.entries.associateWith { "bare_concrete" },
            )
        val uniformMid = ReverberationModel.evaluate(uniform).bandMetrics.getValue(FrequencyBand.MID_1000)
        assertEquals(uniformMid.eyringRt60SecondsEstimate, uniformMid.fitzroyRt60SecondsEstimate, 1e-9)

        // Anisotropic 4x3x4 room: FLOOR/CEILING acoustic_ceiling_tile (alpha=0.70), 4 walls painted_drywall (alpha=0.04)
        // V = 48 m^3, Sx = 24, Sy = 32, Sz = 24, S = 80 m^2
        // Fitzroy = (0.161 * 48 / 80^2) * (24 / -ln(0.96) + 32 / -ln(0.30) + 24 / -ln(0.96)) = 1.451923 s
        val anisotropicWalls =
            mapOf(
                WallFace.WEST to "painted_drywall",
                WallFace.EAST to "painted_drywall",
                WallFace.NORTH to "painted_drywall",
                WallFace.SOUTH to "painted_drywall",
                WallFace.FLOOR to "acoustic_ceiling_tile",
                WallFace.CEILING to "acoustic_ceiling_tile",
            )
        val anisotropic = roomWithWalls(4.0, 3.0, 4.0, anisotropicWalls)
        val mid = ReverberationModel.evaluate(anisotropic).bandMetrics.getValue(FrequencyBand.MID_1000)

        val expectedFitzroy =
            (0.161 * 48.0 / (80.0 * 80.0)) *
                (24.0 / -ln(1.0 - 0.04) + 32.0 / -ln(1.0 - 0.70) + 24.0 / -ln(1.0 - 0.04))
        assertEquals(expectedFitzroy, mid.fitzroyRt60SecondsEstimate, 1e-6)
        assertEquals(1.451923, mid.fitzroyRt60SecondsEstimate, 1e-4)
        assertTrue(mid.fitzroyRt60SecondsEstimate > mid.eyringRt60SecondsEstimate * 4.0)
    }

    @Test
    fun `Kuttruff critical distance and Schroeder frequency match hand calculations`() {
        // 5x3x4 bare concrete: S = 94, alpha_1k = 0.02 -> R = 94 * 0.02 / 0.98 = 1.9183673469 m^2
        // r_c = sqrt(R / (16 * pi)) = 0.195358... m
        // f_s = 2000 * sqrt(Eyring_1k / 60) = 2000 * sqrt(5.08674188 / 60) = 582.337 Hz
        val room =
            roomWithWalls(
                width = 5.0,
                height = 3.0,
                length = 4.0,
                walls = WallFace.entries.associateWith { "bare_concrete" },
            )
        val summary = ReverberationModel.evaluate(room)
        val mid = summary.bandMetrics.getValue(FrequencyBand.MID_1000)

        val expectedRoomConstant = 94.0 * 0.02 / (1.0 - 0.02)
        val expectedRc = sqrt(expectedRoomConstant / (16.0 * PI))
        val expectedSchroeder = 2000.0 * sqrt(mid.eyringRt60SecondsEstimate / 60.0)

        assertEquals(expectedRc, mid.criticalDistanceMetersEstimate, 1e-6)
        assertEquals(0.195358, mid.criticalDistanceMetersEstimate, 1e-5)
        assertEquals(expectedSchroeder, summary.schroederFrequencyHzEstimate, 1e-6)
        assertEquals(582.337, summary.schroederFrequencyHzEstimate, 1e-2)
    }

    @Test
    fun `axial room modes identify coincidence on square 4x3x4 footprint`() {
        // f_1(X) = 343 / (2 * 4) = 42.875 Hz, f_1(Z) = 42.875 Hz (coincident), f_1(Y) = 343 / (2 * 3) = 57.1667 Hz
        val modes = RoomDiagnostics.computeAxialModes(RoomDimensions(4.0, 3.0, 4.0), maxFrequencyHz = 250.0)
        val firstThree = modes.take(3)

        assertEquals(42.875, firstThree[0].frequencyHz, 1e-6)
        assertEquals(42.875, firstThree[1].frequencyHz, 1e-6)
        assertTrue(firstThree[0].isCoincident)
        assertTrue(firstThree[1].isCoincident)
        assertEquals(343.0 / 6.0, firstThree[2].frequencyHz, 1e-6)
        assertEquals(Axis.Y, firstThree[2].axis)
        assertEquals(false, firstThree[2].isCoincident)
    }

    @Test
    fun `comb filtering detector computes exact first notch and notch spacing`() {
        // 4x3x4 concrete: S=(1,1.5,2), L=(3,1.5,2) -> direct=2.0 m, WEST=4.0 m
        // excess = 2.0 m -> delta_t = 2.0 / 343.0 s = 5.8309038 ms
        // firstNotch = 343 / 4 = 85.75 Hz, spacing = 343 / 2 = 171.5 Hz
        val room =
            roomWithWalls(
                width = 4.0,
                height = 3.0,
                length = 4.0,
                walls = WallFace.entries.associateWith { "bare_concrete" },
            )
        val analysis = AcousticSolver.analyze(room)
        val westComb = analysis.combFilterRisks.single { it.wall == WallFace.WEST }

        assertEquals((2.0 / 343.0) * 1000.0, westComb.excessDelayMs, 1e-5)
        assertEquals(85.75, westComb.firstNotchHz, 1e-4)
        assertEquals(171.5, westComb.notchSpacingHz, 1e-4)
        assertEquals(CombFilterSeverity.MODERATE, westComb.severity)
    }

    @Test
    fun `flutter echo detector accounts for scattering from slatted wood diffuser`() {
        val bareRoom =
            roomWithWalls(
                width = 4.0,
                height = 3.0,
                length = 4.0,
                walls = WallFace.entries.associateWith { "bare_concrete" },
            )
        val bareX = FlutterEchoDetector.evaluateAllAxes(bareRoom).single { it.axis == Axis.X }
        // (1 - 0.02)*(1 - 0.05) = 0.931 -> 0.931^2 = 0.866761
        assertEquals(0.931 * 0.931, bareX.roundTripRetentionEstimate, 1e-6)
        assertEquals(FlutterSeverity.HIGH, bareX.severity)

        val fullWestDiffuser =
            AcousticBaffle(
                id = "west_diffuser",
                center = Vec3(0.04, 1.5, 2.0),
                width = 4.0,
                height = 3.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_X,
                materialId = "slatted_wood_diffuser",
                mountedWall = WallFace.WEST,
            )
        val treatedRoom = bareRoom.copy(baffles = listOf(fullWestDiffuser))
        val treatedX = FlutterEchoDetector.evaluateAllAxes(treatedRoom).single { it.axis == Axis.X }
        // slatted_wood_diffuser: alpha=0.45, s=0.65 -> spec = 0.55 * 0.35 = 0.1925
        // retention = 0.1925 * 0.931 = 0.1792175 < 0.55 -> NONE
        assertEquals(0.1925 * 0.931, treatedX.roundTripRetentionEstimate, 1e-6)
        assertEquals(FlutterSeverity.NONE, treatedX.severity)
    }

    @Test
    fun `floor heatmap diffuse tail drops when broadband panels are added`() {
        val loft = RoomPresets.concreteLoft()
        val beforeAvgDb =
            AcousticSolver.analyze(loft).floorHeatmap.cells.map { it.estimatedRelativeEnergyDb }.average()

        val treated =
            loft.copy(
                baffles =
                    listOf(
                        AcousticBaffle("p1", Vec3(0.04, 1.5, 2.0), 1.5, 1.5, 0.08, BaffleOrientation.FACING_X, "mineral_wool_100mm", WallFace.WEST),
                        AcousticBaffle("p2", Vec3(5.96, 1.5, 2.0), 1.5, 1.5, 0.08, BaffleOrientation.FACING_X, "mineral_wool_100mm", WallFace.EAST),
                        AcousticBaffle("p3", Vec3(3.0, 1.5, 0.04), 1.5, 1.5, 0.08, BaffleOrientation.FACING_Z, "mineral_wool_100mm", WallFace.NORTH),
                        AcousticBaffle("p4", Vec3(3.0, 1.5, 4.96), 1.5, 1.5, 0.08, BaffleOrientation.FACING_Z, "mineral_wool_100mm", WallFace.SOUTH),
                    ),
            )
        val afterAvgDb =
            AcousticSolver.analyze(treated).floorHeatmap.cells.map { it.estimatedRelativeEnergyDb }.average()

        assertTrue(afterAvgDb < beforeAvgDb)
    }
}
