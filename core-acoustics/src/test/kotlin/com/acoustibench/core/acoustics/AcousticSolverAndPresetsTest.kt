package com.acoustibench.core.acoustics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AcousticSolverAndPresetsTest {
    @Test
    fun `all four canonical presets construct cleanly and analyze deterministically`() {
        assertEquals(4, RoomPresets.all.size)

        for (preset in RoomPresets.all) {
            val first = AcousticSolver.analyze(preset)
            val second = AcousticSolver.analyze(preset)

            assertEquals(first, second)
            assertTrue(first.disclaimer.contains("Estimates only", ignoreCase = true))
            assertTrue(first.disclaimer.contains("not physical acoustic measurements", ignoreCase = true))
            assertEquals(64, first.floorHeatmap.cells.size)
            assertTrue(first.bandMetrics.getValue(FrequencyBand.MID_1000).eyringRt60SecondsEstimate > 0.0)
        }
    }

    @Test
    fun `flutter echo detector flags bare concrete loft on all axes and clears X axis after treatment`() {
        val loft = RoomPresets.concreteLoft()
        val bareRisks = FlutterEchoDetector.detectRisks(loft)

        assertEquals(3, bareRisks.size)
        assertTrue(bareRisks.all { it.severity == FlutterSeverity.HIGH })

        // WEST wall area = height * length = 3.2 * 5.0 = 16.0 m^2
        // Panel area = 3.2 * 2.0 = 6.4 m^2 (mineral_wool_100mm alpha_1kHz = 0.95, s = 0.20 -> spec = 0.04)
        // Uncovered WEST = 9.6 m^2 (bare_concrete alpha_1kHz = 0.02, s = 0.05 -> spec = 0.931)
        // Effective WEST alpha_1kHz = (9.6 * 0.02 + 6.4 * 0.95) / 16.0 = 6.272 / 16.0 = 0.392
        // Effective WEST spec = (9.6 * 0.931 + 6.4 * 0.04) / 16.0 = 9.1936 / 16.0 = 0.5746
        // Round-trip retention = 0.5746 * 0.931 = 0.5349526 < 0.55 threshold -> NONE
        val westPanel =
            AcousticBaffle(
                id = "west_treatment",
                center = Vec3(0.04, 1.6, 2.5),
                width = 3.2,
                height = 2.0,
                thickness = 0.08,
                orientation = BaffleOrientation.FACING_X,
                materialId = "mineral_wool_100mm",
                mountedWall = WallFace.WEST,
            )
        val treated = loft.copy(baffles = listOf(westPanel))
        val remainingRisks = FlutterEchoDetector.detectRisks(treated)

        assertFalse(remainingRisks.any { it.axis == Axis.X })
        assertEquals(2, remainingRisks.size)
        val xAxisAfter = FlutterEchoDetector.evaluateAllAxes(treated).single { it.axis == Axis.X }
        assertEquals(0.392, xAxisAfter.wallAEffectiveAlpha1kHz, 1e-9)
        assertEquals(0.5349526, xAxisAfter.roundTripRetentionEstimate, 1e-6)
    }

    @Test
    fun `invalid room and baffle inputs throw IllegalArgumentException`() {
        assertThrows(IllegalArgumentException::class.java) {
            RoomDimensions(width = 0.5, height = 2.5, length = 3.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MaterialCatalog.requireById("nonexistent_material")
        }

        val valid = RoomPresets.bedroomDeskStudio()
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(
                sources = listOf(SoundSource(id = "oob", name = "OOB", position = Vec3(10.0, 1.0, 1.0))),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(
                baffles =
                    listOf(
                        AcousticBaffle(
                            id = "bad_align",
                            center = Vec3(0.04, 1.2, 2.0),
                            width = 1.0,
                            height = 1.0,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_Z,
                            materialId = "acoustic_foam_50mm",
                            mountedWall = WallFace.WEST,
                        ),
                    ),
            )
        }
    }
}
