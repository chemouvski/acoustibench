package com.acoustibench.core.state

import com.acoustibench.core.acoustics.AcousticBaffle
import com.acoustibench.core.acoustics.BaffleOrientation
import com.acoustibench.core.acoustics.RoomPresets
import com.acoustibench.core.acoustics.Vec3
import com.acoustibench.core.acoustics.WallFace
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PresetCodecTest {
    @Test
    fun `round-trip export and import preserves all canonical presets and custom baffles`() {
        for (preset in RoomPresets.all) {
            val json = PresetCodec.exportJson(preset)
            assertTrue(json.contains("\"schemaVersion\": 1"))

            val imported = PresetCodec.importJson(json)
            assertTrue(imported is PresetImportResult.Success)
            val success = imported as PresetImportResult.Success
            assertEquals(CURRENT_PRESET_SCHEMA_VERSION, success.schemaVersion)
            assertEquals(preset, success.scene)
        }

        val treatedRoom =
            RoomPresets.bedroomDeskStudio().copy(
                baffles =
                    listOf(
                        AcousticBaffle(
                            id = "wall_panel",
                            center = Vec3(0.04, 1.30, 1.50),
                            width = 1.0,
                            height = 1.2,
                            thickness = 0.08,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "mineral_wool_100mm",
                            mountedWall = WallFace.WEST,
                        ),
                        AcousticBaffle(
                            id = "gobo_stand",
                            center = Vec3(2.80, 1.20, 2.50),
                            width = 0.8,
                            height = 1.4,
                            thickness = 0.10,
                            orientation = BaffleOrientation.FACING_X,
                            materialId = "slatted_wood_diffuser",
                            mountedWall = null,
                        ),
                    ),
            )

        val store = AcoustiStore(initialScene = treatedRoom)
        val exported = store.exportCurrentPresetJson(prettyPrint = false)
        val targetStore = AcoustiStore()
        val importResult = targetStore.importPresetJson(exported)

        assertTrue(importResult is PresetImportResult.Success)
        assertEquals(treatedRoom, targetStore.state.currentScene)
    }

    @Test
    fun `rejects missing unsupported schemaVersion malformed json and invalid geometry`() {
        val validJson = PresetCodec.exportJson(RoomPresets.podcastBooth(), prettyPrint = false)

        val futureVersion = validJson.replace("\"schemaVersion\":1", "\"schemaVersion\":2")
        val resFuture = PresetCodec.importJson(futureVersion)
        assertTrue(resFuture is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.UNSUPPORTED_SCHEMA_VERSION, (resFuture as PresetImportResult.Failure).errorCode)

        val zeroVersion = validJson.replace("\"schemaVersion\":1", "\"schemaVersion\":0")
        val resZero = PresetCodec.importJson(zeroVersion)
        assertTrue(resZero is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.UNSUPPORTED_SCHEMA_VERSION, (resZero as PresetImportResult.Failure).errorCode)

        val missingVersion = """{"room":{}}"""
        val resMissing = PresetCodec.importJson(missingVersion)
        assertTrue(resMissing is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.MISSING_SCHEMA_VERSION, (resMissing as PresetImportResult.Failure).errorCode)

        val malformed = PresetCodec.importJson("{not valid json")
        assertTrue(malformed is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.MALFORMED_JSON, (malformed as PresetImportResult.Failure).errorCode)

        val unknownMaterial = validJson.replace("painted_drywall", "magic_unobtainium")
        val resBadMat = PresetCodec.importJson(unknownMaterial)
        assertTrue(resBadMat is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.INVALID_SCENE_DATA, (resBadMat as PresetImportResult.Failure).errorCode)
    }

    @Test
    fun `rejects imported preset containing overlapping baffles`() {
        val roomWithOverlap =
            RoomPresets.bedroomDeskStudio().copy(
                baffles =
                    listOf(
                        AcousticBaffle("b1", Vec3(0.04, 1.3, 1.5), 1.0, 1.0, 0.08, BaffleOrientation.FACING_X, "acoustic_foam_50mm", WallFace.WEST),
                        AcousticBaffle("b2", Vec3(0.04, 1.3, 1.8), 1.0, 1.0, 0.08, BaffleOrientation.FACING_X, "acoustic_foam_50mm", WallFace.WEST),
                    ),
            )
        val json = PresetCodec.exportJson(roomWithOverlap)
        val result = PresetCodec.importJson(json)
        assertTrue(result is PresetImportResult.Failure)
        assertEquals(PresetErrorCode.BAFFLE_OVERLAP, (result as PresetImportResult.Failure).errorCode)
    }
}
