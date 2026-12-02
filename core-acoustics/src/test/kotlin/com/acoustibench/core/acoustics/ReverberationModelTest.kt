package com.acoustibench.core.acoustics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

class ReverberationModelTest {
    private fun uniformRoom(
        width: Double,
        height: Double,
        length: Double,
        materialId: String,
        baffles: List<AcousticBaffle> = emptyList(),
    ): RoomScene =
        RoomScene(
            id = "test_room",
            name = "Test Room",
            dimensions = RoomDimensions(width, height, length),
            wallMaterialIds = WallFace.entries.associateWith { materialId },
            sources =
                listOf(
                    SoundSource(
                        id = "src1",
                        name = "Source 1",
                        position = Vec3(width * 0.3, height * 0.5, length * 0.5),
                    ),
                ),
            listener = Listener(position = Vec3(width * 0.7, height * 0.5, length * 0.5)),
            baffles = baffles,
        )

    @Test
    fun `hand-computed bare concrete 5x3x4 room matches Sabine Eyring and C50 formulas`() {
        // V = 5 * 3 * 4 = 60 m^3
        // S = 2 * (5*4 + 5*3 + 3*4) = 2 * (20 + 15 + 12) = 94 m^2
        // bare_concrete alpha(1kHz) = 0.02 -> A = 94 * 0.02 = 1.88 m^2 Sabins
        // 0.161 * V = 0.161 * 60 = 9.66
        // Sabine = 9.66 / 1.88 = 483 / 94 = 5.1382978723... s
        // -ln(0.98) = 0.02 + 0.02^2/2 + 0.02^3/3 + 0.02^4/4 + ... = 0.020202707318
        // -94 * ln(0.98) = 1.8990544878
        // Eyring = 9.66 / 1.8990544878 = 5.0867418822... s
        // Diffuse C50 = 10 * log10(10^(0.30 / 5.0867418822) - 1)
        //   0.30 / 5.0867418822 = 0.0589768475
        //   10^0.0589768475 - 1 = exp(0.1357992098) - 1 = 0.1454518750
        //   10 * log10(0.1454518750) = -8.3728068 dB
        val room = uniformRoom(width = 5.0, height = 3.0, length = 4.0, materialId = "bare_concrete")
        val summary = ReverberationModel.evaluate(room)
        val mid = summary.bandMetrics.getValue(FrequencyBand.MID_1000)

        assertEquals(60.0, summary.volumeCubicMeters, 1e-9)
        assertEquals(94.0, summary.totalEffectiveSurfaceAreaSqM, 1e-9)
        assertEquals(0.0, summary.treatedAreaSqM, 1e-9)
        assertEquals(1.88, mid.totalAbsorptionSabinsSqM, 1e-9)
        assertEquals(0.02, mid.meanAbsorptionCoefficient, 1e-9)

        val expectedSabine = 0.161 * 60.0 / 1.88
        val expectedEyring = 0.161 * 60.0 / (-94.0 * ln(0.98))
        val expectedC50 = 10.0 * log10(10.0.pow(0.30 / expectedEyring) - 1.0)

        assertEquals(expectedSabine, mid.sabineRt60SecondsEstimate, 1e-6)
        assertEquals(expectedEyring, mid.eyringRt60SecondsEstimate, 1e-6)
        assertEquals(expectedC50, mid.diffuseClarityC50DbEstimate, 1e-6)
        assertEquals(5.13829787, mid.sabineRt60SecondsEstimate, 1e-6)
        assertEquals(5.08674188, mid.eyringRt60SecondsEstimate, 1e-6)
        assertEquals(-8.372807, mid.diffuseClarityC50DbEstimate, 1e-5)
        assertFalse(mid.diffuseFieldAssumptionStrained)
    }

    @Test
    fun `hand-computed 5x3x4 room with 4 sqm mineral wool baffle matches exact Sabine and Eyring`() {
        // 2x2 m mineral_wool_100mm (alpha_1kHz = 0.95) replaces 4 m^2 of concrete (0.02) on NORTH (15 m^2)
        // A = 90 * 0.02 + 4 * 0.95 = 1.80 + 3.80 = 5.60 m^2 Sabins
        // Sabine = 0.161 * 60 / 5.60 = 9.66 / 5.60 = 69 / 40 = 1.725 s (exact)
        // alpha_bar = 5.60 / 94.0 = 14 / 235 = 0.0595744681
        // -ln(1 - alpha_bar) = 0.0614228126 -> -94 * ln(1 - alpha_bar) = 5.7737443849
        // Eyring = 9.66 / 5.7737443849 = 1.67309104 s
        val baffle =
            AcousticBaffle(
                id = "b1",
                center = Vec3(2.5, 1.5, 0.04),
                width = 2.0,
                height = 2.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_Z,
                materialId = "mineral_wool_100mm",
                mountedWall = WallFace.NORTH,
            )
        val room =
            uniformRoom(
                width = 5.0,
                height = 3.0,
                length = 4.0,
                materialId = "bare_concrete",
                baffles = listOf(baffle),
            )
        val summary = ReverberationModel.evaluate(room)
        val mid = summary.bandMetrics.getValue(FrequencyBand.MID_1000)

        assertEquals(4.0, summary.treatedAreaSqM, 1e-9)
        assertEquals(5.60, mid.totalAbsorptionSabinsSqM, 1e-9)
        assertEquals(1.725, mid.sabineRt60SecondsEstimate, 1e-9)

        val alphaBar = 5.60 / 94.0
        val expectedEyring = 9.66 / (-94.0 * ln(1.0 - alphaBar))
        assertEquals(expectedEyring, mid.eyringRt60SecondsEstimate, 1e-6)
        assertEquals(1.673091, mid.eyringRt60SecondsEstimate, 1e-5)
    }

    @Test
    fun `high-absorption room flags strained diffuse-field assumption and diverges Eyring below Sabine`() {
        // 4x3x4 room with acoustic_ceiling_tile on all surfaces: alpha(1kHz) = 0.70
        // V = 48 m^3, S = 2 * (16 + 12 + 12) = 80 m^2, A = 80 * 0.70 = 56.0 m^2 Sabins
        // Sabine = 0.161 * 48 / 56 = 7.728 / 56 = 0.023 * 6 = 0.138 s (exact)
        // -ln(0.30) = ln(10) - ln(3) = 2.3025850930 - 1.0986122887 = 1.2039728043
        // Eyring = 7.728 / (80 * 1.2039728043) = 7.728 / 96.31782435 = 0.08023437 s
        val room = uniformRoom(width = 4.0, height = 3.0, length = 4.0, materialId = "acoustic_ceiling_tile")
        val mid = ReverberationModel.evaluate(room).bandMetrics.getValue(FrequencyBand.MID_1000)

        assertEquals(0.138, mid.sabineRt60SecondsEstimate, 1e-9)
        val expectedEyring = (0.161 * 48.0) / (-80.0 * ln(0.30))
        assertEquals(expectedEyring, mid.eyringRt60SecondsEstimate, 1e-6)
        assertEquals(0.080234, mid.eyringRt60SecondsEstimate, 1e-5)
        assertTrue(mid.eyringRt60SecondsEstimate < mid.sabineRt60SecondsEstimate)
        assertTrue(mid.diffuseFieldAssumptionStrained)
    }

    @Test
    fun `rt60 decreases monotonically as absorption increases`() {
        val bare = uniformRoom(4.0, 3.0, 4.0, "bare_concrete")
        val onePanel =
            uniformRoom(
                4.0,
                3.0,
                4.0,
                "bare_concrete",
                baffles =
                    listOf(
                        AcousticBaffle(
                            id = "p1",
                            center = Vec3(2.0, 1.5, 0.04),
                            width = 1.2,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.NORTH,
                        ),
                    ),
            )
        val twoPanels =
            uniformRoom(
                4.0,
                3.0,
                4.0,
                "bare_concrete",
                baffles =
                    onePanel.baffles +
                        AcousticBaffle(
                            id = "p2",
                            center = Vec3(2.0, 1.5, 3.96),
                            width = 1.2,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.SOUTH,
                        ),
            )

        val rtBare = ReverberationModel.evaluate(bare).bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
        val rtOne = ReverberationModel.evaluate(onePanel).bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate
        val rtTwo = ReverberationModel.evaluate(twoPanels).bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate

        assertTrue(rtOne < rtBare)
        assertTrue(rtTwo < rtOne)
    }

    @Test
    fun `zero and unity absorption edge cases stay finite and safely clamped`() {
        val zeroAbs =
            ReverberationModel.computeBandEstimate(
                band = FrequencyBand.MID_1000,
                volumeCubicMeters = 48.0,
                totalAreaSqM = 80.0,
                totalAbsorptionSabinsSqM = 0.0,
                maxWallAlpha = 0.0,
                minWallAlpha = 0.0,
            )
        assertEquals(ReverberationModel.MAX_ESTIMATED_RT60_SECONDS, zeroAbs.sabineRt60SecondsEstimate, 1e-9)
        assertEquals(ReverberationModel.MAX_ESTIMATED_RT60_SECONDS, zeroAbs.eyringRt60SecondsEstimate, 1e-9)
        assertTrue(zeroAbs.diffuseClarityC50DbEstimate.isFinite())

        val fullAbs =
            ReverberationModel.computeBandEstimate(
                band = FrequencyBand.MID_1000,
                volumeCubicMeters = 48.0,
                totalAreaSqM = 80.0,
                totalAbsorptionSabinsSqM = 80.0,
                maxWallAlpha = 1.0,
                minWallAlpha = 1.0,
            )
        assertTrue(fullAbs.sabineRt60SecondsEstimate.isFinite())
        assertTrue(fullAbs.eyringRt60SecondsEstimate.isFinite())
        assertTrue(fullAbs.eyringRt60SecondsEstimate > 0.0)
        assertTrue(fullAbs.diffuseClarityC50DbEstimate.isFinite())
        assertTrue(fullAbs.diffuseFieldAssumptionStrained)
    }
}
